using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using System.Windows.Forms;
using DeskLink.Domain;

namespace DeskLink.Infrastructure
{
    public sealed class StartMenuAppCatalog : IAppCatalog
    {
        private static readonly string[] SkipWords =
        {
            "uninstall", "remove ", "readme", "read me", "documentation",
            "release notes", "website", "help", "changelog", "license"
        };

        public IList<InstalledApp> Discover()
        {
            var apps = new List<InstalledApp>();
            var ids = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
            var names = new HashSet<string>(StringComparer.OrdinalIgnoreCase);

            AddDefault(apps, ids, names, "notepad", "Notepad", "notepad.exe", "Utilities");
            AddDefault(apps, ids, names, "calculator", "Calculator", "calc.exe", "Utilities");
            AddDefault(apps, ids, names, "paint", "Paint", "mspaint.exe", "Utilities");
            AddDefault(apps, ids, names, "explorer", "File Explorer", "explorer.exe", "Windows");
            AddDefault(apps, ids, names, "taskmgr", "Task Manager", "taskmgr.exe", "Windows");
            AddDefault(apps, ids, names, "cmd", "Command Prompt", "cmd.exe", "Windows");
            AddDefault(apps, ids, names, "powershell", "PowerShell", "powershell.exe", "Windows");
            AddDefault(apps, ids, names, "settings", "Settings", "explorer.exe", "Windows", new[] { "ms-settings:" });
            AddDefault(apps, ids, names, "control", "Control Panel", "control.exe", "Windows");

            ScanRoot(apps, ids, names, Environment.GetFolderPath(Environment.SpecialFolder.CommonStartMenu), "All users");
            string userStart = Path.Combine(
                Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
                "Microsoft",
                "Windows",
                "Start Menu",
                "Programs"
            );
            ScanRoot(apps, ids, names, userStart, "This user");

            apps.Sort((a, b) =>
            {
                int category = string.Compare(a.Category, b.Category, StringComparison.OrdinalIgnoreCase);
                if (category != 0) return category;
                return string.Compare(a.Name, b.Name, StringComparison.OrdinalIgnoreCase);
            });
            if (apps.Count > 300) apps.RemoveRange(300, apps.Count - 300);
            return apps;
        }

        private static void AddDefault(
            IList<InstalledApp> apps,
            ISet<string> ids,
            ISet<string> names,
            string id,
            string name,
            string path,
            string category,
            string[] args = null)
        {
            if (names.Contains(name)) return;
            ids.Add(id);
            names.Add(name);
            apps.Add(new InstalledApp
            {
                Id = id,
                Name = name,
                Path = path,
                Args = args ?? new string[0],
                Category = category
            });
        }

        private static void ScanRoot(
            IList<InstalledApp> apps,
            ISet<string> ids,
            ISet<string> names,
            string root,
            string rootScope)
        {
            if (string.IsNullOrEmpty(root) || !Directory.Exists(root)) return;
            Walk(apps, ids, names, root, root, rootScope, 0);
        }

        private static void Walk(
            IList<InstalledApp> apps,
            ISet<string> ids,
            ISet<string> names,
            string root,
            string dir,
            string rootScope,
            int depth)
        {
            if (apps.Count >= 240 || depth > 5) return;

            string[] files;
            string[] directories;
            try
            {
                files = Directory.GetFiles(dir, "*.lnk");
                directories = Directory.GetDirectories(dir);
            }
            catch
            {
                return;
            }

            foreach (string file in files)
            {
                if (apps.Count >= 240) return;
                string name = Path.GetFileNameWithoutExtension(file)
                    .Replace('_', ' ')
                    .Replace('-', ' ')
                    .Trim();
                if (name.Length == 0 || name.Length > 70) continue;
                string lower = name.ToLowerInvariant();
                bool skip = false;
                foreach (string word in SkipWords)
                {
                    if (lower.Contains(word))
                    {
                        skip = true;
                        break;
                    }
                }
                if (skip || names.Contains(name)) continue;

                string relative = RelativePath(root, dir);
                string category = relative == "." ? rootScope : relative.Split(Path.DirectorySeparatorChar)[0];
                string id = "sm_" + Hash(file);
                if (ids.Contains(id)) continue;

                ids.Add(id);
                names.Add(name);
                apps.Add(new InstalledApp
                {
                    Id = id,
                    Name = name,
                    Path = file,
                    Args = new string[0],
                    Category = category.Length > 40 ? category.Substring(0, 40) : category,
                    IsShortcut = true
                });
            }

            foreach (string child in directories)
            {
                Walk(apps, ids, names, root, child, rootScope, depth + 1);
            }
        }

        private static string Hash(string value)
        {
            using (var sha = SHA1.Create())
            {
                byte[] bytes = sha.ComputeHash(Encoding.UTF8.GetBytes(value));
                var builder = new StringBuilder(bytes.Length * 2);
                foreach (byte valueByte in bytes) builder.Append(valueByte.ToString("x2"));
                return builder.ToString(0, 12);
            }
        }

        private static string RelativePath(string root, string directory)
        {
            string rootFull = Path.GetFullPath(root).TrimEnd(Path.DirectorySeparatorChar) + Path.DirectorySeparatorChar;
            string dirFull = Path.GetFullPath(directory);
            if (dirFull.StartsWith(rootFull, StringComparison.OrdinalIgnoreCase))
            {
                return dirFull.Substring(rootFull.Length);
            }
            return ".";
        }
    }

    public sealed class WindowsPlatform : IPlatformActions
    {
        public IList<DisplayInfo> GetDisplays()
        {
            var displays = new List<DisplayInfo>();
            Screen[] screens = Screen.AllScreens;
            for (int index = 0; index < screens.Length; index++)
            {
                Screen screen = screens[index];
                displays.Add(new DisplayInfo
                {
                    Index = index,
                    X = screen.Bounds.X,
                    Y = screen.Bounds.Y,
                    Width = screen.Bounds.Width,
                    Height = screen.Bounds.Height,
                    Primary = screen.Primary,
                    Label = "Display " + (index + 1)
                });
            }
            if (displays.Count == 0)
            {
                displays.Add(new DisplayInfo
                {
                    Index = 0,
                    Width = 1920,
                    Height = 1080,
                    Primary = true,
                    Label = "Display 1"
                });
            }
            return displays;
        }

        public void LaunchApp(InstalledApp app)
        {
            if (app == null || string.IsNullOrEmpty(app.Path)) throw new ArgumentException("App path is missing.");
            var info = new ProcessStartInfo();
            if (app.IsShortcut || app.Path.EndsWith(".lnk", StringComparison.OrdinalIgnoreCase))
            {
                info.FileName = "explorer.exe";
                info.Arguments = Quote(app.Path);
            }
            else
            {
                info.FileName = app.Path;
                if (app.Args != null && app.Args.Length > 0)
                {
                    var args = new StringBuilder();
                    foreach (string arg in app.Args)
                    {
                        if (args.Length > 0) args.Append(' ');
                        args.Append(Quote(arg));
                    }
                    info.Arguments = args.ToString();
                }
            }
            info.UseShellExecute = false;
            info.CreateNoWindow = true;
            Process.Start(info);
        }

        public void ExecuteSystem(string action, int delaySeconds)
        {
            int delay = Math.Max(0, Math.Min(300, delaySeconds));
            switch (action)
            {
                case "lock":
                    Run("rundll32.exe", "user32.dll,LockWorkStation");
                    break;
                case "sleep":
                    Run("rundll32.exe", "powrprof.dll,SetSuspendState 0,1,0");
                    break;
                case "shutdown":
                    Run("shutdown.exe", "/s /t " + delay + " /c \"DeskLink remote shutdown\"");
                    break;
                case "restart":
                    Run("shutdown.exe", "/r /t " + delay + " /c \"DeskLink remote restart\"");
                    break;
                case "logoff":
                    Run("shutdown.exe", "/l");
                    break;
                case "cancel-shutdown":
                    Run("shutdown.exe", "/a");
                    break;
                default:
                    throw new InvalidOperationException("Unknown power action: " + action);
            }
        }

        public void OpenUrl(string url)
        {
            if (string.IsNullOrEmpty(url)) return;
            Process.Start(new ProcessStartInfo(url) { UseShellExecute = true });
        }

        private static void Run(string file, string arguments)
        {
            var info = new ProcessStartInfo(file, arguments)
            {
                UseShellExecute = false,
                CreateNoWindow = true
            };
            Process.Start(info);
        }

        public static string Quote(string value)
        {
            return "\"" + (value ?? string.Empty).Replace("\"", "\\\"") + "\"";
        }
    }

    public static class HelperLocator
    {
        private const string EmbeddedName = "DeskLink.RemoteHelper.exe";

        public static string Find()
        {
            string baseDir = AppDomain.CurrentDomain.BaseDirectory;
            var candidates = new List<string>
            {
                Path.Combine(baseDir, "RemoteHelper.exe"),
                Path.GetFullPath(Path.Combine(baseDir, "..", "..", "agent", "bin", "RemoteHelper.exe")),
                Path.Combine(Environment.CurrentDirectory, "agent", "bin", "RemoteHelper.exe")
            };
            foreach (string candidate in candidates)
            {
                if (File.Exists(candidate)) return candidate;
            }

            string extracted = ExtractEmbedded();
            if (extracted != null) return extracted;

            throw new FileNotFoundException(
                "The screen capture helper is missing from this build. Rebuild DeskLinkPc.exe and try again.",
                candidates[0]
            );
        }

        /// <summary>
        /// The release build embeds RemoteHelper.exe so the PC app ships as one
        /// executable. It is unpacked to the per-user app data folder, where the
        /// same user can run it without an installer or a writeable Program Files.
        /// </summary>
        private static string ExtractEmbedded()
        {
            try
            {
                using (Stream resource = typeof(HelperLocator).Assembly.GetManifestResourceStream(EmbeddedName))
                {
                    if (resource == null) return null;
                    byte[] bytes = ReadAll(resource);
                    string dir = Path.Combine(
                        Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
                        "DeskLink",
                        "bin"
                    );
                    string target = Path.Combine(dir, "RemoteHelper.exe");
                    if (!Matches(target, bytes))
                    {
                        Directory.CreateDirectory(dir);
                        string temp = target + ".tmp";
                        File.WriteAllBytes(temp, bytes);
                        if (File.Exists(target)) File.Delete(target);
                        File.Move(temp, target);
                    }
                    return target;
                }
            }
            catch
            {
                return null;
            }
        }

        private static byte[] ReadAll(Stream stream)
        {
            using (var memory = new MemoryStream())
            {
                stream.CopyTo(memory);
                return memory.ToArray();
            }
        }

        private static bool Matches(string path, byte[] expected)
        {
            try
            {
                if (!File.Exists(path)) return false;
                if (new FileInfo(path).Length != expected.Length) return false;
                using (var sha = SHA256.Create())
                {
                    byte[] actual = sha.ComputeHash(File.ReadAllBytes(path));
                    byte[] wanted = sha.ComputeHash(expected);
                    return Convert.ToBase64String(actual) == Convert.ToBase64String(wanted);
                }
            }
            catch
            {
                return false;
            }
        }
    }
}
