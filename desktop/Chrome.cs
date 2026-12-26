using System.Drawing.Drawing2D;

namespace Blank.Desktop;

internal static class Chrome
{
    internal static Color Cream => SystemInformation.HighContrast ? SystemColors.Window : Color.FromArgb(248, 247, 244);
    internal static Color Surface => SystemInformation.HighContrast ? SystemColors.Control : Color.FromArgb(238, 237, 232);
    internal static Color Ink => SystemInformation.HighContrast ? SystemColors.WindowText : Color.FromArgb(37, 37, 34);
    internal static Color Muted => SystemInformation.HighContrast ? SystemColors.WindowText : Color.FromArgb(99, 97, 88);
    internal static Color Line => SystemInformation.HighContrast ? SystemColors.WindowText : Color.FromArgb(218, 215, 205);
    internal static Color Paper => SystemInformation.HighContrast ? SystemColors.Window : Color.FromArgb(255, 254, 250);
    internal static Color Orange => SystemInformation.HighContrast ? SystemColors.Highlight : Color.FromArgb(228, 93, 50);

    internal static void PaintRounded(Graphics graphics, Rectangle bounds, int radius, Color fill, Color outline)
    {
        if (bounds.Width <= radius * 2 || bounds.Height <= radius * 2) return;
        int diameter = radius * 2;
        using var path = new GraphicsPath();
        path.AddArc(bounds.Left, bounds.Top, diameter, diameter, 180, 90);
        path.AddArc(bounds.Right - diameter, bounds.Top, diameter, diameter, 270, 90);
        path.AddArc(bounds.Right - diameter, bounds.Bottom - diameter, diameter, diameter, 0, 90);
        path.AddArc(bounds.Left, bounds.Bottom - diameter, diameter, diameter, 90, 90);
        path.CloseFigure();
        using var brush = new SolidBrush(fill);
        using var pen = new Pen(outline);
        graphics.SmoothingMode = SmoothingMode.AntiAlias;
        graphics.FillPath(brush, path);
        graphics.DrawPath(pen, path);
    }
}

internal sealed class ChromeButton(bool primary) : Button
{
    private bool hovered;

    protected override void OnMouseEnter(EventArgs e)
    {
        base.OnMouseEnter(e);
        hovered = true;
        Invalidate();
    }

    protected override void OnMouseLeave(EventArgs e)
    {
        base.OnMouseLeave(e);
        hovered = false;
        Invalidate();
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        if (SystemInformation.HighContrast)
        {
            base.OnPaint(e);
            return;
        }

        var fill = Enabled && primary ? (hovered ? Chrome.Muted : Chrome.Ink)
            : Enabled && hovered ? Chrome.Surface : BackColor;
        var color = Enabled && primary ? Chrome.Paper : Enabled ? Chrome.Ink : SystemColors.GrayText;
        var outline = Focused && ShowFocusCues ? Chrome.Orange : fill;
        e.Graphics.Clear(BackColor);
        Chrome.PaintRounded(e.Graphics, Rectangle.Inflate(ClientRectangle, -1, -1), LogicalToDeviceUnits(8), fill, outline);
        TextRenderer.DrawText(e.Graphics, Text, Font, ClientRectangle, color,
            TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.SingleLine);
    }
}

internal sealed class AddressField : Panel
{
    private readonly TextBox input;

    internal AddressField(TextBox input)
    {
        this.input = input;
        SetStyle(ControlStyles.SupportsTransparentBackColor | ControlStyles.OptimizedDoubleBuffer, true);
        BackColor = Color.Transparent;
        input.BorderStyle = BorderStyle.None;
        input.BackColor = Chrome.Paper;
        input.ForeColor = Chrome.Ink;
        input.GotFocus += (_, _) => Invalidate();
        input.LostFocus += (_, _) => Invalidate();
        Controls.Add(input);
    }

    protected override void OnLayout(LayoutEventArgs e)
    {
        base.OnLayout(e);
        int padding = LogicalToDeviceUnits(13);
        input.SetBounds(padding, (Height - input.PreferredHeight) / 2, Math.Max(1, Width - padding * 2), input.PreferredHeight);
    }

    protected override void OnPaint(PaintEventArgs e)
    {
        base.OnPaint(e);
        Chrome.PaintRounded(e.Graphics, Rectangle.Inflate(ClientRectangle, -1, -1), LogicalToDeviceUnits(10),
            Chrome.Paper, input.Focused ? Chrome.Orange : Chrome.Line);
    }

    protected override void OnMouseDown(MouseEventArgs e)
    {
        base.OnMouseDown(e);
        if (e.Button == MouseButtons.Left) input.Focus();
    }
}
