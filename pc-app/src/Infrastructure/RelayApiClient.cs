using System;
using System.Collections.Generic;
using System.IO;
using System.Net;
using System.Text;
using System.Threading.Tasks;
using DeskLink.Domain;

namespace DeskLink.Infrastructure
{
    public sealed class RelayApiClient : IRelayApi
    {
        static RelayApiClient()
        {
            try
            {
                ServicePointManager.SecurityProtocol |= SecurityProtocolType.Tls12;
            }
            catch
            {
                // Older Windows versions may not know TLS 1.2; HTTPS will fail
                // with a clear WebException instead.
            }
        }

        public async Task<AuthResult> RegisterAsync(string serverUrl, string email, string password, string name)
        {
            var map = await SendAsync(
                "POST",
                Url(serverUrl, "/api/auth/register"),
                null,
                new { email = email, password = password, name = name }
            );
            return ParseAuth(map);
        }

        public async Task<AuthResult> LoginAsync(string serverUrl, string email, string password)
        {
            var map = await SendAsync(
                "POST",
                Url(serverUrl, "/api/auth/login"),
                null,
                new { email = email, password = password }
            );
            return ParseAuth(map);
        }

        public async Task<Account> MeAsync(string serverUrl, string token)
        {
            var map = await SendAsync("GET", Url(serverUrl, "/api/auth/me"), token, null);
            return ParseAccount(Json.Map(map.ContainsKey("account") ? map["account"] : null));
        }

        public async Task LogoutAsync(string serverUrl, string token)
        {
            await SendAsync("POST", Url(serverUrl, "/api/auth/logout"), token, new { });
        }

        public async Task<IList<Device>> ListDevicesAsync(string serverUrl, string token)
        {
            var map = await SendAsync("GET", Url(serverUrl, "/api/devices"), token, null);
            var devices = new List<Device>();
            foreach (object item in Json.Array(map.ContainsKey("devices") ? map["devices"] : null))
            {
                devices.Add(ParseDevice(Json.Map(item)));
            }
            return devices;
        }

        public async Task<DeviceRegistration> RegisterDeviceAsync(
            string serverUrl,
            string token,
            string name,
            bool requireApproval,
            string hostname,
            string platform,
            string appVersion)
        {
            var map = await SendAsync(
                "POST",
                Url(serverUrl, "/api/devices"),
                token,
                new
                {
                    name = name,
                    requireApproval = requireApproval,
                    hostname = hostname,
                    platform = platform,
                    appVersion = appVersion
                }
            );
            return new DeviceRegistration
            {
                Device = ParseDevice(Json.Map(map.ContainsKey("device") ? map["device"] : null)),
                AgentKey = Json.String(map, "agentKey", string.Empty)
            };
        }

        public async Task<Device> GetDeviceAsync(string serverUrl, string token, string deviceId)
        {
            var map = await SendAsync(
                "GET",
                Url(serverUrl, "/api/devices/" + Uri.EscapeDataString(deviceId)),
                token,
                null
            );
            return ParseDevice(Json.Map(map.ContainsKey("device") ? map["device"] : null));
        }

        public async Task UpdateDeviceAsync(
            string serverUrl,
            string token,
            string deviceId,
            string name,
            bool requireApproval)
        {
            await SendAsync(
                "PATCH",
                Url(serverUrl, "/api/devices/" + Uri.EscapeDataString(deviceId)),
                token,
                new { name = name, requireApproval = requireApproval }
            );
        }

        public async Task DeleteDeviceAsync(string serverUrl, string token, string deviceId)
        {
            await SendAsync(
                "DELETE",
                Url(serverUrl, "/api/devices/" + Uri.EscapeDataString(deviceId)),
                token,
                null
            );
        }

        public async Task EndSessionAsync(string serverUrl, string sessionId, string token)
        {
            await SendAsync(
                "DELETE",
                Url(serverUrl, "/api/sessions/" + Uri.EscapeDataString(sessionId)),
                token,
                null
            );
        }

        private static string Url(string serverUrl, string path)
        {
            return RelayUrl.Normalize(serverUrl) + path;
        }

        private static AuthResult ParseAuth(Dictionary<string, object> map)
        {
            var result = new AuthResult
            {
                Account = ParseAccount(Json.Map(map.ContainsKey("account") ? map["account"] : null)),
                Token = Json.String(map, "token", string.Empty),
                ExpiresAt = Json.String(map, "expiresAt", string.Empty),
                Devices = new List<Device>()
            };
            foreach (object item in Json.Array(map.ContainsKey("devices") ? map["devices"] : null))
            {
                result.Devices.Add(ParseDevice(Json.Map(item)));
            }
            return result;
        }

        private static Account ParseAccount(Dictionary<string, object> map)
        {
            if (map == null) throw new RelayApiException("The relay returned an invalid account.", 0, "BAD_RESPONSE");
            return new Account
            {
                Id = Json.String(map, "id", string.Empty),
                Email = Json.String(map, "email", string.Empty),
                Name = Json.String(map, "name", string.Empty)
            };
        }

        private static Device ParseDevice(Dictionary<string, object> map)
        {
            if (map == null) return null;
            return new Device
            {
                Id = Json.String(map, "id", string.Empty),
                Name = Json.String(map, "name", string.Empty),
                Address = Json.String(map, "address", string.Empty),
                UserId = Json.String(map, "userId", string.Empty),
                Platform = Json.String(map, "platform", string.Empty),
                Hostname = Json.String(map, "hostname", string.Empty),
                AppVersion = Json.String(map, "appVersion", string.Empty),
                LastSeenAt = Json.String(map, "lastSeenAt", string.Empty),
                Online = Json.Bool(map, "online", false),
                RequireApproval = Json.Bool(map, "requireApproval", true)
            };
        }

        private static async Task<Dictionary<string, object>> SendAsync(
            string method,
            string url,
            string token,
            object body)
        {
            var request = (HttpWebRequest)WebRequest.Create(url);
            request.Method = method;
            request.Accept = "application/json";
            request.UserAgent = "DeskLinkPc/1.0";
            request.Timeout = 20000;
            request.ReadWriteTimeout = 20000;
            request.KeepAlive = false;
            request.AllowAutoRedirect = true;
            try
            {
                request.AutomaticDecompression = DecompressionMethods.GZip | DecompressionMethods.Deflate;
            }
            catch
            {
                // ignore on older runtimes
            }

            if (!string.IsNullOrEmpty(token))
            {
                request.Headers[HttpRequestHeader.Authorization] = "Bearer " + token;
            }

            byte[] payload = null;
            if (body != null)
            {
                payload = Encoding.UTF8.GetBytes(Json.Serialize(body));
                request.ContentType = "application/json; charset=utf-8";
                request.ContentLength = payload.Length;
                using (Stream stream = await request.GetRequestStreamAsync())
                {
                    await stream.WriteAsync(payload, 0, payload.Length);
                }
            }

            try
            {
                using (var response = (HttpWebResponse)await request.GetResponseAsync())
                using (var reader = new StreamReader(response.GetResponseStream()))
                {
                    string text = await reader.ReadToEndAsync();
                    return Json.Deserialize(text);
                }
            }
            catch (WebException error)
            {
                int status = 0;
                string code = "NETWORK_ERROR";
                string message = error.Message;
                var response = error.Response as HttpWebResponse;
                if (response != null)
                {
                    status = (int)response.StatusCode;
                    using (var reader = new StreamReader(response.GetResponseStream()))
                    {
                        string text = reader.ReadToEnd();
                        try
                        {
                            var map = Json.Deserialize(text);
                            var err = Json.Map(map.ContainsKey("error") ? map["error"] : null);
                            if (err != null)
                            {
                                code = Json.String(err, "code", "REQUEST_FAILED");
                                message = Json.String(err, "message", message);
                            }
                        }
                        catch
                        {
                            // keep the WebException message
                        }
                    }
                }
                throw new RelayApiException(message, status, code);
            }
        }
    }
}
