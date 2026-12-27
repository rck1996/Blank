using Microsoft.Web.WebView2.Core;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Runtime.InteropServices;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace Blank.Desktop;

/// <summary>Runs the scripts of the widgets in one web view that is never shown. See Resources/widgets.js for how they are kept apart.</summary>
internal sealed class WidgetRuntime(Func<Task<CoreWebView2Environment>> engine)
{
    private const string Page = "<!doctype html><meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none'; script-src 'unsafe-inline' 'unsafe-eval'\"><body>";
    private CoreWebView2Controller? controller;
    private Task<CoreWebView2?>? start;
    private bool closed;

    /// <summary>Widget, kind of message ("ready", "render", "error", "log", "write" or "fetch") and its content.</summary>
    internal event Action<string, string, string>? Received;
    /// <summary>The engine is gone and everything has to be opened again.</summary>
    internal event Action? Lost;

    private async Task<CoreWebView2?> Start()
    {
        try
        {
            var environment = await engine();
            const nint messageOnly = -3;
            controller = await environment.CreateCoreWebView2ControllerAsync(messageOnly);
            if (closed) { controller.Close(); return null; }
            controller.IsVisible = false;
            var core = controller.CoreWebView2;
            core.Settings.AreHostObjectsAllowed = false;
            core.Settings.AreDefaultScriptDialogsEnabled = false;
            core.IsMuted = true;
            core.MemoryUsageTargetLevel = CoreWebView2MemoryUsageTargetLevel.Low;
            var loaded = new TaskCompletionSource();
            bool first = true;
            core.NavigationStarting += (_, e) => { e.Cancel = !first; first = false; };
            core.FrameNavigationStarting += (_, e) => e.Cancel = e.Uri != "about:srcdoc" && e.Uri != "about:blank";
            core.NewWindowRequested += (_, e) => e.Handled = true;
            core.DownloadStarting += (_, e) => e.Cancel = true;
            core.PermissionRequested += (_, e) => e.State = CoreWebView2PermissionState.Deny;
            core.NavigationCompleted += (_, _) => loaded.TrySetResult();
            core.WebMessageReceived += (_, e) => Receive(e.WebMessageAsJson);
            core.ProcessFailed += (_, _) => Reset();
            core.NavigateToString(Page);
            await loaded.Task;
            await core.ExecuteScriptAsync($"{WidgetStore.Asset("host.js").Trim()}({Quote(WidgetStore.Asset("runtime.js").Trim())})");
            return core;
        }
        catch (Exception ex) when (ex is COMException or InvalidOperationException or WebView2RuntimeNotFoundException or OperationCanceledException)
        {
            start = null;
            return null;
        }
    }

    private void Receive(string json)
    {
        if (JsonNode.Parse(json) is JsonObject message) Received?.Invoke(message.Text("id"), message.Text("type"), message.Text("payload"));
    }

    private void Reset()
    {
        if (closed) return;
        controller?.Close();
        controller = null;
        start = null;
        Lost?.Invoke();
    }

    /// <summary>Returns false when there is no engine to run it.</summary>
    internal async Task<bool> Open(string id, string source, JsonObject environment, JsonObject storage)
    {
        if (await (start ??= Start()) is null) return false;
        await Run($"blankOpen({Quote(id)},{Quote(source)},{environment.ToJsonString()},{storage.ToJsonString()})");
        return true;
    }

    internal Task Render(string id) => Run($"blankCall({Quote(id)},'blankRender',[])");
    internal Task Event(string id, string name, JsonNode value) => Run($"blankCall({Quote(id)},'blankEvent',[{Quote(name)},{value.ToJsonString()}])");
    internal Task Answer(string id, string request, bool worked, string body) =>
        Run($"blankCall({Quote(id)},'blankFetched',[{Quote(request)},{(worked ? "true" : "false")},{Quote(body)}])");
    internal Task Close(string id) => Run($"blankClose({Quote(id)})");

    private async Task Run(string script)
    {
        if (controller?.CoreWebView2 is not { } core) return;
        try { await core.ExecuteScriptAsync(script); }
        catch (Exception ex) when (ex is COMException or InvalidOperationException or OperationCanceledException) { }
    }

    private static string Quote(string text) => JsonSerializer.Serialize(text, ProfileJson.Default.String);

    internal void Stop()
    {
        closed = true;
        controller?.Close();
        controller = null;
    }
}

/// <summary>The few public addresses that widgets may read, each only with its own permission.</summary>
internal static class WidgetNetwork
{
    private const int MaxBody = 500_000;
    private static readonly HttpClient Client = CreateClient();

    private static readonly (string Permission, string Host, Func<string, bool> Path)[] Allowed =
    [
        ("api.github.com", "api.github.com", path =>
            path.Split('/') is ["", "repos", { Length: > 0 }, { Length: > 0 }, "actions", "runs"]),
        ("api.open-meteo.com", "api.open-meteo.com", path => path == "/v1/forecast"),
        ("api.open-meteo.com", "geocoding-api.open-meteo.com", path => path == "/v1/search"),
        ("en.wikipedia.org", "en.wikipedia.org", path => path == "/w/api.php")
    ];

    private static HttpClient CreateClient()
    {
        var client = new HttpClient(new HttpClientHandler { AllowAutoRedirect = false, UseCookies = false, AutomaticDecompression = DecompressionMethods.All })
            { Timeout = TimeSpan.FromSeconds(12) };
        client.DefaultRequestHeaders.UserAgent.ParseAdd("blank-browser");
        client.DefaultRequestHeaders.Accept.ParseAdd("application/json");
        return client;
    }

    /// <summary>Returns the body, or what went wrong in words for the person.</summary>
    internal static async Task<(bool Worked, string Body)> Get(string address, string permission)
    {
        if (permission.Length == 0) return (false, "Sin permiso de red");
        if (!Address.TryWebUri(address, out var uri) || uri is not { Scheme: "https", IsDefaultPort: true } || uri.Fragment.Length > 0
            || !Allowed.Any(rule => rule.Permission == permission && rule.Host == uri.IdnHost && rule.Path(uri.AbsolutePath)))
            return (false, "Dirección no autorizada");
        try
        {
            using var response = await Client.GetAsync(uri, HttpCompletionOption.ResponseHeadersRead);
            if (!response.IsSuccessStatusCode) return (false, $"El servicio respondió {(int)response.StatusCode}");
            using var reader = new StreamReader(await response.Content.ReadAsStreamAsync());
            var buffer = new char[MaxBody + 1];
            int length = await reader.ReadBlockAsync(buffer);
            return length > MaxBody ? (false, "Respuesta demasiado grande") : (true, new string(buffer, 0, length));
        }
        catch (OperationCanceledException) { return (false, "El servicio tardó demasiado"); }
        catch (Exception ex) when (ex is HttpRequestException or IOException) { return (false, "Sin conexión"); }
    }
}
