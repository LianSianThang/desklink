using System;
using System.Collections.Generic;

namespace DeskLink.Domain
{
    /// <summary>
    /// Account information returned by the relay. The PC app never stores a
    /// device password: a PC is bound to the account and gets its own agent key.
    /// </summary>
    public sealed class Account
    {
        public string Id { get; set; }
        public string Email { get; set; }
        public string Name { get; set; }
    }

    public sealed class Device
    {
        public string Id { get; set; }
        public string Name { get; set; }
        public string Address { get; set; }
        public string UserId { get; set; }
        public string Platform { get; set; }
        public string Hostname { get; set; }
        public string AppVersion { get; set; }
        public string LastSeenAt { get; set; }
        public bool Online { get; set; }
        public bool RequireApproval { get; set; }

        public string DisplayAddress
        {
            get
            {
                if (string.IsNullOrEmpty(Address) || Address.Length != 9) return Address ?? string.Empty;
                return Address.Substring(0, 3) + " " + Address.Substring(3, 3) + " " + Address.Substring(6, 3);
            }
        }
    }

    public sealed class DisplayInfo
    {
        public int Index { get; set; }
        public int X { get; set; }
        public int Y { get; set; }
        public int Width { get; set; }
        public int Height { get; set; }
        public bool Primary { get; set; }
        public string Label { get; set; }
    }

    public sealed class InstalledApp
    {
        public string Id { get; set; }
        public string Name { get; set; }
        public string Path { get; set; }
        public string[] Args { get; set; }
        public string Category { get; set; }
        public bool IsShortcut { get; set; }
    }

    public sealed class PendingSessionRequest
    {
        public string SessionId { get; set; }
        public string ClientName { get; set; }
        public string ClientEmail { get; set; }
        public DateTime ReceivedAt { get; set; }
    }

    public sealed class HostedSessionInfo
    {
        public string Id { get; set; }
        public string ClientName { get; set; }
        public string ClientEmail { get; set; }
        public DateTime StartedAt { get; set; }
    }

    public sealed class CapturedFrame
    {
        public byte[] Jpeg { get; set; }
        public int Width { get; set; }
        public int Height { get; set; }
        public int DisplayIndex { get; set; }
        public bool HasCursor { get; set; }
        public double CursorX { get; set; }
        public double CursorY { get; set; }
    }

    public sealed class CaptureRequest
    {
        public int Monitor { get; set; }
        public int MaxWidth { get; set; }
        public int Quality { get; set; }
        public int Fps { get; set; }
    }

    public sealed class RemoteInputCommand
    {
        public string Type { get; set; }
        public double X { get; set; }
        public double Y { get; set; }
        public string Button { get; set; }
        public int Delta { get; set; }
        public bool Horizontal { get; set; }
        public int Vk { get; set; }
        public int[] Vks { get; set; }
        public string Text { get; set; }
    }

    public sealed class ControlCommand
    {
        public string Action { get; set; }
        public int Fps { get; set; }
        public int Width { get; set; }
        public int Quality { get; set; }
        public int Index { get; set; }
    }

    public sealed class LaunchRequest
    {
        public string AppId { get; set; }
        public string Path { get; set; }
    }

    public sealed class AppSettings
    {
        public string ServerUrl { get; set; }
        public string AccountToken { get; set; }
        public string AccountEmail { get; set; }
        public string AccountName { get; set; }
        public string DeviceId { get; set; }
        public string AgentKey { get; set; }
        public string DeviceName { get; set; }
        public string DeviceAccountEmail { get; set; }
        public bool RequireApproval { get; set; }
        public int CaptureWidth { get; set; }
        public int CaptureQuality { get; set; }
        public int CaptureFps { get; set; }

        public AppSettings()
        {
            ServerUrl = "http://localhost:8080";
            AccountToken = string.Empty;
            AccountEmail = string.Empty;
            AccountName = string.Empty;
            DeviceId = string.Empty;
            AgentKey = string.Empty;
            DeviceName = string.Empty;
            DeviceAccountEmail = string.Empty;
            RequireApproval = true;
            CaptureWidth = 1280;
            CaptureQuality = 55;
            CaptureFps = 15;
        }
    }

    public sealed class AuthResult
    {
        public Account Account { get; set; }
        public string Token { get; set; }
        public string ExpiresAt { get; set; }
        public IList<Device> Devices { get; set; }
    }

    public sealed class DeviceRegistration
    {
        public Device Device { get; set; }
        public string AgentKey { get; set; }
    }

    public sealed class RelayApiException : Exception
    {
        public int Status { get; private set; }
        public string Code { get; private set; }

        public RelayApiException(string message, int status, string code) : base(message)
        {
            Status = status;
            Code = code ?? "REQUEST_FAILED";
        }
    }
}
