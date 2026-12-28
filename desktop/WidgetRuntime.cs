using Microsoft.Web.WebView2.Core;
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

    /// <summary>Widget, kind of message ("ready", "render", "error", "log", "write", "fetch" or "page") and its content.</summary>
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

    /// <summary>The session that is open in the browser for an address, or null without one. The widgets never see it.</summary>
    internal async Task<MailSession?> Session(Uri address)
    {
        if (controller?.CoreWebView2 is not { } core) return null;
        try
        {
            var cookies = await core.CookieManager.GetCookiesAsync(address.AbsoluteUri);
            return cookies.Count == 0 ? null : new(string.Join("; ", cookies.Select(cookie => $"{cookie.Name}={cookie.Value}")), core.Settings.UserAgent);
        }
        catch (Exception ex) when (ex is COMException or InvalidOperationException) { return null; }
    }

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
