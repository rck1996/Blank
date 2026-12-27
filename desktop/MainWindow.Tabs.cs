using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.Wpf;
using System.IO;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media.Imaging;

namespace Blank.Desktop;

public partial class MainWindow
{
    private const int MaxReopen = 20;
    private static readonly TimeSpan SuspendAfter = TimeSpan.FromMinutes(5);
    private readonly List<Tab> tabs = [];
    private readonly List<Uri> closed = [];
    private Tab current;
    private long blocked;
    private long blockedSaved;

    private Tab AddTab(bool select, Tab? after = null)
    {
        var tab = new Tab();
        tabs.Insert(after is null ? tabs.Count : tabs.IndexOf(after) + 1, tab);
        if (select) current = tab;
        return tab;
    }

    private void NewTab()
    {
        AddTab(select: false);
        Select(tabs[^1]);
        // The engine starts while the person is still typing.
        _ = EngineFor(current);
        FocusAddress();
    }

    private void Select(Tab tab)
    {
        ClosePopup();
        screen = null;
        bool changed = tab != current;
        current = tab;
        Refresh();
        if (tab.AtHome)
        {
            if (changed) ShowHomeContent();
        }
        else tab.View?.Focus();
    }

    private void StepTab(int step) => Select(tabs[(tabs.IndexOf(current) + step + tabs.Count) % tabs.Count]);

    private void CloseTab(Tab tab)
    {
        if (tabs.Count == 1)
        {
            Close();
            return;
        }
        int index = tabs.IndexOf(tab);
        if (index < 0) return;
        if (tab.Address is { } last && !privateBrowsing)
        {
            closed.Add(last);
            if (closed.Count > MaxReopen) closed.RemoveAt(0);
        }
        tabs.RemoveAt(index);
        if (tab == current) Select(tabs[Math.Min(index, tabs.Count - 1)]);
        else Refresh();
        Discard(tab);
    }

    private void Discard(Tab tab)
    {
        tab.Closed = true;
        if (tab.View is not { } view) return;
        tab.View = null;
        Pages.Children.Remove(view);
        view.Dispose();
    }

    private void ReopenTab()
    {
        if (closed.Count == 0) return;
        var last = closed[^1];
        closed.RemoveAt(closed.Count - 1);
        var tab = AddTab(select: false);
        Select(tab);
        Navigate(last);
    }

    private void OpenPrivateWindow() => new MainWindow(privateBrowsing: true).Show();

    // Navigation

    private void SubmitAddress(string text)
    {
        if (Address.Resolve(text, SearchEngine.Of(settings.Engine), blankSearch) is { } destination) Navigate(destination);
    }

    private void Navigate(Uri destination) => Navigate(current, destination);

    private async void Navigate(Tab tab, Uri destination)
    {
        tab.AtHome = false;
        tab.Address = destination;
        tab.Loaded = null;
        tab.Title = "";
        tab.Icon = null;
        tab.Loading = true;
        if (tab == current)
        {
            screen = null;
            homeAddress.Clear();
            Keyboard.ClearFocus();
        }
        Refresh();
        if (await EngineFor(tab) is not { } core)
        {
            tab.Loading = false;
            if (!tab.Closed) Refresh();
            return;
        }
        // Another address may have been entered while the engine was starting.
        if (tab.Address != destination) return;
        core.Navigate(destination.AbsoluteUri);
        if (tab == current && !tab.AtHome) tab.View?.Focus();
    }

    private void GoBack()
    {
        if (screen is not null) CloseScreen();
        else if (current.AtHome) return;
        else if (current.Core?.CanGoBack == true) current.Core.GoBack();
        else ShowHome();
    }

    private void GoForward()
    {
        if (screen is not null) return;
        if (!current.AtHome) current.Core?.GoForward();
        else if (current.Address is not null)
        {
            current.AtHome = false;
            Refresh();
            current.View?.Focus();
        }
    }

    private void ShowHome()
    {
        screen = null;
        current.AtHome = true;
        Refresh();
        ShowHomeContent();
    }

    private void Reload()
    {
        if (!current.AtHome && screen is null) current.Core?.Reload();
    }

    private void ReloadOrStop()
    {
        if (current.Loading) current.Core?.Stop();
        else Reload();
    }

    // Engine

    private async Task<CoreWebView2?> EngineFor(Tab tab)
    {
        var engine = tab.Engine ??= StartEngine(tab);
        var core = await engine;
        // A failed start is not kept, so the next attempt can work.
        if (core is null && tab.Engine == engine) tab.Engine = null;
        return core;
    }

    private async Task<CoreWebView2?> StartEngine(Tab tab)
    {
        WebView2? view = null;
        try
        {
            var environment = await App.Engine(privateBrowsing);
            if (tab.Closed) return null;
            view = new WebView2 { Visibility = Visibility.Hidden, DefaultBackgroundColor = Theme.PageBackground(dark) };
            tab.View = view;
            Pages.Children.Add(view);
            if (privateBrowsing)
            {
                var options = environment.CreateCoreWebView2ControllerOptions();
                options.IsInPrivateModeEnabled = true;
                await view.EnsureCoreWebView2Async(environment, options);
            }
            else await view.EnsureCoreWebView2Async(environment);
            if (tab.Closed) return null;
            Connect(tab, view.CoreWebView2);
            ApplyTheme(tab);
            Refresh();
            return view.CoreWebView2;
        }
        catch (Exception ex) when (tab.Closed && ex is InvalidOperationException or COMException or OperationCanceledException)
        {
            return null;
        }
        catch (Exception ex)
        {
            if (view is not null)
            {
                Pages.Children.Remove(view);
                view.Dispose();
            }
            tab.View = null;
            if (tab.Closed) return null;
            if (ex is WebView2RuntimeNotFoundException)
                Toast("Falta Microsoft Edge WebView2, el motor que abre las páginas.", "Instalar", () =>
                    System.Diagnostics.Process.Start(new System.Diagnostics.ProcessStartInfo("https://go.microsoft.com/fwlink/p/?LinkId=2124703") { UseShellExecute = true }));
            else Toast($"No se pudo iniciar el navegador. {ex.Message}");
            return null;
        }
    }

    private void Connect(Tab tab, CoreWebView2 core)
    {
        core.Settings.IsWebMessageEnabled = false;
        core.Settings.AreHostObjectsAllowed = false;
        if (privateBrowsing)
        {
            core.Settings.IsPasswordAutosaveEnabled = false;
            core.Settings.IsGeneralAutofillEnabled = false;
        }
        core.PermissionRequested += (_, e) => RequestSitePermission(tab, e);
        core.DownloadStarting += (_, e) => SaveDownload(e);
        WatchRequests(tab, core);

        core.NavigationStarting += (_, e) =>
        {
            if (!Address.TryWebUri(e.Uri, out var destination))
            {
                // about:blank is where every tab, and many pop-up windows, begin.
                e.Cancel = e.Uri != "about:blank";
                return;
            }
            if (tab.Navigation != e.NavigationId) tab.Blocked = 0;
            tab.Navigation = e.NavigationId;
            tab.Address = destination;
            tab.Loaded = null;
            tab.Loading = true;
            if (tab == current) Refresh(); else RefreshTabs();
        };
        core.SourceChanged += (_, _) =>
        {
            if (!Address.TryWebUri(core.Source, out var source)) return;
            tab.Address = source;
            if (tab.Loaded is not null) tab.Loaded = source;
            if (tab == current) Refresh();
        };
        core.ContentLoading += (_, _) => HideAdSlots(tab, core);
        core.DOMContentLoaded += (_, _) => HideAdSlots(tab, core);
        core.NavigationCompleted += (_, e) =>
        {
            if (e.NavigationId != tab.Navigation) return;
            tab.Loading = false;
            if (e.IsSuccess && Address.TryWebUri(core.Source, out var source))
            {
                tab.Loaded = source;
                if (!privateBrowsing && !libraryLoadFailed) RecordVisit(LibraryEntry.ForPage(source, core.DocumentTitle));
            }
            if (tab == current) Refresh(); else RefreshTabs();
        };
        core.HistoryChanged += (_, _) => { if (tab == current) Refresh(); };
        core.DocumentTitleChanged += (_, _) =>
        {
            tab.Title = core.DocumentTitle == "about:blank" ? "" : core.DocumentTitle;
            if (tab == current) Refresh(); else RefreshTabs();
        };
        core.FaviconChanged += async (_, _) => await LoadFavicon(tab, core);
        core.NewWindowRequested += async (_, e) =>
        {
            e.Handled = true;
            if (!e.IsUserInitiated || e.Uri != "about:blank" && !Address.TryWebUri(e.Uri, out Uri _)) return;
            using var deferral = e.GetDeferral();
            var opened = AddTab(select: false, after: tab);
            opened.AtHome = false;
            if (Address.TryWebUri(e.Uri, out var target)) opened.Address = target;
            opened.Loading = true;
            if (tab == current) Select(opened); else RefreshTabs();
            // Handing over the new tab keeps the link between both pages, which sign-in windows depend on.
            if (await EngineFor(opened) is { } engine) e.NewWindow = engine;
        };
        core.WindowCloseRequested += (_, _) => { if (tabs.Count > 1) CloseTab(tab); };
        core.ContainsFullScreenElementChanged += (_, _) =>
        {
            if (tab != current) return;
            if (core.ContainsFullScreenElement) EnterFullScreen(); else LeaveFullScreen();
        };
        core.ProcessFailed += (_, e) =>
        {
            if (tab.Closed) return;
            switch (e.ProcessFailedKind)
            {
                case CoreWebView2ProcessFailedKind.BrowserProcessExited:
                    var last = tab.Address;
                    Dispatcher.BeginInvoke(() =>
                    {
                        if (tab.View is { } dead) { Pages.Children.Remove(dead); dead.Dispose(); }
                        tab.View = null;
                        tab.Engine = null;
                        tab.Loading = false;
                        Refresh();
                        if (tab == current && last is not null)
                            Toast("El motor de páginas se cerró.", "Volver a abrir", () => Navigate(tab, last));
                    });
                    break;
                case CoreWebView2ProcessFailedKind.RenderProcessExited or CoreWebView2ProcessFailedKind.RenderProcessUnresponsive:
                    tab.Loading = false;
                    if (tab != current) break;
                    Refresh();
                    Toast("Esta página dejó de responder.", "Recargar", () => tab.Core?.Reload());
                    break;
            }
        };
    }

    private async Task LoadFavicon(Tab tab, CoreWebView2 core)
    {
        try
        {
            if (core.FaviconUri.Length == 0) { tab.Icon = null; RefreshTabs(); return; }
            using var data = await core.GetFaviconAsync(CoreWebView2FaviconImageFormat.Png);
            using var copy = new MemoryStream();
            await data.CopyToAsync(copy);
            if (copy.Length == 0) return;
            copy.Position = 0;
            var image = new BitmapImage();
            image.BeginInit();
            image.CacheOption = BitmapCacheOption.OnLoad;
            image.DecodePixelWidth = 32;
            image.StreamSource = copy;
            image.EndInit();
            image.Freeze();
            tab.Icon = image;
            if (!tab.Closed) RefreshTabs();
        }
        catch (Exception ex) when (ex is COMException or InvalidOperationException or NotSupportedException or FileFormatException or IOException)
        {
            // The tab keeps its letter.
        }
    }

    // Protection

    /// <summary>Only kinds of request that carry ads or trackers stop to be checked. Styles and fonts go straight through.</summary>
    private void WatchRequests(Tab tab, CoreWebView2 core)
    {
        foreach (var kind in new[]
        {
            CoreWebView2WebResourceContext.Document, CoreWebView2WebResourceContext.Script, CoreWebView2WebResourceContext.Image,
            CoreWebView2WebResourceContext.XmlHttpRequest, CoreWebView2WebResourceContext.Fetch, CoreWebView2WebResourceContext.Media,
            CoreWebView2WebResourceContext.Ping, CoreWebView2WebResourceContext.EventSource, CoreWebView2WebResourceContext.Websocket,
            CoreWebView2WebResourceContext.Other
        })
            core.AddWebResourceRequestedFilter("*", kind, CoreWebView2WebResourceRequestSourceKinds.All);

        core.WebResourceRequested += (_, e) =>
        {
            if (tab.Address is not { } top || !shield.Enabled || !Address.TryWebUri(e.Request.Uri, out var resource)) return;
            if (e.ResourceContext == CoreWebView2WebResourceContext.Document && resource == top) return;
            if (!shield.Blocks(resource, top.IdnHost)) return;
            e.Response = core.Environment.CreateWebResourceResponse(null, 204, "No Content", "Cache-Control: no-store");
            tab.Blocked++;
            if (!privateBrowsing) blocked++;
        };
    }

    private async void HideAdSlots(Tab tab, CoreWebView2 core)
    {
        if (tab.Address is not { } page || !shield.Protects(page.IdnHost)) return;
        try { await core.ExecuteScriptAsync(shield.CosmeticScript); }
        catch (Exception ex) when (ex is InvalidOperationException or COMException)
        {
            // The document can be replaced while the script is running.
        }
    }

    private async void RecordVisit(LibraryEntry entry)
    {
        try { await library.Visit(entry); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            Toast("No se pudo guardar la visita en el historial.");
        }
    }

    /// <summary>Once a minute: saves the blocked count, and puts to sleep the tabs that have not been seen for a while.</summary>
    private async void Upkeep()
    {
        if (!privateBrowsing && blocked != blockedSaved && SaveSettings(settings with { Blocked = blocked })) blockedSaved = blocked;
        foreach (var tab in tabs.ToArray())
        {
            if (tab.View is not { Visibility: not Visibility.Visible } || tab.Core is not { IsSuspended: false, IsDocumentPlayingAudio: false } core) continue;
            if (tab.Loading || DateTime.UtcNow - tab.HiddenSince < SuspendAfter) continue;
            try { await core.TrySuspendAsync(); }
            catch (Exception ex) when (ex is InvalidOperationException or COMException)
            {
                // The tab came back to the front in the meantime.
            }
        }
    }

    // Tab strip

    private sealed record TabFace(FlatButton Button, Image Image, TextBlock Letter, TextBlock Name, FlatButton Close);
    private readonly Dictionary<Tab, TabFace> faces = [];

    private void RefreshTabs()
    {
        foreach (var gone in faces.Keys.Except(tabs).ToArray())
        {
            Strip.Children.Remove(faces[gone].Button);
            faces.Remove(gone);
        }
        Strip.Visibility = tabs.Count > 1 && fullScreen is null ? Visibility.Visible : Visibility.Collapsed;
        for (int index = 0; index < tabs.Count; index++)
        {
            var tab = tabs[index];
            if (!faces.TryGetValue(tab, out var face))
            {
                face = faces[tab] = CreateFace(tab);
                Strip.Children.Insert(Math.Min(index, Strip.Children.Count), face.Button);
                face.Button.Appear(0, 160);
            }
            else if (Strip.Children.IndexOf(face.Button) != index)
            {
                Strip.Children.Remove(face.Button);
                Strip.Children.Insert(index, face.Button);
            }
            string name = tab.Name;
            face.Name.Text = name;
            face.Name.Brush(TextBlock.ForegroundProperty, tab == current ? "Ink" : "Muted");
            face.Image.Source = tab.AtHome ? null : tab.Icon;
            face.Letter.Text = face.Image.Source is null ? name[..1].ToUpperInvariant() : "";
            face.Button.Named(name).ToolTip = name;
            if (tab == current) face.Button.Brush(BackgroundProperty, "Surface");
            else face.Button.Background = System.Windows.Media.Brushes.Transparent;
        }
    }

    private TabFace CreateFace(Tab tab)
    {
        var image = new Image { Width = 16, Height = 16 };
        System.Windows.Media.RenderOptions.SetBitmapScalingMode(image, System.Windows.Media.BitmapScalingMode.HighQuality);
        var letter = Ui.Text("", 12, "Muted", 600);
        letter.HorizontalAlignment = HorizontalAlignment.Center;
        var name = Ui.Text("", 13).OneLine();
        name.Margin = new Thickness(9, 0, 4, 0);
        var close = Ui.IconButton("x", "Cerrar pestaña", () => CloseTab(tab), 22, 13);
        close.Radius = new CornerRadius(7);
        close.Opacity = 0;

        var grid = new Grid();
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(16) });
        grid.ColumnDefinitions.Add(new ColumnDefinition());
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        grid.Add(new Grid { Children = { letter, image } });
        grid.Add(name, column: 1);
        grid.Add(close, column: 2);
        var button = new FlatButton
        {
            Content = grid, Margin = new Thickness(2, 0, 2, 0), Padding = new Thickness(11, 0, 6, 0), Presses = false,
            HorizontalContentAlignment = HorizontalAlignment.Stretch
        };
        button.MouseEnter += (_, _) => close.Opacity = 1;
        button.MouseLeave += (_, _) => close.Opacity = 0;
        close.GotKeyboardFocus += (_, _) => close.Opacity = 1;
        close.LostKeyboardFocus += (_, _) => close.Opacity = button.IsMouseOver ? 1 : 0;
        // Selecting on press, like other browsers, feels faster than waiting for the release.
        button.PreviewMouseLeftButtonDown += (_, _) => { if (!close.IsMouseOver && tab != current) Select(tab); };
        button.Click += (_, _) => { if (tab != current) Select(tab); };
        button.MouseUp += (_, e) =>
        {
            if (e.ChangedButton != MouseButton.Middle) return;
            e.Handled = true;
            CloseTab(tab);
        };
        button.PreviewMouseMove += (_, e) =>
        {
            if (e.LeftButton != MouseButtonState.Pressed || !button.IsMouseCaptured) return;
            int target = Math.Clamp((int)(e.GetPosition(Strip).X / Math.Max(1, button.ActualWidth + 4)), 0, tabs.Count - 1);
            int index = tabs.IndexOf(tab);
            if (target == index) return;
            tabs.RemoveAt(index);
            tabs.Insert(target, tab);
            // Moving the others leaves this one in place, so it keeps the mouse.
            for (int position = 0; position < tabs.Count; position++)
            {
                var other = faces[tabs[position]].Button;
                if (other == button) continue;
                Strip.Children.Remove(other);
                Strip.Children.Insert(position, other);
            }
        };
        return new(button, image, letter, name, close);
    }
}
