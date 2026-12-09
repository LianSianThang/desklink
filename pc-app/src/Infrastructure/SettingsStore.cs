using System;
using System.IO;
using System.Security.Cryptography;
using System.Text;
using DeskLink.Domain;

namespace DeskLink.Infrastructure
{
    /// <summary>
    /// Stores the account token and per-device agent key with DPAPI so a copied
    /// config file cannot be replayed on another Windows account.
    /// </summary>
    public sealed class JsonSettingsStore : ISettingsStore
    {
        private const string ProtectPrefix = "dpapi:";
        private readonly string _path;

        public string StoragePath { get { return _path; } }

        public JsonSettingsStore()
        {
            string dir = Environment.GetEnvironmentVariable("DESKLINK_DATA_DIR");
            if (string.IsNullOrEmpty(dir))
            {
                dir = Path.Combine(
                    Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData),
                    "DeskLink"
                );
            }
            _path = Path.Combine(dir, "pc-app.json");
        }

        public AppSettings Load()
        {
            var settings = new AppSettings();
            try
            {
                if (!File.Exists(_path)) return settings;
                string raw = File.ReadAllText(_path, Encoding.UTF8);
                var map = Json.Deserialize(raw);
                settings.ServerUrl = Json.String(map, "serverUrl", settings.ServerUrl);
                settings.AccountToken = Unprotect(Json.String(map, "accountToken", string.Empty));
                settings.AccountEmail = Json.String(map, "accountEmail", string.Empty);
                settings.AccountName = Json.String(map, "accountName", string.Empty);
                settings.DeviceId = Json.String(map, "deviceId", string.Empty);
                settings.AgentKey = Unprotect(Json.String(map, "agentKey", string.Empty));
                settings.DeviceName = Json.String(map, "deviceName", string.Empty);
                settings.DeviceAccountEmail = Json.String(map, "deviceAccountEmail", string.Empty);
                settings.RequireApproval = Json.Bool(map, "requireApproval", true);
                settings.CaptureWidth = Json.Int(map, "captureWidth", 1280);
                settings.CaptureQuality = Json.Int(map, "captureQuality", 55);
                settings.CaptureFps = Json.Int(map, "captureFps", 15);
            }
            catch
            {
                // A corrupt settings file should not prevent the app from starting.
            }
            return settings;
        }

        public void Save(AppSettings settings)
        {
            string dir = Path.GetDirectoryName(_path);
            if (!Directory.Exists(dir)) Directory.CreateDirectory(dir);

            var map = new System.Collections.Generic.Dictionary<string, object>
            {
                { "serverUrl", settings.ServerUrl },
                { "accountToken", Protect(settings.AccountToken) },
                { "accountEmail", settings.AccountEmail },
                { "accountName", settings.AccountName },
                { "deviceId", settings.DeviceId },
                { "agentKey", Protect(settings.AgentKey) },
                { "deviceName", settings.DeviceName },
                { "deviceAccountEmail", settings.DeviceAccountEmail },
                { "requireApproval", settings.RequireApproval },
                { "captureWidth", settings.CaptureWidth },
                { "captureQuality", settings.CaptureQuality },
                { "captureFps", settings.CaptureFps }
            };

            string tmp = _path + ".tmp";
            File.WriteAllText(tmp, Json.Serialize(map), new UTF8Encoding(false));
            if (File.Exists(_path)) File.Delete(_path);
            File.Move(tmp, _path);
        }

        private static string Protect(string value)
        {
            if (string.IsNullOrEmpty(value)) return string.Empty;
            try
            {
                byte[] bytes = Encoding.UTF8.GetBytes(value);
                byte[] encrypted = ProtectedData.Protect(bytes, null, DataProtectionScope.CurrentUser);
                return ProtectPrefix + Convert.ToBase64String(encrypted);
            }
            catch
            {
                return value;
            }
        }

        private static string Unprotect(string value)
        {
            if (string.IsNullOrEmpty(value)) return string.Empty;
            if (!value.StartsWith(ProtectPrefix, StringComparison.Ordinal)) return value;
            try
            {
                byte[] encrypted = Convert.FromBase64String(value.Substring(ProtectPrefix.Length));
                byte[] bytes = ProtectedData.Unprotect(encrypted, null, DataProtectionScope.CurrentUser);
                return Encoding.UTF8.GetString(bytes);
            }
            catch
            {
                return string.Empty;
            }
        }
    }
}
