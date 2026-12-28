using Microsoft.Web.WebView2.Core;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.Sockets;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace Blank.Desktop;

/// <summary>What widgets may read from the network: a few public services, or the sites that the person wrote in their settings.</summary>
internal static partial class WidgetNetwork
{
    /// <summary>The permission to read the sites in the widget's own settings.</summary>
    internal const string AnySite = "*";
    /// <summary>The unread mail of the session that is open in blank. Only the Gmail widget of the catalog can have it.</summary>
    internal const string Mail = "mail.google.com";
    private const int MaxBody = 4 * 1024 * 1024, MaxRedirects = 5;
    private static readonly HttpClient Client = CreateClient();
    private static readonly SemaphoreSlim Turns = new(4);
    private static readonly Dictionary<Uri, ImageSource> Pictures = [];

    private static readonly (string Host, Func<string, bool> Path)[] Services =
    [
        ("api.github.com", path => path.Split('/') is ["", "repos", { Length: > 0 }, { Length: > 0 }, "actions", "runs"]
            or ["", "repos", { Length: > 0 }, { Length: > 0 }, "pulls"]),
        ("www.youtube.com", path => path == "/feeds/videos.xml" || path.StartsWith("/@", StringComparison.Ordinal) && path.LastIndexOf('/') == 0),
        ("mindicador.cl", path => path == "/api" || ServiceCode().IsMatch(path)),
        ("api.open-meteo.com", path => path == "/v1/forecast"),
        ("en.wikipedia.org", path => path == "/w/api.php")
    ];

    private static HttpClient CreateClient()
    {
        var client = new HttpClient(new SocketsHttpHandler
        {
            AllowAutoRedirect = false, UseCookies = false, AutomaticDecompression = DecompressionMethods.All, ConnectCallback = Connect
        }) { Timeout = TimeSpan.FromSeconds(15) };
        client.DefaultRequestHeaders.UserAgent.ParseAdd("Mozilla/5.0 (compatible; blank-browser)");
        client.DefaultRequestHeaders.AcceptLanguage.ParseAdd("es, en;q=0.6");
        return client;
    }

    /// <summary>Checks the address that is really used, so a public name cannot lead to a machine on the person's network.</summary>
    private static async ValueTask<Stream> Connect(SocketsHttpConnectionContext context, CancellationToken stop)
    {
        var addresses = await Dns.GetHostAddressesAsync(context.DnsEndPoint.Host, stop);
        var allowed = addresses.Where(IsPublic).ToArray();
        if (allowed.Length == 0) throw new HttpRequestException("Dirección no autorizada");
        var socket = new Socket(SocketType.Stream, ProtocolType.Tcp) { NoDelay = true };
        try
        {
            await socket.ConnectAsync(allowed, context.DnsEndPoint.Port, stop);
            return new NetworkStream(socket, ownsSocket: true);
        }
        catch
        {
            socket.Dispose();
            throw;
        }
    }

    internal static bool IsPublic(IPAddress address)
    {
        if (address.IsIPv4MappedToIPv6) address = address.MapToIPv4();
        if (IPAddress.IsLoopback(address)) return false;
        byte[] part = address.GetAddressBytes();
        if (address.AddressFamily == AddressFamily.InterNetworkV6)
            return (part[0] & 0xe0) == 0x20;
        return part[0] is not (0 or 10 or 127 or >= 224) && !(part[0] == 172 && part[1] is >= 16 and < 32) && !(part[0] == 192 && part[1] == 168)
            && !(part[0] == 169 && part[1] == 254) && !(part[0] == 100 && part[1] is >= 64 and < 128) && !(part[0] == 198 && part[1] is (18 or 19));
    }

    /// <summary>Whether a widget with this permission may ask for the address. <paramref name="sites"/> are the hosts in its settings.</summary>
    internal static bool Allows(Uri uri, string permission, IReadOnlyCollection<string> sites)
    {
        if (uri is not { Scheme: "https", IsDefaultPort: true }) return false;
        if (permission == Mail) return uri.IdnHost == Mail && uri.Query.Length == 0 && MailFeed().IsMatch(uri.AbsolutePath);
        if (permission == AnySite) return uri.IdnHost != Mail && uri.HostNameType == UriHostNameType.Dns && sites.Any(site => uri.IdnHost == site || uri.IdnHost.EndsWith("." + site, StringComparison.Ordinal));
        return Services.Any(service => service.Host == permission && service.Host == uri.IdnHost && service.Path(uri.AbsolutePath));
    }

    /// <summary>The hosts written in a widget's settings, without "www.".</summary>
    internal static HashSet<string> Sites(IEnumerable<string> settings)
    {
        var hosts = new HashSet<string>();
        foreach (string line in settings.SelectMany(value => value.Split('\n', StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries)))
            if (Address.Destination(line) is { } uri) hosts.Add(uri.IdnHost.StartsWith("www.", StringComparison.Ordinal) ? uri.IdnHost[4..] : uri.IdnHost);
        return hosts;
    }

    /// <summary>Returns the body, or what went wrong. "HTTP 404" and the like are part of what widgets understand.</summary>
    internal static async Task<(bool Worked, string Body)> Get(string address, string permission, IReadOnlyCollection<string> sites, Func<Uri, Task<MailSession?>> openSession)
    {
        if (permission.Length == 0) return (false, "Sin permiso de red");
        if (!Address.TryWebUri(address, out var uri) || !Allows(uri, permission, sites)) return (false, "Dirección no autorizada");
        await Turns.WaitAsync();
        try
        {
            for (int step = 0; step <= MaxRedirects; step++)
            {
                using var request = new HttpRequestMessage(HttpMethod.Get, uri);
                if (permission == Mail)
                {
                    if (await openSession(uri) is not { } session) return (false, "HTTP 401");
                    request.Headers.TryAddWithoutValidation("Cookie", session.Cookies);
                    request.Headers.TryAddWithoutValidation("User-Agent", session.UserAgent);
                }
                using var response = await Client.SendAsync(request, HttpCompletionOption.ResponseHeadersRead);
                if ((int)response.StatusCode is >= 300 and < 400 && response.Headers.Location is { } next && permission == AnySite)
                {
                    uri = new Uri(uri, next);
                    if (uri is { Scheme: "http", IsDefaultPort: true }) uri = new UriBuilder(uri) { Scheme = "https", Port = 443 }.Uri;
                    if (uri is not { Scheme: "https", IsDefaultPort: true }) return (false, "Dirección no autorizada");
                    continue;
                }
                if (!response.IsSuccessStatusCode) return (false, $"HTTP {(int)response.StatusCode}");
                await using var stream = await response.Content.ReadAsStreamAsync();
                var bytes = new MemoryStream();
                var buffer = new byte[64 * 1024];
                int count;
                using var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(15));
                while ((count = await stream.ReadAsync(buffer, timeout.Token)) > 0)
                {
                    if (bytes.Length + count > MaxBody) return (false, "Respuesta demasiado grande");
                    bytes.Write(buffer, 0, count);
                }
                return (true, Decode(bytes.ToArray(), response.Content.Headers.ContentType?.CharSet));
            }
            return (false, "Demasiadas redirecciones");
        }
        catch (OperationCanceledException) { return (false, "El servicio tardó demasiado"); }
        catch (Exception ex) when (ex is HttpRequestException or IOException or SocketException or UriFormatException) { return (false, "Sin conexión"); }
        finally { Turns.Release(); }
    }

    /// <summary>Uses the charset of the header, or the one that the file declares. News feeds are often not in UTF-8.</summary>
    private static string Decode(byte[] bytes, string? charset)
    {
        charset ??= Declared().Match(Encoding.ASCII.GetString(bytes, 0, Math.Min(bytes.Length, 1024))) is { Success: true } match ? match.Groups[1].Value : null;
        Encoding encoding;
        try { encoding = charset is null ? Encoding.UTF8 : CodePagesEncodingProvider.Instance.GetEncoding(charset.Trim('"', '\'')) ?? Encoding.GetEncoding(charset.Trim('"', '\'')); }
        catch (ArgumentException) { encoding = Encoding.UTF8; }
        using var reader = new StreamReader(new MemoryStream(bytes), encoding, detectEncodingFromByteOrderMarks: true);
        return reader.ReadToEnd();
    }

    /// <summary>Downloads a small picture, or returns null. The latest ones stay in memory.</summary>
    internal static async Task<ImageSource?> Picture(Uri uri)
    {
        if (Pictures.TryGetValue(uri, out var known)) return known;
        try
        {
            byte[] bytes = await Client.GetByteArrayAsync(uri);
            var image = new BitmapImage();
            image.BeginInit();
            image.CacheOption = BitmapCacheOption.OnLoad;
            image.DecodePixelWidth = 320;
            image.StreamSource = new MemoryStream(bytes);
            image.EndInit();
            image.Freeze();
            if (Pictures.Count > 60) Pictures.Clear();
            return Pictures[uri] = image;
        }
        catch (Exception ex) when (ex is HttpRequestException or OperationCanceledException or IOException or NotSupportedException or FileFormatException or COMException)
        {
            return null;
        }
    }

    [GeneratedRegex(@"^/mail/u/[0-9]/feed/atom\z")]
    private static partial Regex MailFeed();
    [GeneratedRegex(@"^/api/[a-z_]+$")]
    private static partial Regex ServiceCode();
    [GeneratedRegex(@"(?:encoding|charset)\s*=\s*[""']?([\w-]+)", RegexOptions.IgnoreCase)]
    private static partial Regex Declared();
}

/// <summary>What the browser itself would send to Gmail. It goes from the engine to one request, and is not kept.</summary>
internal sealed record MailSession(string Cookies, string UserAgent);

/// <summary>Opens a page out of sight, as the browser would, and reads it with page.js. Shops often write their prices with scripts.</summary>
internal sealed class PageReader(Func<Task<CoreWebView2Environment>> engine, Func<Uri, string, bool> blocks)
{
    private static readonly TimeSpan Settle = TimeSpan.FromSeconds(1.5), SecondLook = TimeSpan.FromSeconds(2.5), Limit = TimeSpan.FromSeconds(15);
    private readonly SemaphoreSlim turn = new(1);
    private bool closed;

    internal async Task<(bool Worked, string Body)> Read(string address, string permission, IReadOnlyCollection<string> sites)
    {
        if (permission != WidgetNetwork.AnySite || !Address.TryWebUri(address, out var uri) || !WidgetNetwork.Allows(uri, permission, sites))
            return (false, "Dirección no autorizada");
        await turn.WaitAsync();
        CoreWebView2Controller? controller = null;
        try
        {
            if (closed || !(await Dns.GetHostAddressesAsync(uri.IdnHost)).All(WidgetNetwork.IsPublic)) return (false, "Dirección no autorizada");
            var environment = await engine();
            var options = environment.CreateCoreWebView2ControllerOptions();
            // Apart from the person's own sessions, and nothing of it is kept.
            options.IsInPrivateModeEnabled = true;
            const nint messageOnly = -3;
            controller = await environment.CreateCoreWebView2ControllerAsync(messageOnly, options);
            controller.Bounds = new System.Drawing.Rectangle(0, 0, 1280, 1600);
            var core = controller.CoreWebView2;
            Restrict(core, uri);
            var loaded = new TaskCompletionSource<bool>();
            core.NavigationCompleted += (_, e) => loaded.TrySetResult(e.IsSuccess);
            var limit = Task.Delay(Limit);
            core.Navigate(uri.AbsoluteUri);
            if (await Task.WhenAny(loaded.Task, limit) == loaded.Task)
            {
                if (!loaded.Task.Result) return (false, "No se pudo abrir");
                await Task.WhenAny(Task.Delay(Settle), limit);
            }
            string found = await core.ExecuteScriptAsync(WidgetStore.Asset("page.js"));
            if (!limit.IsCompleted && System.Text.Json.Nodes.JsonNode.Parse(found) is System.Text.Json.Nodes.JsonObject page && page.Number("price") == 0)
            {
                await Task.WhenAny(Task.Delay(SecondLook), limit);
                found = await core.ExecuteScriptAsync(WidgetStore.Asset("page.js"));
            }
            return found is "null" or "" ? (false, "No se pudo leer") : (true, found);
        }
        catch (Exception ex) when (ex is COMException or InvalidOperationException or OperationCanceledException or SocketException or System.Text.Json.JsonException)
        {
            return (false, "No se pudo abrir");
        }
        finally
        {
            try { controller?.Close(); } catch (Exception ex) when (ex is COMException or InvalidOperationException) { }
            turn.Release();
        }
    }

    private void Restrict(CoreWebView2 core, Uri page)
    {
        core.IsMuted = true;
        core.Settings.AreDefaultScriptDialogsEnabled = false;
        core.Settings.AreHostObjectsAllowed = false;
        core.Settings.IsWebMessageEnabled = false;
        core.NewWindowRequested += (_, e) => e.Handled = true;
        core.DownloadStarting += (_, e) => e.Cancel = true;
        core.PermissionRequested += (_, e) => e.State = CoreWebView2PermissionState.Deny;
        core.NavigationStarting += (_, e) => e.Cancel = !Address.TryWebUri(e.Uri, out var next) || next.Scheme != "https" || next.IsLoopback
            || IPAddress.TryParse(next.Host.Trim('[', ']'), out var address) && !WidgetNetwork.IsPublic(address);
        core.AddWebResourceRequestedFilter("*", CoreWebView2WebResourceContext.All, CoreWebView2WebResourceRequestSourceKinds.All);
        core.WebResourceRequested += (_, e) =>
        {
            if (e.ResourceContext == CoreWebView2WebResourceContext.Document || !Address.TryWebUri(e.Request.Uri, out var resource)) return;
            // Pictures and video weigh the most, and nothing here looks at them.
            if (e.ResourceContext is CoreWebView2WebResourceContext.Image or CoreWebView2WebResourceContext.Media or CoreWebView2WebResourceContext.Font
                || resource.IsLoopback || blocks(resource, page.IdnHost))
                e.Response = core.Environment.CreateWebResourceResponse(null, 204, "No Content", "Cache-Control: no-store");
        };
    }

    internal void Stop() => closed = true;
}
