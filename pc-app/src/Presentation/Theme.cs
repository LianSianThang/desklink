using System.Drawing;
using System.Drawing.Drawing2D;

namespace DeskLink.Presentation
{
    /// <summary>
    /// Visual tokens taken from design.md (drizzle.design.md): achromatic grays,
    /// system-ui type, 8px radii, hairline borders, cobalt reserved for links,
    /// light surfaces only.
    /// </summary>
    public static class Theme
    {
        public static readonly Color Page = ColorTranslator.FromHtml("#fafafa");
        public static readonly Color Surface = ColorTranslator.FromHtml("#ffffff");
        public static readonly Color Soft = ColorTranslator.FromHtml("#f5f5f5");
        public static readonly Color Ink = ColorTranslator.FromHtml("#222222");
        public static readonly Color Body = ColorTranslator.FromHtml("#444444");
        public static readonly Color Muted = ColorTranslator.FromHtml("#666666");
        public static readonly Color Faint = ColorTranslator.FromHtml("#999999");
        public static readonly Color Line = ColorTranslator.FromHtml("#e5e5e5");
        public static readonly Color LineStrong = ColorTranslator.FromHtml("#d4d4d4");
        public static readonly Color Link = ColorTranslator.FromHtml("#006be6");
        public static readonly Color Success = ColorTranslator.FromHtml("#1a7f37");
        public static readonly Color Danger = ColorTranslator.FromHtml("#b42318");
        public static readonly Color Warning = ColorTranslator.FromHtml("#8a5a00");
        public static readonly Color Primary = ColorTranslator.FromHtml("#222222");
        public static readonly Color PrimaryHover = ColorTranslator.FromHtml("#333333");

        public static Font Font(float size)
        {
            return new Font("Segoe UI", size, FontStyle.Regular, GraphicsUnit.Point);
        }

        public static Font Font(float size, FontStyle style)
        {
            return new Font("Segoe UI", size, style, GraphicsUnit.Point);
        }

        public static GraphicsPath Rounded(Rectangle bounds, int radius)
        {
            int diameter = radius * 2;
            var path = new GraphicsPath();
            if (bounds.Width <= 0 || bounds.Height <= 0)
            {
                path.AddRectangle(bounds);
                return path;
            }
            if (diameter > bounds.Width) diameter = bounds.Width;
            if (diameter > bounds.Height) diameter = bounds.Height;
            var arc = new Rectangle(bounds.Location, new Size(diameter, diameter));
            path.AddArc(arc, 180, 90);
            arc.X = bounds.Right - diameter;
            path.AddArc(arc, 270, 90);
            arc.Y = bounds.Bottom - diameter;
            path.AddArc(arc, 0, 90);
            arc.X = bounds.Left;
            path.AddArc(arc, 90, 90);
            path.CloseFigure();
            return path;
        }
    }
}
