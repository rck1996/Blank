using System.IO;
using System.Net;
using System.Net.Http;
using System.Text.Json;

namespace Blank.Desktop;

internal sealed record ShieldPreferences(bool Enabled, string[] Exceptions);

internal sealed class AdShield
{
    private readonly string settings;
    private readonly string filterCache;
    private readonly Task<BundledRules> bundled = Task.Run(BundledRules.Load);
    private ShieldPreferences preferences = new(true, []);
    private HashSet<string> onlineDomains = [];
    private const string FilterSource = "https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/light-onlydomains.txt";
    private const int MaxFilterSize = 5 * 1024 * 1024;
    private static readonly HttpClient Filters = new(new HttpClientHandler { AllowAutoRedirect = false, AutomaticDecompression = DecompressionMethods.All })
        { Timeout = TimeSpan.FromSeconds(20) };

    private sealed record BundledRules(HashSet<string> Domains, Dictionary<string, List<string>> Paths, string CosmeticScript)
    {
        internal static BundledRules Load()
        {
            var domains = new HashSet<string>(StringComparer.Ordinal);
            var paths = new Dictionary<string, List<string>>(StringComparer.Ordinal);
            using var cosmetic = OpenAsset("Blank.AdSlots");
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
            return new(domains, paths, cosmetic.ReadToEnd());
        }
    }

    internal string CosmeticScript => bundled.Result.CosmeticScript;
    internal bool Enabled => preferences.Enabled;
    internal bool HadSettingsError { get; private set; }
    internal IReadOnlyList<string> Exceptions => preferences.Exceptions;
    /// <summary>When the public list in use was downloaded, or null while only the bundled rules are.</summary>
    internal DateTime? UpdatedAt { get; private set; }

    internal AdShield(string profile, bool privateBrowsing = false)
    {
        settings = Path.Combine(profile, "shield.json");
        filterCache = Path.Combine(profile, "shield-domains.txt");
        if (!privateBrowsing && File.Exists(settings))
        {
            try
            {
                var saved = JsonSerializer.Deserialize(File.ReadAllText(settings), ProfileJson.Default.ShieldPreferences);
                if (saved is not null) preferences = saved with { Exceptions = saved.Exceptions ?? [] };
            }
            catch (Exception ex) when (ex is JsonException or IOException or UnauthorizedAccessException)
            {
                HadSettingsError = true;
            }
        }
    }

    internal bool IsExcepted(string host) => preferences.Exceptions.Contains(NormalizeHost(host), StringComparer.Ordinal);
    internal bool Protects(string host) => Enabled && !IsExcepted(host);

    internal bool Blocks(Uri request, string pageHost)
    {
        if (!Protects(pageHost)) return false;
        var (domains, paths, _) = bundled.Result;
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
                    UpdatedAt = cache.LastWriteTimeUtc;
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
            UpdatedAt = DateTime.UtcNow;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or HttpRequestException or OperationCanceledException)
        {
            // Leave the bundled and last validated rules available.
        }
    }

    private static HashSet<string> ParseDomains(string text)
    {
        var parsed = new HashSet<string>(StringComparer.Ordinal);
        foreach (var line in text.AsSpan().EnumerateLines())
        {
            var domain = line.Trim();
            if (domain.Length is > 0 and <= 253 && IsDomain(domain)) parsed.Add(domain.ToString().ToLowerInvariant());
            if (parsed.Count == 200_000) break;
        }
        return parsed;
    }

    /// <summary>Two or more labels of letters, digits and hyphens, none of them starting with a hyphen.</summary>
    private static bool IsDomain(ReadOnlySpan<char> text)
    {
        bool dotted = false;
        char previous = '.';
        foreach (char current in text)
        {
            if (current is '.' or '-' ? previous == '.' : !char.IsAsciiLetterOrDigit(current)) return false;
            dotted |= current == '.';
            previous = current;
        }
        return dotted && previous != '.';
    }

    internal void SetException(string host, bool excepted)
    {
        string normalized = NormalizeHost(host);
        var exceptions = preferences.Exceptions.Where(value => value != normalized);
        Save(preferences with { Exceptions = excepted ? [.. exceptions, normalized] : [.. exceptions] });
    }

    private void Save(ShieldPreferences updated)
    {
        ProfileFiles.SaveText(settings, JsonSerializer.Serialize(updated, ProfileJson.Default.ShieldPreferences));
        preferences = updated;
        HadSettingsError = false;
    }

    private static string NormalizeHost(string host) => host.TrimEnd('.').ToLowerInvariant();
    private static StreamReader OpenAsset(string name) =>
        new(typeof(AdShield).Assembly.GetManifestResourceStream(name)!);
}
