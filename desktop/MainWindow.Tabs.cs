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
        else if (tab.Sleeping) Wake(tab);
        else tab.View?.Focus();
    }

    // Session

    private string SessionPath => Path.Combine(profile, "session.json");
    private readonly System.Windows.Threading.DispatcherTimer sessionTimer = new() { Interval = TimeSpan.FromSeconds(2) };
    private Session? savedSession;
    private bool forgetSession;

    /// <summary>Puts back the tabs from the last time. Only the one in front loads. An address given by another program goes in its own tab.</summary>
    private Tab? RestoreSession(Uri? first)
    {
        Tab? selected = null;
        if (!privateBrowsing && settings.Restore && Session.Load(SessionPath) is { Tabs: { } saved } session)
        {
            for (int index = 0; index < saved.Count; index++)
            {
                if (saved[index] is not { Url: { } url } entry || !Address.TryWebUri(url, out var page)) continue;
                var tab = AddTab(select: false);
                (tab.AtHome, tab.Sleeping, tab.Address, tab.Title) = (entry.Home, true, page, entry.Title ?? "");
                if (index <= session.Current || selected is null) selected = tab;
            }
        }
        if (first is null) return selected;
        var opened = AddTab(select: false);
        (opened.AtHome, opened.Sleeping, opened.Address) = (false, true, first);
        return opened;
    }

    private void Wake(Tab tab)
    {
        if (tab.Address is not { } page) return;
        string title = tab.Title;
        Navigate(tab, page);
        // The name stays until the page brings its own.
        tab.Title = title;
        RefreshTabs();
    }

    private void SaveSession()
    {
        if (privateBrowsing || libraryLoadFailed) return;
        var open = forgetSession || !settings.Restore ? [] : tabs.Where(tab => tab.Address is not null).ToList();
        var updated = new Session(open.Select(tab => new SavedTab(tab.Address!.AbsoluteUri, tab.Title, tab.AtHome)).ToList(), Math.Max(0, open.IndexOf(current)));
        if (savedSession is { } before && before.Current == updated.Current && before.Tabs.SequenceEqual(updated.Tabs)) return;
        try
        {
            ProfileFiles.SaveText(SessionPath, System.Text.Json.JsonSerializer.Serialize(updated, ProfileJson.Default.Session));
            savedSession = updated;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            // The next change tries again.
        }
    }

    private void StepTab(int step) => Select(tabs[(tabs.IndexOf(current) + step + tabs.Count) % tabs.Count]);

    private void CloseTab(Tab tab)
    {
        if (tabs.Count == 1)
        {
            // Closing the last tab, unlike closing the window, means being done with it.
            forgetSession = true;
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
        tab.AtHome = tab.Sleeping = false;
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
        else if (current.Sleeping) Wake(current);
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
            await UpdateVideoScript(tab, view.CoreWebView2);
            if (tab.Closed) return null;
            ApplyTheme(tab);
            view.ZoomFactor = PageZoom;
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
        core.DownloadStarting += (_, e) => StartDownload(tab, core, e);
        WatchRequests(tab, core);

        core.NavigationStarting += (_, e) =>
        {
            if (!Address.TryWebUri(e.Uri, out var destination))
            {
                // about:blank is where every tab, and many pop-up windows, begin.
                e.Cancel = e.Uri != "about:blank";
                return;
            }
            if (UpgradesToHttps(tab, destination))
            {
                e.Cancel = true;
                tab.Upgraded = destination.IdnHost;
                var secure = new UriBuilder(destination) { Scheme = "https", Port = 443 }.Uri;
                Dispatcher.BeginInvoke(() => { if (!tab.Closed) core.Navigate(secure.AbsoluteUri); });
                return;
            }
            if (tab.Navigation != e.NavigationId)
            {
                tab.Blocked = 0;
                tab.BlockedAddresses.Clear();
            }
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
        core.ContentLoading += (_, _) =>
        {
            // From here on the page paints. One that sets no background expects white, also in the dark theme.
            if (tab.Address is not null && tab.View is { } view) view.DefaultBackgroundColor = System.Drawing.Color.White;
            HideAds(tab, core, site: true);
        };
        core.DOMContentLoaded += (_, _) => HideAds(tab, core, site: true);
        core.NavigationCompleted += (_, e) =>
        {
            if (e.NavigationId != tab.Navigation) return;
            tab.Loading = false;
            if (!e.IsSuccess && tab.Upgraded is { } host && tab.Address is { } failed && failed.IdnHost == host && IsConnectionFailure(e.WebErrorStatus))
            {
                insecureHosts.Add(host);
                tab.Upgraded = null;
                Navigate(tab, new UriBuilder(failed) { Scheme = "http", Port = 80 }.Uri);
                return;
            }
            tab.Upgraded = null;
            // A link that turned out to be a download leaves the page as it was.
            if (!e.IsSuccess && Address.TryWebUri(core.Source, out var stayed) && stayed != tab.Address)
            {
                tab.Address = tab.Loaded = stayed;
                tab.Title = core.DocumentTitle;
            }
            if (e.IsSuccess) KeepHidingAds(tab, core);
            if (e.IsSuccess) CheckPremium(tab, core);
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

    private void WatchRequests(Tab tab, CoreWebView2 core)
    {
        // One filter for everything: with a separate filter for each kind, WebView2 stops raising the event.
        core.AddWebResourceRequestedFilter("*", CoreWebView2WebResourceContext.All, CoreWebView2WebResourceRequestSourceKinds.All);
        core.WebResourceRequested += (_, e) =>
        {
            if (tab.Address is not { } top || !shield.Enabled || !Address.TryWebUri(e.Request.Uri, out var resource)) return;
            if (e.ResourceContext == CoreWebView2WebResourceContext.Document && resource == top) return;
            if (!shield.Blocks(resource, top.IdnHost)) return;
            e.Response = core.Environment.CreateWebResourceResponse(null, 204, "No Content", "Cache-Control: no-store");
            tab.Blocked++;
            if (tab.BlockedAddresses.Count < 500) tab.BlockedAddresses.Add(e.Request.Uri);
            if (!privateBrowsing) blocked++;
        };
    }

    /// <summary>Hides what is known for the site, then what its classes and ids ask for. Later passes only look for what is new.</summary>
    private async void HideAds(Tab tab, CoreWebView2 core, bool site)
    {
        if (tab.Address is not { } page || !shield.Protects(page.IdnHost)) return;
        try
        {
            var selectors = site ? shield.Cosmetics.ForHost(page.IdnHost) : [];
            // Each round can bring new classes. Two are enough: the second asks for the rules of what the first found.
            for (int round = 0; round < 2; round++)
            {
                string result = await core.ExecuteScriptAsync(
                    $"{shield.HideScript}({Json(selectors)},{Json(tab.BlockedAddresses.ToList())})");
                if (tab.Closed || tab.Address?.IdnHost != page.IdnHost) return;
                var tokens = System.Text.Json.JsonSerializer.Deserialize(result, ProfileJson.Default.StringArray) ?? [];
                selectors = shield.Cosmetics.ForTokens(page.IdnHost, tokens);
                if (selectors.Count == 0) return;
            }
        }
        catch (Exception ex) when (ex is InvalidOperationException or COMException or System.Text.Json.JsonException)
        {
            // The document can be replaced while the script is running.
        }
    }

    private static string Json(List<string> values) => System.Text.Json.JsonSerializer.Serialize(values, ProfileJson.Default.ListString);

    /// <summary>Pages often bring more ads after they load, and as the person reads.</summary>
    private async void KeepHidingAds(Tab tab, CoreWebView2 core)
    {
        ulong navigation = tab.Navigation;
        foreach (int seconds in new[] { 1, 2, 5, 10, 20, 40 })
        {
            await Task.Delay(TimeSpan.FromSeconds(seconds));
            if (tab.Closed || tab.Navigation != navigation) return;
            if (tab.View?.Visibility == Visibility.Visible) HideAds(tab, core, site: false);
        }
    }

    /// <summary>The logo of YouTube says whether the account has Premium. The answer is kept, so later pages start untouched.</summary>
    private async void CheckPremium(Tab tab, CoreWebView2 core)
    {
        if (!shield.Enabled || tab.Address is not { } page || AdShield.NormalizeHost(page.IdnHost) != "www.youtube.com") return;
        try
        {
            string logo = await core.ExecuteScriptAsync("window.ytInitialData?.topbar?.desktopTopbarRenderer?.logo?.topbarLogoRenderer?.iconImage?.iconType || ''");
            bool premium = logo == "\"YOUTUBE_PREMIUM_LOGO\"";
            // A page without a logo says nothing about the account.
            if (logo is "\"\"" or "null" || premium == shield.YouTubePremium) return;
            shield.SetYouTubePremium(premium);
            Refresh();
            foreach (var other in tabs.ToArray())
            {
                if (other.Core is not { } open) continue;
                if (other.Address is { } address && AdShield.IsYouTube(address.IdnHost)) ReloadProtected(other, open);
                else await UpdateVideoScript(other, open);
            }
        }
        catch (Exception ex) when (ex is InvalidOperationException or COMException or IOException or UnauthorizedAccessException)
        {
            // The next page of YouTube tries again.
        }
    }

    /// <summary>Sites that did not answer over https. They are tried again the next time blank. opens.</summary>
    private static readonly HashSet<string> insecureHosts = [];

    private bool UpgradesToHttps(Tab tab, Uri destination)
    {
        if (destination is not { Scheme: "http", IsDefaultPort: true, HostNameType: UriHostNameType.Dns } || destination.IsLoopback) return false;
        string host = destination.IdnHost;
        // Names without a dot, .local and .lan are machines on the person's own network.
        if (!host.Contains('.') || host.EndsWith(".local", StringComparison.Ordinal) || host.EndsWith(".lan", StringComparison.Ordinal)) return false;
        // A site that answers https by going back to http would go around forever.
        if (tab.Upgraded == host) insecureHosts.Add(host);
        return !insecureHosts.Contains(host);
    }

    private static bool IsConnectionFailure(CoreWebView2WebErrorStatus error) => error is not (CoreWebView2WebErrorStatus.HostNameNotResolved
        or CoreWebView2WebErrorStatus.Disconnected or CoreWebView2WebErrorStatus.OperationCanceled);

    /// <summary>Runs before the first page, and again when protection changes.</summary>
    private async Task UpdateVideoScript(Tab tab, CoreWebView2 core)
    {
        if (tab.VideoScript is { } old) core.RemoveScriptToExecuteOnDocumentCreated(old);
        tab.VideoScript = null;
        if (shield.YouTubeScript is { } script) tab.VideoScript = await core.AddScriptToExecuteOnDocumentCreatedAsync(script);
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

    private sealed record TabFace(FlatButton Button, Image Image, Desktop.Icon House, TextBlock Letter, TextBlock Name, FlatButton Close);
    private readonly Dictionary<Tab, TabFace> faces = [];

    private void RefreshTabs()
    {
        // Every change of a tab comes through here. Saving waits until things settle.
        if (!privateBrowsing && !sessionTimer.IsEnabled) sessionTimer.Start();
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
            face.House.Visibility = tab.AtHome ? Visibility.Visible : Visibility.Collapsed;
            face.Letter.Text = !tab.AtHome && tab.Icon is null ? name[..1].ToUpperInvariant() : "";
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
        var house = Ui.Icon("house", 15, "Muted");
        var name = Ui.Text("", 13).OneLine();
        name.Margin = new Thickness(9, 0, 4, 0);
        var close = Ui.IconButton("x", "Cerrar pestaña", () => CloseTab(tab), 22, 13);
        close.Radius = new CornerRadius(7);
        close.Opacity = 0;

        var grid = new Grid();
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(16) });
        grid.ColumnDefinitions.Add(new ColumnDefinition());
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        grid.Add(new Grid { Children = { letter, house, image } });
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
        // The click of the close button comes up to here too, when its tab is already gone.
        button.Click += (_, e) => { if (e.OriginalSource == button && tab != current) Select(tab); };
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
        return new(button, image, house, letter, name, close);
    }
}
