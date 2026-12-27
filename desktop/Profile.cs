using System.IO;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace Blank.Desktop;

internal sealed record Shortcut(string Title, string Url)
{
    internal const int Limit = 12;
    internal const int TitleLimit = 32;

    internal static List<Shortcut> Load(string path)
    {
        if (File.Exists(path))
        {
            var saved = JsonSerializer.Deserialize(File.ReadAllText(path), ProfileJson.Default.ListShortcut) ?? [];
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

    internal static void Save(string path, List<Shortcut> shortcuts) =>
        ProfileFiles.SaveText(path, JsonSerializer.Serialize(shortcuts, ProfileJson.Default.ListShortcut));
}

/// <summary>Theme is "system", "light" or "dark", as on Android.</summary>
internal sealed record Settings(string Theme = "system", string Engine = "duckduckgo", long Blocked = 0, double Zoom = 1,
    double Width = 1180, double Height = 780, bool Maximized = false)
{
    internal static Settings Load(string path)
    {
        try
        {
            if (File.Exists(path))
                return JsonSerializer.Deserialize(File.ReadAllText(path), ProfileJson.Default.Settings) ?? new();
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or JsonException)
        {
            // Preferences are replaceable: start with the defaults.
        }
        return new();
    }

    internal void Save(string path) => ProfileFiles.SaveText(path, JsonSerializer.Serialize(this, ProfileJson.Default.Settings));
}

/// <summary>Generated at build time, so reading the profile does not need reflection on startup.</summary>
[JsonSerializable(typeof(List<Shortcut>))]
[JsonSerializable(typeof(Settings))]
[JsonSerializable(typeof(LibraryData))]
[JsonSerializable(typeof(ShieldPreferences))]
internal sealed partial class ProfileJson : JsonSerializerContext;

internal static class ProfileFiles
{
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
