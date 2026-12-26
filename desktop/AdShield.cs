using System.Text.Json;

namespace Blank.Desktop;

internal sealed record ShieldPreferences(bool Enabled, string[] Exceptions);

internal sealed class AdShield
{
    private readonly string settings;
    private readonly HashSet<string> domains = new(StringComparer.Ordinal);
    private readonly Dictionary<string, List<string>> paths = new(StringComparer.Ordinal);
    private ShieldPreferences preferences = new(true, []);
    internal string CosmeticScript { get; }
    internal bool Enabled => preferences.Enabled;
    internal bool HadSettingsError { get; private set; }

    internal AdShield(string profile)
    {
        settings = Path.Combine(profile, "shield.json");
        if (File.Exists(settings))
        {
            try
            {
                var saved = JsonSerializer.Deserialize<ShieldPreferences>(File.ReadAllText(settings));
                if (saved is not null) preferences = saved with { Exceptions = saved.Exceptions ?? [] };
            }
            catch (Exception ex) when (ex is JsonException or IOException or UnauthorizedAccessException)
            {
                HadSettingsError = true;
            }
        }
        using (var cosmetic = OpenAsset("Blank.AdSlots")) CosmeticScript = cosmetic.ReadToEnd();
        using var reader = OpenAsset("Blank.Blocklist");
        while (reader.ReadLine() is { } line)
        {
            string rule = line.Trim();
            if (rule.Length == 0 || rule.StartsWith('#')) continue;
            int slash = rule.IndexOf('/');
            if (slash < 0)
            {
                domains.Add(NormalizeHost(rule));
                continue;
            }
            string host = NormalizeHost(rule[..slash]);
            if (!paths.TryGetValue(host, out var endpoints)) paths[host] = endpoints = [];
            endpoints.Add(rule[slash..].TrimEnd('/'));
        }
    }

    internal bool IsExcepted(string host) => preferences.Exceptions.Contains(NormalizeHost(host), StringComparer.Ordinal);
    internal bool Protects(string host) => Enabled && !IsExcepted(host);

    internal bool Blocks(Uri request, string pageHost)
    {
        if (!Protects(pageHost)) return false;
        string page = NormalizeHost(pageHost);
        string candidate = NormalizeHost(request.IdnHost);
        while (candidate.Contains('.'))
        {
            if (paths.TryGetValue(candidate, out var endpoints) && endpoints.Any(endpoint =>
                request.AbsolutePath == endpoint || request.AbsolutePath.StartsWith(endpoint + "/", StringComparison.Ordinal)))
                return true;
            if (domains.Contains(candidate) && page != candidate && !page.EndsWith("." + candidate, StringComparison.Ordinal))
                return true;
            candidate = candidate[(candidate.IndexOf('.') + 1)..];
        }
        return false;
    }

    internal void SetEnabled(bool enabled) => Save(preferences with { Enabled = enabled });

    internal void SetException(string host, bool excepted)
    {
        string normalized = NormalizeHost(host);
        var exceptions = preferences.Exceptions.Where(value => value != normalized);
        Save(preferences with { Exceptions = excepted ? [.. exceptions, normalized] : [.. exceptions] });
    }

    private void Save(ShieldPreferences updated)
    {
        ProfileFiles.SaveJson(settings, updated);
        preferences = updated;
        HadSettingsError = false;
    }

    private static string NormalizeHost(string host) => host.TrimEnd('.').ToLowerInvariant();
    private static StreamReader OpenAsset(string name) =>
        new(typeof(AdShield).Assembly.GetManifestResourceStream(name)!);
}
