namespace Blank.Desktop;

/// <summary>The engines offered in settings, the same as on Android. The first one is the default.</summary>
internal sealed record SearchEngine(string Id, string Label, string Prefix)
{
    internal static readonly SearchEngine[] All =
    [
        new("duckduckgo", "DuckDuckGo", "https://duckduckgo.com/?q="),
        new("brave", "Brave Search", "https://search.brave.com/search?q="),
        new("startpage", "Startpage", "https://www.startpage.com/sp/search?query="),
        new("ecosia", "Ecosia", "https://www.ecosia.org/search?q="),
        new("google", "Google", "https://www.google.com/search?q="),
        new("bing", "Bing", "https://www.bing.com/search?q=")
    ];

    internal static SearchEngine Of(string id) => All.FirstOrDefault(engine => engine.Id == id) ?? All[0];
}

internal static class Address
{
    internal static bool TryWebUri(string input, out Uri uri)
    {
        if (!input.Any(char.IsWhiteSpace) &&
            Uri.TryCreate(input, UriKind.Absolute, out var parsed) &&
            parsed.Scheme is "https" or "http" && parsed.Host.Length > 0 &&
            parsed.UserInfo.Length == 0)
        {
            uri = parsed;
            return true;
        }

        uri = null!;
        return false;
    }

    internal static bool TrySearchEndpoint(string input, out Uri endpoint)
    {
        return TryWebUri(input.Trim(), out endpoint) &&
            (endpoint.Scheme == "https" || endpoint.IsLoopback) &&
            endpoint.Fragment.Length == 0 &&
            !endpoint.Query.TrimStart('?').Split('&')
                .Any(parameter => Uri.UnescapeDataString(parameter.Split('=', 2)[0]) == "q");
    }

    internal static Uri? Resolve(string input, SearchEngine engine, Uri? blankSearch)
    {
        string text = input.Trim();
        return text.Length == 0 ? null : Destination(text) ?? Search(text, engine, blankSearch);
    }

    internal static Uri Search(string text, SearchEngine engine, Uri? blankSearch)
    {
        string query = Uri.EscapeDataString(text);
        if (blankSearch is null) return new Uri(engine.Prefix + query);
        var search = new UriBuilder(blankSearch);
        string existing = search.Query.TrimStart('?');
        search.Query = (existing.Length == 0 ? "" : existing + "&") + "q=" + query;
        return search.Uri;
    }

    /// <summary>What the address bar shows while it is not being edited.</summary>
    internal static string Display(Uri address)
    {
        string host = address.IdnHost.StartsWith("www.", StringComparison.Ordinal) ? address.IdnHost[4..] : address.IdnHost;
        return address.Scheme == "https" || address.IsLoopback ? host : "No seguro · " + host;
    }

    internal static Uri? Destination(string input)
    {
        string text = input.Trim();
        if (TryWebUri(text, out var explicitAddress)) return explicitAddress;

        return !text.Contains("://") && TryWebUri("https://" + text, out var address) &&
            (address.Host.Contains('.') || address.IsLoopback || address.HostNameType == UriHostNameType.IPv6)
            ? address : null;
    }
}
