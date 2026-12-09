using System;
using System.Diagnostics;
using System.Drawing;
using System.Threading.Tasks;
using System.Windows.Forms;
using DeskLink.Application;
using DeskLink.Domain;

namespace DeskLink.Presentation
{
    public sealed class LoginForm : Form
    {
        private readonly AccountService _account;
        private readonly IPlatformActions _platform;
        private readonly CardPanel _card;
        private readonly Label _title;
        private readonly Label _subtitle;
        private readonly RoundedButton _signInTab;
        private readonly RoundedButton _registerTab;
        private readonly Label _nameLabel;
        private readonly FieldInput _name;
        private readonly Label _emailLabel;
        private readonly FieldInput _email;
        private readonly Label _passwordLabel;
        private readonly FieldInput _password;
        private readonly Label _error;
        private readonly RoundedButton _submit;
        private readonly Label _serverLabel;
        private readonly FieldInput _server;
        private readonly LinkLabel _docs;
        private string _mode = "login";
        private bool _busy;

        public LoginForm(AccountService account, IPlatformActions platform, string startupError)
        {
            _account = account;
            _platform = platform;

            Text = "DeskLink · PC app";
            ClientSize = new Size(480, 750);
            StartPosition = FormStartPosition.CenterScreen;
            FormBorderStyle = FormBorderStyle.FixedDialog;
            MaximizeBox = false;
            MinimizeBox = false;
            BackColor = Theme.Page;
            ForeColor = Theme.Ink;
            Font = Theme.Font(9f);
            AutoScaleMode = AutoScaleMode.Font;
            DoubleBuffered = true;

            var logo = new LogoMark { Location = new Point(32, 28) };
            Controls.Add(logo);

            var wordmark = new Label
            {
                Text = "DeskLink",
                Font = Theme.Font(13f, FontStyle.Bold),
                ForeColor = Theme.Ink,
                AutoSize = true,
                Location = new Point(72, 30),
                BackColor = Color.Transparent
            };
            Controls.Add(wordmark);

            var product = new Label
            {
                Text = "PC app",
                Font = Theme.Font(8.5f, FontStyle.Bold),
                ForeColor = Theme.Muted,
                AutoSize = true,
                Location = new Point(72, 51),
                BackColor = Color.Transparent
            };
            Controls.Add(product);

            _card = new CardPanel
            {
                Location = new Point(32, 96),
                Size = new Size(416, 610),
                Radius = 8
            };
            Controls.Add(_card);

            _title = new Label
            {
                Text = "Sign in to your PCs",
                Font = Theme.Font(19f, FontStyle.Bold),
                ForeColor = Theme.Ink,
                AutoSize = true,
                Location = new Point(28, 26),
                BackColor = Color.Transparent
            };
            _card.Controls.Add(_title);

            _subtitle = new Label
            {
                Text = "Use the same account as the DeskLink phone app.",
                Font = Theme.Font(9f),
                ForeColor = Theme.Muted,
                AutoSize = false,
                Size = new Size(352, 34),
                Location = new Point(28, 60),
                BackColor = Color.Transparent
            };
            _card.Controls.Add(_subtitle);

            _signInTab = new RoundedButton
            {
                Text = "Sign in",
                Primary = true,
                Location = new Point(28, 104),
                Size = new Size(172, 38),
                Radius = 8
            };
            _signInTab.Click += delegate { SetMode("login"); };
            _card.Controls.Add(_signInTab);

            _registerTab = new RoundedButton
            {
                Text = "Create account",
                Primary = false,
                Location = new Point(208, 104),
                Size = new Size(172, 38),
                Radius = 8
            };
            _registerTab.Click += delegate { SetMode("register"); };
            _card.Controls.Add(_registerTab);

            _nameLabel = MakeLabel("Your name", 150);
            _card.Controls.Add(_nameLabel);
            _name = new FieldInput
            {
                Location = new Point(28, 170),
                Size = new Size(352, 42),
                Placeholder = "Optional"
            };
            _card.Controls.Add(_name);

            _emailLabel = MakeLabel("Email", 150);
            _card.Controls.Add(_emailLabel);
            _email = new FieldInput
            {
                Location = new Point(28, 170),
                Size = new Size(352, 42),
                Placeholder = "you@example.com"
            };
            _card.Controls.Add(_email);

            _passwordLabel = MakeLabel("Password", 224);
            _card.Controls.Add(_passwordLabel);
            _password = new FieldInput
            {
                Location = new Point(28, 244),
                Size = new Size(352, 42),
                Placeholder = "At least 8 characters",
                UseSystemPasswordChar = true
            };
            _card.Controls.Add(_password);

            _error = new Label
            {
                ForeColor = Theme.Danger,
                Font = Theme.Font(8.5f),
                AutoSize = false,
                Size = new Size(352, 34),
                Location = new Point(28, 300),
                BackColor = Color.Transparent
            };
            _card.Controls.Add(_error);

            _submit = new RoundedButton
            {
                Text = "Sign in",
                Primary = true,
                Location = new Point(28, 338),
                Size = new Size(352, 42),
                Radius = 8
            };
            _submit.Click += async delegate { await SubmitAsync(); };
            _card.Controls.Add(_submit);

            var rule = new Hairline
            {
                Location = new Point(28, 404),
                Size = new Size(352, 1)
            };
            _card.Controls.Add(rule);

            _serverLabel = new Label
            {
                Text = "Relay server",
                Font = Theme.Font(8.5f, FontStyle.Bold),
                ForeColor = Theme.Muted,
                AutoSize = true,
                Location = new Point(28, 420),
                BackColor = Color.Transparent
            };
            _card.Controls.Add(_serverLabel);

            _server = new FieldInput
            {
                Location = new Point(28, 442),
                Size = new Size(352, 42),
                Placeholder = "http://your-vps:8080"
            };
            _server.Text = account.Settings.ServerUrl;
            _card.Controls.Add(_server);

            _docs = new LinkLabel
            {
                Text = "Open the API docs",
                Font = Theme.Font(8.5f),
                LinkColor = Theme.Link,
                ActiveLinkColor = Theme.Link,
                VisitedLinkColor = Theme.Link,
                AutoSize = true,
                Location = new Point(28, 500),
                BackColor = Color.Transparent
            };
            _docs.LinkClicked += delegate
            {
                try
                {
                    _platform.OpenUrl(RelayUrl.Normalize(_server.Text) + "/docs");
                }
                catch
                {
                    // ignore invalid URL until the user fixes it
                }
            };
            _card.Controls.Add(_docs);

            var footnote = new Label
            {
                Text = "Only devices registered to your account are visible to you.",
                Font = Theme.Font(8f),
                ForeColor = Theme.Faint,
                AutoSize = false,
                Size = new Size(352, 34),
                Location = new Point(28, 540),
                BackColor = Color.Transparent
            };
            _card.Controls.Add(footnote);

            Label version = new Label
            {
                Text = "DeskLink PC app · v1.0.0",
                Font = Theme.Font(8f),
                ForeColor = Theme.Faint,
                AutoSize = true,
                Location = new Point(34, 714),
                BackColor = Color.Transparent
            };
            Controls.Add(version);

            AcceptButton = _submit;
            _email.Text = account.Settings.AccountEmail;

            if (!string.IsNullOrEmpty(account.Settings.AccountEmail))
            {
                _password.Box.Focus();
            }
            else
            {
                _email.Box.Focus();
            }

            if (!string.IsNullOrEmpty(startupError))
            {
                _error.Text = startupError;
            }

            SetMode("login");
        }

        private Label MakeLabel(string text, int top)
        {
            return new Label
            {
                Text = text,
                Font = Theme.Font(8.5f, FontStyle.Bold),
                ForeColor = Theme.Muted,
                AutoSize = true,
                Location = new Point(28, top),
                BackColor = Color.Transparent
            };
        }

        private void SetMode(string mode)
        {
            _mode = mode;
            bool register = mode == "register";
            _signInTab.Primary = !register;
            _registerTab.Primary = register;
            _signInTab.Invalidate();
            _registerTab.Invalidate();
            _title.Text = register ? "Create your account" : "Sign in to your PCs";
            _subtitle.Text = register
                ? "One account links this PC to your phone and tablet."
                : "Use the same account as the DeskLink phone app.";
            _submit.Text = register ? "Create account" : "Sign in";
            _nameLabel.Visible = register;
            _name.Visible = register;

            int top = 150;
            if (register)
            {
                _nameLabel.Top = top;
                _name.Top = top + 20;
                top += 74;
            }
            _emailLabel.Top = top;
            _email.Top = top + 20;
            top += 74;
            _passwordLabel.Top = top;
            _password.Top = top + 20;
            top += 74;
            _error.Top = top;
            _submit.Top = top + 38;
            _error.Text = string.Empty;
        }

        private async Task SubmitAsync()
        {
            if (_busy) return;
            string email = _email.Text.Trim().ToLowerInvariant();
            string password = _password.Text;
            string name = _name.Text.Trim();

            if (!email.Contains("@") || !email.Contains("."))
            {
                _error.Text = "Enter a valid email address.";
                return;
            }
            if (password.Length < 8)
            {
                _error.Text = "Use at least 8 characters for the password.";
                return;
            }

            SetBusy(true);
            _error.Text = string.Empty;
            try
            {
                if (_mode == "register")
                {
                    await _account.RegisterAsync(_server.Text, email, password, name);
                }
                else
                {
                    await _account.LoginAsync(_server.Text, email, password);
                }
                DialogResult = DialogResult.OK;
                Close();
            }
            catch (RelayApiException error)
            {
                _error.Text = error.Message;
            }
            catch (Exception error)
            {
                _error.Text = error.Message;
            }
            finally
            {
                SetBusy(false);
            }
        }

        private void SetBusy(bool busy)
        {
            _busy = busy;
            _submit.Enabled = !busy;
            _signInTab.Enabled = !busy;
            _registerTab.Enabled = !busy;
            _email.Box.ReadOnly = busy;
            _password.Box.ReadOnly = busy;
            _name.Box.ReadOnly = busy;
            _server.Box.ReadOnly = busy;
            _submit.Text = busy
                ? _mode == "register" ? "Creating account…" : "Signing in…"
                : _mode == "register" ? "Create account" : "Sign in";
        }
    }
}
