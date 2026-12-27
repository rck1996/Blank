using Microsoft.Win32;
using System.Windows;
using System.Windows.Media;

namespace Blank.Desktop;

/// <summary>Brand palette. The dark values are the same neutrals, inverted; orange never changes.</summary>
internal static class Theme
{
    internal static bool SystemIsDark()
    {
        using var key = Registry.CurrentUser.OpenSubKey(@"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize");
        return key?.GetValue("AppsUseLightTheme") is 0;
    }

    internal static bool IsDark(string mode) => mode switch { "dark" => true, "light" => false, _ => SystemIsDark() };

    /// <summary>The text size chosen in the accessibility settings of Windows, from 1 to 2.25. Pages follow it by themselves.</summary>
    internal static double TextScale()
    {
        using var key = Registry.CurrentUser.OpenSubKey(@"Software\Microsoft\Accessibility");
        return key?.GetValue("TextScaleFactor") is int percent ? Math.Clamp(percent / 100.0, 1, 2.25) : 1;
    }

    internal static void Apply(ResourceDictionary resources, bool dark)
    {
        bool contrast = SystemParameters.HighContrast;
        void Set(string key, uint light, uint night, Color system)
        {
            var brush = new SolidColorBrush(contrast ? system : FromRgb(dark ? night : light));
            brush.Freeze();
            resources[key] = brush;
        }
        Set("Bg", 0xf8f7f4, 0x1a1a18, SystemColors.WindowColor);
        Set("Surface", 0xeeede8, 0x2a2a27, SystemColors.ControlColor);
        Set("Raised", 0xfdfcfa, 0x242421, SystemColors.WindowColor);
        Set("Chosen", 0xfdfcfa, 0x3f3f3a, SystemColors.WindowColor);
        Set("Ink", 0x252522, 0xf8f7f4, SystemColors.WindowTextColor);
        Set("Muted", 0x66665f, 0xb0afa8, SystemColors.WindowTextColor);
        Set("Line", 0xe2e0d9, 0x353531, SystemColors.WindowTextColor);
        Set("Track", 0xcfcdc5, 0x4a4a45, SystemColors.GrayTextColor);
        Set("Orange", 0xe45d32, 0xe45d32, SystemColors.HighlightColor);
    }

    /// <summary>The color behind a page that has not painted yet, so opening one never flashes.</summary>
    internal static System.Drawing.Color PageBackground(bool dark) =>
        dark ? System.Drawing.Color.FromArgb(0x1a, 0x1a, 0x18) : System.Drawing.Color.White;

    private static Color FromRgb(uint rgb) => Color.FromRgb((byte)(rgb >> 16), (byte)(rgb >> 8), (byte)rgb);
}
