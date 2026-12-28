using Microsoft.Web.WebView2.Core;
using System.IO;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Threading;

namespace Blank.Desktop;

/// <summary>What the window shows instead of a page: home, the library, blank.privacy and settings.</summary>
public partial class MainWindow
{
    private const int LibraryPage = 80;
    private readonly TextBox homeAddress = new() { Tag = "Busca o escribe una dirección", FontSize = 16 };
    private readonly WrapPanel shortcutTiles = new() { HorizontalAlignment = HorizontalAlignment.Center };
    private readonly Border protectionCard = Ui.Card(new Grid(), 0);
    private TextBlock mark = null!, motto = null!;
    private Border homeField = null!;
    private StackPanel homeColumn = null!, homeContent = null!;
    private readonly DispatcherTimer scrollEnd = new() { Interval = TimeSpan.FromMilliseconds(250) };
    private UIElement? screen;

    // Home

    private void BuildHome()
    {
        homeColumn = new StackPanel { MaxWidth = 620 };
        mark = Ui.Wordmark(privateBrowsing ? 34 : 76);
        mark.HorizontalAlignment = privateBrowsing ? HorizontalAlignment.Left : HorizontalAlignment.Center;
        homeColumn.Children.Add(mark);
        if (privateBrowsing)
        {
            var title = Ui.Text("Navegación privada", 30, weight: 600);
            title.Margin = new Thickness(0, 22, 0, 10);
            homeColumn.Children.Add(title);
            homeColumn.Children.Add(Ui.Text("Aquí no se guardan historial, cookies ni datos de los sitios. Al cerrar la ventana, todo se borra. "
                + "Tu operador y las páginas que visites aún pueden ver tu conexión.", 15, "Muted").Wrapped());
        }
        else
        {
            motto = Ui.Text("Your browser. Your rules.", 15, "Muted");
            motto.HorizontalAlignment = HorizontalAlignment.Center;
            motto.Margin = new Thickness(0, 4, 0, 0);
            homeColumn.Children.Add(motto);
        }

        var lead = Ui.Icon("search", 20, "Muted");
        lead.Margin = new Thickness(18, 0, 4, 0);
        var field = Ui.Field(homeAddress.Named("Dirección o búsqueda desde inicio"), 58, lead, radius: 18);
        field.Margin = new Thickness(0, 32, 0, 0);
        homeColumn.Children.Add(field);
        homeField = field;
        _ = new Suggestions(homeAddress, field, Root, Suggest, SubmitAddress);

        if (!privateBrowsing)
        {
            shortcutTiles.Margin = new Thickness(0, 28, 0, 0);
            homeColumn.Children.Add(shortcutTiles);
            protectionCard.Margin = new Thickness(0, 26, 0, 0);
            protectionCard.MaxWidth = 620;
            RenderShortcuts();
            RefreshBlocked();
        }

        homeContent = new StackPanel { VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(32, 24, 32, 64), Children = { homeColumn } };
        if (!privateBrowsing)
        {
            BuildWidgets();
            homeContent.Children.Add(widgetArea);
            homeContent.Children.Add(protectionCard);
        }
        var space = new Grid { Children = { homeContent } };
        var viewer = new ScrollViewer { VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Content = space, Focusable = false };
        viewer.SizeChanged += (_, _) => space.MinHeight = viewer.ActualHeight;
        viewer.ScrollChanged += (_, e) =>
        {
            if (e.VerticalChange == 0) return;
            if (!scrollEnd.IsEnabled) KeepPictures(true);
            scrollEnd.Stop();
            scrollEnd.Start();
        };
        scrollEnd.Tick += (_, _) =>
        {
            scrollEnd.Stop();
            KeepPictures(false);
        };
        Home.Children.Add(viewer);
    }

    /// <summary>
    /// While the home screen scrolls, its parts move as pictures of themselves. The processor draws the interface,
    /// and drawing every letter again for each step would be too much for it on a large screen.
    /// </summary>
    private void KeepPictures(bool keep)
    {
        double scale = VisualTreeHelper.GetDpi(this).DpiScaleX * Ui.Scale;
        var cache = keep ? new BitmapCache(scale) { EnableClearType = true, SnapsToDevicePixels = true } : null;
        foreach (UIElement part in new UIElement[] { mark, homeField, shortcutTiles, protectionCard }.Concat(widgetPanel.Children.Cast<UIElement>()))
            part.CacheMode = cache;
    }

    private void ShowHomeContent()
    {
        RefreshBlocked();
        homeContent.Appear();
        homeAddress.Focus();
    }

    private void RefreshBlocked()
    {
        if (privateBrowsing) return;
        var count = Ui.Text(blocked.ToString("N0"), 24, weight: 600);
        var row = Ui.Row(Ui.Icon(shield.Enabled ? "shield" : "shield-off", 20), shield.Enabled ? "Protección activa" : "Protección desactivada",
            "Anuncios y rastreadores bloqueados", count, ShowPrivacy, 66);
        row.Padding = new Thickness(18, 0, 20, 0);
        row.Radius = new CornerRadius(16);
        protectionCard.Child = row;
    }

    private void RenderShortcuts()
    {
        shortcutTiles.Children.Clear();
        for (int index = 0; index < shortcuts.Count; index++)
        {
            int selected = index;
            var shortcut = shortcuts[index];
            string letter = System.Globalization.StringInfo.GetNextTextElement(shortcut.Title).ToUpperInvariant();
            var tile = Tile(Ui.Text(letter, 20, weight: 600), shortcut.Title, () =>
            {
                if (Address.TryWebUri(shortcut.Url, out var destination)) Navigate(destination);
            });
            tile.ContextMenuOpening += (_, e) => { e.Handled = true; ShortcutMenu(selected); };
            // An empty menu is enough for the keyboard's menu key and the right button to raise the event above.
            tile.ContextMenu = new ContextMenu();
            shortcutTiles.Children.Add(tile);
        }
        if (shortcuts.Count >= Shortcut.Limit || shortcutsLoadFailed) return;
        var add = Tile(Ui.Icon("plus", 20, "Muted"), "Añadir", () => EditShortcut(shortcuts.Count));
        shortcutTiles.Children.Add(add.Named("Añadir acceso directo"));
    }

    private static FlatButton Tile(UIElement glyph, string title, Action action)
    {
        if (glyph is FrameworkElement element) element.HorizontalAlignment = HorizontalAlignment.Center;
        var label = Ui.Text(title, 12.5, "Muted").OneLine();
        label.HorizontalAlignment = HorizontalAlignment.Center;
        label.Margin = new Thickness(4, 8, 4, 0);
        var square = new Border { Width = 60, Height = 60, CornerRadius = new CornerRadius(18), Child = glyph }.Brush(Border.BackgroundProperty, "Surface");
        var tile = new FlatButton
        {
            Width = 100, Height = 108, Radius = new CornerRadius(16), Content = new StackPanel { Children = { square, label } }, ToolTip = title
        }.Named(title);
        tile.Click += (_, _) => action();
        return tile;
    }

    private void ShortcutMenu(int index)
    {
        var items = new StackPanel { Margin = new Thickness(6) };
        items.Children.Add(MenuItem("settings", "Editar", null, () => EditShortcut(index)));
        if (index > 0) items.Children.Add(MenuItem("arrow-left", "Mover antes", null, () => MoveShortcut(index, index - 1)));
        if (index < shortcuts.Count - 1) items.Children.Add(MenuItem("arrow-right", "Mover después", null, () => MoveShortcut(index, index + 1)));
        items.Children.Add(MenuItem("trash-2", "Quitar", null, () =>
        {
            var updated = new List<Shortcut>(shortcuts);
            updated.RemoveAt(index);
            if (!SaveShortcuts(updated)) Toast("No se pudieron guardar los accesos directos.");
        }));
        OpenPopup(null, items, 200);
    }

    private void MoveShortcut(int from, int to)
    {
        var updated = new List<Shortcut>(shortcuts);
        (updated[from], updated[to]) = (updated[to], updated[from]);
        if (SaveShortcuts(updated)) shortcutTiles.Children[to].Focus();
        else Toast("No se pudieron guardar los accesos directos.");
    }

    private void EditShortcut(int index)
    {
        bool editing = index < shortcuts.Count;
        var sheet = new Sheet(this, Root, editing ? "Editar acceso" : "Añadir acceso");
        var title = sheet.AddField("Nombre", editing ? shortcuts[index].Title : "", "Opcional", Shortcut.TitleLimit);
        var url = sheet.AddField("Dirección", editing ? shortcuts[index].Url : "", "ejemplo.com", 4096);
        sheet.Action("Cancelar").Action("Guardar", () =>
        {
            if (Address.Destination(url.Text) is not { } destination) return "Escribe una dirección web válida.";
            if (shortcuts.Where((_, position) => position != index).Any(item => Address.TryWebUri(item.Url, out var saved) && saved == destination))
                return "Ya hay un acceso con esta dirección.";
            var shortcut = new Shortcut(string.IsNullOrWhiteSpace(title.Text) ? DefaultTitle(destination) : title.Text.Trim(), destination.AbsoluteUri);
            var updated = new List<Shortcut>(shortcuts);
            if (editing) updated[index] = shortcut;
            else updated.Add(shortcut);
            return SaveShortcuts(updated) ? null : "No se pudieron guardar los accesos directos.";
        }, primary: true).ShowDialog();
    }

    private static string DefaultTitle(Uri destination)
    {
        string host = destination.IdnHost.StartsWith("www.", StringComparison.Ordinal) ? destination.IdnHost[4..] : destination.IdnHost;
        return host.Length <= Shortcut.TitleLimit ? host : host[..Shortcut.TitleLimit];
    }

    private bool SaveShortcuts(List<Shortcut> updated)
    {
        try { Shortcut.Save(ShortcutsPath, updated); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { return false; }
        shortcuts = updated;
        RenderShortcuts();
        return true;
    }

    private List<Suggestion> Suggest(string text)
    {
        var engine = SearchEngine.Of(settings.Engine);
        var found = library.Matches(text).Take(5)
            .Select(entry => new Suggestion(library.IsFavorite(new Uri(entry.Url)) ? "star" : "history", entry.Title, Address.Display(new Uri(entry.Url)), entry.Url))
            .ToList();
        // First what Enter does, so the list never contradicts the keyboard.
        found.Insert(0, Address.Destination(text) is { } address
            ? new("globe", $"Abrir {Address.Display(address)}", null, text)
            : new("search", $"Buscar «{text}» en {(blankSearch is null ? engine.Label : "blank.search")}", null, text));
        return found;
    }

    // Screens

    private void ShowScreen(string title, string? suffix, string? detail, UIElement content, double width = 640)
    {
        ClosePopup();
        var heading = suffix is null ? Ui.Text(title, 30, weight: 600) : Ui.Wordmark(30, suffix);
        var column = new StackPanel { MaxWidth = width, Margin = new Thickness(32, 28, 32, 48), Children = { heading } };
        if (detail is not null)
        {
            var text = Ui.Text(detail, 14, "Muted").Wrapped();
            text.Margin = new Thickness(0, 6, 0, 0);
            column.Children.Add(text);
        }
        column.Children.Add(content);
        screen = new ScrollViewer { VerticalScrollBarVisibility = ScrollBarVisibility.Auto, Content = column, Focusable = false };
        Screen.Children.Clear();
        Screen.Children.Add(screen);
        Refresh();
        column.Appear();
        Screen.Focus();
    }

    private void CloseScreen()
    {
        screen = null;
        Screen.Children.Clear();
        Refresh();
        if (current.AtHome) ShowHomeContent(); else current.View?.Focus();
    }

    private static TextBlock Section(string title)
    {
        var text = Ui.Text(title, 13, "Muted", 500);
        text.Margin = new Thickness(4, 28, 0, 10);
        return text;
    }

    /// <summary>Two or three choices side by side, with the current one raised.</summary>
    private static Border Segments(params (string Title, bool Selected, Action Choose)[] choices)
    {
        var row = new System.Windows.Controls.Primitives.UniformGrid { Rows = 1 };
        foreach (var (title, selected, choose) in choices)
        {
            var button = new FlatButton { Content = Ui.Text(title, 13.5, selected ? "Ink" : "Muted", 500), Height = 36, Presses = false }.Named(title);
            if (selected) button.Brush(BackgroundProperty, "Chosen");
            button.Click += (_, _) => choose();
            row.Children.Add(button);
        }
        var segments = Ui.Card(row, 4);
        segments.CornerRadius = new CornerRadius(14);
        return segments;
    }

    private void ShowLibrary(bool history)
    {
        if (privateBrowsing) return;
        if (libraryLoadFailed)
        {
            Toast("No se pudo leer la biblioteca guardada.");
            return;
        }
        var filter = new TextBox { Tag = "Filtrar por título o dirección" }.Named("Filtrar biblioteca");
        var list = new StackPanel { Margin = new Thickness(0, 8, 0, 0) };
        int limit = LibraryPage;
        void Fill()
        {
            list.Children.Clear();
            string query = filter.Text.Trim();
            var all = library.Entries(history);
            var found = all.Where(entry => entry.Title.Contains(query, StringComparison.CurrentCultureIgnoreCase)
                || entry.Url.Contains(query, StringComparison.OrdinalIgnoreCase)).ToList();
            if (found.Count == 0)
            {
                var empty = Ui.Text(all.Count > 0 ? "No hay coincidencias." : history ? "El historial está vacío."
                    : "Guarda una página con la estrella de la barra.", 14, "Muted");
                empty.Margin = new Thickness(4, 24, 0, 0);
                list.Children.Add(empty);
            }
            DateTime? day = null;
            foreach (var entry in found.Take(limit))
            {
                var visited = entry.Date.LocalDateTime;
                if (history && day != visited.Date)
                {
                    day = visited.Date;
                    int days = (DateTime.Today - visited.Date).Days;
                    list.Children.Add(Section(days == 0 ? "Hoy" : days == 1 ? "Ayer" : visited.ToString("d 'de' MMMM")));
                }
                var remove = Ui.IconButton("x", $"Quitar {entry.Title}", () => Change(() => library.Remove(entry, history)), 30, 14);
                var trailing = new StackPanel { Orientation = Orientation.Horizontal, Children = { Ui.Text(history ? visited.ToString("t") + "  " : "", 12, "Muted"), remove } };
                var row = Ui.Row(Ui.Icon(history ? "globe" : "star", 17, "Muted"), entry.Title, Address.Display(new Uri(entry.Url)), trailing, () =>
                {
                    if (Address.TryWebUri(entry.Url, out var target)) Navigate(target);
                }, 54);
                row.Padding = new Thickness(10, 0, 6, 0);
                list.Children.Add(row);
            }
            if (found.Count > limit)
                list.Children.Add(Ui.Button("Mostrar más", () => { limit += LibraryPage; Fill(); }));
        }
        void Change(Action change)
        {
            try { change(); }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { Toast("No se pudo guardar el cambio."); }
            Fill();
        }
        filter.TextChanged += (_, _) => Fill();
        var lead = Ui.Icon("search", 17, "Muted");
        lead.Margin = new Thickness(14, 0, 2, 0);
        var field = Ui.Field(filter, 44, lead);
        field.Margin = new Thickness(0, 14, 0, 0);
        var segments = Segments(("Favoritos", !history, () => ShowLibrary(false)), ("Historial", history, () => ShowLibrary(true)));
        segments.Margin = new Thickness(0, 22, 0, 0);
        Fill();
        ShowScreen("Biblioteca", null, null, new StackPanel { Children = { segments, field, list } });
    }

    private void ShowPrivacy()
    {
        if (privateBrowsing) return;
        var content = new StackPanel();
        var total = new StackPanel { Children = { Ui.Text(blocked.ToString("N0"), 46, weight: 600), Ui.Text("anuncios y rastreadores bloqueados", 14, "Muted") } };
        var card = Ui.Card(total, 22);
        card.Margin = new Thickness(0, 22, 0, 0);
        content.Children.Add(card);

        var protection = Ui.RowContent(Ui.Icon(shield.Enabled ? "shield" : "shield-off", 20), "Protección",
            "Bloquea anuncios y rastreo, y quita los huecos que dejan",
            Switch("Protección", shield.Enabled, enabled => { ChangeProtection(() => shield.SetEnabled(enabled)); ShowPrivacy(); }));
        protection.Height = 64;
        protection.Margin = new Thickness(4, 14, 4, 0);
        content.Children.Add(protection);
        content.Children.Add(Fact("rotate-cw", "Rastreadores y anuncios", ListDate(shield.DomainsUpdatedAt)));
        content.Children.Add(Fact("rotate-cw", "Huecos de anuncios", "EasyList. " + ListDate(shield.HidingUpdatedAt)));

        if (shield.Exceptions.Count > 0)
        {
            content.Children.Add(Section("Sitios sin protección"));
            foreach (string host in shield.Exceptions)
            {
                var fact = Ui.RowContent(Ui.Icon("shield-off", 18), host, null,
                    Ui.IconButton("x", $"Volver a proteger {host}", () => { ChangeProtection(() => shield.SetException(host, false)); ShowPrivacy(); }, 30, 14));
                fact.Height = 44;
                fact.Margin = new Thickness(4, 0, 4, 0);
                content.Children.Add(fact);
            }
        }

        content.Children.Add(Section("Siempre"));
        content.Children.Add(Fact("check", "Permisos por sitio", "Cámara, micrófono y ubicación preguntan cada vez"));
        content.Children.Add(Fact("check", "Sin cookies de terceros", "Los sitios incrustados en una página no pueden seguirte con ellas"));
        content.Children.Add(Fact("check", "Conexión cifrada primero", "Las direcciones http se abren con https si el sitio lo ofrece"));
        content.Children.Add(Fact("check", "Sin ventanas emergentes", "Solo se abren las que tocas"));
        content.Children.Add(Fact("check", "Todo en este equipo", "Favoritos e historial no salen de tu perfil de Windows"));

        content.Children.Add(Section("Tus datos"));
        var actions = new System.Windows.Controls.Primitives.UniformGrid { Rows = 1 };
        var clearHistory = Ui.Button("Borrar historial", () =>
        {
            if (!Sheet.Ask(this, Root, "Borrar historial", "Se borran las páginas visitadas que blank. recuerda. Los favoritos se quedan.", "Borrar")) return;
            try { library.ClearHistory(); Toast("Historial borrado"); }
            catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { Toast("No se pudo borrar el historial."); }
        });
        var clearData = Ui.Button("Borrar cookies y caché", ClearSiteData);
        clearHistory.Margin = new Thickness(0, 0, 5, 0);
        clearData.Margin = new Thickness(5, 0, 0, 0);
        actions.Children.Add(clearHistory);
        actions.Children.Add(clearData);
        content.Children.Add(actions);
        ShowScreen("", "privacy", "Lo que blank. bloquea y lo que recuerda", content);
    }

    private static string ListDate(DateTime? updated) =>
        updated is { } date ? $"Actualizada el {date.ToLocalTime():d 'de' MMMM}" : "Se descargará al tener conexión";

    private static Grid Fact(string icon, string title, string detail)
    {
        var row = Ui.RowContent(Ui.Icon(icon, 18), title, detail, null);
        row.Height = 56;
        row.Margin = new Thickness(4, 0, 4, 0);
        return row;
    }

    private async void ClearSiteData()
    {
        if (!Sheet.Ask(this, Root, "Borrar cookies y caché", "Se cierran tus sesiones en todos los sitios. Esto no se puede deshacer.", "Borrar")) return;
        if (await EngineFor(current) is not { } core) return;
        try
        {
            await core.Profile.ClearBrowsingDataAsync(CoreWebView2BrowsingDataKinds.AllSite | CoreWebView2BrowsingDataKinds.DiskCache);
            ForgetMail();
            Toast("Cookies y caché borradas");
        }
        catch (Exception ex) when (ex is COMException or InvalidOperationException) { Toast("No se pudieron borrar los datos."); }
    }

    private void ShowSettings()
    {
        if (privateBrowsing) return;
        var content = new StackPanel();
        void Save(Settings updated)
        {
            if (!SaveSettings(updated)) Toast("No se pudieron guardar los ajustes.");
            ApplyTheme();
            ShowSettings();
        }
        content.Children.Add(Section("Apariencia"));
        content.Children.Add(Segments(
            ("Como Windows", settings.Theme is not ("light" or "dark"), () => Save(settings with { Theme = "system" })),
            ("Claro", settings.Theme == "light", () => Save(settings with { Theme = "light" })),
            ("Oscuro", settings.Theme == "dark", () => Save(settings with { Theme = "dark" }))));

        var size = Ui.RowContent(Ui.Icon("globe", 18), "Tamaño de las páginas", "La barra y los menús siguen el tamaño de texto de Windows",
            ZoomControls(PageZoom, 0.5, 2, zoom =>
            {
                if (!SaveSettings(settings with { Zoom = zoom })) Toast("No se pudieron guardar los ajustes.");
                foreach (var tab in tabs) if (tab.View is { } view && tab.Core is not null) view.ZoomFactor = zoom;
            }));
        size.Height = 64;
        size.Margin = new Thickness(4, 10, 4, 0);
        content.Children.Add(size);

        content.Children.Add(Section("Al abrir blank."));
        content.Children.Add(Segments(
            ("Seguir donde lo dejé", settings.Restore, () => Save(settings with { Restore = true })),
            ("Empezar en inicio", !settings.Restore, () => Save(settings with { Restore = false }))));
        bool chosen = DefaultBrowser.IsDefault;
        var standard = Ui.Row(Ui.Icon("globe", 18), "Navegador predeterminado",
            chosen ? "Los enlaces de otras aplicaciones se abren en blank." : "Elige blank. en los ajustes de Windows",
            chosen ? Ui.Icon("check", 18, "Orange") : Ui.Icon("external-link", 17, "Muted"), ChooseDefaultBrowser, 64);
        standard.Padding = new Thickness(4, 0, 8, 0);
        standard.Margin = new Thickness(0, 6, 0, 0);
        content.Children.Add(standard);

        content.Children.Add(Section("Dormir las pestañas que no miras"));
        content.Children.Add(Segments(
            ("A los 2 minutos", settings.SleepMinutes == 2, () => Save(settings with { SleepMinutes = 2 })),
            ("A los 5 minutos", settings.SleepMinutes != 2, () => Save(settings with { SleepMinutes = 5 }))));
        var sleep = Ui.Text("Dormidas usan menos memoria, pero no avisan de mensajes nuevos. Las que suenan siguen despiertas.", 13, "Muted").Wrapped();
        sleep.Margin = new Thickness(4, 10, 4, 0);
        content.Children.Add(sleep);

        content.Children.Add(Section("Descargas"));
        var ask = Ui.RowContent(Ui.Icon("folder-open", 18), "Preguntar dónde guardar", "Si no, los archivos van a tu carpeta Descargas",
            Switch("Preguntar dónde guardar", settings.AskDownloads, on => Save(settings with { AskDownloads = on })));
        ask.Height = 56;
        ask.Margin = new Thickness(4, 0, 4, 0);
        content.Children.Add(ask);

        content.Children.Add(Section("Buscador"));
        var engines = new StackPanel();
        foreach (var engine in SearchEngine.All)
        {
            bool selected = blankSearch is null && SearchEngine.Of(settings.Engine) == engine;
            engines.Children.Add(Ui.Row(Ui.Icon("search", 17, "Muted"), engine.Label, null, selected ? Ui.Icon("check", 18, "Orange") : null, () =>
            {
                if (SaveBlankSearch("") is { } problem) Toast(problem);
                else Save(settings with { Engine = engine.Id });
            }, 46));
        }
        engines.Children.Add(Ui.Row(Ui.Icon("globe", 17, "Muted"), "blank.search", blankSearch?.AbsoluteUri ?? "Tu propio buscador, en este equipo o en un servidor",
            blankSearch is null ? Ui.Icon("chevron-right", 18, "Muted") : Ui.Icon("check", 18, "Orange"), EditBlankSearch));
        content.Children.Add(Ui.Card(engines));

        content.Children.Add(Section("Acerca de"));
        string version = Assembly.GetExecutingAssembly().GetCustomAttribute<AssemblyInformationalVersionAttribute>()?.InformationalVersion ?? "";
        content.Children.Add(Fact("house", $"blank. {version} para Windows", current.Core is { } core ? $"Motor WebView2 {core.Environment.BrowserVersionString}" : "Your browser. Your rules."));
        ShowScreen("Ajustes", null, null, content);
    }

    private void ChooseDefaultBrowser()
    {
        try
        {
            DefaultBrowser.Register();
            DefaultBrowser.OpenWindowsSettings();
        }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException or System.Security.SecurityException or System.ComponentModel.Win32Exception)
        {
            Toast("No se pudieron abrir los ajustes de Windows.");
        }
    }

    private void EditBlankSearch()
    {
        var sheet = new Sheet(this, Root, "blank.search", "Escribe la dirección de tu servidor. Las búsquedas se abrirán ahí.");
        var field = sheet.AddField("Dirección", blankSearch?.AbsoluteUri ?? "", "http://127.0.0.1:8000", 4096);
        sheet.Action("Cancelar").Action("Guardar", () => SaveBlankSearch(field.Text.Trim()), primary: true);
        if (sheet.ShowDialog() == true) ShowSettings();
    }

    /// <summary>Saves the server, or goes back to the chosen engine when it is empty. Returns what went wrong, if anything.</summary>
    private string? SaveBlankSearch(string input)
    {
        Uri? endpoint = null;
        if (input.Length > 0)
        {
            if (!Address.TrySearchEndpoint(input, out var validated))
                return "Usa una dirección HTTPS, o HTTP de este equipo, sin el parámetro q.";
            endpoint = validated;
        }
        if (endpoint == blankSearch) return null;
        try { ProfileFiles.SaveText(BlankSearchPath, endpoint?.AbsoluteUri ?? ""); }
        catch (Exception ex) when (ex is IOException or UnauthorizedAccessException) { return "No se pudo guardar el buscador."; }
        blankSearch = endpoint;
        return null;
    }
}
