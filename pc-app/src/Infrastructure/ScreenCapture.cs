using System;
using System.Diagnostics;
using System.IO;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using DeskLink.Domain;

namespace DeskLink.Infrastructure
{
    /// <summary>
    /// Long-running RemoteHelper capture process. The helper writes a length-
    /// prefixed binary frame per request, avoiding the cost of starting a
    /// process for every screenshot.
    /// </summary>
    public sealed class HelperCaptureSource : ICaptureSource
    {
        private const int MaxPayload = 12 * 1024 * 1024;
        private readonly string _helperPath;
        private readonly SemaphoreSlim _gate = new SemaphoreSlim(1, 1);
        private Process _process;
        private Stream _stdin;
        private Stream _stdout;
        private TaskCompletionSource<CapturedFrame> _pending;
        private volatile bool _disposed;

        public HelperCaptureSource(string helperPath)
        {
            if (string.IsNullOrEmpty(helperPath)) throw new ArgumentNullException("helperPath");
            _helperPath = helperPath;
        }

        public async Task<CapturedFrame> CaptureAsync(CaptureRequest request)
        {
            if (request == null) throw new ArgumentNullException("request");
            await _gate.WaitAsync();
            try
            {
                EnsureProcess();
                var completion = new TaskCompletionSource<CapturedFrame>();
                _pending = completion;

                string command = Json.Serialize(new
                {
                    cmd = "capture",
                    width = request.MaxWidth,
                    quality = request.Quality,
                    monitor = request.Monitor
                });
                byte[] bytes = Encoding.UTF8.GetBytes(command + "\n");
                await _stdin.WriteAsync(bytes, 0, bytes.Length);
                await _stdin.FlushAsync();

                Task timeout = Task.Delay(15000);
                Task first = await Task.WhenAny(completion.Task, timeout);
                if (first != completion.Task)
                {
                    Reset();
                    throw new TimeoutException("The screen capture helper stopped responding.");
                }
                return await completion.Task;
            }
            finally
            {
                _pending = null;
                _gate.Release();
            }
        }

        public void Reset()
        {
            Process process = _process;
            _process = null;
            _stdin = null;
            _stdout = null;
            if (process != null)
            {
                try
                {
                    process.Kill();
                }
                catch
                {
                    // ignore
                }
                try
                {
                    process.Dispose();
                }
                catch
                {
                    // ignore
                }
            }
        }

        private void EnsureProcess()
        {
            if (_disposed) throw new ObjectDisposedException("HelperCaptureSource");
            if (_process != null && !_process.HasExited) return;
            Reset();

            if (!File.Exists(_helperPath))
            {
                throw new FileNotFoundException(
                    "RemoteHelper.exe was not found. Run npm run build:helper or reinstall the PC app.",
                    _helperPath
                );
            }

            var info = new ProcessStartInfo(_helperPath, "capture")
            {
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardInput = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                WorkingDirectory = Path.GetDirectoryName(_helperPath)
            };
            Process process = Process.Start(info);
            _process = process;
            _stdin = process.StandardInput.BaseStream;
            _stdout = process.StandardOutput.BaseStream;
            Task.Run(() =>
            {
                try
                {
                    process.StandardError.ReadToEnd();
                }
                catch
                {
                    // ignore
                }
            });
            Task.Run(() => ReadLoopAsync(process, _stdout));
        }

        private async Task ReadLoopAsync(Process process, Stream stdout)
        {
            var lengthBytes = new byte[4];
            try
            {
                while (!_disposed && process == _process && !process.HasExited)
                {
                    if (!await ReadExactAsync(stdout, lengthBytes, 4)) break;
                    uint length = BitConverter.ToUInt32(lengthBytes, 0);
                    if (length < 1 || length > MaxPayload)
                    {
                        throw new InvalidOperationException("The capture helper sent an invalid frame length.");
                    }

                    var payload = new byte[length];
                    if (!await ReadExactAsync(stdout, payload, (int)length)) break;

                    if (payload[0] == 1)
                    {
                        var message = Json.Deserialize(Encoding.UTF8.GetString(payload, 1, payload.Length - 1));
                        if (!Json.Bool(message, "ok", true))
                        {
                            var error = new InvalidOperationException(
                                Json.String(message, "error", "The capture helper reported an error.")
                            );
                            if (_pending != null) _pending.TrySetException(error);
                        }
                        continue;
                    }

                    if (payload[0] != 2 || payload.Length < 6) continue;
                    int headerLength = payload[1] | (payload[2] << 8);
                    if (headerLength < 2 || payload.Length < 3 + headerLength + 2) continue;

                    var header = Json.Deserialize(Encoding.UTF8.GetString(payload, 3, headerLength));
                    int jpegStart = 3 + headerLength;
                    if (payload[jpegStart] != 0xff || payload[jpegStart + 1] != 0xd8) continue;

                    int jpegLength = payload.Length - jpegStart;
                    var jpeg = new byte[jpegLength];
                    Buffer.BlockCopy(payload, jpegStart, jpeg, 0, jpegLength);

                    var cursor = Json.Map(header.ContainsKey("cursor") ? header["cursor"] : null);
                    var frame = new CapturedFrame
                    {
                        Jpeg = jpeg,
                        Width = Json.Int(header, "w", 0),
                        Height = Json.Int(header, "h", 0),
                        DisplayIndex = Json.Int(header, "displayIndex", 0),
                        HasCursor = cursor != null,
                        CursorX = Json.Double(cursor, "x", 0),
                        CursorY = Json.Double(cursor, "y", 0)
                    };
                    if (_pending != null) _pending.TrySetResult(frame);
                }
            }
            catch (Exception error)
            {
                if (_pending != null) _pending.TrySetException(error);
            }
            finally
            {
                if (process == _process) Reset();
            }
        }

        private static async Task<bool> ReadExactAsync(Stream stream, byte[] buffer, int count)
        {
            int offset = 0;
            while (offset < count)
            {
                int read;
                try
                {
                    read = await stream.ReadAsync(buffer, offset, count - offset);
                }
                catch
                {
                    return false;
                }
                if (read <= 0) return false;
                offset += read;
            }
            return true;
        }

        public void Dispose()
        {
            _disposed = true;
            Reset();
            _gate.Dispose();
        }
    }
}
