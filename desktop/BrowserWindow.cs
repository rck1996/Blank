using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;
using System.Text.Json;
using static Blank.Desktop.Chrome;

namespace Blank.Desktop;

internal sealed class BrowserWindow : Form
{
    private readonly string profile;
    private readonly bool privateBrowsing;
    private readonly TextBox address = new();
    private readonly TextBox homeAddress = new();
    private readonly Panel home = new() { Dock = DockStyle.Fill };
    private readonly WebView2 page = new() { Dock = DockStyle.Fill, Visible = false };
    private readonly Label status = new() { Dock = DockStyle.Bottom, Height = 26, Padding = new Padding(12, 0, 0, 0), AutoEllipsis = true };
    private readonly Label searchProvider = new() { Dock = DockStyle.Fill, TextAlign = ContentAlignment.MiddleCenter };
    private readonly TableLayoutPanel shortcutsGrid = new()
    {
        Dock = DockStyle.Fill, ColumnCount = 4, Margin = new Padding(0, 10, 0, 0),
        AccessibleName = "Accesos directos"
    };
    private readonly AddressField addressField;
    private readonly Button back;
    private readonly Button forward;
    private readonly Button reload;
    private readonly Button go;
    private readonly Button favorite;
    private readonly Button protection;
    private readonly Button homeGo;
    private readonly Bitmap wordmark;
    private readonly BrowserLibrary library;
    private readonly AdShield shield;
    private List<Shortcut> shortcuts;
    private bool shortcutsLoadFailed;
    private Uri? searchEndpoint;
    private Uri? loadedAddress;
    private bool libraryLoadFailed;
    private ulong navigationId;
    private Uri? shieldPage;
    private int blockedOnPage;

    internal BrowserWindow(string? profileDirectory = null, bool privateBrowsing = false)
    {
        this.privateBrowsing = privateBrowsing;
        profile = profileDirectory ?? Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Blank");
        shield = new AdShield(profile, privateBrowsing);
        _ = shield.RefreshFiltersAsync(allowDownload: !privateBrowsing);
        library = new BrowserLibrary(Path.Combine(profile, "library.json"));
        try { if (!privateBrowsing) library.Load(); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or JsonException)
        {
            libraryLoadFailed = true;
        }
        try
        {
            shortcuts = privateBrowsing ? [] : Shortcut.Load(ShortcutsPath);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or JsonException)
        {
            shortcuts = [];
            shortcutsLoadFailed = true;
        }
        Text = WindowTitle;
        Size = new Size(1100, 740);
        MinimumSize = new Size(privateBrowsing ? 665 : 860, 545);
        StartPosition = FormStartPosition.CenterScreen;
        BackColor = Cream;
        ForeColor = Ink;
        Font = new Font("Segoe UI", 10);
        AutoScaleMode = AutoScaleMode.Dpi;
        using (var stream = typeof(BrowserWindow).Assembly.GetManifestResourceStream("Blank.Wordmark")!)
        using (var logo = new Bitmap(stream))
            wordmark = new Bitmap(logo);

        var bar = new TableLayoutPanel
        {
            Dock = DockStyle.Top, Height = 64, Padding = new Padding(20, 11, 20, 11),
            ColumnCount = 11, RowCount = 1, BackColor = Cream
        };
        bar.Paint += (_, e) =>
        {
            using var pen = new Pen(Line);
            e.Graphics.DrawLine(pen, 0, bar.Height - 1, bar.Width, bar.Height - 1);
        };
        foreach (int width in new[] { 86, 38, 38, 42, 0, 48, privateBrowsing ? 0 : 36, 102,
            privateBrowsing ? 0 : 88, privateBrowsing ? 0 : 86, 78 })
            bar.ColumnStyles.Add(width == 0
                ? new ColumnStyle(SizeType.Percent, 100)
                : new ColumnStyle(SizeType.Absolute, width));
        bar.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        var homeLink = new Button
        {
            Dock = DockStyle.Fill, Margin = new Padding(0, 0, 8, 0),
            FlatStyle = FlatStyle.Flat, AccessibleName = "Inicio", BackColor = Cream,
            BackgroundImage = wordmark, BackgroundImageLayout = ImageLayout.Zoom
        };
        homeLink.FlatAppearance.BorderSize = 0;
        homeLink.Click += (_, _) => ShowHome();
        bar.Controls.Add(homeLink, 0, 0);
        back = Button("←", "Atrás", () => page.CoreWebView2?.GoBack());
        forward = Button("→", "Adelante", () => page.CoreWebView2?.GoForward());
        reload = Button("↻", "Recargar", () => page.CoreWebView2?.Reload());
        go = Button("Ir", "Abrir dirección o buscar", () => SubmitAddress(address));
        bar.Controls.Add(back, 1, 0);
        bar.Controls.Add(forward, 2, 0);
        bar.Controls.Add(reload, 3, 0);
        addressField = CreateAddressField(address, "Dirección o búsqueda");
        addressField.Margin = new Padding(9, 0, 4, 0);
        bar.Controls.Add(addressField, 4, 0);
        bar.Controls.Add(go, 5, 0);
        favorite = Button("☆", "Guardar en favoritos", ToggleFavorite);
        bar.Controls.Add(favorite, 6, 0);
        protection = Button("Protección", "Protección contra anuncios y rastreo", ShowProtection);
        bar.Controls.Add(protection, 7, 0);
        if (!privateBrowsing)
        {
            bar.Controls.Add(Button("Biblioteca", "Abrir biblioteca", () => ShowLibrary()), 8, 0);
            bar.Controls.Add(Button("Buscador", "Configurar buscador", ConfigureSearch), 9, 0);
        }
        bar.Controls.Add(Button(privateBrowsing ? "Cerrar" : "Privada",
            privateBrowsing ? "Cerrar sesión privada" : "Nueva ventana privada",
            privateBrowsing ? Close : OpenPrivateWindow), 10, 0);

        homeGo = Button("Buscar", "Buscar desde inicio", () => SubmitAddress(homeAddress), primary: true);
        BuildHome();
        var content = new Panel { Dock = DockStyle.Fill };
        content.Controls.Add(home);
        content.Controls.Add(page);
        Controls.Add(content);
        Controls.Add(status);
        Controls.Add(bar);
        go.Enabled = false;
        address.Enabled = false;
        homeGo.Enabled = false;
        homeAddress.Enabled = false;
        ShowHome();
        Shown += async (_, _) => await InitializeBrowser();
    }

    private AddressField CreateAddressField(TextBox input, string label)
    {
        input.PlaceholderText = "Buscar o escribir una dirección";
        input.AccessibleName = label;
        input.KeyDown += (_, e) =>
        {
            if (e.KeyCode != Keys.Enter) return;
            e.SuppressKeyPress = true;
            SubmitAddress(input);
        };
        return new AddressField(input) { Dock = DockStyle.Fill };
    }

    private void BuildHome()
    {
        home.BackColor = Cream;
        var group = new TableLayoutPanel { ColumnCount = 2, RowCount = 4 };
        group.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        group.ColumnStyles.Add(new ColumnStyle(SizeType.Absolute, 96));
        group.RowStyles.Add(new RowStyle(SizeType.Absolute, 112));
        group.RowStyles.Add(new RowStyle(SizeType.Absolute, 52));
        group.RowStyles.Add(new RowStyle(SizeType.Absolute, 42));
        group.RowStyles.Add(new RowStyle(SizeType.Percent, 100));

        var logo = new PictureBox
        {
            Dock = DockStyle.Top, Height = 74, Image = wordmark,
            SizeMode = PictureBoxSizeMode.Zoom, AccessibleName = "blank."
        };
        group.Controls.Add(logo, 0, 0);
        group.SetColumnSpan(logo, 2);
        var homeField = CreateAddressField(homeAddress, "Dirección o búsqueda desde inicio");
        homeField.Margin = new Padding(0, 0, 8, 0);
        group.Controls.Add(homeField, 0, 1);
        group.Controls.Add(homeGo, 1, 1);
        searchProvider.ForeColor = Muted;
        group.Controls.Add(searchProvider, 0, 2);
        group.SetColumnSpan(searchProvider, 2);
        for (int column = 0; column < shortcutsGrid.ColumnCount; column++)
            shortcutsGrid.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 25));
        if (!privateBrowsing)
        {
            group.Controls.Add(shortcutsGrid, 0, 3);
            group.SetColumnSpan(shortcutsGrid, 2);
        }
        home.Controls.Add(group);
        home.Layout += (_, _) =>
        {
            int width = Math.Min(home.LogicalToDeviceUnits(560), Math.Max(1, home.Width - home.LogicalToDeviceUnits(48)));
            int height = home.LogicalToDeviceUnits(216 + (privateBrowsing ? 0 : shortcutsGrid.RowCount * 84));
            int top = Math.Max(home.LogicalToDeviceUnits(18), (home.Height - height) * 2 / 5);
            group.SetBounds((home.Width - width) / 2, top, width, height);
        };
        if (!privateBrowsing) RenderShortcuts();
    }

    private string ShortcutsPath => Path.Combine(profile, "shortcuts.json");

    private void RenderShortcuts()
    {
        shortcutsGrid.SuspendLayout();
        while (shortcutsGrid.Controls.Count > 0) shortcutsGrid.Controls[0].Dispose();
        shortcutsGrid.RowStyles.Clear();
        int tiles = shortcuts.Count + 1;
        shortcutsGrid.RowCount = (tiles + shortcutsGrid.ColumnCount - 1) / shortcutsGrid.ColumnCount;
        for (int row = 0; row < shortcutsGrid.RowCount; row++)
            shortcutsGrid.RowStyles.Add(new RowStyle(SizeType.Percent, 100f / shortcutsGrid.RowCount));

        for (int index = 0; index < shortcuts.Count; index++)
        {
            int selected = index;
            var shortcut = shortcuts[index];
            var tile = new ShortcutTile(shortcut.Title)
            {
                Enabled = page.CoreWebView2 is not null,
                AccessibleDescription = "Abre el sitio. Usa el menú contextual para editar o quitar este acceso."
            };
            tile.Click += (_, _) =>
            {
                if (Address.TryWebUri(shortcut.Url, out var destination)) Navigate(destination);
            };
            var menu = new ContextMenuStrip();
            menu.Items.Add("Editar", null, (_, _) => EditShortcut(selected));
            if (selected > 0)
                menu.Items.Add("Mover antes", null, (_, _) => MoveShortcut(selected, selected - 1));
            if (selected < shortcuts.Count - 1)
                menu.Items.Add("Mover después", null, (_, _) => MoveShortcut(selected, selected + 1));
            menu.Items.Add("Quitar", null, (_, _) =>
            {
                var updated = new List<Shortcut>(shortcuts);
                updated.RemoveAt(selected);
                if (SaveShortcuts(updated, this)) shortcutsGrid.Controls[Math.Min(selected, updated.Count)].Focus();
            });
            tile.ContextMenuStrip = menu;
            tile.Disposed += (_, _) => menu.Dispose();
            shortcutsGrid.Controls.Add(tile, index % shortcutsGrid.ColumnCount, index / shortcutsGrid.ColumnCount);
        }

        var add = new ShortcutTile("Añadir", add: true)
        {
            AccessibleName = "Añadir acceso directo",
            Enabled = shortcuts.Count < Shortcut.Limit && !shortcutsLoadFailed
        };
        add.Click += (_, _) => EditShortcut(shortcuts.Count);
        shortcutsGrid.Controls.Add(add, shortcuts.Count % shortcutsGrid.ColumnCount,
            shortcuts.Count / shortcutsGrid.ColumnCount);
        shortcutsGrid.ResumeLayout();
        home.PerformLayout();
    }

    private void MoveShortcut(int from, int to)
    {
        var updated = new List<Shortcut>(shortcuts);
        var item = updated[from];
        updated.RemoveAt(from);
        updated.Insert(to, item);
        if (SaveShortcuts(updated, this)) shortcutsGrid.Controls[to].Focus();
    }

    private void EditShortcut(int index)
    {
        bool editing = index < shortcuts.Count;
        var existing = editing ? shortcuts[index] : null;
        using var dialog = new Form
        {
            Text = editing ? "Editar acceso directo" : "Añadir acceso directo",
            ClientSize = new Size(430, 182), StartPosition = FormStartPosition.CenterParent,
            FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false, MinimizeBox = false,
            ShowInTaskbar = false, BackColor = Cream, ForeColor = Ink, Font = Font, AutoScaleMode = AutoScaleMode.Dpi
        };
        var layout = new TableLayoutPanel { Dock = DockStyle.Fill, Padding = new Padding(16), ColumnCount = 1, RowCount = 5 };
        foreach (int height in new[] { 22, 32, 22, 32 })
            layout.RowStyles.Add(new RowStyle(SizeType.Absolute, height));
        layout.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        var title = new TextBox
        {
            Dock = DockStyle.Fill, AccessibleName = "Nombre", MaxLength = Shortcut.TitleLimit,
            Text = existing?.Title ?? ""
        };
        var url = new TextBox
        {
            Dock = DockStyle.Fill, AccessibleName = "Dirección web", PlaceholderText = "https://ejemplo.com",
            Text = existing?.Url ?? "", MaxLength = 4096
        };
        layout.Controls.Add(new Label { Text = "Nombre", Dock = DockStyle.Fill });
        layout.Controls.Add(title);
        layout.Controls.Add(new Label { Text = "Dirección web", Dock = DockStyle.Fill });
        layout.Controls.Add(url);
        var actions = new FlowLayoutPanel { Dock = DockStyle.Fill, FlowDirection = FlowDirection.RightToLeft };
        var save = new Button { Text = "Guardar", AutoSize = true };
        var cancel = new Button { Text = "Cancelar", AutoSize = true, DialogResult = DialogResult.Cancel };
        actions.Controls.Add(save);
        actions.Controls.Add(cancel);
        layout.Controls.Add(actions);
        dialog.Controls.Add(layout);
        dialog.AcceptButton = save;
        dialog.CancelButton = cancel;
        save.Click += (_, _) =>
        {
            var destination = Address.Destination(url.Text);
            if (destination is null)
            {
                MessageBox.Show(dialog, "Escribe una dirección web válida.", dialog.Text);
                url.Focus();
                return;
            }
            if (shortcuts.Where((_, position) => position != index)
                .Any(item => Address.TryWebUri(item.Url, out var saved) && saved == destination))
            {
                MessageBox.Show(dialog, "Ya hay un acceso con esta dirección.", dialog.Text);
                url.Focus();
                return;
            }

            var shortcut = new Shortcut(string.IsNullOrWhiteSpace(title.Text) ? destination.Host : title.Text.Trim(),
                destination.AbsoluteUri);
            var updated = new List<Shortcut>(shortcuts);
            if (editing) updated[index] = shortcut;
            else updated.Add(shortcut);
            if (SaveShortcuts(updated, dialog)) dialog.DialogResult = DialogResult.OK;
        };
        if (dialog.ShowDialog(this) == DialogResult.OK) shortcutsGrid.Controls[index].Focus();
    }

    private bool SaveShortcuts(List<Shortcut> updated, IWin32Window owner)
    {
        try
        {
            Shortcut.Save(ShortcutsPath, updated);
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            MessageBox.Show(owner, "No se pudieron guardar los accesos directos.", "Accesos directos");
            return false;
        }

        shortcuts = updated;
        RenderShortcuts();
        return true;
    }

    private void ShowHome()
    {
        page.Visible = false;
        home.Visible = true;
        addressField.Visible = false;
        go.Visible = false;
        favorite.Visible = false;
        Text = WindowTitle;
        status.Text = shortcutsLoadFailed ? "No se pudieron leer los accesos directos guardados." : "";
        UpdateNavigation();
        UpdateProtection();
    }

    private void UpdateProtection()
    {
        bool active = shield.Enabled && (!page.Visible || shieldPage is null || shield.Protects(shieldPage.IdnHost));
        protection.Text = active ? "Protección" : "Desactivada";
        protection.AccessibleDescription = active ? "Protección activa" : "Protección desactivada";
    }

    private void ShowProtection()
    {
        string? host = page.Visible ? shieldPage?.IdnHost : null;
        var menu = new ContextMenuStrip();
        if (shield.HadSettingsError)
            menu.Items.Add(new ToolStripMenuItem("No se pudieron leer los ajustes guardados.") { Enabled = false });
        if (host is not null)
        {
            menu.Items.Add(new ToolStripMenuItem($"Peticiones bloqueadas en esta página: {blockedOnPage}") { Enabled = false });
            var site = new ToolStripMenuItem($"Protección en {host}") { Checked = !shield.IsExcepted(host), Enabled = shield.Enabled && !privateBrowsing };
            site.Click += (_, _) => ChangeProtection(() => shield.SetException(host, site.Checked));
            menu.Items.Add(site);
            menu.Items.Add(new ToolStripSeparator());
        }
        var global = new ToolStripMenuItem("Protección en Blank") { Checked = shield.Enabled, Enabled = !privateBrowsing };
        global.Click += (_, _) => ChangeProtection(() => shield.SetEnabled(!shield.Enabled));
        menu.Items.Add(global);
        menu.Closed += (_, _) => menu.Dispose();
        menu.Show(protection, new Point(0, protection.Height));
    }

    private void ChangeProtection(Action change)
    {
        if (privateBrowsing) return;
        try
        {
            change();
            UpdateProtection();
            if (page.Visible) page.CoreWebView2?.Reload();
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            status.Text = "No se pudo guardar la configuración de protección.";
        }
    }

    private void ShowLibrary(bool history = false)
    {
        if (privateBrowsing) return;
        if (libraryLoadFailed)
        {
            MessageBox.Show(this, "No se pudo leer la biblioteca guardada.", "Biblioteca");
            return;
        }
        using var window = new LibraryWindow(library, history);
        if (window.ShowDialog(this) == DialogResult.OK && window.Destination is { } target) Navigate(target);
        UpdateFavorite();
    }

    private void UpdateFavorite()
    {
        bool saved = loadedAddress is { } current && library.IsFavorite(current);
        favorite.Enabled = !privateBrowsing && loadedAddress is not null && !libraryLoadFailed;
        favorite.Text = saved ? "★" : "☆";
        favorite.AccessibleName = saved ? "Quitar de favoritos" : "Guardar en favoritos";
    }

    private void ToggleFavorite()
    {
        if (privateBrowsing || loadedAddress is not { } current || libraryLoadFailed) return;
        var entry = LibraryEntry.ForPage(current, page.CoreWebView2.DocumentTitle);
        try
        {
            if (library.IsFavorite(current))
            {
                library.Remove(entry, history: false);
                status.Text = "Página quitada de Favoritos.";
            }
            else
            {
                library.AddFavorite(entry);
                status.Text = "Página guardada en Favoritos.";
            }
            UpdateFavorite();
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            status.Text = "No se pudo guardar el cambio en Favoritos.";
        }
    }

    private void UpdateSearchProvider()
    {
        searchProvider.Text = privateBrowsing ? "Sesión privada · Sin historial de Blank"
            : searchEndpoint is null ? "Buscador activo · DuckDuckGo" : "Buscador activo · Blank.search";
    }

    private string WindowTitle => privateBrowsing ? "blank. · Privado" : "blank.";

    private void OpenPrivateWindow()
    {
        if (!privateBrowsing) new BrowserWindow(profile, privateBrowsing: true).Show(this);
    }

    private static Button Button(string text, string accessibleName, Action action, bool primary = false)
    {
        var button = new ChromeButton(primary)
        {
            Text = text, AccessibleName = accessibleName, Dock = DockStyle.Fill,
            FlatStyle = FlatStyle.Flat, Margin = new Padding(2, 0, 2, 0), BackColor = Cream
        };
        button.FlatAppearance.BorderSize = 0;
        button.Click += (_, _) => action();
        return button;
    }

    private string SearchSettingsPath => Path.Combine(profile, "search.txt");

    private async Task InitializeBrowser()
    {
        status.Text = "Iniciando navegador…";
        try
        {
            var folder = privateBrowsing ? "PrivateWebView2" : "WebView2";
            var environment = await CoreWebView2Environment.CreateAsync(userDataFolder: Path.Combine(profile, folder));
            if (IsDisposed) return;
            if (privateBrowsing)
            {
                var options = environment.CreateCoreWebView2ControllerOptions();
                options.IsInPrivateModeEnabled = true;
                await page.EnsureCoreWebView2Async(environment, options);
            }
            else await page.EnsureCoreWebView2Async(environment);
        }
        catch (WebView2RuntimeNotFoundException)
        {
            if (!IsDisposed) status.Text = "Instala Microsoft Edge WebView2 Runtime para iniciar blank.";
            return;
        }
        catch (Exception ex)
        {
            if (!IsDisposed) status.Text = $"No se pudo iniciar el navegador. {ex.Message}";
            return;
        }

        if (IsDisposed) return;
        var browser = page.CoreWebView2;
        browser.Settings.IsWebMessageEnabled = false;
        browser.Settings.AreHostObjectsAllowed = false;
        if (privateBrowsing)
        {
            browser.Settings.IsPasswordAutosaveEnabled = false;
            browser.Settings.IsGeneralAutofillEnabled = false;
        }
        browser.PermissionRequested += (_, e) => RequestSitePermission(e);
        browser.DownloadStarting += (_, e) => SaveDownload(e);
        browser.AddWebResourceRequestedFilter("*", CoreWebView2WebResourceContext.All, CoreWebView2WebResourceRequestSourceKinds.All);
        browser.WebResourceRequested += (_, e) =>
        {
            if (shieldPage is not { } top || !Address.TryWebUri(e.Request.Uri, out var resource)) return;
            if (e.ResourceContext == CoreWebView2WebResourceContext.Document && resource == top) return;
            if (!shield.Blocks(resource, top.IdnHost)) return;
            e.Response = browser.Environment.CreateWebResourceResponse(null, 204, "No Content", "Cache-Control: no-store");
            blockedOnPage++;
        };
        browser.NavigationStarting += (_, e) =>
        {
            if (!Address.TryWebUri(e.Uri, out var destination))
            {
                e.Cancel = true;
                return;
            }

            if (navigationId != e.NavigationId) blockedOnPage = 0;
            navigationId = e.NavigationId;
            shieldPage = destination;
            UpdateProtection();
            loadedAddress = null;
            UpdateFavorite();
            if (page.Visible) status.Text = "Cargando…";
        };
        browser.SourceChanged += (_, _) =>
        {
            if (Address.TryWebUri(browser.Source, out var current) && !address.Focused)
                address.Text = current.AbsoluteUri;
        };
        browser.NavigationCompleted += async (_, e) =>
        {
            if (e.NavigationId != navigationId || !page.Visible) return;
            UpdateNavigation();
            status.Text = e.IsSuccess || e.WebErrorStatus == CoreWebView2WebErrorStatus.OperationCanceled
                ? "" : $"No se pudo cargar la página ({e.WebErrorStatus}).";
            if (!e.IsSuccess || !Address.TryWebUri(browser.Source, out var current)) return;
            loadedAddress = current;
            UpdateFavorite();
            if (!privateBrowsing && !libraryLoadFailed)
            {
                try { library.Visit(LibraryEntry.ForPage(current, browser.DocumentTitle)); }
                catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
                {
                    status.Text = "No se pudo guardar la visita en el Historial.";
                }
            }
            if (shield.Protects(current.IdnHost))
            {
                try { await browser.ExecuteScriptAsync(shield.CosmeticScript); }
                catch (Exception ex) when (ex is InvalidOperationException or System.Runtime.InteropServices.COMException)
                {
                    // The document or WebView can be replaced while the script is running.
                }
            }
        };
        browser.HistoryChanged += (_, _) => UpdateNavigation();
        browser.DocumentTitleChanged += (_, _) =>
        {
            if (page.Visible)
                Text = string.IsNullOrWhiteSpace(browser.DocumentTitle) ? WindowTitle : $"{browser.DocumentTitle} · {WindowTitle}";
        };
        browser.NewWindowRequested += (_, e) =>
        {
            e.Handled = true;
            if (e.IsUserInitiated && Address.TryWebUri(e.Uri, out var target))
                BeginInvoke(() => Navigate(target));
        };

        address.Enabled = true;
        go.Enabled = true;
        homeAddress.Enabled = true;
        homeGo.Enabled = true;
        if (!privateBrowsing) RenderShortcuts();
        UpdateNavigation();
        status.Text = shortcutsLoadFailed ? "No se pudieron leer los accesos directos guardados." : "";
        try
        {
            if (!privateBrowsing && File.Exists(SearchSettingsPath) && Address.TrySearchEndpoint(File.ReadAllText(SearchSettingsPath), out var saved))
                searchEndpoint = saved;
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
        {
            status.Text = "No se pudo leer la configuración del buscador.";
        }
        UpdateSearchProvider();
    }

    private void UpdateNavigation()
    {
        back.Enabled = page.Visible && page.CoreWebView2?.CanGoBack == true;
        forward.Enabled = page.Visible && page.CoreWebView2?.CanGoForward == true;
        reload.Enabled = page.Visible && page.CoreWebView2 is not null;
    }

    private void SubmitAddress(TextBox input)
    {
        if (page.CoreWebView2 is null) return;
        if (Address.Resolve(input.Text, searchEndpoint) is not { } destination) return;
        if (input == homeAddress) input.Clear();
        Navigate(destination);
    }

    private void Navigate(Uri destination)
    {
        if (page.CoreWebView2 is not { } browser) return;
        page.Visible = true;
        home.Visible = false;
        addressField.Visible = true;
        go.Visible = true;
        favorite.Visible = !privateBrowsing;
        loadedAddress = null;
        UpdateFavorite();
        page.BringToFront();
        address.Text = destination.AbsoluteUri;
        browser.Navigate(destination.AbsoluteUri);
        page.Focus();
        UpdateNavigation();
    }

    protected override bool ProcessCmdKey(ref Message msg, Keys keyData)
    {
        switch (keyData)
        {
            case Keys.Control | Keys.L when address.Enabled:
                var input = home.Visible ? homeAddress : address;
                input.Focus();
                input.SelectAll();
                return true;
            case Keys.Alt | Keys.Left when back.Enabled:
                page.CoreWebView2.GoBack();
                return true;
            case Keys.Alt | Keys.Right when forward.Enabled:
                page.CoreWebView2.GoForward();
                return true;
            case Keys.F5 when reload.Enabled:
                page.CoreWebView2.Reload();
                return true;
            case Keys.Control | Keys.Shift | Keys.N when !privateBrowsing:
                OpenPrivateWindow();
                return true;
            case Keys.Control | Keys.H when !privateBrowsing:
                ShowLibrary(history: true);
                return true;
            case Keys.Control | Keys.D when favorite.Visible && favorite.Enabled:
                ToggleFavorite();
                return true;
            default:
                return base.ProcessCmdKey(ref msg, keyData);
        }
    }

    private void RequestSitePermission(CoreWebView2PermissionRequestedEventArgs request)
    {
        request.SavesInProfile = false;
        request.State = CoreWebView2PermissionState.Deny;
        string resource = request.PermissionKind switch
        {
            CoreWebView2PermissionKind.Camera => "la cámara",
            CoreWebView2PermissionKind.Microphone => "el micrófono",
            CoreWebView2PermissionKind.Geolocation => "la ubicación",
            _ => ""
        };
        if (privateBrowsing || resource.Length == 0 || !page.Visible || shieldPage is not { Scheme: "https" } current
            || !Address.TryWebUri(request.Uri, out var address) || address.Scheme != "https"
            || current.IdnHost != address.IdnHost || current.Port != address.Port) return;
        var deferral = request.GetDeferral();
        BeginInvoke(() =>
        {
            try
            {
                if (!IsDisposed && page.Visible && shieldPage == current &&
                    MessageBox.Show(this, $"¿Permitir {resource} a {address.GetLeftPart(UriPartial.Authority)} esta vez?",
                        "Permiso del sitio", MessageBoxButtons.YesNo, MessageBoxIcon.Question,
                        MessageBoxDefaultButton.Button2) == DialogResult.Yes)
                    request.State = CoreWebView2PermissionState.Allow;
            }
            finally { deferral.Complete(); }
        });
    }

    private void SaveDownload(CoreWebView2DownloadStartingEventArgs request)
    {
        var deferral = request.GetDeferral();
        BeginInvoke(() =>
        {
            try
            {
                request.Handled = true;
                using var dialog = new SaveFileDialog
                {
                    Title = privateBrowsing ? "Guardar archivo en el dispositivo" : "Guardar descarga",
                    FileName = Path.GetFileName(request.ResultFilePath), OverwritePrompt = true
                };
                if (IsDisposed || dialog.ShowDialog(this) != DialogResult.OK)
                {
                    request.Cancel = true;
                    return;
                }
                request.ResultFilePath = dialog.FileName;
                var download = request.DownloadOperation;
                download.StateChanged += (_, _) =>
                {
                    if (IsDisposed) return;
                    status.Text = download.State switch
                    {
                        CoreWebView2DownloadState.Completed => "Archivo guardado.",
                        CoreWebView2DownloadState.Interrupted => "La descarga se interrumpió.",
                        _ => "Descargando…"
                    };
                };
                status.Text = "Descargando…";
            }
            finally { deferral.Complete(); }
        });
    }

    private void ConfigureSearch()
    {
        using var dialog = new Form
        {
            Text = "Buscador", ClientSize = new Size(450, 152), StartPosition = FormStartPosition.CenterParent,
            FormBorderStyle = FormBorderStyle.FixedDialog, MaximizeBox = false, MinimizeBox = false,
            ShowInTaskbar = false, BackColor = Cream, ForeColor = Ink, Font = Font, AutoScaleMode = AutoScaleMode.Dpi
        };
        var layout = new TableLayoutPanel { Dock = DockStyle.Fill, Padding = new Padding(14), ColumnCount = 1, RowCount = 3 };
        layout.ColumnStyles.Add(new ColumnStyle(SizeType.Percent, 100));
        layout.RowStyles.Add(new RowStyle(SizeType.Absolute, 40));
        layout.RowStyles.Add(new RowStyle(SizeType.Absolute, 32));
        layout.RowStyles.Add(new RowStyle(SizeType.Percent, 100));
        layout.Controls.Add(new Label
        {
            Text = "Introduce la dirección de Blank.search. Deja el campo vacío para usar DuckDuckGo.",
            Dock = DockStyle.Fill
        });
        var field = new TextBox
        {
            Dock = DockStyle.Fill, Text = searchEndpoint?.AbsoluteUri ?? "",
            PlaceholderText = "http://127.0.0.1:8000", AccessibleName = "Dirección de Blank.search"
        };
        layout.Controls.Add(field);
        var actions = new FlowLayoutPanel { Dock = DockStyle.Fill, FlowDirection = FlowDirection.RightToLeft };
        var cancel = new Button { Text = "Cancelar", AutoSize = true, DialogResult = DialogResult.Cancel };
        var save = new Button { Text = "Guardar", AutoSize = true };
        actions.Controls.Add(save);
        actions.Controls.Add(cancel);
        layout.Controls.Add(actions);
        dialog.Controls.Add(layout);
        dialog.AcceptButton = save;
        dialog.CancelButton = cancel;
        save.Click += (_, _) =>
        {
            string input = field.Text.Trim();
            Uri? endpoint = null;
            if (input.Length > 0)
            {
                if (!Address.TrySearchEndpoint(input, out var validated))
                {
                    MessageBox.Show(dialog, "Usa una dirección HTTPS o una dirección HTTP de este equipo, sin el parámetro q.", "Buscador");
                    field.Focus();
                    return;
                }
                endpoint = validated;
            }

            try
            {
                Directory.CreateDirectory(profile);
                File.WriteAllText(SearchSettingsPath, endpoint?.AbsoluteUri ?? "");
                searchEndpoint = endpoint;
                UpdateSearchProvider();
                dialog.DialogResult = DialogResult.OK;
            }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException)
            {
                MessageBox.Show(dialog, "No se pudo guardar el buscador.", "Buscador");
            }
        };
        dialog.ShowDialog(this);
    }

    protected override void Dispose(bool disposing)
    {
        base.Dispose(disposing);
        if (disposing) wordmark?.Dispose();
    }
}
