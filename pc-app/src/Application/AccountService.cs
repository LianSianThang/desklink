using System;
using System.Collections.Generic;
using System.Threading.Tasks;
using DeskLink.Domain;

namespace DeskLink.Application
{
    /// <summary>
    /// Owns the signed-in account and the device identity of this PC. UI code
    /// talks to this service only; transport details stay in Infrastructure.
    /// </summary>
    public sealed class AccountService
    {
        private readonly IRelayApi _api;
        private readonly ISettingsStore _store;

        public AppSettings Settings { get; private set; }
        public Account Account { get; private set; }

        public bool SignedIn
        {
            get { return Account != null && !string.IsNullOrEmpty(Settings.AccountToken); }
        }

        public bool HasDevice
        {
            get
            {
                return !string.IsNullOrEmpty(Settings.DeviceId) &&
                       !string.IsNullOrEmpty(Settings.AgentKey) &&
                       !string.IsNullOrEmpty(Settings.DeviceAccountEmail);
            }
        }

        public bool HasStoredToken
        {
            get { return !string.IsNullOrEmpty(Settings.AccountToken); }
        }

        public AccountService(IRelayApi api, ISettingsStore store)
        {
            _api = api;
            _store = store;
            Settings = store.Load();
            if (!string.IsNullOrEmpty(Settings.AccountEmail))
            {
                Account = new Account
                {
                    Email = Settings.AccountEmail,
                    Name = string.IsNullOrEmpty(Settings.AccountName) ? Settings.AccountEmail : Settings.AccountName
                };
            }
        }

        public async Task<Account> RegisterAsync(string serverUrl, string email, string password, string name)
        {
            string normalized = RelayUrl.Normalize(serverUrl);
            AuthResult result = await _api.RegisterAsync(normalized, email, password, name);
            ApplyAuth(result, normalized);
            return result.Account;
        }

        public async Task<Account> LoginAsync(string serverUrl, string email, string password)
        {
            string normalized = RelayUrl.Normalize(serverUrl);
            AuthResult result = await _api.LoginAsync(normalized, email, password);
            ApplyAuth(result, normalized);
            return result.Account;
        }

        public async Task<Account> TryRestoreAsync()
        {
            if (string.IsNullOrEmpty(Settings.AccountToken))
            {
                return null;
            }

            Account account = await _api.MeAsync(Settings.ServerUrl, Settings.AccountToken);
            UpdateAccountSettings(account);
            _store.Save(Settings);
            return account;
        }

        public void ApplyAccount(Account account)
        {
            if (account == null) return;
            UpdateAccountSettings(account);
            _store.Save(Settings);
        }

        public async Task LogoutAsync()
        {
            string token = Settings.AccountToken;
            if (!string.IsNullOrEmpty(token))
            {
                try
                {
                    await _api.LogoutAsync(Settings.ServerUrl, token);
                }
                catch
                {
                    // The local sign-out must succeed even if the relay is offline.
                }
            }
            Settings.AccountToken = string.Empty;
            Settings.AccountEmail = string.Empty;
            Settings.AccountName = string.Empty;
            Settings.DeviceId = string.Empty;
            Settings.AgentKey = string.Empty;
            Settings.DeviceName = string.Empty;
            Settings.DeviceAccountEmail = string.Empty;
            Account = null;
            _store.Save(Settings);
        }

        public void ForgetSession()
        {
            Settings.AccountToken = string.Empty;
            Account = null;
            _store.Save(Settings);
        }

        public async Task<IList<Device>> ListDevicesAsync()
        {
            return await _api.ListDevicesAsync(Settings.ServerUrl, Settings.AccountToken);
        }

        public async Task<DeviceRegistration> RegisterDeviceAsync(string name, bool requireApproval)
        {
            DeviceRegistration registration = await _api.RegisterDeviceAsync(
                Settings.ServerUrl,
                Settings.AccountToken,
                name,
                requireApproval,
                Environment.MachineName,
                "windows",
                "1.0.0"
            );
            Settings.DeviceId = registration.Device.Id;
            Settings.AgentKey = registration.AgentKey;
            Settings.DeviceName = registration.Device.Name;
            Settings.RequireApproval = requireApproval;
            Settings.DeviceAccountEmail = Settings.AccountEmail;
            _store.Save(Settings);
            return registration;
        }

        public async Task UpdateDeviceAsync(string name, bool requireApproval)
        {
            if (!HasDevice) return;
            await _api.UpdateDeviceAsync(
                Settings.ServerUrl,
                Settings.AccountToken,
                Settings.DeviceId,
                name,
                requireApproval
            );
            Settings.DeviceName = name;
            Settings.RequireApproval = requireApproval;
            _store.Save(Settings);
        }

        public async Task UnlinkDeviceAsync()
        {
            if (!HasDevice) return;
            string deviceId = Settings.DeviceId;
            try
            {
                await _api.DeleteDeviceAsync(Settings.ServerUrl, Settings.AccountToken, deviceId);
            }
            finally
            {
                Settings.DeviceId = string.Empty;
                Settings.AgentKey = string.Empty;
                Settings.DeviceName = string.Empty;
                Settings.DeviceAccountEmail = string.Empty;
                _store.Save(Settings);
            }
        }

        private void ApplyAuth(AuthResult result, string serverUrl)
        {
            if (result == null || result.Account == null || string.IsNullOrEmpty(result.Token))
            {
                throw new InvalidOperationException("The relay returned an incomplete sign-in response.");
            }

            Settings.ServerUrl = serverUrl;
            Settings.AccountToken = result.Token;
            Settings.AccountEmail = result.Account.Email;
            Settings.AccountName = result.Account.Name;

            // A different account signed in on this PC. Never let it inherit the
            // previous account's device identity.
            if (!string.Equals(Settings.DeviceAccountEmail, Settings.AccountEmail, StringComparison.OrdinalIgnoreCase))
            {
                Settings.DeviceId = string.Empty;
                Settings.AgentKey = string.Empty;
                Settings.DeviceName = string.Empty;
                Settings.DeviceAccountEmail = string.Empty;
            }

            Account = result.Account;
            _store.Save(Settings);
        }

        private void UpdateAccountSettings(Account account)
        {
            Account = account;
            Settings.AccountEmail = account.Email;
            Settings.AccountName = account.Name;
            if (!string.Equals(Settings.DeviceAccountEmail, account.Email, StringComparison.OrdinalIgnoreCase))
            {
                Settings.DeviceId = string.Empty;
                Settings.AgentKey = string.Empty;
                Settings.DeviceName = string.Empty;
                Settings.DeviceAccountEmail = string.Empty;
            }
        }
    }
}
