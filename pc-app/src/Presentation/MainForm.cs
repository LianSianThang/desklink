using System;
using System.Collections.Generic;
using System.Drawing;
using System.Threading.Tasks;
using System.Windows.Forms;
using DeskLink.Application;
using DeskLink.Domain;
using DeskLink.Infrastructure;

namespace DeskLink.Presentation
{
    public sealed class MainForm : Form
    {
        private readonly AccountService _account;
        private readonly HostService _host;
        private readonly IPlatformActions _platform;
        private readonly Timer _refreshTimer;
        private NotifyIcon _tray;
        private bool _reallyExit;
        private bool _loggedOut;
        private bool _refreshing;
        private bool _syncingApproval;
        private string _selectedDeviceId = "this";
        private IList<Device> _devices = new List<Device>();
        private Device _thisDevice;
        private bool _hostOnline;
        private string _hostStatus = "Not started";
        private bool _trayHintShown;

        private readonly Panel _sidebar;
        private readonly Panel _accountBar;
        private readonly Label _thisName;
        private readonly StatusPill _thisPill;
        private readonly Label _thisMeta;
        private readonly Label _devicesEmpty;
        private readonly FlowLayoutPanel _deviceRows;
        private readonly Label _accountName;
        private readonly Label _accountEmail;
        private readonly AvatarCircle _avatar;

        private readonly Label _headerTitle;
        private readonly Label _headerSub;
        private readonly StatusPill _headerPill;
        private readonly LinkLabel _refreshLink;
        private readonly FlowLayoutPanel _cards;

        private readonly CardPanel _registerCard;
        private readonly FieldInput _deviceNameInput;
        private readonly ToggleSwitch _registerApproval;
        private readonly RoundedButton _registerButton;
        private readonly Label _registerError;

        private readonly CardPanel _statusCard;
        private readonly Label _statusHeadline;
        private readonly Label _statusDetail;
        private readonly Label _addressValue;
        private readonly Label _serverValue;
        private readonly StatusPill _statusCardPill;

        private readonly CardPanel _approvalCard;
        private readonly ToggleSwitch _approvalToggle;

        private readonly CardPanel _sessionCard;
        private readonly Label _sessionHeadline;
        private readonly Label _sessionDetail;
        private readonly Label _sessionStats;
        private readonly RoundedButton _endSessionButton;

        private readonly CardPanel _activityCard;
        private readonly ListBox _log;

        private readonly CardPanel _otherCard;
        private readonly Label _otherHeadline;
        private readonly Label _otherDetail;

        public bool LoggedOut { get { return _loggedOut; } }

        public MainForm(AccountService account, HostService host, IPlatformActions platform)
        {
            _account = account;
            _host = host;
            _platform = platform;

            Text = "DeskLink · PC app";
            ClientSize = new Size(1000, 680);
            MinimumSize = new Size(880, 600);
            StartPosition = FormStartPosition.CenterScreen;
            BackColor = Theme.Surface;
            ForeColor = Theme.Ink;
            Font = Theme.Font(9f);
            AutoScaleMode = AutoScaleMode.Font;
            DoubleBuffered = true;

            _sidebar = new Panel
            {
                Dock = DockStyle.Left,
                Width = 260,
                BackColor = Theme.Page
            };
            _sidebar.Paint += delegate(object sender, PaintEventArgs e)
            {
                using (var pen = new Pen(Theme.Line, 1f))
                {
                    e.Graphics.DrawLine(pen, _sidebar.Width - 1, 0, _sidebar.Width - 1, _sidebar.Height);
                }
            };
            Controls.Add(_sidebar);

            var logo = new LogoMark { Location = new Point(18, 22) };
            _sidebar.Controls.Add(logo);
            _sidebar.Controls.Add(new Label
            {
                Text = "DeskLink",
                Font = Theme.Font(13f, FontStyle.Bold),
                ForeColor = Theme.Ink,
                AutoSize = true,
                Location = new Point(58, 24),
                BackColor = Color.Transparent
            });
            _sidebar.Controls.Add(new Label
            {
                Text = "PC app",
                Font = Theme.Font(8.5f, FontStyle.Bold),
                ForeColor = Theme.Muted,
                AutoSize = true,
                Location = new Point(59, 46),
                BackColor = Color.Transparent
            });

            _sidebar.Controls.Add(SectionLabel("THIS PC", 20, 92));

            var thisCard = new CardPanel
            {
                Location = new Point(18, 112),
                Size = new Size(224, 94),
                Radius = 8,
                Cursor = Cursors.Hand
            };
            thisCard.Click += delegate { SelectDevice("this"); };
            _sidebar.Controls.Add(thisCard);

            _thisName = new Label
            {
                Text = "This PC",
                Font = Theme.Font(9.5f, FontStyle.Bold),
                ForeColor = Theme.Ink,
                AutoSize = false,
                Size = new Size(196, 20),
                Location = new Point(14, 12),
                BackColor = Color.Transparent
            };
            _thisName.Click += delegate { SelectDevice("this"); };
            thisCard.Controls.Add(_thisName);

            _thisPill = new StatusPill
            {
                Caption = "Offline",
                DotColor = Theme.Faint,
                Size = new Size(94, 24),
                Location = new Point(14, 36)
            };
            _thisPill.Click += delegate { SelectDevice("this"); };
            thisCard.Controls.Add(_thisPill);

            _thisMeta = new Label
            {
                Text = "Not registered",
                Font = Theme.Font(8f),
                ForeColor = Theme.Muted,
                AutoSize = false,
                Size = new Size(196, 18),
                Location = new Point(14, 66),
                BackColor = Color.Transparent
            };
            _thisMeta.Click += delegate { SelectDevice("this"); };
            thisCard.Controls.Add(_thisMeta);

            _sidebar.Controls.Add(SectionLabel("YOUR DEVICES", 20, 226));

            _deviceRows = new FlowLayoutPanel
            {
                Location = new Point(18, 248),
                Size = new Size(224, 320),
                FlowDirection = FlowDirection.TopDown,
                WrapContents = false,
                AutoScroll = true,
                BackColor = Color.Transparent,
                Padding = new Padding(0)
            };
            _sidebar.Controls.Add(_deviceRows);

            _devicesEmpty = new Label
            {
                Text = "No other PCs yet.\nInstall the PC app on another computer and sign in with this account.",
                Font = Theme.Font(8.5f),
                ForeColor = Theme.Faint,
                AutoSize = false,
                Size = new Size(220, 70),
                Location = new Point(20, 252),
                BackColor = Color.Transparent
            };
            _sidebar.Controls.Add(_devicesEmpty);

            _accountBar = new Panel
            {
                Dock = DockStyle.Bottom,
                Height = 92,
                BackColor = Theme.Page
            };
            _accountBar.Paint += delegate(object sender, PaintEventArgs e)
            {
                using (var pen = new Pen(Theme.Line, 1f))
                {
                    e.Graphics.DrawLine(pen, 18, 0, _accountBar.Width - 18, 0);
                }
            };
            _sidebar.Controls.Add(_accountBar);

            _avatar = new AvatarCircle { Location = new Point(18, 18) };
            _accountBar.Controls.Add(_avatar);

            _accountName = new Label
            {
                Text = "Account",
                Font = Theme.Font(9f, FontStyle.Bold),
                ForeColor = Theme.Ink,
                AutoSize = false,
                Size = new Size(150, 18),
                Location = new Point(60, 16),
                BackColor = Color.Transparent
            };
            _accountBar.Controls.Add(_accountName);

            _accountEmail = new Label
            {
                Text = string.Empty,
                Font = Theme.Font(8f),
                ForeColor = Theme.Muted,
                AutoSize = false,
                Size = new Size(172, 18),
                Location = new Point(60, 34),
                BackColor = Color.Transparent
            };
            _accountBar.Controls.Add(_accountEmail);

            var signOut = new LinkLabel
            {
                Text = "Sign out",
                Font = Theme.Font(8.5f),
                LinkColor = Theme.Link,
                ActiveLinkColor = Theme.Link,
                VisitedLinkColor = Theme.Link,
                AutoSize = true,
                Location = new Point(18, 62),
                BackColor = Color.Transparent
            };
            signOut.LinkClicked += async delegate { await SignOutAsync(); };
            _accountBar.Controls.Add(signOut);

            var content = new Panel
            {
                Dock = DockStyle.Fill,
                BackColor = Theme.Surface,
                Padding = new Padding(32, 26, 32, 24)
            };
            Controls.Add(content);

            var header = new Panel
            {
                Dock = DockStyle.Top,
                Height = 72,
                BackColor = Theme.Surface
            };
            content.Controls.Add(header);

            _headerTitle = new Label
            {
                Text = "This PC",
                Font = Theme.Font(19f, FontStyle.Bold),
                ForeColor = Theme.Ink,
                AutoSize = true,
                Location = new Point(0, 0),
                BackColor = Color.Transparent
            };
            header.Controls.Add(_headerTitle);

            _headerSub = new Label
            {
                Text = string.Empty,
                Font = Theme.Font(9f),
                ForeColor = Theme.Muted,
                AutoSize = true,
                Location = new Point(1, 34),
                BackColor = Color.Transparent
            };
            header.Controls.Add(_headerSub);

            _headerPill = new StatusPill
            {
                Caption = "Offline",
                DotColor = Theme.Faint,
                Size = new Size(100, 26),
                Anchor = AnchorStyles.Top | AnchorStyles.Right,
                Location = new Point(header.Width - 100, 4)
            };
            header.Controls.Add(_headerPill);

            _refreshLink = new LinkLabel
            {
                Text = "Refresh devices",
                Font = Theme.Font(8.5f),
                LinkColor = Theme.Link,
                ActiveLinkColor = Theme.Link,
                VisitedLinkColor = Theme.Link,
                AutoSize = true,
                Anchor = AnchorStyles.Top | AnchorStyles.Right,
                Location = new Point(header.Width - 100, 40),
                BackColor = Color.Transparent
            };
            _refreshLink.LinkClicked += async delegate { await RefreshDevicesAsync(false); };
            header.Controls.Add(_refreshLink);
            header.Resize += delegate
            {
                _headerPill.Left = header.Width - _headerPill.Width;
                _refreshLink.Left = header.Width - _refreshLink.Width;
            };

            _cards = new FlowLayoutPanel
            {
                Dock = DockStyle.Fill,
                FlowDirection = FlowDirection.TopDown,
                WrapContents = false,
                AutoScroll = true,
                BackColor = Theme.Surface,
                Padding = new Padding(0, 14, 0, 0)
            };
            content.Controls.Add(_cards);
            _cards.BringToFront();

            /* Register card --------------------------------------------------- */
            _registerCard = NewCard(276);
            _cards.Controls.Add(_registerCard);

            _registerCard.Controls.Add(CardTitle("Register this PC", 20, 18));
            _registerCard.Controls.Add(CardText(
                "Link this computer to your account. Only devices signed in to the same account can see it. You still approve each connection.",
                20,
                46,
                780,
                38
            ));

            _registerCard.Controls.Add(FieldLabel("PC name", 20, 96));
            _deviceNameInput = new FieldInput
            {
                Location = new Point(20, 116),
                Size = new Size(330, 42),
                Placeholder = "Office desktop"
            };
            _deviceNameInput.Text = string.IsNullOrEmpty(Environment.MachineName)
                ? "My PC"
                : Environment.MachineName;
            _registerCard.Controls.Add(_deviceNameInput);

            _registerApproval = new ToggleSwitch
            {
                Location = new Point(20, 174),
                Checked = true
            };
            _registerApproval.CheckedChanged += delegate { SyncApprovalToggles(_registerApproval); };
            _registerCard.Controls.Add(_registerApproval);

            var registerApprovalTitle = new Label
            {
                Text = "Ask before every connection",
                Font = Theme.Font(9.5f, FontStyle.Bold),
                ForeColor = Theme.Ink,
                AutoSize = true,
                Location = new Point(74, 170),
                BackColor = Color.Transparent
            };
            _registerCard.Controls.Add(registerApprovalTitle);

            _registerCard.Controls.Add(new Label
            {
                Text = "Recommended. You will see a prompt on this PC before anyone can connect.",
                Font = Theme.Font(8.5f),
                ForeColor = Theme.Muted,
                AutoSize = true,
                Location = new Point(74, 190),
                BackColor = Color.Transparent
            });

            _registerButton = new RoundedButton
            {
                Text = "Register this PC",
                Primary = true,
                Location = new Point(20, 218),
                Size = new Size(176, 42),
                Radius = 8
            };
            _registerButton.Click += async delegate { await RegisterDeviceAsync(); };
            _registerCard.Controls.Add(_registerButton);

            _registerError = new Label
            {
                ForeColor = Theme.Danger,
                Font = Theme.Font(8.5f),
                AutoSize = false,
                Size = new Size(540, 32),
                Location = new Point(212, 224),
                BackColor = Color.Transparent
            };
            _registerCard.Controls.Add(_registerError);

            /* Status card ----------------------------------------------------- */
            _statusCard = NewCard(176);
            _cards.Controls.Add(_statusCard);

            _statusHeadline = CardTitle("Offline", 20, 18);
            _statusCard.Controls.Add(_statusHeadline);

            _statusDetail = CardText(string.Empty, 20, 46, 660, 40);
            _statusCard.Controls.Add(_statusDetail);

            _statusCardPill = new StatusPill
            {
                Caption = "Offline",
                DotColor = Theme.Faint,
                Size = new Size(100, 26)
            };
            _statusCard.Controls.Add(_statusCardPill);

            _statusCard.Controls.Add(FieldLabel("DEVICE ADDRESS", 20, 96));
            _addressValue = new Label
            {
                Text = "—",
                Font = Theme.Font(12f, FontStyle.Bold),
                ForeColor = Theme.Ink,
                AutoSize = true,
                Location = new Point(20, 114),
                BackColor = Color.Transparent
            };
            _statusCard.Controls.Add(_addressValue);

            _statusCard.Controls.Add(FieldLabel("RELAY SERVER", 240, 96));
            _serverValue = new Label
            {
                Text = string.Empty,
                Font = Theme.Font(9f),
                ForeColor = Theme.Body,
                AutoSize = false,
                Size = new Size(460, 20),
                Location = new Point(240, 114),
                BackColor = Color.Transparent
            };
            _statusCard.Controls.Add(_serverValue);
            _statusCard.Resize += delegate
            {
                _statusCardPill.Left = _statusCard.Width - _statusCardPill.Width - 20;
            };

            /* Approval card --------------------------------------------------- */
            _approvalCard = NewCard(108);
            _cards.Controls.Add(_approvalCard);

            _approvalCard.Controls.Add(CardTitle("Connection approval", 20, 18));
            _approvalCard.Controls.Add(CardText(
                "When this is on, every connection waits for your approval on this PC. Turning it off lets anyone with your account connect instantly.",
                20,
                46,
                660,
                40
            ));

            _approvalToggle = new ToggleSwitch { Checked = true };
            _approvalToggle.CheckedChanged += async delegate
            {
                if (_syncingApproval) return;
                await SetApprovalAsync(_approvalToggle.Checked);
            };
            _approvalCard.Controls.Add(_approvalToggle);
            _approvalCard.Resize += delegate
            {
                _approvalToggle.Location = new Point(_approvalCard.Width - _approvalToggle.Width - 24, 24);
            };

            /* Session card ---------------------------------------------------- */
            _sessionCard = NewCard(142);
            _cards.Controls.Add(_sessionCard);

            _sessionHeadline = CardTitle("No active session", 20, 18);
            _sessionCard.Controls.Add(_sessionHeadline);

            _sessionDetail = CardText(string.Empty, 20, 46, 620, 40);
            _sessionCard.Controls.Add(_sessionDetail);

            _sessionStats = new Label
            {
                Text = string.Empty,
                Font = Theme.Font(8.5f),
                ForeColor = Theme.Faint,
                AutoSize = false,
                Size = new Size(580, 20),
                Location = new Point(20, 104),
                BackColor = Color.Transparent
            };
            _sessionCard.Controls.Add(_sessionStats);

            _endSessionButton = new RoundedButton
            {
                Text = "End session",
                Primary = false,
                Visible = false,
                Size = new Size(132, 40),
                Radius = 8
            };
            _endSessionButton.Click += async delegate { await _host.EndSessionAsync(); };
            _sessionCard.Controls.Add(_endSessionButton);
            _sessionCard.Resize += delegate
            {
                _endSessionButton.Location = new Point(_sessionCard.Width - _endSessionButton.Width - 24, 20);
            };

            /* Activity card --------------------------------------------------- */
            _activityCard = NewCard(204);
            _cards.Controls.Add(_activityCard);

            _activityCard.Controls.Add(CardTitle("Activity", 20, 16));
            _log = new ListBox
            {
                BorderStyle = BorderStyle.None,
                Font = Theme.Font(8.5f),
                ForeColor = Theme.Body,
                BackColor = Theme.Surface,
                IntegralHeight = false,
                Location = new Point(20, 44),
                Size = new Size(760, 140),
                Anchor = AnchorStyles.Top | AnchorStyles.Left | AnchorStyles.Right | AnchorStyles.Bottom
            };
            _activityCard.Controls.Add(_log);

            /* Other device card ----------------------------------------------- */
            _otherCard = NewCard(220);
            _cards.Controls.Add(_otherCard);

            _otherHeadline = CardTitle("Another PC", 20, 18);
            _otherCard.Controls.Add(_otherHeadline);

            _otherDetail = CardText(string.Empty, 20, 48, 760, 110);
            _otherCard.Controls.Add(_otherDetail);

            _otherCard.Controls.Add(new Label
            {
                Text = "This window is the host app. Use the DeskLink phone or tablet app to control this PC.",
                Font = Theme.Font(8.5f),
                ForeColor = Theme.Faint,
                AutoSize = false,
                Size = new Size(760, 22),
                Location = new Point(20, 176),
                BackColor = Color.Transparent
            });

            _cards.Resize += delegate { LayoutCards(); };
            LayoutCards();

            _refreshTimer = new Timer { Interval = 15000 };
            _refreshTimer.Tick += async delegate { await RefreshDevicesAsync(true); };
            _refreshTimer.Start();

            Shown += async delegate
            {
                RenderAccount();
                RebuildDeviceRows();
                UpdateAll();
                await RefreshDevicesAsync(true);
                if (_account.HasDevice && !_host.Running)
                {
                    try
                    {
                        _host.Start();
                    }
                    catch (Exception error)
                    {
                        Log(error.Message);
                    }
                }
                UpdateAll();
            };

            _host.StatusChanged += OnHostStatus;
            _host.ApprovalRequested += OnApprovalRequested;
            _host.SessionStarted += OnSessionStarted;
            _host.SessionEnded += OnSessionEnded;
            _host.StatsChanged += OnStatsChanged;
            _host.Notice += OnNotice;

            FormClosing += OnFormClosing;
            FormClosed += OnFormClosed;
            Resize += delegate
            {
                if (WindowState == FormWindowState.Minimized) Hide();
            };

            BuildTray();
        }

        /* ------------------------------------------------------------------ */
        /* Layout helpers                                                     */
        /* ------------------------------------------------------------------ */

        private static Label SectionLabel(string text, int left, int top)
        {
            return new Label
            {
                Text = text,
                Font = Theme.Font(8f, FontStyle.Bold),
                ForeColor = Theme.Faint,
                AutoSize = true,
                Location = new Point(left, top),
                BackColor = Color.Transparent
            };
        }

        private static Label FieldLabel(string text, int left, int top)
        {
            return new Label
            {
                Text = text,
                Font = Theme.Font(8f, FontStyle.Bold),
                ForeColor = Theme.Faint,
                AutoSize = true,
                Location = new Point(left, top),
                BackColor = Color.Transparent
            };
        }

        private static Label CardTitle(string text, int left, int top)
        {
            return new Label
            {
                Text = text,
                Font = Theme.Font(12.5f, FontStyle.Bold),
                ForeColor = Theme.Ink,
                AutoSize = true,
                Location = new Point(left, top),
                BackColor = Color.Transparent
            };
        }

        private static Label CardText(string text, int left, int top, int width, int height)
        {
            return new Label
            {
                Text = text,
                Font = Theme.Font(9f),
                ForeColor = Theme.Muted,
                AutoSize = false,
                Size = new Size(width, height),
                Location = new Point(left, top),
                BackColor = Color.Transparent
            };
        }

        private static CardPanel NewCard(int height)
        {
            return new CardPanel
            {
                Height = height,
                Width = 700,
                Radius = 8,
                Margin = new Padding(0, 0, 0, 12),
                Padding = new Padding(0)
            };
        }

        private void LayoutCards()
        {
            int width = _cards.ClientSize.Width - _cards.Padding.Horizontal - 18;
            if (width < 400) width = 400;
            foreach (Control control in _cards.Controls)
            {
                if (control is CardPanel) control.Width = width;
            }
            _otherDetail.MaximumSize = new Size(width - 40, 0);
        }

        /* ------------------------------------------------------------------ */
        /* Account and devices                                               */
        /* ------------------------------------------------------------------ */

        private void RenderAccount()
        {
            Account account = _account.Account;
            if (account == null) return;
            _accountName.Text = string.IsNullOrEmpty(account.Name) ? account.Email : account.Name;
            _accountEmail.Text = account.Email;
            _avatar.Initial = string.IsNullOrEmpty(account.Name) ? account.Email : account.Name;
            _thisName.Text = string.IsNullOrEmpty(_account.Settings.DeviceName)
                ? Environment.MachineName
                : _account.Settings.DeviceName;
            _serverValue.Text = _account.Settings.ServerUrl;
        }

        private async Task RefreshDevicesAsync(bool silent)
        {
            if (_refreshing || !_account.SignedIn) return;
            _refreshing = true;
            try
            {
                IList<Device> devices = await _account.ListDevicesAsync();
                _devices = devices;
                _thisDevice = null;
                foreach (Device device in devices)
                {
                    if (device.Id == _account.Settings.DeviceId) _thisDevice = device;
                }
                RebuildDeviceRows();
                UpdateAll();
                if (!silent) Log("Device list refreshed.");
            }
            catch (RelayApiException error)
            {
                if (error.Status == 401 || error.Status == 403)
                {
                    Log("Your account session expired. Sign in again.");
                }
                else if (!silent)
                {
                    Log(error.Message);
                }
            }
            catch (Exception error)
            {
                if (!silent) Log(error.Message);
            }
            finally
            {
                _refreshing = false;
            }
        }

        private void RebuildDeviceRows()
        {
            _deviceRows.SuspendLayout();
            var existing = new List<Control>();
            foreach (Control control in _deviceRows.Controls) existing.Add(control);
            foreach (Control control in existing)
            {
                _deviceRows.Controls.Remove(control);
                control.Dispose();
            }

            int others = 0;
            foreach (Device device in _devices)
            {
                if (device.Id == _account.Settings.DeviceId) continue;
                others += 1;
                var row = new DeviceRow
                {
                    Device = device,
                    Width = 220,
                    Height = 56,
                    Margin = new Padding(0, 0, 0, 4),
                    Selected = _selectedDeviceId == device.Id
                };
                row.Activated += delegate(object sender, EventArgs e)
                {
                    DeviceRow clicked = (DeviceRow)sender;
                    if (clicked.Device != null) SelectDevice(clicked.Device.Id);
                };
                _deviceRows.Controls.Add(row);
            }

            _devicesEmpty.Visible = others == 0;
            _deviceRows.Visible = others > 0;
            _deviceRows.ResumeLayout();
        }

        private void SelectDevice(string id)
        {
            _selectedDeviceId = id;
            foreach (Control control in _deviceRows.Controls)
            {
                var row = control as DeviceRow;
                if (row != null && row.Device != null) row.Selected = row.Device.Id == id;
            }
            UpdateAll();
        }

        private Device SelectedDevice()
        {
            if (_selectedDeviceId == "this") return null;
            foreach (Device device in _devices)
            {
                if (device.Id == _selectedDeviceId) return device;
            }
            return null;
        }

        private void UpdateAll()
        {
            bool registered = _account.HasDevice;
            Device other = SelectedDevice();
            bool showThis = other == null;

            _registerCard.Visible = showThis && !registered;
            _statusCard.Visible = showThis && registered;
            _approvalCard.Visible = showThis && registered;
            _sessionCard.Visible = showThis && registered;
            _activityCard.Visible = showThis && registered;
            _otherCard.Visible = other != null;

            if (showThis)
            {
                _headerTitle.Text = registered
                    ? string.IsNullOrEmpty(_account.Settings.DeviceName) ? "This PC" : _account.Settings.DeviceName
                    : "Register this PC";
                _headerSub.Text = registered
                    ? "This computer · " + _account.Account.Email
                    : "Link this computer to " + _account.Account.Email;
            }
            else
            {
                _headerTitle.Text = string.IsNullOrEmpty(other.Name) ? "Another PC" : other.Name;
                _headerSub.Text = "Another device on your account";
                _otherHeadline.Text = string.IsNullOrEmpty(other.Name) ? "Another PC" : other.Name;
                _otherDetail.Text =
                    "Status: " + (other.Online ? "Online" : "Offline") +
                    (string.IsNullOrEmpty(other.Hostname) ? string.Empty : " · " + other.Hostname) +
                    "\r\nAddress: " + (string.IsNullOrEmpty(other.DisplayAddress) ? "—" : other.DisplayAddress) +
                    "\r\nPlatform: " + (string.IsNullOrEmpty(other.Platform) ? "Windows" : other.Platform) +
                    (string.IsNullOrEmpty(other.LastSeenAt) ? string.Empty : "\r\nLast seen: " + other.LastSeenAt);
            }

            _thisName.Text = registered
                ? string.IsNullOrEmpty(_account.Settings.DeviceName) ? Environment.MachineName : _account.Settings.DeviceName
                : "This PC";
            _thisMeta.Text = registered && _thisDevice != null
                ? "Address " + _thisDevice.DisplayAddress
                : registered ? "Registered" : "Not registered";

            _syncingApproval = true;
            _approvalToggle.Checked = _account.Settings.RequireApproval;
            _registerApproval.Checked = _account.Settings.RequireApproval;
            _syncingApproval = false;

            UpdateStatusUi();
            UpdateSessionUi();
            UpdateHeaderPill();
            LayoutCards();
        }

        private void UpdateHeaderPill()
        {
            bool online = _hostOnline;
            _headerPill.Caption = online ? "Online" : "Offline";
            _headerPill.DotColor = online ? Theme.Success : Theme.Faint;
            _headerPill.Invalidate();
            _thisPill.Caption = online ? "Online" : "Offline";
            _thisPill.DotColor = online ? Theme.Success : Theme.Faint;
            _thisPill.Invalidate();
        }

        private void UpdateStatusUi()
        {
            HostedSessionInfo session = _host.CurrentSession;
            if (!_account.HasDevice)
            {
                _statusHeadline.Text = "This PC is not registered";
                _statusDetail.Text = "Register it to make it appear on your account.";
            }
            else if (session != null)
            {
                _statusHeadline.Text = "In a remote session";
                _statusDetail.Text = (string.IsNullOrEmpty(session.ClientName) ? "A remote device" : session.ClientName) +
                    " is connected. Screen sharing is active.";
            }
            else if (_hostOnline)
            {
                _statusHeadline.Text = "Ready for connections";
                _statusDetail.Text = "This PC is online on the relay. Connections must be approved here.";
            }
            else
            {
                _statusHeadline.Text = "Offline";
                _statusDetail.Text = _hostStatus + ".";
            }

            _statusCardPill.Caption = _hostOnline ? "Online" : "Offline";
            _statusCardPill.DotColor = _hostOnline ? Theme.Success : Theme.Faint;
            _statusCardPill.Invalidate();

            _addressValue.Text = _thisDevice != null && !string.IsNullOrEmpty(_thisDevice.Address)
                ? _thisDevice.DisplayAddress
                : _account.HasDevice ? "Waiting for the relay…" : "—";
            _serverValue.Text = _account.Settings.ServerUrl;
        }

        private void UpdateSessionUi()
        {
            HostedSessionInfo session = _host.CurrentSession;
            if (session == null)
            {
                _sessionHeadline.Text = "No active session";
                _sessionDetail.Text = "When someone connects, you will see an approval prompt on this PC.";
                _sessionStats.Text = string.Empty;
                _endSessionButton.Visible = false;
            }
            else
            {
                _sessionHeadline.Text = (string.IsNullOrEmpty(session.ClientName) ? "Remote device" : session.ClientName) + " is connected";
                _sessionDetail.Text = string.IsNullOrEmpty(session.ClientEmail)
                    ? "Screen sharing and remote control are active."
                    : session.ClientEmail + " can see your screen and control this PC.";
                _sessionStats.Text = "Live · started " + session.StartedAt.ToString("HH:mm");
                _endSessionButton.Visible = true;
            }
        }

        /* ------------------------------------------------------------------ */
        /* Actions                                                            */
        /* ------------------------------------------------------------------ */

        private async Task RegisterDeviceAsync()
        {
            string name = _deviceNameInput.Text.Trim();
            if (name.Length == 0)
            {
                _registerError.Text = "Enter a name for this PC.";
                return;
            }

            _registerButton.Enabled = false;
            _registerButton.Text = "Registering…";
            _registerError.Text = string.Empty;
            try
            {
                await _account.RegisterDeviceAsync(name, _registerApproval.Checked);
                Log("This PC was registered to " + _account.Account.Email + ".");
                RenderAccount();
                _host.Start();
                await RefreshDevicesAsync(true);
                UpdateAll();
            }
            catch (RelayApiException error)
            {
                _registerError.Text = error.Message;
            }
            catch (Exception error)
            {
                _registerError.Text = error.Message;
            }
            finally
            {
                _registerButton.Enabled = true;
                _registerButton.Text = "Register this PC";
            }
        }

        private void SyncApprovalToggles(ToggleSwitch source)
        {
            if (_syncingApproval) return;
            _syncingApproval = true;
            _registerApproval.Checked = source.Checked;
            _approvalToggle.Checked = source.Checked;
            _syncingApproval = false;
        }

        private async Task SetApprovalAsync(bool required)
        {
            bool previous = _account.Settings.RequireApproval;
            if (previous == required) return;
            _syncingApproval = true;
            _approvalToggle.Checked = required;
            _registerApproval.Checked = required;
            _syncingApproval = false;
            try
            {
                await _account.UpdateDeviceAsync(_account.Settings.DeviceName, required);
                Log(required ? "Approval is now required for every connection." : "Approval is off: your account can connect without a prompt.");
            }
            catch (Exception error)
            {
                _syncingApproval = true;
                _approvalToggle.Checked = previous;
                _registerApproval.Checked = previous;
                _syncingApproval = false;
                Log(error.Message);
            }
        }

        private async Task SignOutAsync()
        {
            if (MessageBox.Show(
                    this,
                    "Sign out on this PC? Screen sharing stops and the device key is removed from this computer.",
                    "Sign out",
                    MessageBoxButtons.YesNo,
                    MessageBoxIcon.Question) != DialogResult.Yes)
            {
                return;
            }

            _refreshTimer.Stop();
            await _host.StopAsync();
            try
            {
                await _account.LogoutAsync();
            }
            catch
            {
                // local sign-out already completed
            }
            _loggedOut = true;
            _reallyExit = true;
            if (_tray != null) _tray.Visible = false;
            Close();
        }

        private async Task RemoveDeviceAsync()
        {
            if (!_account.HasDevice) return;
            if (MessageBox.Show(
                    this,
                    "Remove this PC from your account? You can register it again later.",
                    "Remove this PC",
                    MessageBoxButtons.YesNo,
                    MessageBoxIcon.Warning) != DialogResult.Yes)
            {
                return;
            }
            try
            {
                await _host.StopAsync();
                await _account.UnlinkDeviceAsync();
                Log("This PC was removed from your account.");
                UpdateAll();
            }
            catch (Exception error)
            {
                Log(error.Message);
            }
        }

        private void Log(string message)
        {
            if (string.IsNullOrEmpty(message)) return;
            if (InvokeRequired)
            {
                BeginInvoke(new Action<string>(Log), message);
                return;
            }
            AppDiagnostics.Write(message);
            _log.Items.Add(DateTime.Now.ToString("HH:mm") + "   " + message);
            while (_log.Items.Count > 80) _log.Items.RemoveAt(0);
            _log.TopIndex = Math.Max(0, _log.Items.Count - 1);
        }

        private static string FormatBitrate(double kbps)
        {
            if (kbps >= 1000) return (kbps / 1000.0).ToString("0.0") + " Mbps";
            return Math.Round(kbps) + " kbps";
        }

        /* ------------------------------------------------------------------ */
        /* Host events                                                        */
        /* ------------------------------------------------------------------ */

        private void OnHostStatus(object sender, StatusEventArgs args)
        {
            if (InvokeRequired)
            {
                BeginInvoke(new Action<object, StatusEventArgs>(OnHostStatus), sender, args);
                return;
            }
            _hostOnline = args.Online;
            _hostStatus = args.Text;
            AppDiagnostics.Write("Host: " + args.Text + (args.Online ? " (online)" : string.Empty));
            UpdateStatusUi();
            UpdateHeaderPill();
        }

        private async void OnApprovalRequested(object sender, PendingSessionRequest request)
        {
            if (InvokeRequired)
            {
                BeginInvoke(new Action<object, PendingSessionRequest>(OnApprovalRequested), sender, request);
                return;
            }

            if (WindowState == FormWindowState.Minimized || !Visible) ShowFromTray();
            Activate();
            Log("Connection request from " + (string.IsNullOrEmpty(request.ClientName) ? "a remote device" : request.ClientName) + ".");

            if (_tray != null && _tray.Visible)
            {
                _tray.ShowBalloonTip(
                    4000,
                    "Connection request",
                    (string.IsNullOrEmpty(request.ClientName) ? "A remote device" : request.ClientName) + " wants to connect.",
                    ToolTipIcon.Info
                );
            }

            bool allowed;
            string reason;
            using (var dialog = new ApprovalDialog(request, string.IsNullOrEmpty(_account.Settings.DeviceName) ? Environment.MachineName : _account.Settings.DeviceName))
            {
                DialogResult result = dialog.ShowDialog(this);
                allowed = result == DialogResult.OK;
                reason = dialog.TimedOut
                    ? "No response at the PC"
                    : allowed ? "Approved at the PC" : "Denied at the PC";
            }

            try
            {
                await _host.RespondAsync(allowed, reason);
                Log(allowed ? "Connection approved." : "Connection denied.");
            }
            catch (Exception error)
            {
                Log(error.Message);
            }
        }

        private void OnSessionStarted(object sender, HostedSessionInfo session)
        {
            if (InvokeRequired)
            {
                BeginInvoke(new Action<object, HostedSessionInfo>(OnSessionStarted), sender, session);
                return;
            }
            Log((string.IsNullOrEmpty(session.ClientName) ? "A remote device" : session.ClientName) + " connected.");
            UpdateStatusUi();
            UpdateSessionUi();
            var refresh = RefreshDevicesAsync(true);
            refresh.ContinueWith(delegate { }, TaskScheduler.Default);
        }

        private void OnSessionEnded(object sender, SessionEventArgs args)
        {
            if (InvokeRequired)
            {
                BeginInvoke(new Action<object, SessionEventArgs>(OnSessionEnded), sender, args);
                return;
            }
            if (args != null && args.Session != null && !string.IsNullOrEmpty(args.Session.ClientName))
            {
                Log("Session ended: " + args.Session.ClientName + ".");
            }
            else if (args != null && !string.IsNullOrEmpty(args.Reason))
            {
                Log("Session ended: " + args.Reason + ".");
            }
            UpdateStatusUi();
            UpdateSessionUi();
        }

        private void OnStatsChanged(object sender, HostStats stats)
        {
            if (InvokeRequired)
            {
                BeginInvoke(new Action<object, HostStats>(OnStatsChanged), sender, stats);
                return;
            }
            if (_host.CurrentSession == null || stats == null) return;
            _sessionStats.Text = string.Format(
                "Live · {0}×{1} · {2:0} fps · {3}",
                stats.Width,
                stats.Height,
                stats.Fps,
                FormatBitrate(stats.Kbps)
            );
        }

        private void OnNotice(object sender, string message)
        {
            Log(message);
        }

        /* ------------------------------------------------------------------ */
        /* Tray                                                               */
        /* ------------------------------------------------------------------ */

        private void BuildTray()
        {
            var menu = new ContextMenuStrip();
            var open = new ToolStripMenuItem("Open DeskLink");
            open.Click += delegate { ShowFromTray(); };
            var remove = new ToolStripMenuItem("Remove this PC from account");
            remove.Click += async delegate { await RemoveDeviceAsync(); };
            var exit = new ToolStripMenuItem("Exit");
            exit.Click += delegate
            {
                _reallyExit = true;
                Close();
            };
            menu.Items.Add(open);
            menu.Items.Add(remove);
            menu.Items.Add(new ToolStripSeparator());
            menu.Items.Add(exit);

            _tray = new NotifyIcon
            {
                Icon = SystemIcons.Application,
                Text = "DeskLink PC app",
                Visible = true,
                ContextMenuStrip = menu
            };
            _tray.DoubleClick += delegate { ShowFromTray(); };
        }

        private void ShowFromTray()
        {
            Show();
            WindowState = FormWindowState.Normal;
            Activate();
            BringToFront();
        }

        private void OnFormClosing(object sender, FormClosingEventArgs e)
        {
            if (_reallyExit || e.CloseReason != CloseReason.UserClosing) return;
            e.Cancel = true;
            Hide();
            if (!_trayHintShown && _tray != null && _tray.Visible)
            {
                _trayHintShown = true;
                _tray.ShowBalloonTip(3000, "DeskLink is still running", "Approvals keep working in the notification area.", ToolTipIcon.Info);
            }
        }

        private void OnFormClosed(object sender, FormClosedEventArgs e)
        {
            _refreshTimer.Stop();
            _refreshTimer.Dispose();
            DetachHostEvents();
            if (_tray != null)
            {
                _tray.Visible = false;
                _tray.Dispose();
                _tray = null;
            }
            if (!_loggedOut)
            {
                _host.Dispose();
            }
        }

        private void DetachHostEvents()
        {
            _host.StatusChanged -= OnHostStatus;
            _host.ApprovalRequested -= OnApprovalRequested;
            _host.SessionStarted -= OnSessionStarted;
            _host.SessionEnded -= OnSessionEnded;
            _host.StatsChanged -= OnStatsChanged;
            _host.Notice -= OnNotice;
        }
    }
}
