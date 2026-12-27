using System.Text.Json;
using System.Text.RegularExpressions;
using System.Net;

namespace Blank.Desktop;

internal sealed record ShieldPreferences(bool Enabled, string[] Exceptions);

internal sealed class AdShield
{
    private readonly string settings;
    private readonly string filterCache;
    private readonly HashSet<string> domains = new(StringComparer.Ordinal);
    private readonly Dictionary<string, List<string>> paths = new(StringComparer.Ordinal);
    private ShieldPreferences preferences = new(true, []);
    private HashSet<string> onlineDomains = [];
    private const string FilterSource = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/light-onlydomains.txt";
    private const int MaxFilterSize = 5 * 1024 * 1024;
    private static readonly Regex Domain = new(@"^[a-z0-9][a-z0-9-]*(\.[a-z0-9][a-z0-9-]*)+$", RegexOptions.NonBacktracking);
    private static readonly HttpClient Filters = new(new HttpClientHandler { AllowAutoRedirect = false, AutomaticDecompression = DecompressionMethods.All })
        { Timeout = TimeSpan.FromSeconds(20) };
    internal string CosmeticScript { get; }
    internal bool Enabled => preferences.Enabled;
    internal bool HadSettingsError { get; private set; }

    internal AdShield(string profile, bool privateBrowsing = false)
    {
        settings = Path.Combine(profile, "shield.json");
        filterCache = Path.Combine(profile, "shield-domains.txt");
        if (!privateBrowsing && File.Exists(settings))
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
            if ((domains.Contains(candidate) || Volatile.Read(ref onlineDomains).Contains(candidate)) &&
                page != candidate && !page.EndsWith("." + candidate, StringComparison.Ordinal))
                return true;
            candidate = candidate[(candidate.IndexOf('.') + 1)..];
        }
        return false;
    }

    internal void SetEnabled(bool enabled) => Save(preferences with { Enabled = enabled });

    internal async Task RefreshFiltersAsync(bool allowDownload = true)
    {
        try
        {
            var cache = new FileInfo(filterCache);
            if (cache.Exists && cache.Length is > 0 and <= MaxFilterSize)
            {
                var previous = ParseDomains(await File.ReadAllTextAsync(filterCache).ConfigureAwait(false));
                if (previous.Count >= 1000)
                {
                    Volatile.Write(ref onlineDomains, previous);
                    if (cache.LastWriteTimeUtc <= DateTime.UtcNow && DateTime.UtcNow - cache.LastWriteTimeUtc < TimeSpan.FromDays(3)) return;
                }
            }
            if (!allowDownload) return;
            using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(20));
            using var response = await Filters.GetAsync(FilterSource, HttpCompletionOption.ResponseHeadersRead, timeout.Token).ConfigureAwait(false);
            if (response.StatusCode != HttpStatusCode.OK) return;
            await using var body = await response.Content.ReadAsStreamAsync(timeout.Token).ConfigureAwait(false);
            using var bytes = new MemoryStream();
            var buffer = new byte[8192];
            int count;
            while ((count = await body.ReadAsync(buffer, timeout.Token).ConfigureAwait(false)) > 0)
            {
                if (bytes.Length + count > MaxFilterSize) return;
                bytes.Write(buffer, 0, count);
            }
            string source = System.Text.Encoding.UTF8.GetString(bytes.ToArray());
            var parsed = ParseDomains(source);
            if (parsed.Count < 1000) return;
            ProfileFiles.SaveText(filterCache, source);
            Volatile.Write(ref onlineDomains, parsed);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or HttpRequestException or OperationCanceledException)
        {
            // Leave the bundled and last validated rules available.
        }
    }

    private static HashSet<string> ParseDomains(string text) => text.Split('\n')
        .Select(line => line.Trim().ToLowerInvariant())
        .Where(line => line.Length <= 253 && Domain.IsMatch(line)).Take(200_000).ToHashSet(StringComparer.Ordinal);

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
