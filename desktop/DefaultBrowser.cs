using Microsoft.Win32;
using System.Diagnostics;
using System.Runtime.InteropServices;

namespace Blank.Desktop;

/// <summary>Offers blank. in the list of browsers of Windows, for this user only. The person makes the choice in Windows settings.</summary>
internal static class DefaultBrowser
{
    private const string Name = "blank.", Handler = "BlankURL";
    private const string Client = @"Software\Clients\StartMenuInternet\blank";

    private static string Program => Environment.ProcessPath!;

    internal static bool IsDefault
    {
        get
        {
            using var key = Registry.CurrentUser.OpenSubKey(@"Software\Microsoft\Windows\Shell\Associations\UrlAssociations\https\UserChoice");
            return key?.GetValue("ProgId") as string == Handler;
        }
    }

    internal static void Register()
    {
        string open = $"\"{Program}\" \"%1\"", icon = $"\"{Program}\",0";
        Set($@"Software\Classes\{Handler}", ("", "blank. Dirección web"), ("URL Protocol", ""));
        Set($@"Software\Classes\{Handler}\DefaultIcon", ("", icon));
        Set($@"Software\Classes\{Handler}\shell\open\command", ("", open));
        Set(Client, ("", Name));
        Set($@"{Client}\DefaultIcon", ("", icon));
        Set($@"{Client}\shell\open\command", ("", $"\"{Program}\""));
        Set($@"{Client}\Capabilities", ("ApplicationName", Name), ("ApplicationDescription", "Your browser. Your rules."), ("ApplicationIcon", icon));
        Set($@"{Client}\Capabilities\URLAssociations", ("http", Handler), ("https", Handler));
        Set(@"Software\RegisteredApplications", (Name, $@"{Client}\Capabilities"));
        const int associationsChanged = 0x08000000;
        SHChangeNotify(associationsChanged, 0, 0, 0);
    }

    /// <summary>Keeps the entry right when the app has moved to another folder. Does nothing if it was never registered.</summary>
    internal static void Refresh()
    {
        using (var key = Registry.CurrentUser.OpenSubKey($@"{Client}\shell\open\command"))
        {
            if (key?.GetValue("") is not string command || command == $"\"{Program}\"") return;
        }
        Register();
    }

    internal static void OpenWindowsSettings() =>
        Process.Start(new ProcessStartInfo("ms-settings:defaultapps?registeredAppUser=" + Uri.EscapeDataString(Name)) { UseShellExecute = true });

    private static void Set(string path, params (string Name, string Value)[] values)
    {
        using var key = Registry.CurrentUser.CreateSubKey(path);
        foreach (var (name, value) in values) key.SetValue(name, value);
    }

    [DllImport("shell32.dll")]
    private static extern void SHChangeNotify(int change, uint flags, nint first, nint second);
}
