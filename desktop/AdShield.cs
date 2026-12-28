using System.IO;
using System.Text.Json;

namespace Blank.Desktop;

internal sealed record ShieldPreferences(bool Enabled, string[] Exceptions, bool YouTubePremium = false);

/// <summary>Decides what blank.privacy blocks and hides: bundled rules, plus two public lists that stay up to date.</summary>
internal sealed class AdShield
{
    private readonly string? settings;
    private readonly Task<BundledRules> bundled = Task.Run(BundledRules.Load);
    private readonly PublicList domainList, hidingList;
    private ShieldPreferences preferences = new(true, []);
    private HashSet<string> onlineDomains = [];
    private Cosmetics? cosmetics;

    private sealed record BundledRules(HashSet<string> Domains, Dictionary<string, List<string>> Paths,
        string[] Hiding, Cosmetics Cosmetics, string HideScript, string YouTubeScript)
    {
        internal static BundledRules Load()
        {
            var domains = new HashSet<string>(StringComparer.Ordinal);
            var paths = new Dictionary<string, List<string>>(StringComparer.Ordinal);
            foreach (string line in Asset("Blank.Blocklist").Split('\n'))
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
            // On a computer, YouTube puts each ad inside a place of its grid, which has to go with it.
            string[] hiding = [.. Asset("Blank.Cosmetics").Split('\n'), "youtube.com##ytd-rich-item-renderer:has(ytd-ad-slot-renderer)"];
            return new(domains, paths, hiding, new Cosmetics(hiding), Asset("Blank.Hide").Trim(), Asset("Blank.YouTube").Trim());
        }

        private static string Asset(string name)
        {
            using var reader = new StreamReader(typeof(AdShield).Assembly.GetManifestResourceStream(name)!);
            return reader.ReadToEnd();
        }
    }

    internal bool Enabled => preferences.Enabled;
    internal bool HadSettingsError { get; private set; }
    internal IReadOnlyList<string> Exceptions => preferences.Exceptions;
    /// <summary>When the public lists in use were downloaded, or null while only the bundled rules are.</summary>
    internal DateTime? DomainsUpdatedAt => domainList.UpdatedAt;
    internal DateTime? HidingUpdatedAt => hidingList.UpdatedAt;

    /// <summary>Called with a page's selectors and blocked addresses. Returns the classes and ids that are new in it.</summary>
    internal string HideScript => bundled.Result.HideScript;
    internal Cosmetics Cosmetics => Volatile.Read(ref cosmetics) ?? bundled.Result.Cosmetics;

    /// <summary>Runs before the code of every page, and only does something on YouTube.</summary>
    internal string? YouTubeScript => !Enabled || YouTubePremium ? null :
        @"if (/(^|\.)youtube(-nocookie)?\.com$/.test(location.hostname)) " + bundled.Result.YouTubeScript +
        "(" + JsonSerializer.Serialize(preferences.Exceptions, ProfileJson.Default.StringArray) + ");";

    internal AdShield(string profile, bool privateBrowsing = false)
    {
        settings = privateBrowsing ? null : Path.Combine(profile, "shield.json");
        domainList = new("https://raw.githubusercontent.com/hagezi/dns-blocklists/main/wildcard/light-onlydomains.txt",
            Path.Combine(profile, "shield-domains.txt"), 3, line => line.Length <= 253 && IsDomain(line), 200_000,
            lines => Volatile.Write(ref onlineDomains, lines.Select(line => line.ToLowerInvariant()).ToHashSet(StringComparer.Ordinal)));
        // EasyList, by The EasyList authors (https://easylist.to), CC BY-SA 3.0 or later. Only its hiding rules are kept.
        hidingList = new("https://easylist.to/easylist/easylist.txt",
            Path.Combine(profile, "shield-hiding.txt"), 4, Cosmetics.Relevant, 100_000,
            lines => Volatile.Write(ref cosmetics, new Cosmetics(bundled.Result.Hiding.Concat(lines))));
        if (settings is null || !File.Exists(settings)) return;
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

    internal bool IsExcepted(string host) => preferences.Exceptions.Contains(NormalizeHost(host), StringComparer.Ordinal);
    internal bool Protects(string host) => Enabled && !IsExcepted(host) && !HasNoAds(host);

    /// <summary>Whether YouTube last showed a Premium account. It has no ads to remove, so blank. leaves its player alone.</summary>
    internal bool YouTubePremium => preferences.YouTubePremium;
    internal bool HasNoAds(string host) => YouTubePremium && IsYouTube(host);
    internal static bool IsYouTube(string host) => NormalizeHost(host) is var name && (name == "youtube.com" || name.EndsWith(".youtube.com", StringComparison.Ordinal));
    internal void SetYouTubePremium(bool premium) => Save(preferences with { YouTubePremium = premium });

    internal bool Blocks(Uri request, string pageHost)
    {
        if (!Protects(pageHost)) return false;
        var rules = bundled.Result;
        string page = NormalizeHost(pageHost);
        string candidate = NormalizeHost(request.IdnHost);
        while (candidate.Contains('.'))
        {
            if (rules.Paths.TryGetValue(candidate, out var endpoints) && endpoints.Any(endpoint =>
                request.AbsolutePath == endpoint || request.AbsolutePath.StartsWith(endpoint + "/", StringComparison.Ordinal)))
                return true;
            if ((rules.Domains.Contains(candidate) || Volatile.Read(ref onlineDomains).Contains(candidate)) &&
                page != candidate && !page.EndsWith("." + candidate, StringComparison.Ordinal))
                return true;
            candidate = candidate[(candidate.IndexOf('.') + 1)..];
        }
        return false;
    }

    internal async Task RefreshLists(bool allowDownload)
    {
        await Task.WhenAll(domainList.Refresh(allowDownload), hidingList.Refresh(allowDownload)).ConfigureAwait(false);
        // Reading the lists leaves several times their size behind, and an app that is waiting would keep it for hours.
        await Task.Run(() => GC.Collect(GC.MaxGeneration, GCCollectionMode.Aggressive, true, true)).ConfigureAwait(false);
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
        if (settings is not null) ProfileFiles.SaveText(settings, JsonSerializer.Serialize(updated, ProfileJson.Default.ShieldPreferences));
        preferences = updated;
        HadSettingsError = false;
    }

    /// <summary>Two or more labels of letters, digits and hyphens, none of them starting with a hyphen.</summary>
    private static bool IsDomain(string text)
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

    internal static string NormalizeHost(string host) => host.TrimEnd('.').ToLowerInvariant();
}
