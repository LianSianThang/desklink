using System;
using System.Collections.Generic;
using System.Threading;
using System.Threading.Tasks;

namespace DeskLink.Domain
{
    public sealed class RelayAgentOptions
    {
        public string ServerUrl { get; set; }
        public string AgentKey { get; set; }
        public string Hostname { get; set; }
        public string Version { get; set; }
        public bool RequireApproval { get; set; }
        public IList<InstalledApp> Apps { get; set; }
        public IList<DisplayInfo> Displays { get; set; }
    }

    public sealed class RelayAuthException : Exception
    {
        public RelayAuthException(string message) : base(message) { }
    }

    public sealed class HostStats
    {
        public double Fps { get; set; }
        public double Kbps { get; set; }
        public int Width { get; set; }
        public int Height { get; set; }
    }

    public sealed class StatusEventArgs : EventArgs
    {
        public string Text { get; private set; }
        public bool Online { get; private set; }

        public StatusEventArgs(string text, bool online)
        {
            Text = text;
            Online = online;
        }
    }

    public sealed class SessionEventArgs : EventArgs
    {
        public HostedSessionInfo Session { get; private set; }
        public string Reason { get; private set; }

        public SessionEventArgs(HostedSessionInfo session, string reason)
        {
            Session = session;
            Reason = reason;
        }
    }

    public interface IRelayApi
    {
        Task<AuthResult> RegisterAsync(string serverUrl, string email, string password, string name);
        Task<AuthResult> LoginAsync(string serverUrl, string email, string password);
        Task<Account> MeAsync(string serverUrl, string token);
        Task LogoutAsync(string serverUrl, string token);
        Task<IList<Device>> ListDevicesAsync(string serverUrl, string token);
        Task<DeviceRegistration> RegisterDeviceAsync(
            string serverUrl,
            string token,
            string name,
            bool requireApproval,
            string hostname,
            string platform,
            string appVersion);
        Task<Device> GetDeviceAsync(string serverUrl, string token, string deviceId);
        Task UpdateDeviceAsync(string serverUrl, string token, string deviceId, string name, bool requireApproval);
        Task DeleteDeviceAsync(string serverUrl, string token, string deviceId);
        Task EndSessionAsync(string serverUrl, string sessionId, string token);
    }

    public interface IRelayConnection : IDisposable
    {
        bool Connected { get; }

        event EventHandler<StatusEventArgs> StatusChanged;
        event EventHandler<PendingSessionRequest> SessionRequested;
        event EventHandler<HostedSessionInfo> SessionStarted;
        event EventHandler<SessionEventArgs> SessionEnded;
        event EventHandler<RemoteInputCommand> InputReceived;
        event EventHandler<ControlCommand> ControlReceived;
        event EventHandler<LaunchRequest> LaunchRequested;
        event EventHandler<string> Notice;
        event EventHandler ClientConnected;
        event EventHandler ClientDisconnected;

        Task ConnectAsync(RelayAgentOptions options, CancellationToken cancellationToken);
        Task WaitForClosedAsync(CancellationToken cancellationToken);
        Task SendDecisionAsync(string sessionId, bool accept, string reason);
        Task SendFrameAsync(CapturedFrame frame, int sequence, double fps);
        Task SendJsonAsync(object payload);
        Task DisconnectAsync();
    }

    public interface ICaptureSource : IDisposable
    {
        Task<CapturedFrame> CaptureAsync(CaptureRequest request);
        void Reset();
    }

    public interface IInputInjector : IDisposable
    {
        void Apply(RemoteInputCommand command, DisplayInfo display);
        void ReleaseAll();
    }

    public interface IAppCatalog
    {
        IList<InstalledApp> Discover();
    }

    public interface IPlatformActions
    {
        void LaunchApp(InstalledApp app);
        void ExecuteSystem(string action, int delaySeconds);
        void OpenUrl(string url);
        IList<DisplayInfo> GetDisplays();
    }

    public interface ISettingsStore
    {
        AppSettings Load();
        void Save(AppSettings settings);
        string StoragePath { get; }
    }
}
