using System.Text.RegularExpressions;

namespace Blank.Desktop;

/// <summary>
/// The element hiding half of blank.privacy, the same as Cosmetics.kt on Android: finds the EasyList rules that apply to a page.
/// Lists hold thousands of generic rules, so most are looked up by the class or id they need.
/// </summary>
internal sealed partial class Cosmetics
{
    private sealed record Generic(string Selector, string[] Except);

    private readonly Dictionary<string, List<Generic>> byToken = [];
    private readonly List<Generic> always = [];
    private readonly Dictionary<string, List<string>> byHost = [];
    private readonly Dictionary<string, HashSet<string>> exceptions = [];
    private readonly HashSet<string> removed = [], hideNothing = [], hideNoGeneric = [];

    internal Cosmetics(IEnumerable<string> lines)
    {
        foreach (string line in lines) Add(line.Trim());
    }

    private void Add(string line)
    {
        if (line.Length == 0 || line[0] is '!' or '[') return;
        if (line.StartsWith("@@", StringComparison.Ordinal)) { Allow(line); return; }
        int mark = line.IndexOf('#');
        if (mark < 0) return;
        bool exception = string.CompareOrdinal(line, mark, "#@#", 0, 3) == 0;
        if (!exception && string.CompareOrdinal(line, mark, "##", 0, 2) != 0) return;
        string selector = line[(mark + (exception ? 3 : 2))..].Trim();
        if (!Supported(selector)) return;
        var hosts = line[..mark].ToLowerInvariant().Split(',', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries);
        var included = hosts.Where(host => host[0] != '~').ToArray();
        if (exception)
        {
            if (included.Length == 0) removed.Add(selector);
            foreach (string host in included) Entry(exceptions, host).Add(selector);
            return;
        }
        var excluded = hosts.Where(host => host[0] == '~').Select(host => host[1..]).ToArray();
        if (included.Length > 0)
        {
            foreach (string host in included) Entry(byHost, host).Add(selector);
            foreach (string host in excluded) Entry(exceptions, host).Add(selector);
            return;
        }
        var rule = new Generic(selector, excluded);
        var token = LeadingToken().Match(selector);
        // "a, b" can match without the first token, so it cannot be looked up by it.
        if (!token.Success || selector.Contains(',')) always.Add(rule);
        else Entry(byToken, token.Value).Add(rule);
    }

    /// <summary>The generichide and elemhide options turn hiding off where it is known to break a site.</summary>
    private void Allow(string line)
    {
        var match = HideOption().Match(line);
        if (!match.Success) return;
        string host = match.Groups[1].Value.ToLowerInvariant();
        var options = match.Groups[2].Value.Split(',');
        if (options.Contains("elemhide") || options.Contains("ehide")) hideNothing.Add(host);
        else if (options.Contains("generichide") || options.Contains("ghide")) hideNoGeneric.Add(host);
    }

    /// <summary>Selectors to apply on every page of the host from the start.</summary>
    internal List<string> ForHost(string host)
    {
        var names = Parents(host);
        if (names.Any(hideNothing.Contains)) return [];
        var specific = names.SelectMany(name => byHost.TryGetValue(name, out var found) ? found : []);
        return Allowed(names.Any(hideNoGeneric.Contains) ? specific : specific.Concat(Applicable(always, names)), names);
    }

    /// <summary>Selectors needed by the classes (".name") and ids ("#name") found in a page.</summary>
    internal List<string> ForTokens(string host, IEnumerable<string> tokens)
    {
        var names = Parents(host);
        if (names.Any(name => hideNothing.Contains(name) || hideNoGeneric.Contains(name))) return [];
        return Allowed(tokens.SelectMany(token => byToken.TryGetValue(token, out var rules) ? Applicable(rules, names) : []), names);
    }

    private static IEnumerable<string> Applicable(List<Generic> rules, List<string> names) =>
        rules.Where(rule => rule.Except.Length == 0 || !names.Any(rule.Except.Contains)).Select(rule => rule.Selector);

    private List<string> Allowed(IEnumerable<string> selectors, List<string> names)
    {
        var local = names.Where(exceptions.ContainsKey).Select(name => exceptions[name]).ToList();
        return selectors.Where(selector => !removed.Contains(selector) && !local.Any(set => set.Contains(selector))).Distinct().ToList();
    }

    private static TValue Entry<TValue>(Dictionary<string, TValue> map, string key) where TValue : new()
    {
        if (!map.TryGetValue(key, out var value)) map[key] = value = new TValue();
        return value;
    }

    private static bool Supported(string selector) => selector.Length > 0 && selector[0] is not ('+' or '^') &&
        !selector.Contains('{') && !selector.Contains('}') && !Extended().IsMatch(selector);

    /// <summary>Whether a line of a downloaded list is of any use here. Everything else is not worth storing.</summary>
    internal static bool Relevant(string line)
    {
        if (line.Length == 0 || line[0] is '!' or '[') return false;
        if (line.StartsWith("@@", StringComparison.Ordinal)) return line.Contains("hide") && HideOption().IsMatch(line);
        return line.Contains("##") || line.Contains("#@#");
    }

    /// <summary>"a.b.com" is covered by rules for a.b.com, b.com and com.</summary>
    private static List<string> Parents(string host)
    {
        var names = new List<string>();
        for (string name = AdShield.NormalizeHost(host); name.Length > 0; name = name[(name.IndexOf('.') + 1)..])
        {
            names.Add(name);
            if (!name.Contains('.')) break;
        }
        return names;
    }

    [GeneratedRegex(@"^[.#][A-Za-z0-9_-]+(?![\\A-Za-z0-9_-])")]
    private static partial Regex LeadingToken();
    [GeneratedRegex(@"^@@\|\|([^/^*$]+)\^?\$(.+)$")]
    private static partial Regex HideOption();
    // Extensions to CSS that need a full filter engine, and script rules, are left out.
    [GeneratedRegex(@":-abp-|:has-text\(|:matches-|:xpath\(|:upward\(|:remove\(|:style\(|:contains\(|:min-text-length\(|:watch-attr\(|:others\(")]
    private static partial Regex Extended();
}
