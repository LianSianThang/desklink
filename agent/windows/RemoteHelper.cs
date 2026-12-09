// DeskLink Windows helper.
// Two long-running modes:
//   RemoteHelper.exe capture   reads JSON commands on stdin, writes framed JPEG frames on stdout
//   RemoteHelper.exe input     reads JSON input commands on stdin, injects them with SendInput
// Built with the .NET Framework compiler that ships with Windows (see windows/build.js).
//
// This file deliberately targets C# 5 so it compiles with csc.exe 4.0.30319.

using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Imaging;
using System.Globalization;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Web.Script.Serialization;
using System.Windows.Forms;

internal static class RemoteHelper
{
    private const byte MsgJson = 1;
    private const byte MsgFrame = 2;

    private static readonly JavaScriptSerializer Json = new JavaScriptSerializer();

    private static int Main(string[] args)
    {
        try
        {
            Dpi.Enable();
            Dpi.Measure();
            string mode = args.Length > 0 ? args[0].ToLowerInvariant() : "info";

            if (mode == "capture") return CaptureLoop();
            if (mode == "input") return InputLoop();
            if (mode == "displays")
            {
                Console.OutputEncoding = new UTF8Encoding(false);
                Console.WriteLine(DisplaysJson());
                return 0;
            }
            if (mode == "info")
            {
                Console.WriteLine("{\"ok\":true,\"name\":\"DeskLink RemoteHelper\",\"version\":\"1.0.0\",\"os\":\"" + JsonEscape(Environment.OSVersion.VersionString) + "\",\"arch\":\"" + (IntPtr.Size == 8 ? "x64" : "x86") + "\"}");
                return 0;
            }

            Console.Error.WriteLine("Usage: RemoteHelper.exe capture|input|displays|info");
            return 2;
        }
        catch (Exception error)
        {
            Console.Error.WriteLine(error.ToString());
            return 1;
        }
    }

    /* --------------------------------------------------------------------- */
    /* Shared JSON helpers                                                    */
    /* --------------------------------------------------------------------- */

    private static Dictionary<string, object> ParseJson(string line)
    {
        Dictionary<string, object> parsed = Json.Deserialize<Dictionary<string, object>>(line);
        if (parsed == null) throw new InvalidOperationException("Expected a JSON object.");
        return parsed;
    }

    private static int GetInt(Dictionary<string, object> data, string key, int fallback)
    {
        object value;
        if (!data.TryGetValue(key, out value) || value == null) return fallback;
        return Convert.ToInt32(value, CultureInfo.InvariantCulture);
    }

    private static double GetDouble(Dictionary<string, object> data, string key, double fallback)
    {
        object value;
        if (!data.TryGetValue(key, out value) || value == null) return fallback;
        return Convert.ToDouble(value, CultureInfo.InvariantCulture);
    }

    private static string GetString(Dictionary<string, object> data, string key, string fallback)
    {
        object value;
        if (!data.TryGetValue(key, out value) || value == null) return fallback;
        return Convert.ToString(value, CultureInfo.InvariantCulture);
    }

    private static bool GetBool(Dictionary<string, object> data, string key, bool fallback)
    {
        object value;
        if (!data.TryGetValue(key, out value) || value == null) return fallback;
        if (value is bool) return (bool)value;
        return Convert.ToBoolean(value, CultureInfo.InvariantCulture);
    }

    private static int[] GetIntArray(Dictionary<string, object> data, string key)
    {
        object value;
        if (!data.TryGetValue(key, out value) || value == null) return new int[0];
        object[] array = value as object[];
        if (array == null) return new int[0];
        List<int> result = new List<int>();
        foreach (object item in array)
        {
            try { result.Add(Convert.ToInt32(item, CultureInfo.InvariantCulture)); }
            catch { }
        }
        return result.ToArray();
    }

    internal static string JsonEscape(string text)
    {
        if (text == null) return "";
        StringBuilder sb = new StringBuilder(text.Length + 8);
        foreach (char c in text)
        {
            switch (c)
            {
                case '"': sb.Append("\\\""); break;
                case '\\': sb.Append("\\\\"); break;
                case '\b': sb.Append("\\b"); break;
                case '\f': sb.Append("\\f"); break;
                case '\n': sb.Append("\\n"); break;
                case '\r': sb.Append("\\r"); break;
                case '\t': sb.Append("\\t"); break;
                default:
                    if (c < ' ')
                        sb.Append("\\u").Append(((int)c).ToString("x4", CultureInfo.InvariantCulture));
                    else
                        sb.Append(c);
                    break;
            }
        }
        return sb.ToString();
    }

    private static string Num(double value)
    {
        return value.ToString("0.#####", CultureInfo.InvariantCulture);
    }

    /* --------------------------------------------------------------------- */
    /* Capture mode                                                           */
    /* --------------------------------------------------------------------- */

    private static int CaptureLoop()
    {
        StreamReader reader = new StreamReader(Console.OpenStandardInput(), new UTF8Encoding(false));
        BinaryWriter writer = new BinaryWriter(Console.OpenStandardOutput());
        CaptureState state = new CaptureState();
        try
        {
            while (true)
            {
                string line = reader.ReadLine();
                if (line == null) break;
                line = line.Trim();
                if (line.Length == 0) continue;

                try
                {
                    Dictionary<string, object> command = ParseJson(line);
                    string cmd = GetString(command, "cmd", "");
                    if (cmd == "quit") break;
                    if (cmd == "displays") { WriteJson(writer, DisplaysJson()); continue; }
                    if (cmd == "ping") { WriteJson(writer, "{\"ok\":true,\"type\":\"pong\"}"); continue; }
                    if (cmd == "capture") { state.Capture(command, writer); continue; }
                    WriteJson(writer, "{\"ok\":false,\"error\":\"Unknown command.\"}");
                }
                catch (Exception error)
                {
                    try { WriteJson(writer, "{\"ok\":false,\"error\":\"" + JsonEscape(error.Message) + "\"}"); }
                    catch { break; }
                }
            }
        }
        finally
        {
            state.Dispose();
            try { writer.Flush(); } catch { }
            try { reader.Dispose(); } catch { }
            try { writer.Dispose(); } catch { }
        }
        return 0;
    }

    private static void WriteJson(BinaryWriter writer, string json)
    {
        byte[] bytes = Encoding.UTF8.GetBytes(json);
        writer.Write((uint)(1 + bytes.Length));
        writer.Write(MsgJson);
        writer.Write(bytes);
        writer.Flush();
    }

    private static string DisplaysJson()
    {
        Screen[] screens = Screen.AllScreens;
        Rectangle virtualBounds = SystemInformation.VirtualScreen;
        StringBuilder sb = new StringBuilder();
        sb.Append("{\"ok\":true,\"virtualScreen\":{\"x\":").Append(virtualBounds.X)
          .Append(",\"y\":").Append(virtualBounds.Y)
          .Append(",\"width\":").Append(virtualBounds.Width)
          .Append(",\"height\":").Append(virtualBounds.Height).Append("},\"displays\":[");
        for (int i = 0; i < screens.Length; i++)
        {
            Screen screen = screens[i];
            if (i > 0) sb.Append(',');
            sb.Append("{\"index\":").Append(i)
              .Append(",\"width\":").Append(screen.Bounds.Width)
              .Append(",\"height\":").Append(screen.Bounds.Height)
              .Append(",\"x\":").Append(screen.Bounds.X)
              .Append(",\"y\":").Append(screen.Bounds.Y)
              .Append(",\"primary\":").Append(screen.Primary ? "true" : "false")
              .Append(",\"label\":\"Display ").Append(i + 1).Append("\"")
              .Append(",\"device\":\"").Append(JsonEscape(screen.DeviceName)).Append("\"}");
        }
        sb.Append("]}");
        return sb.ToString();
    }

    private sealed class CaptureState : IDisposable
    {
        private Bitmap _full;
        private Bitmap _scaled;
        private Graphics _fullGraphics;
        private Graphics _scaledGraphics;
        private MemoryStream _jpeg;
        private EncoderParameters _encoderParams;
        private ImageCodecInfo _jpegCodec;
        private int _quality = -1;
        private int _monitor = -1;
        private int _width;
        private int _height;
        private int _seq;
        private readonly Stopwatch _clock = Stopwatch.StartNew();
        private long _lastFrameTicks;

        public CaptureState()
        {
            foreach (ImageCodecInfo codec in ImageCodecInfo.GetImageEncoders())
            {
                if (codec.MimeType == "image/jpeg") { _jpegCodec = codec; break; }
            }
            if (_jpegCodec == null) throw new InvalidOperationException("No JPEG encoder is available.");
            _encoderParams = new EncoderParameters(1);
            _jpeg = new MemoryStream(256 * 1024);
        }

        public void Capture(Dictionary<string, object> command, BinaryWriter writer)
        {
            int requestedMonitor = GetInt(command, "monitor", 0);
            int requestedWidth = GetInt(command, "width", 1280);
            int requestedQuality = GetInt(command, "quality", 55);
            if (requestedQuality < 20) requestedQuality = 20;
            if (requestedQuality > 95) requestedQuality = 95;

            Screen[] screens = Screen.AllScreens;
            if (screens.Length == 0) throw new InvalidOperationException("No displays were found.");
            if (requestedMonitor < 0 || requestedMonitor >= screens.Length) requestedMonitor = 0;
            Rectangle bounds = screens[requestedMonitor].Bounds;

            int targetWidth = Math.Min(Math.Max(requestedWidth, 320), bounds.Width);
            int targetHeight = (int)Math.Round(bounds.Height * (targetWidth / (double)bounds.Width));
            if (targetHeight < 2) targetHeight = 2;

            EnsureResources(requestedMonitor, bounds, targetWidth, targetHeight, requestedQuality);

            _fullGraphics.CopyFromScreen(
                bounds.X,
                bounds.Y,
                0,
                0,
                bounds.Size,
                CopyPixelOperation.SourceCopy
            );
            _scaledGraphics.DrawImage(_full, 0, 0, _width, _height);

            _jpeg.SetLength(0);
            _jpeg.Position = 0;
            _scaled.Save(_jpeg, _jpegCodec, _encoderParams);

            int cursorX;
            int cursorY;
            Cursor.GetPosition(out cursorX, out cursorY);
            double normalizedX = (cursorX - bounds.X) / (double)bounds.Width;
            double normalizedY = (cursorY - bounds.Y) / (double)bounds.Height;

            long nowTicks = _clock.ElapsedTicks;
            double fps = 0;
            if (_lastFrameTicks > 0)
            {
                double elapsedMs = (nowTicks - _lastFrameTicks) * 1000.0 / Stopwatch.Frequency;
                if (elapsedMs > 0) fps = Math.Round(1000.0 / elapsedMs, 1);
            }
            _lastFrameTicks = nowTicks;
            _seq += 1;

            long timestamp = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
            string header =
                "{\"seq\":" + _seq +
                ",\"w\":" + _width +
                ",\"h\":" + _height +
                ",\"ts\":" + timestamp.ToString(CultureInfo.InvariantCulture) +
                ",\"fps\":" + Num(fps) +
                ",\"displayIndex\":" + requestedMonitor +
                ",\"cursor\":{\"x\":" + Num(normalizedX) + ",\"y\":" + Num(normalizedY) + "}}";
            byte[] headerBytes = Encoding.UTF8.GetBytes(header);
            if (headerBytes.Length > 8192) throw new InvalidOperationException("Frame header is too large.");

            int jpegLength = (int)_jpeg.Length;
            writer.Write((uint)(1 + 2 + headerBytes.Length + jpegLength));
            writer.Write(MsgFrame);
            writer.Write((ushort)headerBytes.Length);
            writer.Write(headerBytes);
            writer.Write(_jpeg.GetBuffer(), 0, jpegLength);
            writer.Flush();
        }

        private void EnsureResources(int monitor, Rectangle bounds, int width, int height, int quality)
        {
            bool sizeChanged = _monitor != monitor || _width != width || _height != height;
            if (_full == null || sizeChanged)
            {
                DisposeGraphics();

                _monitor = monitor;
                _width = width;
                _height = height;

                _full = new Bitmap(bounds.Width, bounds.Height, PixelFormat.Format32bppPArgb);
                _fullGraphics = Graphics.FromImage(_full);
                _fullGraphics.CompositingMode = System.Drawing.Drawing2D.CompositingMode.SourceCopy;

                _scaled = new Bitmap(width, height, PixelFormat.Format24bppRgb);
                _scaledGraphics = Graphics.FromImage(_scaled);
                _scaledGraphics.InterpolationMode = System.Drawing.Drawing2D.InterpolationMode.Bilinear;
                _scaledGraphics.PixelOffsetMode = System.Drawing.Drawing2D.PixelOffsetMode.Half;
                _scaledGraphics.CompositingMode = System.Drawing.Drawing2D.CompositingMode.SourceCopy;
                _scaledGraphics.CompositingQuality = System.Drawing.Drawing2D.CompositingQuality.HighSpeed;
            }

            if (_quality != quality)
            {
                _quality = quality;
                _encoderParams.Param[0] = new EncoderParameter(System.Drawing.Imaging.Encoder.Quality, (long)quality);
            }
        }

        private void DisposeGraphics()
        {
            if (_scaledGraphics != null) { _scaledGraphics.Dispose(); _scaledGraphics = null; }
            if (_scaled != null) { _scaled.Dispose(); _scaled = null; }
            if (_fullGraphics != null) { _fullGraphics.Dispose(); _fullGraphics = null; }
            if (_full != null) { _full.Dispose(); _full = null; }
        }

        public void Dispose()
        {
            DisposeGraphics();
            if (_jpeg != null) { _jpeg.Dispose(); _jpeg = null; }
            if (_encoderParams != null) { _encoderParams.Dispose(); _encoderParams = null; }
        }
    }

    /* --------------------------------------------------------------------- */
    /* Input mode                                                             */
    /* --------------------------------------------------------------------- */

    private static int InputLoop()
    {
        StreamReader reader = new StreamReader(Console.OpenStandardInput(), new UTF8Encoding(false));
        StreamWriter writer = new StreamWriter(Console.OpenStandardOutput(), new UTF8Encoding(false));
        writer.AutoFlush = true;

        try
        {
            while (true)
            {
                string line = reader.ReadLine();
                if (line == null) break;
                line = line.Trim();
                if (line.Length == 0) continue;

                string cmd = "";
                try
                {
                    Dictionary<string, object> command = ParseJson(line);
                    cmd = GetString(command, "cmd", "");
                    string extra = "";

                    if (cmd == "quit") break;
                    if (cmd == "move")
                    {
                        InputInjector.Move(GetInt(command, "x", 0), GetInt(command, "y", 0));
                    }
                    else if (cmd == "button")
                    {
                        InputInjector.Button(
                            GetInt(command, "x", 0),
                            GetInt(command, "y", 0),
                            GetString(command, "button", "left"),
                            GetBool(command, "down", true)
                        );
                    }
                    else if (cmd == "wheel")
                    {
                        InputInjector.Wheel(
                            GetInt(command, "x", 0),
                            GetInt(command, "y", 0),
                            GetInt(command, "delta", 0),
                            GetBool(command, "horizontal", false)
                        );
                    }
                    else if (cmd == "key")
                    {
                        InputInjector.Key(GetInt(command, "vk", 0), GetBool(command, "down", true));
                    }
                    else if (cmd == "press")
                    {
                        InputInjector.Press(GetInt(command, "vk", 0));
                    }
                    else if (cmd == "hotkey")
                    {
                        InputInjector.Hotkey(GetIntArray(command, "vks"));
                    }
                    else if (cmd == "text")
                    {
                        InputInjector.Text(GetString(command, "text", ""));
                    }
                    else if (cmd == "releaseall")
                    {
                        InputInjector.ReleaseAll();
                    }
                    else if (cmd == "cursor")
                    {
                        int x;
                        int y;
                        InputInjector.GetCursor(out x, out y);
                        extra = ",\"x\":" + x + ",\"y\":" + y;
                    }
                    else
                    {
                        throw new InvalidOperationException("Unknown command.");
                    }

                    writer.WriteLine("{\"ok\":true,\"cmd\":\"" + JsonEscape(cmd) + "\"" + extra + "}");
                }
                catch (Exception error)
                {
                    try
                    {
                        writer.WriteLine("{\"ok\":false,\"cmd\":\"" + JsonEscape(cmd) + "\",\"error\":\"" + JsonEscape(error.Message) + "\"}");
                    }
                    catch { break; }
                }
            }
        }
        finally
        {
            try { InputInjector.ReleaseAll(); } catch { }
            try { reader.Dispose(); } catch { }
            try { writer.Dispose(); } catch { }
        }
        return 0;
    }
}

internal static class Dpi
{
    [DllImport("user32.dll")]
    private static extern bool SetProcessDPIAware();

    [DllImport("user32.dll")]
    private static extern bool SetProcessDpiAwarenessContext(IntPtr value);

    [DllImport("user32.dll")]
    private static extern uint GetDpiForSystem();

    private static double _scale = 1.0;

    public static void Enable()
    {
        try
        {
            // DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2 = -4
            if (SetProcessDpiAwarenessContext(new IntPtr(-4))) return;
        }
        catch (EntryPointNotFoundException) { }
        catch (DllNotFoundException) { }
        try { SetProcessDPIAware(); } catch { }
    }

    /// <summary>
    /// Converts the logical pixels reported by a DPI-unaware host into the
    /// physical pixels this helper uses for SendInput / SetCursorPos.
    /// </summary>
    public static int Scale(int value)
    {
        if (_scale <= 0) return value;
        return (int)Math.Round(value * _scale);
    }

    public static void Measure()
    {
        try
        {
            uint dpi = GetDpiForSystem();
            if (dpi >= 96) _scale = dpi / 96.0;
        }
        catch
        {
            _scale = 1.0;
        }
    }
}

internal static class Cursor
{
    [StructLayout(LayoutKind.Sequential)]
    private struct POINT
    {
        public int X;
        public int Y;
    }

    [DllImport("user32.dll")]
    private static extern bool GetCursorPos(out POINT point);

    public static void GetPosition(out int x, out int y)
    {
        POINT point;
        if (GetCursorPos(out point))
        {
            x = point.X;
            y = point.Y;
        }
        else
        {
            x = 0;
            y = 0;
        }
    }
}

internal static class InputInjector
{
    private const uint INPUT_MOUSE = 0;
    private const uint INPUT_KEYBOARD = 1;

    private const uint KEYEVENTF_EXTENDEDKEY = 0x0001;
    private const uint KEYEVENTF_KEYUP = 0x0002;
    private const uint KEYEVENTF_UNICODE = 0x0004;

    private const uint MOUSEEVENTF_LEFTDOWN = 0x0002;
    private const uint MOUSEEVENTF_LEFTUP = 0x0004;
    private const uint MOUSEEVENTF_RIGHTDOWN = 0x0008;
    private const uint MOUSEEVENTF_RIGHTUP = 0x0010;
    private const uint MOUSEEVENTF_MIDDLEDOWN = 0x0020;
    private const uint MOUSEEVENTF_MIDDLEUP = 0x0040;
    private const uint MOUSEEVENTF_WHEEL = 0x0800;
    private const uint MOUSEEVENTF_HWHEEL = 0x1000;

    [StructLayout(LayoutKind.Sequential)]
    private struct MOUSEINPUT
    {
        public int dx;
        public int dy;
        public uint mouseData;
        public uint dwFlags;
        public uint time;
        public IntPtr dwExtraInfo;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct KEYBDINPUT
    {
        public ushort wVk;
        public ushort wScan;
        public uint dwFlags;
        public uint time;
        public IntPtr dwExtraInfo;
    }

    [StructLayout(LayoutKind.Explicit)]
    private struct INPUTUNION
    {
        [FieldOffset(0)] public MOUSEINPUT mi;
        [FieldOffset(0)] public KEYBDINPUT ki;
    }

    [StructLayout(LayoutKind.Sequential)]
    private struct INPUT
    {
        public uint type;
        public INPUTUNION u;
    }

    [DllImport("user32.dll", SetLastError = true)]
    private static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);

    [DllImport("user32.dll")]
    private static extern bool SetCursorPos(int x, int y);

    [DllImport("user32.dll")]
    private static extern bool GetCursorPos(out Point point);

    [DllImport("user32.dll")]
    private static extern uint MapVirtualKey(uint uCode, uint uMapType);

    [StructLayout(LayoutKind.Sequential)]
    private struct Point
    {
        public int X;
        public int Y;
    }

    private static readonly HashSet<int> PressedKeys = new HashSet<int>();
    private static readonly HashSet<string> PressedButtons = new HashSet<string>();

    public static void Move(int x, int y)
    {
        SetCursorPos(Dpi.Scale(x), Dpi.Scale(y));
    }

    public static void GetCursor(out int x, out int y)
    {
        Point point;
        if (GetCursorPos(out point))
        {
            x = point.X;
            y = point.Y;
        }
        else
        {
            x = 0;
            y = 0;
        }
    }

    public static void Button(int x, int y, string button, bool down)
    {
        SetCursorPos(Dpi.Scale(x), Dpi.Scale(y));
        uint flag;
        string key = (button ?? "left").ToLowerInvariant();
        if (key == "right") flag = down ? MOUSEEVENTF_RIGHTDOWN : MOUSEEVENTF_RIGHTUP;
        else if (key == "middle") flag = down ? MOUSEEVENTF_MIDDLEDOWN : MOUSEEVENTF_MIDDLEUP;
        else { key = "left"; flag = down ? MOUSEEVENTF_LEFTDOWN : MOUSEEVENTF_LEFTUP; }

        Send(new INPUT[] { MouseInput(flag, 0) });
        if (down) PressedButtons.Add(key);
        else PressedButtons.Remove(key);
    }

    public static void Wheel(int x, int y, int clicks, bool horizontal)
    {
        if (clicks == 0) return;
        SetCursorPos(Dpi.Scale(x), Dpi.Scale(y));
        uint flag = horizontal ? MOUSEEVENTF_HWHEEL : MOUSEEVENTF_WHEEL;
        uint data = unchecked((uint)(clicks * 120));
        Send(new INPUT[] { MouseInput(flag, data) });
    }

    public static void Key(int vk, bool down)
    {
        if (vk < 1 || vk > 255) return;
        ushort scan = (ushort)MapVirtualKey((uint)vk, 0);
        uint flags = down ? 0 : KEYEVENTF_KEYUP;
        if (IsExtended(vk)) flags |= KEYEVENTF_EXTENDEDKEY;
        Send(new INPUT[] { KeyInput((ushort)vk, scan, flags) });
        if (down) PressedKeys.Add(vk);
        else PressedKeys.Remove(vk);
    }

    public static void Press(int vk)
    {
        Key(vk, true);
        Key(vk, false);
    }

    public static void Hotkey(int[] vks)
    {
        if (vks == null || vks.Length == 0) return;
        List<INPUT> inputs = new List<INPUT>();
        foreach (int vk in vks)
        {
            if (vk < 1 || vk > 255) continue;
            uint flags = IsExtended(vk) ? KEYEVENTF_EXTENDEDKEY : 0;
            inputs.Add(KeyInput((ushort)vk, (ushort)MapVirtualKey((uint)vk, 0), flags));
        }
        for (int i = vks.Length - 1; i >= 0; i--)
        {
            int vk = vks[i];
            if (vk < 1 || vk > 255) continue;
            uint flags = KEYEVENTF_KEYUP | (IsExtended(vk) ? KEYEVENTF_EXTENDEDKEY : 0);
            inputs.Add(KeyInput((ushort)vk, (ushort)MapVirtualKey((uint)vk, 0), flags));
        }
        if (inputs.Count > 0) Send(inputs.ToArray());
    }

    public static void Text(string text)
    {
        if (string.IsNullOrEmpty(text)) return;
        List<INPUT> inputs = new List<INPUT>();
        for (int i = 0; i < text.Length; i++)
        {
            char c = text[i];
            if (c == '\r' || c == '\n')
            {
                if (c == '\r' && i + 1 < text.Length && text[i + 1] == '\n') i += 1;
                AddKeyPair(inputs, 13);
                continue;
            }
            if (c == '\t') { AddKeyPair(inputs, 9); continue; }
            if (c == '\b') { AddKeyPair(inputs, 8); continue; }
            inputs.Add(KeyInput(0, (ushort)c, KEYEVENTF_UNICODE));
            inputs.Add(KeyInput(0, (ushort)c, KEYEVENTF_UNICODE | KEYEVENTF_KEYUP));
            if (inputs.Count >= 512) Flush(inputs);
        }
        Flush(inputs);
    }

    private static void AddKeyPair(List<INPUT> inputs, int vk)
    {
        inputs.Add(KeyInput((ushort)vk, (ushort)MapVirtualKey((uint)vk, 0), 0));
        inputs.Add(KeyInput((ushort)vk, (ushort)MapVirtualKey((uint)vk, 0), KEYEVENTF_KEYUP));
    }

    private static void Flush(List<INPUT> inputs)
    {
        if (inputs.Count == 0) return;
        Send(inputs.ToArray());
        inputs.Clear();
    }

    public static void ReleaseAll()
    {
        List<INPUT> inputs = new List<INPUT>();
        foreach (int vk in PressedKeys)
        {
            uint flags = KEYEVENTF_KEYUP | (IsExtended(vk) ? KEYEVENTF_EXTENDEDKEY : 0);
            inputs.Add(KeyInput((ushort)vk, (ushort)MapVirtualKey((uint)vk, 0), flags));
        }
        PressedKeys.Clear();
        foreach (string button in PressedButtons)
        {
            uint flag = button == "right" ? MOUSEEVENTF_RIGHTUP : button == "middle" ? MOUSEEVENTF_MIDDLEUP : MOUSEEVENTF_LEFTUP;
            inputs.Add(MouseInput(flag, 0));
        }
        PressedButtons.Clear();
        if (inputs.Count > 0)
        {
            try { Send(inputs.ToArray()); } catch { }
        }
    }

    private static INPUT MouseInput(uint flags, uint data)
    {
        INPUT input = new INPUT();
        input.type = INPUT_MOUSE;
        input.u.mi.dwFlags = flags;
        input.u.mi.mouseData = data;
        return input;
    }

    private static INPUT KeyInput(ushort vk, ushort scan, uint flags)
    {
        INPUT input = new INPUT();
        input.type = INPUT_KEYBOARD;
        input.u.ki.wVk = vk;
        input.u.ki.wScan = scan;
        input.u.ki.dwFlags = flags;
        return input;
    }

    private static void Send(INPUT[] inputs)
    {
        if (inputs.Length == 0) return;
        int size = Marshal.SizeOf(typeof(INPUT));
        uint sent = SendInput((uint)inputs.Length, inputs, size);
        if (sent != inputs.Length)
        {
            int error = Marshal.GetLastWin32Error();
            if (error != 0) throw new InvalidOperationException("SendInput failed with Win32 error " + error + ".");
        }
    }

    private static bool IsExtended(int vk)
    {
        switch (vk)
        {
            case 0x21: // PageUp
            case 0x22: // PageDown
            case 0x23: // End
            case 0x24: // Home
            case 0x25: // Left
            case 0x26: // Up
            case 0x27: // Right
            case 0x28: // Down
            case 0x2D: // Insert
            case 0x2E: // Delete
            case 0x5B: // Left Windows
            case 0x5C: // Right Windows
            case 0x5D: // Context menu
            case 0x6F: // Numpad divide
            case 0x90: // Num Lock
            case 0xA3: // Right Ctrl
            case 0xA5: // Right Alt
                return true;
            default:
                return false;
        }
    }
}
