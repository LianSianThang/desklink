using System;
using System.Drawing;
using System.Media;
using System.Windows.Forms;
using DeskLink.Domain;

namespace DeskLink.Presentation
{
    public sealed class ApprovalDialog : Form
    {
        private readonly Timer _timer;
        private readonly Label _countdown;
        private int _seconds = 50;

        public bool TimedOut { get; private set; }

        public ApprovalDialog(PendingSessionRequest request, string deviceName)
        {
            Text = "DeskLink · Connection request";
            ClientSize = new Size(440, 372);
            StartPosition = FormStartPosition.CenterParent;
            FormBorderStyle = FormBorderStyle.FixedDialog;
            MaximizeBox = false;
            MinimizeBox = false;
            ShowInTaskbar = true;
            TopMost = true;
            BackColor = Theme.Surface;
            ForeColor = Theme.Ink;
            Font = Theme.Font(9f);
            AutoScaleMode = AutoScaleMode.Font;

            var logo = new LogoMark { Location = new Point(24, 24) };
            Controls.Add(logo);

            var title = new Label
            {
                Text = "Connection request",
                Font = Theme.Font(16f, FontStyle.Bold),
                ForeColor = Theme.Ink,
                AutoSize = true,
                Location = new Point(64, 24),
                BackColor = Color.Transparent
            };
            Controls.Add(title);

            var subtitle = new Label
            {
                Text = deviceName + " · DeskLink",
                Font = Theme.Font(8.5f),
                ForeColor = Theme.Muted,
                AutoSize = true,
                Location = new Point(66, 50),
                BackColor = Color.Transparent
            };
            Controls.Add(subtitle);

            var card = new CardPanel
            {
                Location = new Point(24, 84),
                Size = new Size(392, 130),
                Radius = 8
            };
            Controls.Add(card);

            card.Controls.Add(Detail("Requester", 16, 14));
            card.Controls.Add(Value(
                string.IsNullOrEmpty(request.ClientName) ? "Remote device" : request.ClientName,
                16,
                34,
                true
            ));

            card.Controls.Add(Detail("Account", 16, 70));
            card.Controls.Add(Value(
                string.IsNullOrEmpty(request.ClientEmail) ? "Unknown account" : request.ClientEmail,
                16,
                90,
                false
            ));

            var when = new Label
            {
                Text = request.ReceivedAt.ToString("HH:mm:ss"),
                Font = Theme.Font(8.5f),
                ForeColor = Theme.Faint,
                AutoSize = true,
                Location = new Point(300, 14),
                BackColor = Color.Transparent
            };
            card.Controls.Add(when);

            var warning = new Label
            {
                Text = "Allow this connection only if you know this person. They will be able to see your screen and control the mouse and keyboard.",
                Font = Theme.Font(9f),
                ForeColor = Theme.Body,
                AutoSize = false,
                Size = new Size(392, 50),
                Location = new Point(24, 226),
                BackColor = Color.Transparent
            };
            Controls.Add(warning);

            _countdown = new Label
            {
                Text = "This request expires in 50 seconds.",
                Font = Theme.Font(8.5f),
                ForeColor = Theme.Muted,
                AutoSize = true,
                Location = new Point(24, 282),
                BackColor = Color.Transparent
            };
            Controls.Add(_countdown);

            var deny = new RoundedButton
            {
                Text = "Deny",
                Primary = false,
                DialogResult = DialogResult.Cancel,
                Location = new Point(24, 310),
                Size = new Size(190, 42),
                Radius = 8
            };
            Controls.Add(deny);

            var allow = new RoundedButton
            {
                Text = "Allow connection",
                Primary = true,
                DialogResult = DialogResult.OK,
                Location = new Point(226, 310),
                Size = new Size(190, 42),
                Radius = 8
            };
            Controls.Add(allow);

            CancelButton = deny;
            AcceptButton = allow;

            _timer = new Timer { Interval = 1000 };
            _timer.Tick += delegate
            {
                _seconds -= 1;
                if (_seconds <= 0)
                {
                    _timer.Stop();
                    TimedOut = true;
                    DialogResult = DialogResult.Cancel;
                    Close();
                    return;
                }
                _countdown.Text = "This request expires in " + _seconds + " second" + (_seconds == 1 ? "." : "s.");
            };
            _timer.Start();

            try
            {
                SystemSounds.Exclamation.Play();
            }
            catch
            {
                // ignore audio failures
            }
        }

        private static Label Detail(string text, int left, int top)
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

        private static Label Value(string text, int left, int top, bool strong)
        {
            return new Label
            {
                Text = text,
                Font = Theme.Font(strong ? 10f : 9f, strong ? FontStyle.Bold : FontStyle.Regular),
                ForeColor = strong ? Theme.Ink : Theme.Body,
                AutoSize = false,
                Size = new Size(360, 22),
                Location = new Point(left, top),
                BackColor = Color.Transparent
            };
        }

        protected override void OnFormClosed(FormClosedEventArgs e)
        {
            _timer.Stop();
            _timer.Dispose();
            base.OnFormClosed(e);
        }
    }
}
