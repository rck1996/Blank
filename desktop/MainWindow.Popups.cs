using Microsoft.Web.WebView2.Core;
using Microsoft.Win32;
using System.Diagnostics;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Threading;

namespace Blank.Desktop;

/// <summary>Menus, the protection panel, notices, and the questions that pages can raise.</summary>
public partial class MainWindow
{
    private Popup? popup;
    private UIElement? popupOwner;
    private DateTime popupClosed;
    private Popup? toast;

    /// <summary>Opens a panel under a button, or at the pointer when there is none. A second click on the button closes it.</summary>
    private void OpenPopup(FrameworkElement? target, UIElement content, double width, bool alignRight = false)
    {
        bool same = target is not null && popupOwner == target && DateTime.UtcNow - popupClosed < TimeSpan.FromMilliseconds(250);
        ClosePopup();
        if (same) return;
        var surface = Ui.Raised(content).Scaled();
        surface.Width = width + Ui.Shadow * 2;
        var opened = new Popup
        {
            AllowsTransparency = true, StaysOpen = false, Child = surface, PlacementTarget = target ?? Root,
            Placement = target is null ? PlacementMode.MousePoint : PlacementMode.Bottom, VerticalOffset = -6,
            // In the units of the target, which already follows the text size.
            HorizontalOffset = target is null || !alignRight ? -Ui.Shadow : target.ActualWidth - width - Ui.Shadow
        };
        popup = opened;
        popupOwner = target;
        opened.Closed += (_, _) =>
        {
            Root.Children.Remove(opened);
            popupClosed = DateTime.UtcNow;
            if (popup == opened) popup = null;
        };
        Root.Children.Add(opened);
        opened.IsOpen = true;
        surface.Appear(-6, 140);
    }

    private void ClosePopup()
    {
        if (popup is { } open) open.IsOpen = false;
    }

    private FlatButton MenuItem(string icon, string title, string? keys, Action action)
    {
        var item = Ui.Row(Ui.Icon(icon, 17), title, null, keys is null ? null : Ui.Text(keys, 12, "Muted"), () => { ClosePopup(); action(); }, 40);
        item.Radius = new CornerRadius(10);
        return item;
    }

    private static Border Divider() => new Border { Height = 1, Margin = new Thickness(12, 6, 12, 6) }.Brush(Border.BackgroundProperty, "Line");

    private void ShowMenu()
    {
        var items = new StackPanel { Margin = new Thickness(6) };
        void Add(string icon, string title, string? keys, Action action) => items.Children.Add(MenuItem(icon, title, keys, action));
        Add("plus", "Nueva pestaña", "Ctrl T", NewTab);
        Add("eye-off", "Ventana privada", "Ctrl Mayús N", OpenPrivateWindow);
        if (!privateBrowsing)
        {
            items.Children.Add(Divider());
            Add("bookmark", "Favoritos", null, () => ShowLibrary(history: false));
            Add("history", "Historial", "Ctrl H", () => ShowLibrary(history: true));
            Add("shield", "blank.privacy", null, ShowPrivacy);
            Add("settings", "Ajustes", null, ShowSettings);
        }
        if (!current.AtHome && screen is null && current.View is { } view)
        {
            items.Children.Add(Divider());
            items.Children.Add(ZoomRow(view));
        }
        OpenPopup(menu, items, 268, alignRight: true);
    }

    /// <summary>A size with a button on each side of it. Every change is applied at once.</summary>
    private static StackPanel ZoomControls(double current, double least, double most, Action<double> apply)
    {
        var value = Ui.Text("", 13, weight: 500);
        value.Width = 48;
        value.TextAlignment = TextAlignment.Center;
        void Set(double zoom)
        {
            current = Math.Clamp(Math.Round(zoom, 1), least, most);
            value.Text = $"{current * 100:0} %";
            apply(current);
        }
        value.Text = $"{current * 100:0} %";
        return new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Children = { ZoomButton("−", "Reducir", () => Set(current - 0.1)), value, ZoomButton("+", "Ampliar", () => Set(current + 0.1)) }
        };
    }

    private static Grid ZoomRow(Microsoft.Web.WebView2.Wpf.WebView2 view)
    {
        var row = Ui.RowContent(Ui.Icon("search", 17), "Tamaño", null, ZoomControls(view.ZoomFactor, 0.3, 4, zoom => view.ZoomFactor = zoom));
        row.Height = 42;
        row.Margin = new Thickness(14, 0, 6, 0);
        return row;
    }

    private static FlatButton ZoomButton(string text, string name, Action action)
    {
        var button = new FlatButton { Content = Ui.Text(text, 17), Width = 32, Height = 32 }.Named(name);
        button.Click += (_, _) => action();
        return button;
    }

    private void ShowShield()
    {
        if (current.Address is not { } page) return;
        string host = page.IdnHost;
        var panel = new StackPanel { Margin = new Thickness(20, 18, 20, 14) };
        panel.Children.Add(Ui.Text(current.Blocked.ToString("N0"), 34, weight: 600));
        panel.Children.Add(Ui.Text(current.Blocked == 1 ? "petición bloqueada en esta página" : "peticiones bloqueadas en esta página", 13, "Muted"));
        if (shield.HadSettingsError)
            panel.Children.Add(Ui.Text("No se pudieron leer los ajustes guardados.", 12.5, "Orange").Wrapped());
        var toggle = Switch("Protección en este sitio", shield.Protects(host), enabled => ChangeProtection(() => shield.SetException(host, !enabled)));
        toggle.IsEnabled = shield.Enabled && !privateBrowsing;
        var row = Ui.RowContent(Ui.Icon(shield.Protects(host) ? "shield" : "shield-off"), "Protección", Address.Display(page), toggle);
        row.Height = 56;
        row.Margin = new Thickness(0, 14, 0, 0);
        panel.Children.Add(row);
        if (!privateBrowsing)
        {
            var more = Ui.Button("Abrir blank.privacy", () => { ClosePopup(); ShowPrivacy(); });
            more.Margin = new Thickness(0, 10, 0, 6);
            panel.Children.Add(more);
        }
        OpenPopup(addressField, panel, 300);
    }

    private static ToggleButton Switch(string name, bool on, Action<bool> changed)
    {
        var toggle = new ToggleButton { Style = (Style)Application.Current.FindResource("Switch"), IsChecked = on }.Named(name);
        toggle.Click += (_, _) => changed(toggle.IsChecked == true);
        return toggle;
    }

    private void ChangeProtection(Action change)
    {
        try
        {
            change();
            Refresh();
            RefreshBlocked();
            foreach (var tab in tabs) if (tab.Address is not null) tab.Core?.Reload();
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            Toast("No se pudo guardar la configuración de protección.");
        }
    }

    private void ToggleFavorite()
    {
        if (privateBrowsing || current.AtHome || libraryLoadFailed || current.Loaded is not { } page) return;
        var entry = LibraryEntry.ForPage(page, current.Title);
        try
        {
            if (library.IsFavorite(page))
            {
                library.Remove(entry, history: false);
                Toast("Quitada de favoritos");
            }
            else
            {
                library.AddFavorite(entry);
                Toast("Guardada en favoritos", "Ver", () => ShowLibrary(history: false));
            }
            Refresh();
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            Toast("No se pudo guardar el cambio en favoritos.");
        }
    }

    /// <summary>A short notice at the bottom of the window, with at most one thing to do about it.</summary>
    private void Toast(string text, string? action = null, Action? run = null)
    {
        if (!IsVisible) return;
        if (toast is { } previous) previous.IsOpen = false;
        var content = new StackPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(18, 0, action is null ? 18 : 8, 0), MinHeight = 44 };
        var label = Ui.Text(text, 13.5, "Bg", 500).OneLine();
        label.MaxWidth = Math.Max(200, ActualWidth / Ui.Scale - 260);
        content.Children.Add(label);
        var face = new Border { CornerRadius = new CornerRadius(14), Child = content }.Brush(Border.BackgroundProperty, "Ink").Scaled();
        var opened = new Popup { AllowsTransparency = true, StaysOpen = true, PlacementTarget = Root, Placement = PlacementMode.Relative, Child = face, Focusable = false };
        if (action is not null)
        {
            var button = new FlatButton { Content = Ui.Text(action, 13.5, "Orange", 600), Height = 32, Padding = new Thickness(12, 0, 12, 0), Margin = new Thickness(10, 0, 0, 0) }
                .Named(action).Brush(ForegroundProperty, "Bg");
            button.Click += (_, _) => { opened.IsOpen = false; run?.Invoke(); };
            content.Children.Add(button);
        }
        face.Measure(new Size(double.PositiveInfinity, double.PositiveInfinity));
        opened.HorizontalOffset = (Root.ActualWidth - face.DesiredSize.Width) / 2;
        opened.VerticalOffset = Root.ActualHeight - face.DesiredSize.Height - 24;

        var timer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(action is null ? 3 : 6) };
        // A popup does not follow the window, so it goes away when the window moves.
        EventHandler moved = (_, _) => opened.IsOpen = false;
        timer.Tick += (_, _) =>
        {
            timer.Stop();
            var fade = new DoubleAnimation(0, TimeSpan.FromMilliseconds(160));
            fade.Completed += (_, _) => opened.IsOpen = false;
            face.BeginAnimation(OpacityProperty, fade);
        };
        LocationChanged += moved;
        Deactivated += moved;
        opened.Closed += (_, _) =>
        {
            timer.Stop();
            LocationChanged -= moved;
            Deactivated -= moved;
            Root.Children.Remove(opened);
            if (toast == opened) toast = null;
        };
        toast = opened;
        Root.Children.Add(opened);
        opened.IsOpen = true;
        face.Appear(10);
        timer.Start();
    }

    // Requests from pages

    private void RequestSitePermission(Tab tab, CoreWebView2PermissionRequestedEventArgs request)
    {
        request.SavesInProfile = false;
        request.State = CoreWebView2PermissionState.Deny;
        string resource = request.PermissionKind switch
        {
            CoreWebView2PermissionKind.Camera => "tu cámara",
            CoreWebView2PermissionKind.Microphone => "tu micrófono",
            CoreWebView2PermissionKind.Geolocation => "tu ubicación",
            _ => ""
        };
        if (privateBrowsing || resource.Length == 0 || tab != current || tab.AtHome || tab.Address is not { Scheme: "https" } page
            || !Address.TryWebUri(request.Uri, out var origin) || origin.Scheme != "https"
            || page.IdnHost != origin.IdnHost || page.Port != origin.Port) return;
        var deferral = request.GetDeferral();
        Dispatcher.BeginInvoke(() =>
        {
            try
            {
                if (!tab.Closed && tab == current && tab.Address == page &&
                    Sheet.Ask(this, Root, "Permiso del sitio", $"{origin.Authority} quiere usar {resource}.", "Permitir una vez", "Denegar"))
                    request.State = CoreWebView2PermissionState.Allow;
            }
            finally { deferral.Complete(); }
        });
    }

    private void SaveDownload(CoreWebView2DownloadStartingEventArgs request)
    {
        request.Handled = true;
        var deferral = request.GetDeferral();
        Dispatcher.BeginInvoke(() =>
        {
            try
            {
                var dialog = new SaveFileDialog
                {
                    Title = privateBrowsing ? "Guardar archivo en el dispositivo" : "Guardar descarga",
                    FileName = Path.GetFileName(request.ResultFilePath), OverwritePrompt = true, Filter = "Todos los archivos|*.*"
                };
                if (!IsLoaded || dialog.ShowDialog(this) != true)
                {
                    request.Cancel = true;
                    return;
                }
                request.ResultFilePath = dialog.FileName;
                var download = request.DownloadOperation;
                download.StateChanged += (_, _) =>
                {
                    if (download.State == CoreWebView2DownloadState.Completed)
                        Toast("Archivo guardado", "Abrir carpeta", () => ShowInFolder(dialog.FileName));
                    else if (download.State == CoreWebView2DownloadState.Interrupted) Toast("La descarga se interrumpió.");
                };
                Toast($"Descargando {Path.GetFileName(dialog.FileName)}…");
            }
            finally { deferral.Complete(); }
        });
    }

    /// <summary>Opens the folder with the file selected. It never runs the file.</summary>
    private static void ShowInFolder(string file)
    {
        try { Process.Start("explorer.exe", $"/select,\"{file}\""); }
        catch (System.ComponentModel.Win32Exception) { }
    }
}
