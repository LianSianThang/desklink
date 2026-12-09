using System;

namespace DeskLink.Domain
{
    public static class RelayUrl
    {
        public static string Normalize(string value)
        {
            string url = (value ?? string.Empty).Trim().TrimEnd('/');
            if (url.Length == 0) throw new ArgumentException("Enter the relay server URL.");
            if (!url.StartsWith("http://", StringComparison.OrdinalIgnoreCase) &&
                !url.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
            {
                url = "http://" + url;
            }

            Uri parsed;
            if (!Uri.TryCreate(url, UriKind.Absolute, out parsed))
            {
                throw new ArgumentException("That relay server URL is not valid.");
            }
            if (parsed.Scheme != Uri.UriSchemeHttp && parsed.Scheme != Uri.UriSchemeHttps)
            {
                throw new ArgumentException("The relay server must use http:// or https://.");
            }
            return url;
        }

        public static string ToWebSocket(string serverUrl, string path)
        {
            string url = Normalize(serverUrl);
            if (url.StartsWith("https://", StringComparison.OrdinalIgnoreCase))
            {
                url = "wss://" + url.Substring("https://".Length);
            }
            else
            {
                url = "ws://" + url.Substring("http://".Length);
            }
            return url + path;
        }
    }
}
