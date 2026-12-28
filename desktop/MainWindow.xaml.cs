using Microsoft.Web.WebView2.Core;
using Microsoft.Win32;
using System.ComponentModel;
using System.IO;
using System.Text.Json;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Shell;
using System.Windows.Threading;

namespace Blank.Desktop;

/// <summary>The window: its frame, the toolbar and the keyboard. Tabs, screens and popups are in the other parts of the class.</summary>
public partial class MainWindow : Window
{
    private readonly bool privateBrowsing;
    private readonly string profile = App.ProfileFolder;
    private readonly BrowserLibrary library;
    private readonly AdShield shield;
    private Settings settings;
    private List<Shortcut> shortcuts = [];
    private bool shortcutsLoadFailed;
    private bool libraryLoadFailed;
    private Uri? blankSearch;
    private bool dark;

    private readonly FlatButton back;
    private readonly FlatButton forward;
    private readonly FlatButton reload;
    private readonly FlatButton home;
    private readonly FlatButton shieldButton;
    private readonly FlatButton favorite;
    private readonly FlatButton menu;
    private readonly TextBox address = new() { Tag = "Busca o escribe una dirección", FontSize = 14 };
    private readonly Border addressField;
    private readonly Suggestions suggestions;
    private readonly DispatcherTimer upkeep = new() { Interval = TimeSpan.FromMinutes(1) };

    private string SettingsPath => Path.Combine(profile, "settings.json");
    private string ShortcutsPath => Path.Combine(profile, "shortcuts.json");
    private string BlankSearchPath => Path.Combine(profile, "search.txt");

    internal MainWindow(bool privateBrowsing, Uri? first = null)
    {
        this.privateBrowsing = privateBrowsing;
        settings = Settings.Load(SettingsPath);
        blocked = settings.Blocked;
        dark = privateBrowsing || Theme.IsDark(settings.Theme);
        Theme.Apply(Resources, dark);
        shield = new AdShield(profile, privateBrowsing);
        downloads = new DownloadList(privateBrowsing ? null : Path.Combine(profile, "downloads.json"));
        widgets = new WidgetStore(Path.Combine(profile, "widgets.json"));
        widgetRuntime = new WidgetRuntime(() => App.Engine(privateBrowsing: false));
        pageReader = new PageReader(() => App.Engine(privateBrowsing: false), shield.Blocks);
        library = new BrowserLibrary(Path.Combine(profile, "library.json"));
        LoadProfile();

        InitializeComponent();
        Title = WindowTitle;
        ApplyScale();
        Width = Math.Min(settings.Width > 0 ? settings.Width : 1180 * Ui.Scale, SystemParameters.WorkArea.Width);
        Height = Math.Min(settings.Height > 0 ? settings.Height : 780 * Ui.Scale, SystemParameters.WorkArea.Height);
        if (settings.Maximized && !privateBrowsing) WindowState = WindowState.Maximized;

        back = Ui.IconButton("arrow-left", "Atrás", GoBack);
        forward = Ui.IconButton("arrow-right", "Adelante", GoForward);
        reload = Ui.IconButton("rotate-cw", "Recargar", ReloadOrStop, iconSize: 16);
        home = Ui.IconButton("house", "Inicio", ShowHome);
        foreach (var button in new[] { back, forward, reload, home }) Leading.Children.Add(button);

        shieldButton = Ui.IconButton("shield", "Protección contra anuncios y rastreo", ShowShield, 30, 16);
        favorite = Ui.IconButton("star", "Guardar en favoritos", ToggleFavorite, 30, 16);
        shieldButton.Margin = new Thickness(3, 0, 0, 0);
        favorite.Margin = new Thickness(0, 0, 3, 0);
        favorite.Cursor = shieldButton.Cursor = Cursors.Arrow;
        addressField = Ui.Field(address.Named("Dirección o búsqueda"), 38, shieldButton, favorite);
        AddressArea.Children.Add(addressField);
        address.GotKeyboardFocus += (_, _) =>
        {
            address.TextAlignment = TextAlignment.Left;
            suggestions!.Show(current?.Address?.AbsoluteUri ?? "");
            address.SelectAll();
        };
        // Without this, the click that focuses the field would also clear the selection.
        address.PreviewMouseLeftButtonDown += (_, e) =>
        {
            if (address.IsKeyboardFocused) return;
            e.Handled = true;
            address.Focus();
        };
        address.LostKeyboardFocus += (_, _) => ShowAddress();
        suggestions = new Suggestions(address, addressField, Root, Suggest, SubmitAddress);

        downloadsButton = new FlatButton
        {
            Width = 36, Height = 36, Visibility = Visibility.Collapsed, ToolTip = "Descargas",
            Content = new Grid { Children = { downloadRing, Ui.Icon("download", 16) } }
        }.Named("Descargas");
        downloadsButton.Click += (_, _) => ShowDownloadPanel();
        progressTimer.Tick += (_, _) => MeasureDownloads();
        Trailing.Children.Add(downloadsButton);
        Trailing.Children.Add(Ui.IconButton("plus", "Nueva pestaña", () => NewTab()));
        menu = Ui.IconButton("ellipsis", "Menú", ShowMenu);
        Trailing.Children.Add(menu);
        if (privateBrowsing)
        {
            var badge = new Border
            {
                CornerRadius = new CornerRadius(9), Padding = new Thickness(10, 5, 12, 5), Margin = new Thickness(0, 0, 6, 0),
                Child = new StackPanel { Orientation = Orientation.Horizontal, Children = { Ui.Icon("eye-off", 14, "Muted"), Ui.Text("  Privada", 12.5, "Muted", 500) } }
            }.Brush(Border.BackgroundProperty, "Surface");
            Trailing.Children.Insert(0, badge);
        }

        Minimize.Content = CaptionIcon("M5 12H19");
        CloseWindow.Content = CaptionIcon("M6 6L18 18M18 6L6 18");
        Minimize.Click += (_, _) => SystemCommands.MinimizeWindow(this);
        Maximize.Click += (_, _) => ToggleMaximized();
        CloseWindow.Click += (_, _) => Close();
        CloseWindow.MouseEnter += (_, _) => CloseWindow.Brush(BackgroundProperty, "Orange");
        CloseWindow.MouseLeave += (_, _) => CloseWindow.Background = Brushes.Transparent;
        StateChanged += (_, _) => FitFrame();
        FitFrame();

        BuildHome();
        current = RestoreSession(first) ?? AddTab(select: true);
        Refresh();
        ContentRendered += (_, _) => Start(first);
        Deactivated += (_, _) => popup?.SetCurrentValue(System.Windows.Controls.Primitives.Popup.IsOpenProperty, false);
        upkeep.Tick += (_, _) => Upkeep();
        SystemEvents.UserPreferenceChanged += SystemPreferenceChanged;
    }

    private string WindowTitle => privateBrowsing ? "blank. · Privada" : "blank.";

    private static Icon CaptionIcon(string shape)
    {
        var geometry = Geometry.Parse(shape);
        geometry.Freeze();
        return new Icon { Data = geometry, Width = 15, Height = 15 };
    }

    /// <summary>The window is already on screen here, so the engine and the lists load behind it.</summary>
    private void Start(Uri? first)
    {
        if (!privateBrowsing) RefreshBlocked();
        _ = Task.Run(() => shield.RefreshLists(allowDownload: !privateBrowsing));
        if (!current.AtHome) Wake(current);
        else
        {
            homeAddress.Focus();
            _ = EngineFor(current);
        }
        upkeep.Start();
        WakeWidgets();
        sessionTimer.Tick += (_, _) => { sessionTimer.Stop(); SaveSession(); };
        if (shortcutsLoadFailed) Toast("No se pudieron leer los accesos directos guardados.");
    }

    private void LoadProfile()
    {
        if (privateBrowsing) return;
        try { library.Load(); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or JsonException) { libraryLoadFailed = true; }
        downloads.Load();
        try { widgets.Load(); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or JsonException) { }
        try { shortcuts = Shortcut.Load(ShortcutsPath); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or JsonException) { shortcutsLoadFailed = true; }
        try
        {
            if (File.Exists(BlankSearchPath) && Address.TrySearchEndpoint(File.ReadAllText(BlankSearchPath), out var saved))
                blankSearch = saved;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { }
    }

    private bool SaveSettings(Settings updated)
    {
        if (privateBrowsing) return false;
        settings = updated;
        try
        {
            settings.Save(SettingsPath);
            return true;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            return false;
        }
    }

    private bool closeAnyway, askingToClose;

    protected override void OnClosing(CancelEventArgs e)
    {
        base.OnClosing(e);
        if (e.Cancel) return;
        if (!closeAnyway && downloads.Active.Any())
        {
            e.Cancel = true;
            if (askingToClose) return;
            askingToClose = true;
            // A window that is closing cannot show a question, so ask after this.
            Dispatcher.BeginInvoke(() =>
            {
                // Closed from the taskbar while minimized, nobody would see the question, and the window would seem stuck.
                if (WindowState == WindowState.Minimized) SystemCommands.RestoreWindow(this);
                Activate();
                if (downloads.Active.Any() && !Sheet.Ask(this, Root, "Hay descargas en curso", "Si cierras la ventana, se cancelan.", "Cerrar", "Seguir"))
                {
                    askingToClose = false;
                    return;
                }
                closeAnyway = true;
                Close();
            });
            return;
        }
        sessionTimer.Stop();
        SaveSession();
        downloads.Save();
        LeaveFullScreen();
        var size = RestoreBounds;
        if (!size.IsEmpty)
            SaveSettings(settings with { Blocked = blocked, Width = size.Width, Height = size.Height, Maximized = WindowState == WindowState.Maximized });
    }

    protected override void OnClosed(EventArgs e)
    {
        base.OnClosed(e);
        SystemEvents.UserPreferenceChanged -= SystemPreferenceChanged;
        upkeep.Stop();
        progressTimer.Stop();
        widgetClock.Stop();
        widgetRuntime.Stop();
        pageReader.Stop();
        foreach (var tab in tabs.ToArray()) Discard(tab);
        ((App)Application.Current).WindowClosed(this);
    }

    internal bool IsPrivate => privateBrowsing;

    internal void OpenFromOutside(Uri? destination)
    {
        if (WindowState == WindowState.Minimized) SystemCommands.RestoreWindow(this);
        Activate();
        if (destination is null) return;
        LeaveFullScreen();
        if (current is not { AtHome: true, Address: null }) Select(AddTab(select: false));
        Navigate(destination);
    }

    // Theme

    private void SystemPreferenceChanged(object sender, UserPreferenceChangedEventArgs e)
    {
        if (e.Category is UserPreferenceCategory.General or UserPreferenceCategory.Color or UserPreferenceCategory.Accessibility)
            Dispatcher.BeginInvoke(ApplyTheme);
    }

    private void ApplyScale()
    {
        Ui.Scale = Theme.TextScale();
        foreach (var part in new FrameworkElement[] { Toolbar, Strip, Home, Screen }) part.Scaled();
        if (WindowChrome.GetWindowChrome(this) is { } chrome) chrome.CaptionHeight = Toolbar.Height * Ui.Scale;
        MinWidth = Math.Min(560 * Ui.Scale, SystemParameters.WorkArea.Width);
        MinHeight = Math.Min(420 * Ui.Scale, SystemParameters.WorkArea.Height);
    }

    private void ApplyTheme()
    {
        if (Theme.TextScale() != Ui.Scale || Toolbar.LayoutTransform.Value.M11 != Ui.Scale) ApplyScale();
        dark = privateBrowsing || Theme.IsDark(settings.Theme);
        Theme.Apply(Resources, dark);
        Native.UseDarkFrame(this, dark);
        foreach (var tab in tabs) ApplyTheme(tab);
    }

    private double PageZoom => Math.Clamp(settings.Zoom, 0.5, 2);

    private void ApplyTheme(Tab tab)
    {
        if (tab.Core is not { } core) return;
        core.Profile.PreferredColorScheme = privateBrowsing || settings.Theme == "system" ? CoreWebView2PreferredColorScheme.Auto
            : dark ? CoreWebView2PreferredColorScheme.Dark : CoreWebView2PreferredColorScheme.Light;
    }

    // Frame

    protected override void OnSourceInitialized(EventArgs e)
    {
        base.OnSourceInitialized(e);
        Native.UseDarkFrame(this, dark);
        FitFrame();
        HwndSource.FromHwnd(new WindowInteropHelper(this).Handle)!.AddHook(FrameMessage);
    }

    /// <summary>Tells Windows where the maximize button is, so Windows 11 offers its snap layouts over it.</summary>
    private nint FrameMessage(nint window, int message, nint wide, nint packed, ref bool handled)
    {
        switch (message)
        {
            case Native.WmNcHitTest when Maximize.IsVisible:
                var point = Maximize.PointFromScreen(Native.ScreenPoint(packed));
                bool over = point.X >= 0 && point.X < Maximize.ActualWidth && point.Y >= 6 && point.Y < Maximize.ActualHeight;
                if (over) Maximize.Brush(BackgroundProperty, "Surface"); else Maximize.Background = Brushes.Transparent;
                if (!over) break;
                handled = true;
                return Native.HitMaximize;
            case Native.WmNcMouseLeave:
                Maximize.Background = Brushes.Transparent;
                break;
            case Native.WmNcLeftDown when wide == Native.HitMaximize:
                handled = true;
                break;
            case Native.WmNcLeftUp when wide == Native.HitMaximize:
                handled = true;
                ToggleMaximized();
                break;
        }
        return 0;
    }

    private void ToggleMaximized()
    {
        if (WindowState == WindowState.Maximized) SystemCommands.RestoreWindow(this);
        else SystemCommands.MaximizeWindow(this);
    }

    private void FitFrame()
    {
        bool maximized = WindowState == WindowState.Maximized;
        Root.Margin = new Thickness(maximized && fullScreen is null ? Native.MaximizedOverhang(VisualTreeHelper.GetDpi(this).DpiScaleX) : 0);
        Maximize.Content = CaptionIcon(maximized ? "M5 9H15V19H5ZM9 9V5H19V15H15" : "M6 6H18V18H6Z");
        Maximize.Named(maximized ? "Restaurar" : "Maximizar");
    }

    private (WindowState State, WindowChrome Chrome)? fullScreen;

    private void EnterFullScreen()
    {
        if (fullScreen is not null) return;
        fullScreen = (WindowState, WindowChrome.GetWindowChrome(this));
        Toolbar.Visibility = Strip.Visibility = Visibility.Collapsed;
        Root.RowDefinitions[2].Height = new GridLength(0);
        // Windows only covers the taskbar when a window without a frame is maximized from its normal state.
        WindowChrome.SetWindowChrome(this, null);
        WindowState = WindowState.Normal;
        WindowStyle = WindowStyle.None;
        ResizeMode = ResizeMode.NoResize;
        WindowState = WindowState.Maximized;
    }

    private void LeaveFullScreen()
    {
        if (fullScreen is not { } before) return;
        fullScreen = null;
        WindowState = WindowState.Normal;
        ResizeMode = ResizeMode.CanResize;
        WindowStyle = WindowStyle.SingleBorderWindow;
        WindowChrome.SetWindowChrome(this, before.Chrome);
        WindowState = before.State;
        Root.RowDefinitions[2].Height = new GridLength(2);
        Toolbar.Visibility = Visibility.Visible;
        FitFrame();
        Refresh();
    }

    // Toolbar

    /// <summary>Brings the toolbar, the tabs and the visible page in line with the current tab.</summary>
    private void Refresh()
    {
        bool page = !current.AtHome && screen is null;
        foreach (var tab in tabs)
        {
            bool visible = tab == current && page;
            if (tab.View is not { } view) continue;
            if (visible == (view.Visibility == Visibility.Visible)) continue;
            view.Visibility = visible ? Visibility.Visible : Visibility.Hidden;
            tab.HiddenSince = DateTime.UtcNow;
            if (tab.Core is { } core)
                core.MemoryUsageTargetLevel = visible ? CoreWebView2MemoryUsageTargetLevel.Normal : CoreWebView2MemoryUsageTargetLevel.Low;
        }
        Home.Visibility = current.AtHome && screen is null ? Visibility.Visible : Visibility.Collapsed;
        Screen.Visibility = screen is null ? Visibility.Collapsed : Visibility.Visible;
        if (fullScreen is not null) return;

        bool navigation = page || current.AtHome && current.Address is not null || screen is not null;
        Leading.Visibility = navigation ? Visibility.Visible : Visibility.Hidden;
        AddressArea.Visibility = page ? Visibility.Visible : Visibility.Hidden;
        back.IsEnabled = page || screen is not null;
        forward.IsEnabled = page ? current.Core?.CanGoForward == true : screen is null && current.AtHome && current.Address is not null;
        reload.IsEnabled = page && current.Core is not null;
        ((Icon)reload.Content).Data = Ui.Glyph(current.Loading ? "x" : "rotate-cw");
        reload.Named(current.Loading ? "Detener" : "Recargar").ToolTip = current.Loading ? "Detener" : "Recargar";
        ShowAddress();
        ShowProgress();

        bool protects = current.Address is { } shown && shield.Protects(shown.IdnHost);
        ((Icon)shieldButton.Content).Data = Ui.Glyph(protects ? "shield" : "shield-off");
        bool saved = current.Loaded is { } loaded && library.IsFavorite(loaded);
        favorite.Visibility = privateBrowsing ? Visibility.Collapsed : Visibility.Visible;
        favorite.IsEnabled = current.Loaded is not null && !libraryLoadFailed;
        var star = (Icon)favorite.Content;
        star.Filled = saved;
        star.Brush(Desktop.Icon.ForegroundProperty, saved ? "Orange" : "Ink");
        favorite.Named(saved ? "Quitar de favoritos" : "Guardar en favoritos").ToolTip = saved ? "Quitar de favoritos" : "Guardar en favoritos";

        Title = page ? $"{current.Name} · {WindowTitle}" : WindowTitle;
        RefreshTabs();
    }

    private void ShowAddress()
    {
        if (address.IsKeyboardFocused) return;
        address.TextAlignment = TextAlignment.Center;
        address.Text = current.Address is { } shown ? Address.Display(shown) : "";
    }

    private bool progressShown;

    private void ShowProgress()
    {
        bool loading = current.Loading && !current.AtHome && screen is null;
        if (loading == progressShown) return;
        progressShown = loading;
        if (loading)
        {
            Progress.BeginAnimation(OpacityProperty, null);
            Progress.Opacity = 1;
            ProgressScale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(0.04, 0.85, TimeSpan.FromSeconds(6))
                { EasingFunction = new ExponentialEase { EasingMode = EasingMode.EaseOut, Exponent = 5 } });
            return;
        }
        ProgressScale.BeginAnimation(ScaleTransform.ScaleXProperty, new DoubleAnimation(1, TimeSpan.FromMilliseconds(140)));
        Progress.BeginAnimation(OpacityProperty, new DoubleAnimation(0, TimeSpan.FromMilliseconds(220)) { BeginTime = TimeSpan.FromMilliseconds(120) });
    }

    // Keyboard

    protected override void OnPreviewKeyDown(KeyEventArgs e)
    {
        base.OnPreviewKeyDown(e);
        if (!e.Handled) e.Handled = RunShortcut(e.Key == Key.System ? e.SystemKey : e.Key, Keyboard.Modifiers);
    }

    private bool RunShortcut(Key key, ModifierKeys keys)
    {
        const ModifierKeys controlShift = ModifierKeys.Control | ModifierKeys.Shift;
        switch (keys, key)
        {
            case (ModifierKeys.Control, Key.T): NewTab(); return true;
            case (ModifierKeys.Control, Key.W): CloseTab(current); return true;
            case (controlShift, Key.T): ReopenTab(); return true;
            case (controlShift, Key.N): OpenPrivateWindow(); return true;
            case (ModifierKeys.Control, Key.Tab or Key.PageDown): StepTab(1); return true;
            case (controlShift, Key.Tab): StepTab(-1); return true;
            case (ModifierKeys.Control, Key.PageUp): StepTab(-1); return true;
            case (ModifierKeys.Control, >= Key.D1 and <= Key.D9):
                int index = key == Key.D9 ? tabs.Count - 1 : key - Key.D1;
                if (index < tabs.Count) Select(tabs[index]);
                return true;
            case (ModifierKeys.Control, Key.L) or (ModifierKeys.None, Key.F6): FocusAddress(); return true;
            case (ModifierKeys.Control, Key.R) or (ModifierKeys.None, Key.F5): Reload(); return true;
            case (ModifierKeys.Control, Key.D): ToggleFavorite(); return true;
            case (ModifierKeys.Control, Key.H): ShowLibrary(history: true); return true;
            case (ModifierKeys.Control, Key.J): ShowDownloads(); return true;
            case (ModifierKeys.Alt, Key.Left): GoBack(); return true;
            case (ModifierKeys.Alt, Key.Right): GoForward(); return true;
            case (ModifierKeys.Alt, Key.Home): ShowHome(); return true;
            case (ModifierKeys.None, Key.F11):
                if (fullScreen is null) EnterFullScreen(); else LeaveFullScreen();
                return true;
            case (ModifierKeys.None, Key.Escape) when popup?.IsOpen == true: ClosePopup(); return true;
            case (ModifierKeys.None, Key.Escape) when screen is not null: CloseScreen(); return true;
            case (ModifierKeys.None, Key.Escape) when address.IsKeyboardFocused: current.View?.Focus(); return true;
            default: return false;
        }
    }

    private void FocusAddress()
    {
        if (screen is not null) CloseScreen();
        var input = current.AtHome ? homeAddress : address;
        input.Focus();
        input.SelectAll();
    }
}
