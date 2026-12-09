using System;
using System.Diagnostics;
using System.IO;
using System.Text;
using DeskLink.Domain;

namespace DeskLink.Infrastructure
{
    /// <summary>
    /// Injects mouse/keyboard input through the same native helper the console
    /// agent uses. Kept isolated so a dry-run or a different back end can be
    /// substituted without touching the host use case.
    /// </summary>
    public sealed class HelperInputInjector : IInputInjector
    {
        private readonly string _helperPath;
        private readonly object _sync = new object();
        private Process _process;
        private StreamWriter _writer;
        private bool _disposed;

        public HelperInputInjector(string helperPath)
        {
            if (string.IsNullOrEmpty(helperPath)) throw new ArgumentNullException("helperPath");
            _helperPath = helperPath;
        }

        public void Apply(RemoteInputCommand command, DisplayInfo display)
        {
            if (command == null || string.IsNullOrEmpty(command.Type)) return;
            if (display == null) display = new DisplayInfo { Width = 1, Height = 1 };

            int x = ToPixel(command.X, display.X, display.Width);
            int y = ToPixel(command.Y, display.Y, display.Height);
            string button = string.IsNullOrEmpty(command.Button) ? "left" : command.Button;

            switch (command.Type)
            {
                case "mouse.move":
                    Send(new { cmd = "move", x = x, y = y });
                    break;
                case "mouse.down":
                    Send(new { cmd = "button", x = x, y = y, button = button, down = true });
                    break;
                case "mouse.up":
                    Send(new { cmd = "button", x = x, y = y, button = button, down = false });
                    break;
                case "mouse.click":
                    Send(new { cmd = "button", x = x, y = y, button = button, down = true });
                    Send(new { cmd = "button", x = x, y = y, button = button, down = false });
                    break;
                case "mouse.scroll":
                    Send(new
                    {
                        cmd = "wheel",
                        x = x,
                        y = y,
                        delta = command.Delta,
                        horizontal = command.Horizontal
                    });
                    break;
                case "key.down":
                    Send(new { cmd = "key", vk = command.Vk, down = true });
                    break;
                case "key.up":
                    Send(new { cmd = "key", vk = command.Vk, down = false });
                    break;
                case "key.press":
                    Send(new { cmd = "press", vk = command.Vk });
                    break;
                case "text":
                    Send(new { cmd = "text", text = command.Text ?? string.Empty });
                    break;
                case "hotkey":
                    Send(new { cmd = "hotkey", vks = command.Vks ?? new int[0] });
                    break;
                default:
                    break;
            }
        }

        public void ReleaseAll()
        {
            Send(new { cmd = "releaseall" });
        }

        private static int ToPixel(double normalized, int origin, int size)
        {
            double value = Math.Max(0.0, Math.Min(1.0, normalized));
            if (size <= 1) return origin;
            return origin + Math.Min(size - 1, Math.Max(0, (int)Math.Round(value * size)));
        }

        private void Send(object command)
        {
            lock (_sync)
            {
                if (_disposed) return;
                try
                {
                    EnsureProcess();
                    _writer.WriteLine(Json.Serialize(command));
                    _writer.Flush();
                }
                catch
                {
                    StopProcess();
                }
            }
        }

        private void EnsureProcess()
        {
            if (_process != null && !_process.HasExited) return;
            StopProcess();

            if (!File.Exists(_helperPath))
            {
                throw new FileNotFoundException("RemoteHelper.exe was not found.", _helperPath);
            }

            var info = new ProcessStartInfo(_helperPath, "input")
            {
                UseShellExecute = false,
                CreateNoWindow = true,
                RedirectStandardInput = true,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                WorkingDirectory = Path.GetDirectoryName(_helperPath)
            };
            _process = Process.Start(info);
            _writer = _process.StandardInput;
            _writer.AutoFlush = true;
            TaskReader(_process);
        }

        private static void TaskReader(Process process)
        {
            System.Threading.Tasks.Task.Run(() =>
            {
                try
                {
                    process.StandardOutput.ReadToEnd();
                }
                catch
                {
                    // ignore
                }
            });
            System.Threading.Tasks.Task.Run(() =>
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
        }

        private void StopProcess()
        {
            Process process = _process;
            _process = null;
            _writer = null;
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

        public void Dispose()
        {
            lock (_sync)
            {
                _disposed = true;
                StopProcess();
            }
        }
    }
}
