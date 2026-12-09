using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Threading;
using System.Threading.Tasks;
using DeskLink.Domain;

namespace DeskLink.Application
{
    /// <summary>
    /// The host use case: keep an outbound relay connection, ask the person at
    /// the PC to approve requests, stream frames while a session is active, and
    /// apply input/launch/system messages to this PC.
    /// </summary>
    public sealed class HostService : IDisposable
    {
        private readonly IRelayConnection _relay;
        private readonly IRelayApi _api;
        private readonly ICaptureSource _capture;
        private readonly IInputInjector _input;
        private readonly IAppCatalog _catalog;
        private readonly IPlatformActions _platform;

        private CancellationTokenSource _runCts;
        private Task _runTask;
        private CancellationTokenSource _captureCts;
        private Task _captureTask;
        private AppSettings _settings;
        private IList<InstalledApp> _apps;
        private IList<DisplayInfo> _displays;
        private int _monitor;
        private int _captureWidth;
        private int _captureQuality;
        private int _captureFps;
        private int _sequence;
        private bool _disposed;

        public event EventHandler<StatusEventArgs> StatusChanged;
        public event EventHandler<PendingSessionRequest> ApprovalRequested;
        public event EventHandler<HostedSessionInfo> SessionStarted;
        public event EventHandler<SessionEventArgs> SessionEnded;
        public event EventHandler<HostStats> StatsChanged;
        public event EventHandler<string> Notice;

        public HostedSessionInfo CurrentSession { get; private set; }
        public PendingSessionRequest PendingRequest { get; private set; }
        public bool Running { get; private set; }
        public bool Online { get { return _relay.Connected; } }

        public HostService(
            IRelayConnection relay,
            IRelayApi api,
            ICaptureSource capture,
            IInputInjector input,
            IAppCatalog catalog,
            IPlatformActions platform,
            AppSettings settings)
        {
            _relay = relay;
            _api = api;
            _capture = capture;
            _input = input;
            _catalog = catalog;
            _platform = platform;
            _settings = settings;
            _captureWidth = Math.Max(480, Math.Min(2560, settings.CaptureWidth));
            _captureQuality = Math.Max(20, Math.Min(90, settings.CaptureQuality));
            _captureFps = Math.Max(1, Math.Min(30, settings.CaptureFps));

            _relay.SessionRequested += OnSessionRequested;
            _relay.SessionStarted += OnSessionStarted;
            _relay.SessionEnded += OnSessionEnded;
            _relay.InputReceived += OnInputReceived;
            _relay.ControlReceived += OnControlReceived;
            _relay.LaunchRequested += OnLaunchRequested;
            _relay.Notice += OnRelayNotice;
            _relay.ClientConnected += OnClientConnected;
            _relay.ClientDisconnected += OnClientDisconnected;
        }

        public IList<InstalledApp> RefreshApps()
        {
            _apps = _catalog.Discover();
            return _apps;
        }

        public IList<DisplayInfo> Displays
        {
            get
            {
                if (_displays == null) _displays = _platform.GetDisplays();
                return _displays;
            }
        }

        public void Start()
        {
            if (Running || _disposed) return;
            if (string.IsNullOrEmpty(_settings.DeviceId) || string.IsNullOrEmpty(_settings.AgentKey))
            {
                throw new InvalidOperationException("This PC is not registered to an account yet.");
            }

            Running = true;
            _runCts = new CancellationTokenSource();
            _runTask = Task.Run(() => RunAsync(_runCts.Token));
        }

        public async Task StopAsync()
        {
            if (!Running) return;
            Running = false;
            if (_runCts != null)
            {
                _runCts.Cancel();
            }
            StopCapture();
            try
            {
                await _relay.DisconnectAsync();
            }
            catch
            {
                // ignore shutdown errors
            }
            SetStatus("Offline", false);
        }

        public async Task RespondAsync(bool accept, string reason)
        {
            PendingSessionRequest pending = PendingRequest;
            if (pending == null) return;
            PendingRequest = null;
            await _relay.SendDecisionAsync(pending.SessionId, accept, reason);
        }

        public async Task EndSessionAsync()
        {
            HostedSessionInfo session = CurrentSession;
            if (session == null) return;
            try
            {
                await EndSessionRemoteAsync(session.Id);
            }
            catch
            {
                // The session may already have ended.
            }
            if (CurrentSession == session)
            {
                CurrentSession = null;
                StopCapture();
                RaiseSessionEnded(new SessionEventArgs(null, "Ended at the PC"));
            }
        }

        private async Task EndSessionRemoteAsync(string sessionId)
        {
            await _api.EndSessionAsync(_settings.ServerUrl, sessionId, _settings.AgentKey);
        }

        private async Task RunAsync(CancellationToken cancellationToken)
        {
            while (!cancellationToken.IsCancellationRequested && Running)
            {
                try
                {
                    SetStatus("Connecting to relay…", false);
                    await _relay.ConnectAsync(BuildOptions(), cancellationToken);
                    SetStatus("Online · ready for connections", true);
                    await _relay.WaitForClosedAsync(cancellationToken);
                }
                catch (OperationCanceledException)
                {
                    break;
                }
                catch (RelayAuthException error)
                {
                    Running = false;
                    SetStatus("Device key rejected", false);
                    RaiseNotice(error.Message);
                    break;
                }
                catch (Exception error)
                {
                    SetStatus("Offline", false);
                    RaiseNotice(error.Message);
                }

                if (cancellationToken.IsCancellationRequested || !Running) break;
                SetStatus("Reconnecting in 3 seconds…", false);
                try
                {
                    await Task.Delay(3000, cancellationToken);
                }
                catch (OperationCanceledException)
                {
                    break;
                }
            }
            SetStatus("Offline", false);
        }

        private RelayAgentOptions BuildOptions()
        {
            if (_apps == null) RefreshApps();
            return new RelayAgentOptions
            {
                ServerUrl = _settings.ServerUrl,
                AgentKey = _settings.AgentKey,
                Hostname = Environment.MachineName,
                Version = "1.0.0-pcapp",
                RequireApproval = _settings.RequireApproval,
                Apps = _apps,
                Displays = Displays
            };
        }

        private void OnSessionRequested(object sender, PendingSessionRequest request)
        {
            if (!_settings.RequireApproval)
            {
                var ignored = _relay.SendDecisionAsync(request.SessionId, true, "auto-approved");
                return;
            }
            PendingRequest = request;
            Raise(ApprovalRequested, request);
        }

        private void OnSessionStarted(object sender, HostedSessionInfo session)
        {
            PendingRequest = null;
            CurrentSession = session;
            Raise(SessionStarted, session);
            StartCapture();
        }

        private void OnSessionEnded(object sender, SessionEventArgs args)
        {
            CurrentSession = null;
            PendingRequest = null;
            StopCapture();
            Raise(SessionEnded, args);
        }

        private void OnInputReceived(object sender, RemoteInputCommand command)
        {
            if (CurrentSession == null) return;
            _input.Apply(command, DisplayForMonitor());
        }

        private void OnControlReceived(object sender, ControlCommand control)
        {
            if (control == null) return;
            if (control.Action == "quality")
            {
                _captureWidth = Clamp(control.Width, 480, 2560, _captureWidth);
                _captureQuality = Clamp(control.Quality, 20, 90, _captureQuality);
                _captureFps = Clamp(control.Fps, 1, 30, _captureFps);
            }
            else if (control.Action == "monitor")
            {
                if (control.Index >= 0 && control.Index < Displays.Count) _monitor = control.Index;
            }
            else if (control.Action == "release-all")
            {
                _input.ReleaseAll();
            }
        }

        private void OnLaunchRequested(object sender, LaunchRequest request)
        {
            InstalledApp match = null;
            if (!string.IsNullOrEmpty(request.AppId) && _apps != null)
            {
                foreach (InstalledApp app in _apps)
                {
                    if (string.Equals(app.Id, request.AppId, StringComparison.OrdinalIgnoreCase))
                    {
                        match = app;
                        break;
                    }
                }
            }
            if (match == null && !string.IsNullOrEmpty(request.Path))
            {
                match = new InstalledApp
                {
                    Id = request.AppId,
                    Name = request.Path,
                    Path = request.Path,
                    Args = new string[0],
                    Category = "Remote"
                };
            }
            if (match == null)
            {
                RaiseNotice("That app is not available on this PC.");
                return;
            }
            try
            {
                _platform.LaunchApp(match);
                RaiseNotice("Opened " + match.Name + " on the PC.");
            }
            catch (Exception error)
            {
                RaiseNotice("Could not open " + match.Name + ": " + error.Message);
            }
        }

        private void OnRelayNotice(object sender, string message)
        {
            RaiseNotice(message);
        }

        private void OnClientConnected(object sender, EventArgs args)
        {
            if (CurrentSession != null) StartCapture();
        }

        private void OnClientDisconnected(object sender, EventArgs args)
        {
            if (CurrentSession != null) StopCapture();
        }

        private DisplayInfo DisplayForMonitor()
        {
            if (Displays.Count == 0) return new DisplayInfo { Width = 1, Height = 1 };
            int index = Math.Max(0, Math.Min(Displays.Count - 1, _monitor));
            return Displays[index];
        }

        private void StartCapture()
        {
            // A relay reconnect ends CaptureLoopAsync on its own while leaving
            // the cancellation source in place. Treat a finished task as idle
            // so the next session starts a fresh capture loop.
            if (_captureCts != null && _captureTask != null && !_captureTask.IsCompleted) return;
            _captureCts = new CancellationTokenSource();
            _sequence = 0;
            _capture.Reset();
            CancellationToken token = _captureCts.Token;
            _captureTask = Task.Run(() => CaptureLoopAsync(token));
        }

        private void StopCapture()
        {
            if (_captureCts == null) return;
            try
            {
                _captureCts.Cancel();
            }
            catch
            {
                // ignore
            }
            _captureCts = null;
            _captureTask = null;
            _input.ReleaseAll();
            RaiseNotice("Screen sharing stopped.");
        }

        private async Task CaptureLoopAsync(CancellationToken cancellationToken)
        {
            var clock = Stopwatch.StartNew();
            long statsStarted = clock.ElapsedMilliseconds;
            int statFrames = 0;
            long statBytes = 0;
            long lastFrameAt = 0;
            double measuredFps = 0;

            RaiseNotice("Screen sharing started.");

            while (!cancellationToken.IsCancellationRequested && _relay.Connected)
            {
                long startedAt = clock.ElapsedMilliseconds;
                Exception failure = null;
                try
                {
                    CapturedFrame frame = await _capture.CaptureAsync(new CaptureRequest
                    {
                        Monitor = _monitor,
                        MaxWidth = _captureWidth,
                        Quality = _captureQuality,
                        Fps = _captureFps
                    });

                    if (frame == null || cancellationToken.IsCancellationRequested) continue;

                    long now = DateTime.UtcNow.Ticks / TimeSpan.TicksPerMillisecond;
                    if (lastFrameAt > 0)
                    {
                        double instant = (now - lastFrameAt) / 1000.0;
                        if (instant > 0) measuredFps = Math.Round(1.0 / instant, 1);
                    }
                    lastFrameAt = now;
                    _sequence += 1;

                    await _relay.SendFrameAsync(frame, _sequence, measuredFps);
                    statFrames += 1;
                    statBytes += frame.Jpeg == null ? 0 : frame.Jpeg.Length;

                    long elapsed = clock.ElapsedMilliseconds - statsStarted;
                    if (elapsed >= 2000)
                    {
                        double fps = Math.Round(statFrames * 1000.0 / Math.Max(1, elapsed), 1);
                        double kbps = Math.Round(statBytes * 8.0 / Math.Max(1, elapsed), 1);
                        RaiseStats(new HostStats
                        {
                            Fps = fps,
                            Kbps = kbps,
                            Width = frame.Width,
                            Height = frame.Height
                        });
                        var ignored = _relay.SendJsonAsync(new
                        {
                            type = "stats",
                            fps = fps,
                            kbps = kbps,
                            width = frame.Width,
                            height = frame.Height
                        });
                        statsStarted = clock.ElapsedMilliseconds;
                        statFrames = 0;
                        statBytes = 0;
                    }

                    int interval = (int)(1000.0 / Math.Max(1, _captureFps));
                    int remaining = interval - (int)(clock.ElapsedMilliseconds - startedAt);
                    if (remaining > 0)
                    {
                        await Task.Delay(remaining, cancellationToken);
                    }
                }
                catch (OperationCanceledException)
                {
                    break;
                }
                catch (Exception error)
                {
                    failure = error;
                }

                if (failure != null)
                {
                    _capture.Reset();
                    RaiseNotice("Capture: " + failure.Message);
                    try
                    {
                        await Task.Delay(900, cancellationToken);
                    }
                    catch (OperationCanceledException)
                    {
                        break;
                    }
                }
            }
        }

        private static int Clamp(int value, int min, int max, int fallback)
        {
            if (value <= 0) return fallback;
            return Math.Max(min, Math.Min(max, value));
        }

        private void SetStatus(string text, bool online)
        {
            Raise(StatusChanged, new StatusEventArgs(text, online));
        }

        private void RaiseNotice(string message)
        {
            if (!string.IsNullOrEmpty(message)) Raise(Notice, message);
        }

        private void RaiseStats(HostStats stats)
        {
            Raise(StatsChanged, stats);
        }

        private void RaiseSessionEnded(SessionEventArgs args)
        {
            Raise(SessionEnded, args);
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
                // A UI callback must never take down the host connection.
            }
        }

        public void Dispose()
        {
            if (_disposed) return;
            _disposed = true;
            Running = false;
            if (_runCts != null) _runCts.Cancel();
            StopCapture();
            try
            {
                _relay.Dispose();
            }
            catch
            {
                // ignore
            }
            try
            {
                _capture.Dispose();
            }
            catch
            {
                // ignore
            }
            try
            {
                _input.Dispose();
            }
            catch
            {
                // ignore
            }
        }
    }
}
