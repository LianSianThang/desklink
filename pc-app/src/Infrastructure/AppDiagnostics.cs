using System;
using System.IO;
using System.Text;

namespace DeskLink.Infrastructure
{
    /// <summary>
    /// Small rolling diagnostic log. Kept in the same folder as settings so a
    /// support request can include one file without exposing account secrets.
    /// </summary>
    public static class AppDiagnostics
    {
        private static readonly object Gate = new object();

        public static string LogDirectory
        {
            get
            {
                string dir = Environment.GetEnvironmentVariable("DESKLINK_DATA_DIR");
                if (!string.IsNullOrEmpty(dir)) return dir;
                return Path.Combine(
                    Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
                    "DeskLink"
                );
            }
        }

        public static string LogPath
        {
            get { return Path.Combine(LogDirectory, "pc-app.log"); }
        }

        public static void Write(string message)
        {
            if (string.IsNullOrEmpty(message)) return;
            try
            {
                lock (Gate)
                {
                    string dir = LogDirectory;
                    if (!Directory.Exists(dir)) Directory.CreateDirectory(dir);
                    string file = Path.Combine(dir, "pc-app.log");
                    if (File.Exists(file) && new FileInfo(file).Length > 512 * 1024)
                    {
                        string old = file + ".1";
                        if (File.Exists(old)) File.Delete(old);
                        File.Move(file, old);
                    }
                    string line = DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss") + "  " + message + Environment.NewLine;
                    File.AppendAllText(file, line, new UTF8Encoding(false));
                }
            }
            catch
            {
                // Diagnostics must never break the app.
            }
        }
    }
}
