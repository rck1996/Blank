using Microsoft.Web.WebView2.Core;
using System.Globalization;
using System.IO;
using System.Windows;

namespace Blank.Desktop;

public partial class App : Application
{
    private static readonly Dictionary<bool, Task<CoreWebView2Environment>> Environments = [];

    /// <summary>BLANK_PROFILE replaces the folder, for example to try the app without touching your own profile.</summary>
    internal static string ProfileFolder { get; } = Environment.GetEnvironmentVariable("BLANK_PROFILE") is { Length: > 0 } folder
        ? Path.GetFullPath(folder)
        : Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Blank");

    /// <summary>Windows of the same kind share one engine process. A failed start is tried again on the next call.</summary>
    internal static Task<CoreWebView2Environment> Engine(bool privateBrowsing)
    {
        if (Environments.TryGetValue(privateBrowsing, out var engine) && !engine.IsFaulted) return engine;
        return Environments[privateBrowsing] = CoreWebView2Environment.CreateAsync(
            userDataFolder: Path.Combine(ProfileFolder, privateBrowsing ? "PrivateWebView2" : "WebView2"),
            options: new CoreWebView2EnvironmentOptions
            {
                // The thin scroll bar of Windows 11, which only shows while it is needed.
                ScrollBarStyle = CoreWebView2ScrollbarStyle.FluentOverlay,
                // Sites embedded in a page get no cookies. WebView2 has no setting for it, but its engine does.
                AdditionalBrowserArguments = "--test-third-party-cookie-phaseout"
            });
    }

    private Instance? instance;

    protected override void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);
        // The interface is flat and mostly still, and a graphics driver takes hundreds of megabytes in the process that
        // loads it. Pages are not affected: their engine draws them in a process of its own.
        System.Windows.Media.RenderOptions.ProcessRenderMode = System.Windows.Interop.RenderMode.SoftwareOnly;
        // The interface is in Spanish, so its dates and numbers are too, also when Windows is in another language.
        if (CultureInfo.CurrentCulture.TwoLetterISOLanguageName != "es")
            CultureInfo.CurrentCulture = CultureInfo.DefaultThreadCurrentCulture = new CultureInfo("es");
        string given = e.Args.Length > 0 ? e.Args[0] : "";
        instance = new Instance(ProfileFolder);
        // Without an answer the other copy is closing, or stuck. Either way the person gets a window.
        if (!instance.IsFirst && instance.Send(given) || !instance.TakeOver() && !instance.IsFirst && instance.Send(given))
        {
            Shutdown();
            return;
        }
        if (instance.IsFirst) _ = instance.Listen(address => Dispatcher.BeginInvoke(() => Open(address)));
        new MainWindow(privateBrowsing: false, Address.Destination(given)).Show();
        // A copy that is only being tried must not take the links of the one that is installed.
        if (Environment.GetEnvironmentVariable("BLANK_PROFILE") is not { Length: > 0 }) _ = Task.Run(DefaultBrowser.Refresh);
    }

    /// <summary>Another program opened a link, or the person started blank. again.</summary>
    private void Open(string address)
    {
        var first = Address.Destination(address);
        if (Windows.OfType<MainWindow>().FirstOrDefault(window => !window.IsPrivate) is { } window) window.OpenFromOutside(first);
        else new MainWindow(privateBrowsing: false, first).Show();
    }

    /// <summary>When the last window goes, a new copy may start at once instead of talking to this one.</summary>
    internal void WindowClosed(MainWindow closed)
    {
        if (!Windows.OfType<MainWindow>().Any(window => window != closed)) instance?.Dispose();
    }

    protected override void OnExit(ExitEventArgs e)
    {
        instance?.Dispose();
        base.OnExit(e);
    }
}
