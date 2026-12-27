namespace Blank.Desktop;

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

    internal static Uri? Resolve(string input, Uri? searchEndpoint)
    {
        string text = input.Trim();
        if (text.Length == 0) return null;
        if (Destination(text) is { } address) return address;

        var search = new UriBuilder(searchEndpoint ?? new Uri("https://duckduckgo.com/"));
        string query = search.Query.TrimStart('?');
        search.Query = (query.Length == 0 ? "" : query + "&") + "q=" + Uri.EscapeDataString(text);
        return search.Uri;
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
