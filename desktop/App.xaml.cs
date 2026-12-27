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
            // The thin scroll bar of Windows 11, which only shows while it is needed.
            options: new CoreWebView2EnvironmentOptions { ScrollBarStyle = CoreWebView2ScrollbarStyle.FluentOverlay });
    }

    protected override void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);
        // The interface is in Spanish, so its dates and numbers are too, also when Windows is in another language.
        if (CultureInfo.CurrentCulture.TwoLetterISOLanguageName != "es")
            CultureInfo.CurrentCulture = CultureInfo.DefaultThreadCurrentCulture = new CultureInfo("es");
        Uri? first = e.Args.Length > 0 ? Address.Destination(e.Args[0]) : null;
        new MainWindow(privateBrowsing: false, first).Show();
    }
}
