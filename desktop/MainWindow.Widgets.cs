using System.IO;
using System.Text.Json;
using System.Text.Json.Nodes;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Threading;

namespace Blank.Desktop;

/// <summary>The widgets of the home screen: their cards, the catalog, and when each one runs.</summary>
public partial class MainWindow
{
    private static readonly TimeSpan RenderLimit = TimeSpan.FromSeconds(20);
    private readonly WidgetStore widgets;
    private readonly WidgetRuntime widgetRuntime;
    private readonly PageReader pageReader;
    private readonly WidgetPanel widgetPanel = new() { MaxWidth = 1480, MaxColumns = 6, Margin = new Thickness(0, 6, 0, 0) };
    private readonly StackPanel widgetArea = new() { Margin = new Thickness(0, 26, 0, 0) };
    private readonly Dictionary<string, WidgetCard> cards = [];
    private readonly DispatcherTimer widgetClock = new() { Interval = TimeSpan.FromSeconds(1) };

    /// <summary>One widget on the home screen, and what is known about its last run.</summary>
    private sealed class WidgetCard
    {
        internal required string Id;
        internal required Border Face;
        internal required WidgetView View;
        internal required TextBlock Name;
        internal required FlatButton Footer;
        internal bool Opened, Ready, Running, HasResult;
        /// <summary>Pages that are being read for it. They take longer than anything else a widget does.</summary>
        internal int Reading;
        internal DateTime Started, Due;
        internal List<JsonObject> Settings = [];
    }

    private bool HomeInUse => Home.IsVisible && WindowState != WindowState.Minimized;

    private void BuildWidgets()
    {
        var title = Ui.Text("Tus widgets", 13, "Muted", 500);
        var add = Ui.IconButton("plus", "Añadir widget", ShowCatalog, 32, 16);
        DockPanel.SetDock(add, Dock.Right);
        var header = new DockPanel { Children = { add, title } };
        // As wide as the cards below it.
        widgetPanel.SizeChanged += (_, _) => header.MaxWidth = widgetPanel.CardsWidth;
        widgetArea.Children.Add(header);
        widgetArea.Children.Add(widgetPanel);
        widgetRuntime.Received += WidgetMessage;
        widgetRuntime.Lost += () => Dispatcher.BeginInvoke(() =>
        {
            foreach (var card in cards.Values) card.Opened = card.Ready = card.Running = false;
        });
        widgetClock.Tick += (_, _) => RunWidgets();
        // Coming back to the home screen draws everything again.
        Home.IsVisibleChanged += (_, _) => WakeWidgets();
        StateChanged += (_, _) => WakeWidgets();
        RenderWidgets();
    }

    private void WakeWidgets()
    {
        if (privateBrowsing) return;
        if (!HomeInUse)
        {
            widgetClock.Stop();
            return;
        }
        if (widgetClock.IsEnabled || cards.Count == 0 || !IsLoaded) return;
        foreach (var card in cards.Values) card.Due = NextTime(card.Id);
        widgetClock.Start();
        RunWidgets();
    }

    /// <summary>A widget that reads the network waits for its interval, also after closing blank. The others draw at once.</summary>
    private DateTime NextTime(string id) => widgets.Host(id).Length > 0 && widgets.LastTime(id) is { } last
        // Whoever comes back from Gmail has just signed in or read something.
        ? last.UtcDateTime.AddSeconds(widgets.IsMail(id) ? 10 : Math.Max(60, widgets.NextDraw(id, widgets.Last(id)))) : DateTime.UtcNow;

    /// <summary>Brings the cards in line with the saved widgets. Those that stay keep what they show.</summary>
    private void RenderWidgets()
    {
        var order = widgets.Order;
        foreach (string gone in cards.Keys.Except(order).ToList())
        {
            _ = widgetRuntime.Close(gone);
            cards.Remove(gone);
        }
        widgetPanel.Children.Clear();
        foreach (string id in order)
        {
            if (!cards.TryGetValue(id, out var card)) card = cards[id] = CreateCard(id);
            card.Face.SetValue(WidgetPanel.WideProperty, widgets.Size(id) != "small");
            card.Name.Text = widgets[id]!.Text("name");
            widgetPanel.Children.Add(card.Face);
        }
        bool any = order.Count > 0;
        if (!any) widgetPanel.Children.Add(EmptyWidgets());
        // With widgets, the home screen is for them: the name takes less room, so they show without scrolling.
        mark.FontSize = any ? 48 : 76;
        motto.Visibility = any ? Visibility.Collapsed : Visibility.Visible;
        homeField.Margin = new Thickness(0, any ? 18 : 32, 0, 0);
        shortcutTiles.Margin = new Thickness(0, any ? 18 : 28, 0, 0);
        widgetArea.Margin = new Thickness(0, any ? 12 : 26, 0, 0);
        WakeWidgets();
    }

    private FrameworkElement EmptyWidgets()
    {
        var texts = new StackPanel { VerticalAlignment = VerticalAlignment.Center };
        texts.Children.Add(Ui.Text("Este espacio está en blanco", 17, weight: 600));
        var detail = Ui.Text("Añade widgets que se actualizan solos y ponlos en el orden que quieras.", 14, "Muted").Wrapped();
        detail.Margin = new Thickness(0, 4, 0, 14);
        texts.Children.Add(detail);
        var add = Ui.Button("Elegir widgets", ShowCatalog, primary: true);
        add.HorizontalAlignment = HorizontalAlignment.Left;
        texts.Children.Add(add);
        var card = Ui.Card(texts, 22);
        card.CornerRadius = new CornerRadius(20);
        card.SetValue(WidgetPanel.WideProperty, true);
        return card;
    }

    private WidgetCard CreateCard(string id)
    {
        var name = Ui.Text("", 13, "Muted", 500).OneLine();
        var options = Ui.IconButton("ellipsis", "Opciones", () => { }, 28, 16).Named("Opciones de " + widgets[id]!.Text("name"));
        options.Margin = new Thickness(0, -4, -6, -4);
        options.Opacity = 0;
        DockPanel.SetDock(options, Dock.Right);
        var header = new DockPanel { Children = { options, name }, Margin = new Thickness(0, 0, 0, 10) };
        DockPanel.SetDock(header, Dock.Top);

        var footerText = Ui.Text("", 12, "Muted").OneLine();
        var footer = new FlatButton { Content = footerText, Height = 24, Padding = new Thickness(6, 0, 6, 0), Margin = new Thickness(-6, 10, -6, -8),
            HorizontalAlignment = HorizontalAlignment.Left, Presses = false, Radius = new CornerRadius(8), Visibility = Visibility.Collapsed };
        DockPanel.SetDock(footer, Dock.Bottom);

        var view = new WidgetView((part, value) => _ = widgetRuntime.Event(id, part, value),
            link => { Select(AddTab(select: false)); Navigate(link); }, () => ConfigureWidget(id)) { VerticalAlignment = VerticalAlignment.Top };
        var face = Ui.Card(new DockPanel { Children = { header, footer, view } }, 16);
        face.CornerRadius = new CornerRadius(20);
        face.MouseEnter += (_, _) => options.Opacity = 1;
        face.MouseLeave += (_, _) => options.Opacity = options.IsKeyboardFocused ? 1 : 0;
        options.GotKeyboardFocus += (_, _) => options.Opacity = 1;
        options.LostKeyboardFocus += (_, _) => options.Opacity = face.IsMouseOver ? 1 : 0;

        var card = new WidgetCard { Id = id, Face = face, View = view, Name = name, Footer = footer, Due = NextTime(id) };
        options.Click += (_, _) => WidgetMenu(card, options);
        face.MouseRightButtonUp += (_, e) => { e.Handled = true; WidgetMenu(card, null); };
        footer.Click += (_, _) => { card.Due = DateTime.UtcNow; RunWidgets(); };
        AllowDragging(card);

        if (widgets.Last(id) is { } last)
        {
            view.Show(last);
            card.HasResult = true;
            ShowFooter(card, null, widgets.LastTime(id));
        }
        return card;
    }

    // Running

    private async void RunWidgets()
    {
        if (!HomeInUse || privateBrowsing) return;
        foreach (var card in cards.Values.ToList())
        {
            var now = DateTime.UtcNow;
            if (card.Running)
            {
                if (card.Reading > 0) card.Started = now;
                if (now - card.Started < RenderLimit) continue;
                // It is opened again on the next try, in case it is stuck.
                card.Running = card.Opened = card.Ready = false;
                Fail(card, "Tardó demasiado");
            }
            if (card.Opened && now < card.Due) continue;
            card.Running = true;
            card.Started = now;
            if (!card.HasResult) Wait(card);
            if (card.Ready)
            {
                card.Due = DateTime.MaxValue;
                await widgetRuntime.Render(card.Id);
            }
            else
            {
                card.Opened = true;
                var environment = new JsonObject { ["size"] = widgets.Size(card.Id), ["settings"] = widgets[card.Id]?["settings"]?.DeepClone() ?? new JsonObject() };
                if (await widgetRuntime.Open(card.Id, widgets.Source(card.Id), environment, widgets.Storage(card.Id))) continue;
                card.Opened = false;
                Fail(card, "No se pudo iniciar el motor");
            }
        }
    }

    /// <summary>Starts the script again, after its size or settings changed.</summary>
    private void RestartWidget(WidgetCard card, bool changed = false)
    {
        // An answer to other settings would be misleading.
        if (changed) card.HasResult = false;
        card.Opened = card.Ready = card.Running = false;
        widgets.Expire(card.Id);
        card.Due = DateTime.UtcNow;
        RunWidgets();
    }

    private void Wait(WidgetCard card)
    {
        // Most widgets answer before anyone would notice.
        var timer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(400) };
        timer.Tick += (_, _) =>
        {
            timer.Stop();
            if (card.HasResult || card.View.Children.Count > 0) return;
            foreach (double width in new[] { 120.0, 76 })
                card.View.Children.Add(new Border { Width = width, Height = 14, CornerRadius = new CornerRadius(7), Margin = new Thickness(0, 5, 0, 5),
                    HorizontalAlignment = HorizontalAlignment.Left }.Brush(Border.BackgroundProperty, "Line"));
        };
        timer.Start();
    }

    private async void WidgetMessage(string id, string type, string payload)
    {
        if (!cards.TryGetValue(id, out var card)) return;
        try
        {
            switch (type)
            {
                case "ready":
                    var about = (JsonObject)JsonNode.Parse(payload)!;
                    card.Ready = true;
                    card.Running = false;
                    card.Settings = about.Items("settings").Take(8).ToList();
                    RunWidgets();
                    break;
                case "render":
                    card.Running = false;
                    bool first = !card.HasResult;
                    card.HasResult = true;
                    var value = JsonNode.Parse(payload)?["value"];
                    card.View.Show(value);
                    if (first) card.View.Appear(4, 200);
                    Schedule(card, value);
                    bool online = widgets.Host(id).Length > 0;
                    if (online && value is not null) widgets.Remember(id, value);
                    ShowFooter(card, null, online ? DateTimeOffset.Now : null);
                    break;
                case "error": Fail(card, payload); break;
                case "write" when JsonNode.Parse(payload) is JsonArray { Count: 2 } pair:
                    widgets.Write(id, pair[0]!.ToString(), pair[1]!.ToString());
                    break;
                case "fetch" or "page" when JsonNode.Parse(payload) is JsonArray { Count: 2 } request:
                    string wanted = request[1]!.ToString();
                    card.Reading += type == "page" ? 1 : 0;
                    var (worked, body) = await (type == "page" ? pageReader.Read(wanted, widgets.Host(id), widgets.Sites(id))
                        : WidgetNetwork.Get(wanted, widgets.Host(id), widgets.Sites(id), widgetRuntime.Session));
                    card.Reading -= type == "page" ? 1 : 0;
                    await widgetRuntime.Answer(id, request[0]!.ToString(), worked, body);
                    break;
            }
        }
        catch (Exception ex) when (ex is JsonException or InvalidOperationException or InvalidCastException) { Fail(card, "Respuesta no válida"); }
    }

    private void Schedule(WidgetCard card, JsonNode? value)
    {
        int seconds = widgets.NextDraw(card.Id, value);
        card.Due = seconds == 0 ? DateTime.MaxValue : DateTime.UtcNow.AddSeconds(seconds - 0.5);
    }

    private void Fail(WidgetCard card, string message)
    {
        card.Running = false;
        card.Due = DateTime.UtcNow.AddSeconds(Math.Clamp(widgets.Interval(card.Id), 60, 300));
        if (!card.HasResult) card.View.Show(new JsonObject { ["components"] = new JsonArray(new JsonObject { ["type"] = "caption", ["text"] = message }) });
        ShowFooter(card, card.HasResult ? message : "No disponible", null);
    }

    private static void ShowFooter(WidgetCard card, string? problem, DateTimeOffset? updated)
    {
        card.Footer.Visibility = problem is null && updated is null ? Visibility.Collapsed : Visibility.Visible;
        string time = updated is { } at ? at.LocalDateTime.Date == DateTime.Today ? at.LocalDateTime.ToString("t") : at.LocalDateTime.ToString("d MMM") : "";
        string text = problem is null ? "Actualizado " + time : problem.Trim().TrimEnd('.') + ". Reintentar";
        ((TextBlock)card.Footer.Content).Text = text;
        card.Footer.Named(text).ToolTip = problem is null ? "Actualizar ahora" : text;
    }

    // Changing

    private void WidgetMenu(WidgetCard card, FrameworkElement? button)
    {
        string id = card.Id;
        int position = widgets.Order.IndexOf(id);
        var items = new StackPanel { Margin = new Thickness(6) };
        void Add(string icon, string title, Action action) => items.Children.Add(MenuItem(icon, title, null, action));
        var sizes = Segments(
            ("Pequeño", widgets.Size(id) == "small", () => Resize("small")),
            ("Mediano", widgets.Size(id) == "medium", () => Resize("medium")),
            ("Grande", widgets.Size(id) == "large", () => Resize("large")));
        sizes.Margin = new Thickness(0, 0, 0, 6);
        items.Children.Add(sizes);
        if (card.Settings.Count > 0) Add("settings", "Configurar", () => ConfigureWidget(id));
        Add("rotate-cw", "Actualizar", () => RestartWidget(card));
        if (position > 0) Add("arrow-left", "Mover antes", () => MoveWidget(id, position - 1));
        if (position < widgets.Order.Count - 1) Add("arrow-right", "Mover después", () => MoveWidget(id, position + 1));
        items.Children.Add(Divider());
        Add("trash-2", "Quitar", () =>
        {
            if (widgets.Storage(id).Count > 0 && !Sheet.Ask(this, Root, $"Quitar {card.Name.Text}", "También se borra lo que guarda.", "Quitar")) return;
            widgets.Remove(id);
            RenderWidgets();
        });
        OpenPopup(button, items, 264, alignRight: true);

        void Resize(string size)
        {
            ClosePopup();
            if (widgets.Size(id) == size) return;
            widgets.Change(id, entry => entry["size"] = size);
            RenderWidgets();
            RestartWidget(card);
        }
    }

    private void MoveWidget(string id, int position)
    {
        widgets.Move(id, position);
        ArrangeCards();
    }

    /// <summary>Puts the cards in the saved order without taking them out of the window, so they can glide.</summary>
    private void ArrangeCards()
    {
        var order = widgets.Order;
        for (int index = 0; index < order.Count; index++)
        {
            var face = cards[order[index]].Face;
            if (widgetPanel.Children.IndexOf(face) == index) continue;
            if (face == widgetPanel.Held) continue;
            widgetPanel.Children.Remove(face);
            widgetPanel.Children.Insert(index, face);
        }
    }

    private void ConfigureWidget(string id)
    {
        if (!cards.TryGetValue(id, out var card) || card.Settings.Count == 0) return;
        var saved = widgets[id]?["settings"] as JsonObject ?? [];
        var sheet = new Sheet(this, Root, card.Name.Text);
        var fields = new List<(JsonObject Setting, Func<string> Read)>();
        foreach (var setting in card.Settings)
        {
            string name = setting.Text("id"), now = saved.ContainsKey(name) ? saved.Text(name) : setting.Text("value");
            if (setting.Text("type") == "choice")
            {
                var options = (setting["options"] as JsonArray)?.Select(option => option?.ToString() ?? "").Take(20).ToArray() ?? [];
                fields.Add((setting, sheet.AddChoice(setting.Text("label"), options, now)));
                continue;
            }
            if (setting.Text("type") == "lines")
            {
                var suggestions = setting.Items("suggestions").Take(6).Select(item => (item.Text("text"), item.Text("value"))).ToList();
                var lines = sheet.AddLines(setting.Text("label"), now, setting.Text("placeholder"), suggestions);
                fields.Add((setting, () => string.Join('\n', lines().Split('\n').Select(line => line.Trim()).Where(line => line.Length > 0))));
                continue;
            }
            bool date = setting.Text("type") == "date";
            if (date && DateTime.TryParseExact(now, "yyyy-MM-dd", null, 0, out var day)) now = day.ToString("dd/MM/yyyy", System.Globalization.CultureInfo.InvariantCulture);
            var field = sheet.AddField(setting.Text("label"), now, date ? "dd/mm/aaaa" : setting.Text("placeholder"), 4000);
            fields.Add((setting, () => field.Text.Trim()));
        }
        bool accepted = sheet.Action("Cancelar").Action("Guardar", () =>
        {
            var values = new JsonObject();
            foreach (var (setting, read) in fields)
            {
                string text = read(), label = setting.Text("label");
                if (setting.Text("type") == "number")
                {
                    if (!double.TryParse(text, out double number)) return $"Escribe un número en «{label}».";
                    values[setting.Text("id")] = number;
                }
                else if (setting.Text("type") == "date" && text.Length > 0)
                {
                    if (!DateTime.TryParse(text, new System.Globalization.CultureInfo("es"), out var day)) return $"Escribe la fecha de «{label}» como dd/mm/aaaa.";
                    values[setting.Text("id")] = day.ToString("yyyy-MM-dd", System.Globalization.CultureInfo.InvariantCulture);
                }
                else values[setting.Text("id")] = text;
            }
            widgets.Change(id, entry => entry["settings"] = values);
            return null;
        }, primary: true).ShowDialog() == true;
        if (accepted) RestartWidget(card, changed: true);
    }

    private void AllowDragging(WidgetCard card)
    {
        var face = card.Face;
        Point? pressed = null;
        var held = new TranslateTransform();
        face.MouseLeftButtonDown += (_, e) =>
        {
            pressed = e.GetPosition(widgetPanel);
            face.CaptureMouse();
        };
        face.MouseMove += (_, e) =>
        {
            if (pressed is not { } from || !face.IsMouseCaptured) return;
            var at = e.GetPosition(widgetPanel);
            if (widgetPanel.Held is null)
            {
                if ((at - from).Length < 6) return;
                widgetPanel.Held = face;
                Panel.SetZIndex(face, 1);
                face.Cursor = Cursors.SizeAll;
                held = new TranslateTransform();
                face.RenderTransform = held;
                pressed = from = (Point)(from - widgetPanel.PlaceOf(face).Location);
            }
            // From here on, the pressed point is inside the card, whatever its place in the panel is.
            int target = widgetPanel.IndexAt(at), index = widgetPanel.Children.IndexOf(face);
            if (target >= 0 && target != index)
            {
                // The held card keeps the mouse, so it is the others that change places around it.
                var others = widgetPanel.Children.OfType<UIElement>().Where(child => child != face).ToList();
                others.Insert(target, face);
                for (int position = 0; position < others.Count; position++)
                {
                    if (others[position] == face || widgetPanel.Children.IndexOf(others[position]) == position) continue;
                    widgetPanel.Children.Remove(others[position]);
                    widgetPanel.Children.Insert(position, others[position]);
                }
                widgetPanel.UpdateLayout();
            }
            var place = widgetPanel.PlaceOf(face).Location;
            held.X = at.X - from.X - place.X;
            held.Y = at.Y - from.Y - place.Y;
        };
        face.MouseLeftButtonUp += (_, _) => face.ReleaseMouseCapture();
        face.LostMouseCapture += (_, _) =>
        {
            pressed = null;
            if (widgetPanel.Held != face) return;
            widgetPanel.Held = null;
            face.Cursor = null;
            Panel.SetZIndex(face, 0);
            face.RenderTransform = Transform.Identity;
            if (SystemParameters.ClientAreaAnimation) WidgetPanel.Glide(face, new Vector(held.X, held.Y));
            widgets.Move(card.Id, widgetPanel.Children.IndexOf(face));
        };
    }

    /// <summary>Takes the mail off the screen, once its session is closed.</summary>
    private void ForgetMail()
    {
        widgets.ForgetMail();
        foreach (var card in cards.Values.Where(card => widgets.IsMail(card.Id)))
        {
            card.View.Show(null);
            RestartWidget(card, changed: true);
        }
    }

    // From a page

    /// <summary>Offers what page.js finds in the open page: a shortcut, its channel, its news, or to follow its price or its text.</summary>
    private async void AddPageToHome()
    {
        if (current is not { Core: { } core, Loaded: { } page } tab) return;
        JsonObject about;
        try { about = JsonNode.Parse(await core.ExecuteScriptAsync(WidgetStore.Asset("page.js"))) as JsonObject ?? []; }
        catch (Exception ex) when (ex is JsonException or InvalidOperationException or System.Runtime.InteropServices.COMException) { about = []; }
        if (tab != current || tab.Loaded != page || screen is not null) return;

        var items = new StackPanel { Margin = new Thickness(6) };
        var heading = Ui.Text("Añadir a blank.home", 13, "Muted", 500);
        heading.Margin = new Thickness(14, 8, 14, 6);
        items.Children.Add(heading);
        void Add(string icon, string title, Action action) => items.Children.Add(MenuItem(icon, title, null, action));
        bool known = shortcuts.Any(item => Address.TryWebUri(item.Url, out var saved) && saved == page);
        if (!known && !shortcutsLoadFailed && shortcuts.Count < Shortcut.Limit) Add("globe", "Acceso directo", () =>
        {
            string title = tab.Title.Length is > 0 and <= Shortcut.TitleLimit ? tab.Title : DefaultTitle(page);
            if (SaveShortcuts([.. shortcuts, new Shortcut(title, page.AbsoluteUri)])) Toast("Acceso añadido a tu inicio", "Ver", ShowHome);
            else Toast("No se pudieron guardar los accesos directos.");
        });
        if (about.Text("channel") is { Length: > 0 } channel) Add("circle-play", "Vídeos nuevos de " + Shortened(channel), () => Follow("youtube", "channels", channel));
        if (about.Text("feed") is { Length: > 0 } feed) Add("newspaper", "Noticias de " + Address.Display(page), () => Follow("news", "sites", feed));
        if (page.Scheme == "https" && (about.Number("price") > 0 || about.Text("print").Length > 0))
            Add("eye", about.Number("price") > 0 ? "Seguir el precio" : "Ver si cambia esta página", () => Follow("watch", "pages", page.AbsoluteUri));
        OpenPopup(menu, items, 300, alignRight: true);
    }

    /// <summary>Adds one line to a setting of a widget, and the widget itself if it is not on the home screen yet.</summary>
    private void Follow(string id, string setting, string line)
    {
        if (WidgetStore.Listed(id) is not { } listed) return;
        if (widgets[id] is null)
        {
            if (widgets.IsFull)
            {
                Toast($"Caben {WidgetStore.Limit} widgets. Quita uno para añadir otro.");
                return;
            }
            string reach = listed.Text("host") == WidgetNetwork.AnySite ? "Consultará solo las páginas que añadas, mientras miras tu inicio." : $"Consultará {listed.Text("host")} mientras miras tu inicio.";
            if (!Sheet.Ask(this, Root, $"Añadir {listed.Text("name")}", reach, "Añadir")) return;
            widgets.Add(listed);
        }
        var lines = ((widgets[id]!["settings"] as JsonObject)?.Text(setting) ?? "").Split('\n', StringSplitOptions.RemoveEmptyEntries).ToList();
        if (lines.Contains(line))
        {
            Toast("Ya está en tu inicio", "Ver", ShowHome);
            return;
        }
        widgets.Change(id, entry =>
        {
            if (entry["settings"] is not JsonObject values) entry["settings"] = values = [];
            values[setting] = string.Join('\n', lines.Append(line));
        });
        RenderWidgets();
        RestartWidget(cards[id]);
        Toast($"Añadido a {listed.Text("name")}", "Ver", ShowHome);
    }

    // Catalog

    private void ShowCatalog()
    {
        if (privateBrowsing) return;
        var panel = new WidgetPanel { Margin = new Thickness(0, 22, 0, 0), MaxColumns = 2, WidestColumn = 500 };
        foreach (var item in WidgetStore.Catalog.Where(item => !item.Flag("hidden"))) panel.Children.Add(CatalogCard(item));
        ShowScreen("Widgets", null, "Se actualizan solos mientras miras el inicio. Arrástralos para ordenarlos.", panel, 960);
    }

    private Border CatalogCard(JsonObject item)
    {
        string id = item.Text("id");
        var name = Ui.Text(item.Text("name"), 15, weight: 600).OneLine();
        var detail = Ui.Text(item.Text("detail"), 12.5, "Muted").Wrapped();
        var texts = new StackPanel { Children = { name, detail }, VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(0, 0, 14, 0) };
        var actions = new Grid { VerticalAlignment = VerticalAlignment.Center };
        void Actions()
        {
            actions.Children.Clear();
            bool added = widgets[id] is not null;
            var button = Ui.Button(added ? "Quitar" : "Añadir", () =>
            {
                if (!added && widgets.IsFull)
                {
                    Toast($"Caben {WidgetStore.Limit} widgets. Quita uno para añadir otro.");
                    return;
                }
                if (added && widgets.Storage(id).Count > 0 && !Sheet.Ask(this, Root, $"Quitar {item.Text("name")}", "También se borra lo que guarda.", "Quitar")) return;
                if (!added && item.Text("consent") is { Length: > 0 } consent && !Sheet.Ask(this, Root, $"Añadir {item.Text("name")}", consent, "Añadir")) return;
                if (added) widgets.Remove(id); else widgets.Add(item);
                RenderWidgets();
                Actions();
                if (!added) Toast($"{item.Text("name")} está en tu inicio", "Ver", ShowHome);
            }, primary: !added);
            if (added) button.Brush(BackgroundProperty, "Chosen");
            actions.Children.Add(button.Named((added ? "Quitar " : "Añadir ") + item.Text("name")));
        }
        Actions();
        // The same drawing as the real one, with made-up data, and out of reach of the mouse and the keyboard.
        var preview = new WidgetView((_, _) => { }, _ => { }, () => { }) { IsHitTestVisible = false, VerticalAlignment = VerticalAlignment.Top };
        KeyboardNavigation.SetTabNavigation(preview, KeyboardNavigationMode.None);
        preview.Show(item["preview"]);
        DockPanel.SetDock(actions, Dock.Right);
        var bottom = new DockPanel { Children = { actions, texts }, Margin = new Thickness(0, 16, 0, 0) };
        DockPanel.SetDock(bottom, Dock.Bottom);
        var card = Ui.Card(new DockPanel { Children = { bottom, preview } }, 18);
        card.CornerRadius = new CornerRadius(20);
        return card;
    }
}
