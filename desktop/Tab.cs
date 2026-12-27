using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.Wpf;
using System.Windows.Media;

namespace Blank.Desktop;

/// <summary>One tab. It starts on the home screen, and keeps its page when the person goes back to it.</summary>
internal sealed class Tab
{
    internal WebView2? View;
    internal Task<CoreWebView2?>? Engine;
    internal CoreWebView2? Core => View?.CoreWebView2;
    internal bool Closed;
    internal bool AtHome = true;
    /// <summary>Restored from the last time, and not loaded until the person looks at it.</summary>
    internal bool Sleeping;

    /// <summary>The page in the address bar, which may still be loading.</summary>
    internal Uri? Address;
    /// <summary>The page once it has loaded, the only one that can be saved.</summary>
    internal Uri? Loaded;
    internal string Title = "";
    internal ImageSource? Icon;
    internal bool Loading;
    internal ulong Navigation;
    internal int Blocked;
    /// <summary>The addresses that were blocked in this page, so the boxes they leave can be removed.</summary>
    internal readonly HashSet<string> BlockedAddresses = [];
    internal string? VideoScript;
    /// <summary>The host whose plain http address was changed to https, until its page has loaded.</summary>
    internal string? Upgraded;
    internal DateTime HiddenSince = DateTime.UtcNow;

    internal string Name => AtHome || Address is null ? "Inicio"
        : Title.Length > 0 ? Title : Desktop.Address.Display(Address);
}

/// <summary>Shares the width between the tabs, up to a comfortable maximum.</summary>
internal sealed class TabPanel : System.Windows.Controls.Panel
{
    private const double Widest = 220;
    private double Each(double width) => Math.Min(Widest, Math.Floor(width / Math.Max(1, InternalChildren.Count)));

    protected override System.Windows.Size MeasureOverride(System.Windows.Size available)
    {
        double height = 0, each = Each(available.Width);
        foreach (System.Windows.UIElement child in InternalChildren)
        {
            child.Measure(new System.Windows.Size(each, available.Height));
            height = Math.Max(height, child.DesiredSize.Height);
        }
        return new System.Windows.Size(each * InternalChildren.Count, height);
    }

    protected override System.Windows.Size ArrangeOverride(System.Windows.Size size)
    {
        double each = Each(size.Width), left = 0;
        foreach (System.Windows.UIElement child in InternalChildren)
        {
            child.Arrange(new System.Windows.Rect(left, 0, each, size.Height));
            left += each;
        }
        return size;
    }
}
