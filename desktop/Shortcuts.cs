using System.Globalization;
using System.Text.Json;

namespace Blank.Desktop;

internal sealed record Shortcut(string Title, string Url)
{
    internal const int Limit = 7;
    internal const int TitleLimit = 32;

    internal static List<Shortcut> Load(string path)
    {
        if (File.Exists(path))
        {
            var saved = JsonSerializer.Deserialize<List<Shortcut?>>(File.ReadAllText(path)) ?? [];
            return saved.OfType<Shortcut>()
                .Where(item => !string.IsNullOrWhiteSpace(item.Title) &&
                    !string.IsNullOrWhiteSpace(item.Url) && Address.TryWebUri(item.Url, out _))
                .Take(Limit).ToList();
        }

        return
        [
            new("Google", "https://www.google.com/"),
            new("YouTube", "https://www.youtube.com/"),
            new("GitHub", "https://github.com/")
        ];
    }

    internal static void Save(string path, List<Shortcut> shortcuts)
        => ProfileFiles.SaveJson(path, shortcuts);
}

internal static class ProfileFiles
{
    internal static void SaveJson<T>(string path, T data) => SaveText(path, JsonSerializer.Serialize(data));

    internal static void SaveText(string path, string text)
    {
        string directory = Path.GetDirectoryName(path)!;
        Directory.CreateDirectory(directory);
        string pending = Path.Combine(directory, $".blank-{Guid.NewGuid():N}.tmp");
        try
        {
            File.WriteAllText(pending, text);
            File.Move(pending, path, overwrite: true);
        }
        finally
        {
            File.Delete(pending);
        }
    }
}

internal sealed class ShortcutTile : Button
{
    private readonly string glyph;
    private bool hovered;

    internal ShortcutTile(string title, bool add = false)
    {
        Text = title;
        AccessibleName = title;
        glyph = add ? "+" : StringInfo.GetNextTextElement(title).ToUpperInvariant();
        Dock = DockStyle.Fill;
        Margin = new Padding(2, 0, 2, 0);
        FlatStyle = FlatStyle.Flat;
        FlatAppearance.BorderSize = 0;
        BackColor = Chrome.Cream;
        Cursor = Cursors.Hand;
    }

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

        e.Graphics.Clear(BackColor);
        int size = LogicalToDeviceUnits(52);
        var tile = new Rectangle((Width - size) / 2, LogicalToDeviceUnits(4), size, size);
        var outline = Focused && ShowFocusCues ? Chrome.Orange : hovered ? Chrome.Line : Chrome.Surface;
        Chrome.PaintRounded(e.Graphics, tile, LogicalToDeviceUnits(15), Chrome.Surface, outline);
        using var glyphFont = new Font(Font.FontFamily, Font.Size + 6, FontStyle.Bold);
        const TextFormatFlags centered = TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter |
            TextFormatFlags.SingleLine | TextFormatFlags.NoPrefix;
        TextRenderer.DrawText(e.Graphics, glyph, glyphFont, tile, Chrome.Ink, centered);
        var label = Rectangle.FromLTRB(2, tile.Bottom + LogicalToDeviceUnits(3), Width - 2, Height);
        TextRenderer.DrawText(e.Graphics, Text, Font, label, Chrome.Muted, centered | TextFormatFlags.EndEllipsis);
    }
}
