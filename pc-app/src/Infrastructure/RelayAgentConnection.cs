using System;
using System.Collections.Generic;
using System.IO;
using System.Net.WebSockets;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using DeskLink.Domain;

namespace DeskLink.Infrastructure
{
    /// <summary>
    /// Outbound agent connection to the DeskLink relay. The PC never accepts
    /// inbound connections, so it works through NAT without port forwarding.
    /// </summary>
    public sealed class RelayAgentConnection : IRelayConnection
    {
        private readonly SemaphoreSlim _sendLock = new SemaphoreSlim(1, 1);
        private ClientWebSocket _socket;
        private CancellationTokenSource _receiveCts;
        private TaskCompletionSource<bool> _closed;
        private TaskCompletionSource<bool> _authenticated;
        private volatile bool _connected;
        private bool _closing;

        public bool Connected { get { return _connected; } }

        public event EventHandler<StatusEventArgs> StatusChanged;
        public event EventHandler<PendingSessionRequest> SessionRequested;
        public event EventHandler<HostedSessionInfo> SessionStarted;
        public event EventHandler<SessionEventArgs> SessionEnded;
        public event EventHandler<RemoteInputCommand> InputReceived;
        public event EventHandler<ControlCommand> ControlReceived;
        public event EventHandler<LaunchRequest> LaunchRequested;
        public event EventHandler<string> Notice;
        public event EventHandler ClientConnected;
        public event EventHandler ClientDisconnected;

        public async Task ConnectAsync(RelayAgentOptions options, CancellationToken cancellationToken)
        {
            if (options == null) throw new ArgumentNullException("options");
            if (string.IsNullOrEmpty(options.AgentKey)) throw new RelayAuthException("This PC has no device key.");

            await CloseSocketAsync();
            _closing = false;

            var socket = new ClientWebSocket();
            var closed = new TaskCompletionSource<bool>();
            var authenticated = new TaskCompletionSource<bool>();
            var receiveCts = new CancellationTokenSource();
            _socket = socket;
            _closed = closed;
            _authenticated = authenticated;
            _receiveCts = receiveCts;

            string url = RelayUrl.ToWebSocket(options.ServerUrl, "/ws/agent");
            try
            {
                await socket.ConnectAsync(new Uri(url), cancellationToken);
            }
            catch (Exception error)
            {
                closed.TrySetResult(true);
                throw new InvalidOperationException("Cannot reach the relay at " + url + ": " + error.Message);
            }

            Task receiveTask = Task.Run(() => ReceiveLoopAsync(socket, authenticated, closed, receiveCts.Token));

            var apps = new List<object>();
            foreach (InstalledApp app in options.Apps ?? new List<InstalledApp>())
            {
                apps.Add(new
                {
                    id = app.Id,
                    name = app.Name,
                    category = app.Category
                });
            }

            var displays = new List<object>();
            foreach (DisplayInfo display in options.Displays ?? new List<DisplayInfo>())
            {
                displays.Add(new
                {
                    index = display.Index,
                    width = display.Width,
                    height = display.Height,
                    x = display.X,
                    y = display.Y,
                    primary = display.Primary,
                    label = display.Label
                });
            }

            await SendJsonAsync(new
            {
                type = "auth",
                agentKey = options.AgentKey,
                protocol = 1,
                version = options.Version,
                hostname = options.Hostname,
                requireApproval = options.RequireApproval,
                allowAnyApp = true,
                apps = apps,
                displays = displays
            });

            Task timeout = Task.Delay(15000, cancellationToken);
            Task first = await Task.WhenAny(authenticated.Task, timeout);
            if (first != authenticated.Task)
            {
                cancellationToken.ThrowIfCancellationRequested();
                await CloseSocketAsync();
                throw new InvalidOperationException("The relay did not answer the device authentication in time.");
            }
            if (!authenticated.Task.Result)
            {
                await CloseSocketAsync();
                throw new RelayAuthException("The relay rejected this device key. Remove the PC from your account and register it again.");
            }

            _connected = true;
            Raise(StatusChanged, new StatusEventArgs("Online", true));
            GC.KeepAlive(receiveTask);
        }

        public async Task WaitForClosedAsync(CancellationToken cancellationToken)
        {
            Task closed = _closed != null ? _closed.Task : Task.FromResult(true);
            Task cancelled = Task.Delay(Timeout.Infinite, cancellationToken);
            Task first = await Task.WhenAny(closed, cancelled);
            if (first == cancelled) cancellationToken.ThrowIfCancellationRequested();
        }

        public async Task SendDecisionAsync(string sessionId, bool accept, string reason)
        {
            await SendJsonAsync(new
            {
                type = "session-decision",
                sessionId = sessionId,
                accept = accept,
                reason = reason
            });
        }

        public async Task SendFrameAsync(CapturedFrame frame, int sequence, double fps)
        {
            if (frame == null || frame.Jpeg == null || frame.Jpeg.Length == 0) return;
            if (!_connected) return;

            object cursor = null;
            if (frame.HasCursor)
            {
                cursor = new
                {
                    x = Math.Max(0.0, Math.Min(1.0, frame.CursorX)),
                    y = Math.Max(0.0, Math.Min(1.0, frame.CursorY))
                };
            }

            long timestamp = (long)(DateTime.UtcNow - new DateTime(1970, 1, 1, 0, 0, 0, DateTimeKind.Utc)).TotalMilliseconds;
            string header = Json.Serialize(new
            {
                seq = sequence,
                w = frame.Width,
                h = frame.Height,
                ts = timestamp,
                fps = Math.Round(fps, 1),
                displayIndex = frame.DisplayIndex,
                cursor = cursor
            });
            byte[] headerBytes = Encoding.UTF8.GetBytes(header);
            byte[] packet = new byte[4 + headerBytes.Length + frame.Jpeg.Length];
            packet[0] = (byte)(headerBytes.Length & 0xff);
            packet[1] = (byte)((headerBytes.Length >> 8) & 0xff);
            packet[2] = (byte)((headerBytes.Length >> 16) & 0xff);
            packet[3] = (byte)((headerBytes.Length >> 24) & 0xff);
            Buffer.BlockCopy(headerBytes, 0, packet, 4, headerBytes.Length);
            Buffer.BlockCopy(frame.Jpeg, 0, packet, 4 + headerBytes.Length, frame.Jpeg.Length);

            await SendBinaryAsync(packet);
        }

        public async Task SendJsonAsync(object payload)
        {
            if (payload == null) return;
            byte[] bytes = Encoding.UTF8.GetBytes(Json.Serialize(payload));
            await SendRawAsync(bytes, WebSocketMessageType.Text);
        }

        public async Task DisconnectAsync()
        {
            _closing = true;
            await CloseSocketAsync();
        }

        private async Task SendBinaryAsync(byte[] packet)
        {
            await SendRawAsync(packet, WebSocketMessageType.Binary);
        }

        private async Task SendRawAsync(byte[] bytes, WebSocketMessageType type)
        {
            ClientWebSocket socket = _socket;
            if (socket == null || socket.State != WebSocketState.Open) return;

            await _sendLock.WaitAsync();
            try
            {
                // The connection may have been replaced or detached while this
                // send waited for the lock. Never write to a stale socket.
                if (!ReferenceEquals(_socket, socket) || socket.State != WebSocketState.Open) return;
                await socket.SendAsync(
                    new ArraySegment<byte>(bytes),
                    type,
                    true,
                    CancellationToken.None
                );
            }
            finally
            {
                _sendLock.Release();
            }
        }

        private async Task ReceiveLoopAsync(
            ClientWebSocket socket,
            TaskCompletionSource<bool> authenticated,
            TaskCompletionSource<bool> closed,
            CancellationToken cancellationToken)
        {
            var buffer = new byte[64 * 1024];
            var message = new MemoryStream();
            try
            {
                while (!cancellationToken.IsCancellationRequested && socket.State == WebSocketState.Open)
                {
                    WebSocketReceiveResult result;
                    try
                    {
                        result = await socket.ReceiveAsync(new ArraySegment<byte>(buffer), cancellationToken);
                    }
                    catch (OperationCanceledException)
                    {
                        break;
                    }
                    catch (Exception error)
                    {
                        if (!_closing) Raise(Notice, "Relay connection lost: " + error.Message);
                        break;
                    }

                    if (result.MessageType == WebSocketMessageType.Close) break;
                    if (result.Count > 0) message.Write(buffer, 0, result.Count);
                    if (!result.EndOfMessage)
                    {
                        if (message.Length > 2 * 1024 * 1024) break;
                        continue;
                    }

                    if (result.MessageType == WebSocketMessageType.Text)
                    {
                        string text = Encoding.UTF8.GetString(message.ToArray());
                        message.SetLength(0);
                        try
                        {
                            Dispatch(text);
                        }
                        catch (Exception error)
                        {
                            Raise(Notice, "Relay message error: " + error.Message);
                        }
                    }
                    else
                    {
                        message.SetLength(0);
                    }
                }
            }
            finally
            {
                if (ReferenceEquals(_socket, socket))
                {
                    _connected = false;
                    Raise(StatusChanged, new StatusEventArgs("Offline", false));
                }
                authenticated.TrySetResult(false);
                closed.TrySetResult(true);
            }
        }

        private void Dispatch(string text)
        {
            var map = Json.Deserialize(text);
            string type = Json.String(map, "type", string.Empty);

            switch (type)
            {
                case "auth.ok":
                    if (_authenticated != null) _authenticated.TrySetResult(true);
                    break;

                case "session-request":
                {
                    var session = Json.Map(map.ContainsKey("session") ? map["session"] : null);
                    if (session == null) break;
                    var request = new PendingSessionRequest
                    {
                        SessionId = Json.String(session, "id", string.Empty),
                        ClientName = Json.String(session, "clientName", "Remote device"),
                        ClientEmail = Json.String(session, "clientAccountEmail", string.Empty),
                        ReceivedAt = DateTime.Now
                    };
                    Raise(SessionRequested, request);
                    break;
                }

                case "session-state":
                {
                    string status = Json.String(map, "status", string.Empty);
                    var session = Json.Map(map.ContainsKey("session") ? map["session"] : null);
                    if (status == "active" && session != null)
                    {
                        Raise(SessionStarted, new HostedSessionInfo
                        {
                            Id = Json.String(session, "id", string.Empty),
                            ClientName = Json.String(session, "clientName", "Remote device"),
                            ClientEmail = Json.String(session, "clientAccountEmail", string.Empty),
                            StartedAt = DateTime.Now
                        });
                    }
                    else if (status == "ended" || status == "denied")
                    {
                        string reason = session != null ? Json.String(session, "reason", string.Empty) : string.Empty;
                        if (string.IsNullOrEmpty(reason)) reason = status == "denied" ? "Denied" : "Session ended";
                        Raise(SessionEnded, new SessionEventArgs(null, reason));
                    }
                    break;
                }

                case "session-cancelled":
                    Raise(SessionEnded, new SessionEventArgs(null, Json.String(map, "reason", "Cancelled")));
                    break;

                case "input":
                {
                    var input = Json.Map(map.ContainsKey("input") ? map["input"] : null);
                    if (input == null) break;
                    Raise(InputReceived, new RemoteInputCommand
                    {
                        Type = Json.String(input, "type", string.Empty),
                        X = Json.Double(input, "x", 0),
                        Y = Json.Double(input, "y", 0),
                        Button = Json.String(input, "button", "left"),
                        Delta = Json.Int(input, "delta", 0),
                        Horizontal = Json.Bool(input, "horizontal", false),
                        Vk = Json.Int(input, "vk", 0),
                        Vks = Json.IntArray(input, "vks"),
                        Text = Json.String(input, "text", string.Empty)
                    });
                    break;
                }

                case "control":
                {
                    var control = Json.Map(map.ContainsKey("control") ? map["control"] : null);
                    if (control == null) break;
                    Raise(ControlReceived, new ControlCommand
                    {
                        Action = Json.String(control, "action", string.Empty),
                        Fps = Json.Int(control, "fps", 0),
                        Width = Json.Int(control, "width", 0),
                        Quality = Json.Int(control, "quality", 0),
                        Index = Json.Int(control, "index", 0)
                    });
                    break;
                }

                case "launch":
                    Raise(LaunchRequested, new LaunchRequest
                    {
                        AppId = Json.String(map, "appId", string.Empty),
                        Path = Json.String(map, "path", string.Empty)
                    });
                    break;

                case "client-connected":
                    Raise(ClientConnected, EventArgs.Empty);
                    break;

                case "client-disconnected":
                    Raise(ClientDisconnected, EventArgs.Empty);
                    break;

                case "notice":
                    Raise(Notice, Json.String(map, "message", string.Empty));
                    break;

                case "error":
                    Raise(Notice, Json.String(map, "message", "The relay reported an error."));
                    break;

                default:
                    break;
            }
        }

        private async Task CloseSocketAsync()
        {
            _connected = false;
            if (_receiveCts != null)
            {
                try
                {
                    _receiveCts.Cancel();
                }
                catch
                {
                    // ignore
                }
            }

            ClientWebSocket socket;
            await _sendLock.WaitAsync();
            try
            {
                socket = _socket;
                _socket = null;
            }
            finally
            {
                _sendLock.Release();
            }
            if (socket != null)
            {
                try
                {
                    if (socket.State == WebSocketState.Open || socket.State == WebSocketState.CloseReceived)
                    {
                        await socket.CloseOutputAsync(WebSocketCloseStatus.NormalClosure, "host closing", CancellationToken.None);
                    }
                }
                catch
                {
                    // ignore
                }
                try
                {
                    socket.Dispose();
                }
                catch
                {
                    // ignore
                }
            }
        }

        private void Raise<T>(EventHandler<T> handler, T value)
        {
            if (handler == null) return;
            try
            {
                handler(this, value);
            }
            catch
            {
                // never let a subscriber break the receive loop
            }
        }

        private void Raise(EventHandler handler, EventArgs value)
        {
            if (handler == null) return;
            try
            {
                handler(this, value);
            }
            catch
            {
                // ignore
            }
        }

        public void Dispose()
        {
            _closing = true;
            try
            {
                CloseSocketAsync().Wait(1500);
            }
            catch
            {
                // ignore
            }
            _sendLock.Dispose();
        }
    }
}
