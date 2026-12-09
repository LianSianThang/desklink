using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Runtime.InteropServices;
using System.Windows.Forms;
using DeskLink.Domain;

namespace DeskLink.Presentation
{
    public sealed class CardPanel : Panel
    {
        public int Radius = 8;
        public Color FillColor = Theme.Surface;
        public Color BorderColor = Theme.Line;

        public CardPanel()
        {
            SetStyle(
                ControlStyles.AllPaintingInWmPaint |
                ControlStyles.OptimizedDoubleBuffer |
                ControlStyles.UserPaint |
                ControlStyles.ResizeRedraw |
                ControlStyles.SupportsTransparentBackColor,
                true
            );
            BackColor = Color.Transparent;
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            var bounds = new Rectangle(0, 0, Width - 1, Height - 1);
            using (GraphicsPath path = Theme.Rounded(bounds, Radius))
            using (var fill = new SolidBrush(FillColor))
            using (var border = new Pen(BorderColor, 1f))
            {
                e.Graphics.FillPath(fill, path);
                e.Graphics.DrawPath(border, path);
            }
            base.OnPaint(e);
        }
    }

    public sealed class RoundedButton : Button
    {
        public int Radius = 8;
        public bool Primary = true;
        private bool _hover;
        private bool _pressed;

        public RoundedButton()
        {
            SetStyle(
                ControlStyles.AllPaintingInWmPaint |
                ControlStyles.OptimizedDoubleBuffer |
                ControlStyles.UserPaint |
                ControlStyles.ResizeRedraw |
                ControlStyles.SupportsTransparentBackColor,
                true
            );
            FlatStyle = FlatStyle.Flat;
            FlatAppearance.BorderSize = 0;
            BackColor = Color.Transparent;
            Cursor = Cursors.Hand;
            Font = Theme.Font(9.5f, FontStyle.Bold);
            Size = new Size(140, 40);
            TabStop = true;
        }

        protected override void OnMouseEnter(EventArgs e)
        {
            _hover = true;
            Invalidate();
            base.OnMouseEnter(e);
        }

        protected override void OnMouseLeave(EventArgs e)
        {
            _hover = false;
            _pressed = false;
            Invalidate();
            base.OnMouseLeave(e);
        }

        protected override void OnMouseDown(MouseEventArgs e)
        {
            _pressed = true;
            Invalidate();
            base.OnMouseDown(e);
        }

        protected override void OnMouseUp(MouseEventArgs e)
        {
            _pressed = false;
            Invalidate();
            base.OnMouseUp(e);
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            var bounds = new Rectangle(0, 0, Width - 1, Height - 1);
            Color fill;
            Color border;
            Color text;

            if (!Enabled)
            {
                fill = Theme.Soft;
                border = Theme.Line;
                text = Theme.Faint;
            }
            else if (Primary)
            {
                fill = _hover ? Theme.PrimaryHover : Theme.Primary;
                if (_pressed) fill = Theme.Ink;
                border = fill;
                text = Color.White;
            }
            else
            {
                fill = _hover ? Theme.Soft : Theme.Surface;
                border = _hover ? Theme.LineStrong : Theme.Line;
                text = Theme.Ink;
            }

            using (GraphicsPath path = Theme.Rounded(bounds, Radius))
            using (var brush = new SolidBrush(fill))
            using (var pen = new Pen(border, 1f))
            {
                e.Graphics.FillPath(brush, path);
                e.Graphics.DrawPath(pen, path);
            }

            TextRenderer.DrawText(
                e.Graphics,
                Text,
                Font,
                bounds,
                text,
                TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.EndEllipsis
            );

            if (Focused && ShowFocusCues)
            {
                var focus = new Rectangle(3, 3, Width - 7, Height - 7);
                using (GraphicsPath path = Theme.Rounded(focus, Math.Max(2, Radius - 2)))
                using (var pen = new Pen(Primary ? Color.FromArgb(120, 255, 255, 255) : Theme.LineStrong, 1f))
                {
                    pen.DashStyle = DashStyle.Dot;
                    e.Graphics.DrawPath(pen, path);
                }
            }
        }
    }

    public sealed class ToggleSwitch : CheckBox
    {
        public ToggleSwitch()
        {
            SetStyle(
                ControlStyles.AllPaintingInWmPaint |
                ControlStyles.OptimizedDoubleBuffer |
                ControlStyles.UserPaint |
                ControlStyles.ResizeRedraw |
                ControlStyles.SupportsTransparentBackColor,
                true
            );
            AutoSize = false;
            Size = new Size(42, 24);
            Cursor = Cursors.Hand;
            BackColor = Color.Transparent;
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            var track = new Rectangle(0, 1, Width - 1, Height - 3);
            using (GraphicsPath path = Theme.Rounded(track, track.Height / 2))
            using (var brush = new SolidBrush(Checked ? Theme.Primary : Theme.LineStrong))
            {
                e.Graphics.FillPath(brush, path);
            }

            int knobSize = Height - 8;
            int knobX = Checked ? Width - knobSize - 4 : 4;
            using (var brush = new SolidBrush(Color.White))
            {
                e.Graphics.FillEllipse(brush, knobX, 4, knobSize, knobSize);
            }

            if (Focused && ShowFocusCues)
            {
                using (var pen = new Pen(Theme.Link, 1f))
                {
                    pen.DashStyle = DashStyle.Dot;
                    e.Graphics.DrawRectangle(pen, 0, 0, Width - 1, Height - 1);
                }
            }
        }
    }

    public sealed class FieldInput : Panel
    {
        private const int EM_SETCUEBANNER = 0x1501;
        private readonly TextBox _box;
        private string _placeholder = string.Empty;
        private bool _focused;

        [DllImport("user32.dll", CharSet = CharSet.Unicode)]
        private static extern IntPtr SendMessage(IntPtr hWnd, int msg, IntPtr wParam, string lParam);

        public TextBox Box { get { return _box; } }

        public override string Text
        {
            get { return _box.Text; }
            set { _box.Text = value ?? string.Empty; }
        }

        public string Placeholder
        {
            get { return _placeholder; }
            set
            {
                _placeholder = value ?? string.Empty;
                ApplyCue();
            }
        }

        public bool UseSystemPasswordChar
        {
            get { return _box.UseSystemPasswordChar; }
            set { _box.UseSystemPasswordChar = value; }
        }

        public FieldInput()
        {
            SetStyle(
                ControlStyles.AllPaintingInWmPaint |
                ControlStyles.OptimizedDoubleBuffer |
                ControlStyles.UserPaint |
                ControlStyles.ResizeRedraw |
                ControlStyles.SupportsTransparentBackColor,
                true
            );
            Height = 42;
            BackColor = Color.Transparent;
            Cursor = Cursors.IBeam;

            _box = new TextBox
            {
                BorderStyle = BorderStyle.None,
                Font = Theme.Font(10f),
                BackColor = Theme.Surface,
                ForeColor = Theme.Ink,
                AutoSize = false,
                Height = 22
            };
            _box.GotFocus += delegate { _focused = true; Invalidate(); };
            _box.LostFocus += delegate { _focused = false; Invalidate(); };
            _box.TextChanged += delegate { OnTextChanged(EventArgs.Empty); };
            Controls.Add(_box);
            Click += delegate { _box.Focus(); };
        }

        protected override void OnResize(EventArgs e)
        {
            base.OnResize(e);
            if (_box == null) return;
            int top = Math.Max(0, (Height - _box.Height) / 2);
            _box.SetBounds(12, top, Math.Max(10, Width - 24), _box.Height);
        }

        protected override void OnHandleCreated(EventArgs e)
        {
            base.OnHandleCreated(e);
            ApplyCue();
        }

        private void ApplyCue()
        {
            if (_box != null && _box.IsHandleCreated)
            {
                SendMessage(_box.Handle, EM_SETCUEBANNER, new IntPtr(1), _placeholder);
            }
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            var bounds = new Rectangle(0, 0, Width - 1, Height - 1);
            using (GraphicsPath path = Theme.Rounded(bounds, 8))
            using (var fill = new SolidBrush(Theme.Surface))
            using (var pen = new Pen(_focused ? Theme.Ink : Theme.Line, 1f))
            {
                e.Graphics.FillPath(fill, path);
                e.Graphics.DrawPath(pen, path);
            }
            base.OnPaint(e);
        }
    }

    public sealed class StatusPill : Control
    {
        public string Caption = "Offline";
        public Color DotColor = Theme.Faint;
        public bool ShowDot = true;

        public StatusPill()
        {
            SetStyle(
                ControlStyles.AllPaintingInWmPaint |
                ControlStyles.OptimizedDoubleBuffer |
                ControlStyles.UserPaint |
                ControlStyles.ResizeRedraw |
                ControlStyles.SupportsTransparentBackColor,
                true
            );
            BackColor = Color.Transparent;
            Font = Theme.Font(8.5f, FontStyle.Bold);
            Size = new Size(96, 26);
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            var bounds = new Rectangle(0, 0, Width - 1, Height - 1);
            using (GraphicsPath path = Theme.Rounded(bounds, Height / 2))
            using (var brush = new SolidBrush(Theme.Soft))
            {
                e.Graphics.FillPath(brush, path);
            }
            int left = 11;
            if (ShowDot)
            {
                using (var brush = new SolidBrush(DotColor))
                {
                    e.Graphics.FillEllipse(brush, left, Height / 2 - 3, 6, 6);
                }
                left += 12;
            }
            TextRenderer.DrawText(
                e.Graphics,
                Caption,
                Font,
                new Rectangle(left, 0, Width - left - 7, Height),
                Theme.Body,
                TextFormatFlags.VerticalCenter | TextFormatFlags.EndEllipsis
            );
        }
    }

    public sealed class LogoMark : Control
    {
        public LogoMark()
        {
            SetStyle(
                ControlStyles.AllPaintingInWmPaint |
                ControlStyles.OptimizedDoubleBuffer |
                ControlStyles.UserPaint |
                ControlStyles.ResizeRedraw |
                ControlStyles.SupportsTransparentBackColor,
                true
            );
            BackColor = Color.Transparent;
            Size = new Size(30, 30);
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            var bounds = new Rectangle(0, 0, Width - 1, Height - 1);
            using (GraphicsPath path = Theme.Rounded(bounds, 7))
            using (var brush = new SolidBrush(Theme.Primary))
            {
                e.Graphics.FillPath(brush, path);
            }
            using (var pen = new Pen(Color.White, 1.6f))
            {
                e.Graphics.DrawRectangle(pen, 7, 8, Width - 15, 10);
                e.Graphics.DrawLine(pen, 11, Height - 8, Width - 11, Height - 8);
                e.Graphics.DrawLine(pen, Width / 2, 18, Width / 2, Height - 8);
            }
        }
    }

    public sealed class AvatarCircle : Control
    {
        private string _initial = "?";

        public string Initial
        {
            get { return _initial; }
            set
            {
                _initial = string.IsNullOrEmpty(value) ? "?" : value.Substring(0, 1).ToUpperInvariant();
                Invalidate();
            }
        }

        public AvatarCircle()
        {
            SetStyle(
                ControlStyles.AllPaintingInWmPaint |
                ControlStyles.OptimizedDoubleBuffer |
                ControlStyles.UserPaint |
                ControlStyles.ResizeRedraw |
                ControlStyles.SupportsTransparentBackColor,
                true
            );
            BackColor = Color.Transparent;
            Size = new Size(34, 34);
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            var bounds = new Rectangle(0, 0, Width - 1, Height - 1);
            using (var brush = new SolidBrush(Theme.Page))
            {
                e.Graphics.FillEllipse(brush, bounds);
            }
            using (var pen = new Pen(Theme.Line, 1f))
            {
                e.Graphics.DrawEllipse(pen, bounds);
            }
            TextRenderer.DrawText(
                e.Graphics,
                _initial,
                Theme.Font(10f, FontStyle.Bold),
                bounds,
                Theme.Ink,
                TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter
            );
        }
    }

    public sealed class Hairline : Panel
    {
        public Hairline()
        {
            Height = 1;
            BackColor = Theme.Line;
        }
    }

    public sealed class DeviceRow : Control
    {
        private bool _hover;
        private bool _selected;
        private Device _device;

        public Device Device
        {
            get { return _device; }
            set
            {
                _device = value;
                Invalidate();
            }
        }

        public bool Selected
        {
            get { return _selected; }
            set
            {
                _selected = value;
                Invalidate();
            }
        }

        public event EventHandler Activated;

        public DeviceRow()
        {
            SetStyle(
                ControlStyles.AllPaintingInWmPaint |
                ControlStyles.OptimizedDoubleBuffer |
                ControlStyles.UserPaint |
                ControlStyles.ResizeRedraw |
                ControlStyles.SupportsTransparentBackColor,
                true
            );
            BackColor = Color.Transparent;
            Cursor = Cursors.Hand;
            Size = new Size(224, 56);
        }

        protected override void OnMouseEnter(EventArgs e)
        {
            _hover = true;
            Invalidate();
            base.OnMouseEnter(e);
        }

        protected override void OnMouseLeave(EventArgs e)
        {
            _hover = false;
            Invalidate();
            base.OnMouseLeave(e);
        }

        protected override void OnClick(EventArgs e)
        {
            if (Activated != null) Activated(this, EventArgs.Empty);
            base.OnClick(e);
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            e.Graphics.SmoothingMode = SmoothingMode.AntiAlias;
            var bounds = new Rectangle(0, 0, Width - 1, Height - 1);
            if (_selected || _hover)
            {
                using (GraphicsPath path = Theme.Rounded(bounds, 8))
                using (var brush = new SolidBrush(_selected ? Theme.Surface : Theme.Soft))
                using (var pen = new Pen(_selected ? Theme.LineStrong : Theme.Line, 1f))
                {
                    e.Graphics.FillPath(brush, path);
                    e.Graphics.DrawPath(pen, path);
                }
            }

            string name = _device != null && !string.IsNullOrEmpty(_device.Name) ? _device.Name : "DeskLink PC";
            TextRenderer.DrawText(
                e.Graphics,
                name,
                Theme.Font(9.5f, FontStyle.Bold),
                new Rectangle(12, 8, Width - 24, 20),
                Theme.Ink,
                TextFormatFlags.Left | TextFormatFlags.EndEllipsis
            );

            bool online = _device != null && _device.Online;
            using (var brush = new SolidBrush(online ? Theme.Success : Theme.Faint))
            {
                e.Graphics.FillEllipse(brush, 13, 36, 6, 6);
            }
            string detail = online ? "Online" : "Offline";
            if (_device != null && !string.IsNullOrEmpty(_device.Hostname)) detail += " · " + _device.Hostname;
            TextRenderer.DrawText(
                e.Graphics,
                detail,
                Theme.Font(8.5f),
                new Rectangle(25, 29, Width - 37, 18),
                Theme.Muted,
                TextFormatFlags.Left | TextFormatFlags.EndEllipsis
            );
        }
    }
}
