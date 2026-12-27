using System.Text.Json.Nodes;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Threading;

namespace Blank.Desktop;

/// <summary>
/// Draws what a widget returned with the components of docs/widgets.md. While their types and ids stay the same, the
/// parts are kept and only change what is new, so typing and animations are never interrupted.
/// </summary>
internal sealed class WidgetView : StackPanel
{
    private const int MaxParts = 20, MaxText = 300;
    private readonly Action<string, JsonNode> send;
    private readonly Action<Uri> open;
    private readonly Action configure;
    private readonly List<Action<JsonObject>> updates = [];
    private readonly Dictionary<string, TextBox> inputs = [];
    private string shape = "";

    internal WidgetView(Action<string, JsonNode> send, Action<Uri> open, Action configure)
    {
        this.send = send;
        this.open = open;
        this.configure = configure;
    }

    internal void Show(JsonNode? value)
    {
        var parts = Parts(value);
        string wanted = string.Join('|', parts.Select(Shape));
        if (wanted == shape && Children.Count > 0)
        {
            for (int index = 0; index < parts.Count; index++) updates[index](parts[index]);
            return;
        }
        string? typing = inputs.FirstOrDefault(input => input.Value.IsKeyboardFocused).Key;
        shape = wanted;
        Children.Clear();
        updates.Clear();
        inputs.Clear();
        foreach (var part in parts)
        {
            var (element, update) = Build(part);
            if (Children.Count > 0) element.Margin = new Thickness(0, 12, 0, 0);
            Children.Add(element);
            update(part);
            updates.Add(update);
        }
        if (typing is not null && inputs.TryGetValue(typing, out var again)) Dispatcher.BeginInvoke(() => again.Focus());
    }

    /// <summary>Text on its own is a heading, and an array of rows is a list.</summary>
    private static List<JsonObject> Parts(JsonNode? value) => value switch
    {
        JsonArray rows when rows.OfType<JsonObject>().Any() => [new JsonObject { ["type"] = "list", ["items"] = rows.DeepClone() }],
        JsonObject whole when whole["components"] is JsonArray parts => parts.OfType<JsonObject>().Take(MaxParts).ToList(),
        _ => [new JsonObject { ["type"] = "text", ["text"] = value?.ToString() ?? "" }]
    };

    private static string Shape(JsonObject part) => part.Text("type") switch
    {
        "row" => "row(" + string.Join(',', part.Items("items").Take(4).Select(Shape)) + ")",
        "chart" => "chart:" + part.Text("style"),
        "icon" => "icon:" + part.Text("size"),
        "button" => $"button:{part.Text("id")}:{part.Flag("primary")}",
        var type => type + ":" + part.Text("id")
    };

    private static string Short(string text, int limit = MaxText) => text.Length <= limit ? text : text[..limit] + "…";

    private (FrameworkElement Element, Action<JsonObject> Update) Build(JsonObject part)
    {
        switch (part.Text("type"))
        {
            case "value": return Value();
            case "caption":
                var caption = Ui.Text("", 13, "Muted").Wrapped();
                return (caption, item => caption.Text = Short(item.Text("text")));
            case "icon":
                double size = part.Text("size") == "large" ? 44 : 22;
                var icon = new Icon { Width = size, Height = size };
                return (icon, item => icon.Data = Glyph(item.Text("name")));
            case "button": return Button(part);
            case "input": return Input(part);
            case "note": return Note(part);
            case "toggle": return Toggle(part);
            case "progress": return Progress();
            case "ring": return RingPart(part);
            case "chart": return ChartPart(part);
            case "list": return ListPart();
            case "checklist": return Checklist(part);
            case "row": return RowPart(part);
            case "empty": return Empty();
            default:
                var text = Ui.Text("", 22, weight: 600);
                text.TextWrapping = TextWrapping.Wrap;
                return (text, item => text.Text = Short(item.Text("text"), 1000));
        }
    }

    private static Geometry? Glyph(string name) => name.Length == 0 ? null : Application.Current.TryFindResource("icon." + name) as Geometry;

    private static TextBlock Figure(double size)
    {
        var text = Ui.Text("", size, weight: 600);
        Typography.SetNumeralAlignment(text, FontNumeralAlignment.Tabular);
        return text;
    }

    private static (FrameworkElement, Action<JsonObject>) Value()
    {
        var figure = Figure(40);
        var number = new Run();
        var unit = new Run { FontSize = 17 };
        unit.SetResourceReference(TextElement.ForegroundProperty, "Muted");
        figure.Inlines.AddRange(new Inline[] { number, unit });
        figure.TextTrimming = TextTrimming.CharacterEllipsis;
        var caption = Ui.Text("", 13, "Muted").OneLine();
        var column = new StackPanel { Children = { figure, caption }, VerticalAlignment = VerticalAlignment.Center };
        return (column, item =>
        {
            number.Text = Short(item.Text("text"), 40);
            unit.Text = item.Text("unit") is { Length: > 0 } name ? " " + Short(name, 20) : "";
            caption.Text = Short(item.Text("caption"));
            caption.Visibility = caption.Text.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
        });
    }

    private (FrameworkElement, Action<JsonObject>) Button(JsonObject part)
    {
        string id = part.Text("id");
        bool primary = part.Flag("primary");
        var button = Ui.Button("", () => send(id, JsonValue.Create(true)), primary);
        if (!primary) button.Brush(Control.BackgroundProperty, "Chosen");
        button.MinWidth = 0;
        button.Height = 38;
        button.Padding = new Thickness(12, 0, 12, 0);
        var label = (TextBlock)button.Content;
        return (button, item =>
        {
            label.Text = Short(item.Text("text"), 60);
            button.Named(item.Text("label") is { Length: > 0 } spoken ? spoken : label.Text);
        });
    }

    private (FrameworkElement, Action<JsonObject>) Input(JsonObject part)
    {
        string id = part.Text("id");
        var input = new TextBox { FontSize = 14, MaxLength = 1000 };
        inputs[id] = input;
        var add = Ui.IconButton("plus", "Añadir", Send, 28, 15);
        add.Margin = new Thickness(0, 0, 6, 0);
        var field = Ui.Field(input, 40, null, add);
        // On a card, the field needs the color of the page to stand out.
        field.Brush(Border.BackgroundProperty, "Bg").Brush(Border.BorderBrushProperty, "Bg");
        input.LostKeyboardFocus += (_, _) => field.Brush(Border.BorderBrushProperty, "Bg");
        void Send()
        {
            if (string.IsNullOrWhiteSpace(input.Text)) return;
            string text = input.Text;
            input.Clear();
            input.Focus();
            send(id, JsonValue.Create(text));
        }
        input.KeyDown += (_, e) =>
        {
            if (e.Key != Key.Enter) return;
            e.Handled = true;
            Send();
        };
        return (field, item => input.Named(Short(item.Text("text"))).Tag = Short(item.Text("text")));
    }

    /// <summary>A longer text that is saved while it is written, half a second after the last key.</summary>
    private (FrameworkElement, Action<JsonObject>) Note(JsonObject part)
    {
        string id = part.Text("id"), sent = "";
        var input = new TextBox { FontSize = 14, MaxLength = 32_000 };
        inputs[id] = input;
        var field = Ui.Field(input).Multiline(input, 72, 320);
        field.Background = Brushes.Transparent;
        field.BorderThickness = new Thickness(0);
        input.Margin = new Thickness(-2, 0, 0, 0);
        TextBlock.SetLineHeight(input, 21);
        var pause = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(500) };
        void Save()
        {
            pause.Stop();
            if (input.Text == sent) return;
            sent = input.Text;
            send(id, JsonValue.Create(sent));
        }
        pause.Tick += (_, _) => Save();
        input.TextChanged += (_, _) => { pause.Stop(); if (input.Text != sent) pause.Start(); };
        input.LostKeyboardFocus += (_, _) => Save();
        input.Unloaded += (_, _) => Save();
        return (field, item =>
        {
            input.Named(item.Text("placeholder") is { Length: > 0 } hint ? hint : "Nota").Tag = item.Text("placeholder");
            // What is being written is newer than what the script knows.
            if (pause.IsEnabled || input.IsKeyboardFocused || input.Text == item.Text("text")) return;
            sent = item.Text("text");
            input.Text = sent;
        });
    }

    private (FrameworkElement, Action<JsonObject>) Toggle(JsonObject part)
    {
        string id = part.Text("id");
        var toggle = new System.Windows.Controls.Primitives.ToggleButton { Style = (Style)Application.Current.FindResource("Switch") };
        toggle.Click += (_, _) => send(id, JsonValue.Create(toggle.IsChecked == true));
        var label = Ui.Text("", 14).OneLine();
        var row = new DockPanel { MinHeight = 32 };
        DockPanel.SetDock(toggle, Dock.Right);
        row.Children.Add(toggle);
        row.Children.Add(label);
        return (row, item =>
        {
            label.Text = Short(item.Text("text"));
            toggle.Named(label.Text).IsChecked = item.Flag("value");
        });
    }

    private static (FrameworkElement, Action<JsonObject>) Progress()
    {
        var label = Ui.Text("", 13, "Muted").OneLine();
        var fill = new Border { CornerRadius = new CornerRadius(3), HorizontalAlignment = HorizontalAlignment.Left, Width = 0 }.Brush(Border.BackgroundProperty, "Orange");
        var track = new Grid { Height = 6, Margin = new Thickness(0, 8, 0, 0) };
        track.Children.Add(new Border { CornerRadius = new CornerRadius(3) }.Brush(Border.BackgroundProperty, "Line"));
        track.Children.Add(fill);
        double share = 0;
        track.SizeChanged += (_, _) => { fill.BeginAnimation(WidthProperty, null); fill.Width = track.ActualWidth * share; };
        return (new StackPanel { Children = { label, track } }, item =>
        {
            label.Text = Short(item.Text("text"));
            share = Percent(item["value"]);
            Animate(fill, WidthProperty, track.ActualWidth * share);
        });
    }

    private static double Percent(JsonNode? value) => Math.Clamp(value.Number(), 0, 100) / 100;

    internal static void Animate(FrameworkElement element, DependencyProperty property, double to)
    {
        if (element.IsLoaded && SystemParameters.ClientAreaAnimation && (double)element.GetValue(property) is var from && Math.Abs(from - to) > 0.0001)
            element.BeginAnimation(property, new DoubleAnimation(to, TimeSpan.FromMilliseconds(300)) { EasingFunction = Ui.Ease });
        else
        {
            element.BeginAnimation(property, null);
            element.SetValue(property, to);
        }
    }

    private (FrameworkElement, Action<JsonObject>) RingPart(JsonObject part)
    {
        const double size = 116;
        var ring = new Ring { Width = size, Height = size, Thickness = 8 };
        var figure = Figure(22);
        figure.HorizontalAlignment = HorizontalAlignment.Center;
        var caption = Ui.Text("", 12, "Muted");
        caption.HorizontalAlignment = HorizontalAlignment.Center;
        var center = new StackPanel { Children = { figure, caption }, VerticalAlignment = VerticalAlignment.Center };
        var detail = Ui.Text("", 13, "Muted").OneLine();
        detail.HorizontalAlignment = HorizontalAlignment.Center;
        detail.Margin = new Thickness(0, 8, 0, 0);
        FrameworkElement face = new Grid { Width = size, Height = size, Children = { ring, center } };
        FlatButton? button = null;
        if (part.Text("id") is { Length: > 0 } id)
        {
            face = button = new FlatButton { Content = face, Radius = new CornerRadius(size / 2), HorizontalAlignment = HorizontalAlignment.Center };
            button.Click += (_, _) => send(id, JsonValue.Create(true));
        }
        face.HorizontalAlignment = HorizontalAlignment.Center;
        return (new StackPanel { Children = { face, detail } }, item =>
        {
            Animate(ring, Ring.ValueProperty, Percent(item["value"]));
            figure.Text = Short(item.Text("text"), 12);
            caption.Text = Short(item.Text("caption"), 20);
            caption.Visibility = caption.Text.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
            detail.Text = Short(item.Text("detail"));
            detail.Visibility = detail.Text.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
            button?.Named($"{figure.Text} {caption.Text}");
        });
    }

    private static (FrameworkElement, Action<JsonObject>) ChartPart(JsonObject part)
    {
        var label = Ui.Text("", 13, "Muted").OneLine();
        var chart = new Chart { Height = 92, Margin = new Thickness(0, 8, 0, 0), Line = part.Text("style") == "line" };
        string title = "";
        chart.Pointed += point => label.Text = point ?? title;
        return (new StackPanel { Children = { label, chart } }, item =>
        {
            title = Short(item.Text("text"));
            if (!chart.IsMouseOver) label.Text = title;
            chart.Set((item["values"] as JsonArray)?.Take(60).Select(LooseJson.Number).ToArray() ?? [],
                (item["labels"] as JsonArray)?.Take(60).Select(name => name?.ToString() ?? "").ToArray() ?? [], item.Text("unit"),
                item["current"] is null ? -1 : (int)item.Number("current"));
        });
    }

    private (FrameworkElement, Action<JsonObject>) ListPart()
    {
        var rows = new StackPanel();
        string before = "";
        return (rows, item =>
        {
            // Rows are cheap to draw again, but doing it for the same content would drop the hover.
            string now = item.ToJsonString();
            if (now == before) return;
            before = now;
            rows.Children.Clear();
            foreach (var row in item.Items("items").Take(10)) rows.Children.Add(ListRow(row));
        });
    }

    /// <summary>A video's picture at the start of a row. Only YouTube's image server is ever asked for one.</summary>
    private static Border? Picture(string address)
    {
        if (!Address.TryWebUri(address, out var uri) || uri is not { Scheme: "https", IdnHost: "i.ytimg.com", IsDefaultPort: true }) return null;
        var picture = new Border { Width = 104, Height = 58, CornerRadius = new CornerRadius(8), Margin = new Thickness(0, 5, 0, 5) }.Brush(Border.BackgroundProperty, "Line");
        async void Load()
        {
            if (await WidgetNetwork.Picture(uri) is not { } image) return;
            picture.Background = new ImageBrush(image) { Stretch = Stretch.UniformToFill };
            picture.Appear(0, 200);
        }
        Load();
        return picture;
    }

    private FrameworkElement ListRow(JsonObject item)
    {
        var (glyph, color, words) = item.Text("status") switch
        {
            "" => (item.Text("icon"), "Ink", ""),
            "success" => ("check", "Ink", "correcta"),
            "failure" or "timed_out" or "startup_failure" => ("x", "Orange", "fallida"),
            "cancelled" or "skipped" => ("x", "Muted", "cancelada"),
            "queued" or "in_progress" or "waiting" or "pending" or "requested" => ("clock", "Muted", "en curso"),
            var other => ("", "Ink", other)
        };
        var lead = new Icon { Width = 18, Height = 18, Data = Glyph(glyph) }.Brush(Desktop.Icon.ForegroundProperty, color);
        var picture = Picture(item.Text("image"));
        bool twoLines = words.Length == 0;
        FrameworkElement start = picture is null ? lead : picture;
        bool bare = picture is null && lead.Data is null;
        if (bare) lead.Visibility = Visibility.Collapsed;
        string detail = string.Join(" · ", new[] { words, Short(item.Text("detail"), 120) }.Where(text => text.Length > 0));
        var value = Ui.Text(Short(item.Text("value"), 30), 14, weight: 500);
        Typography.SetNumeralAlignment(value, FontNumeralAlignment.Tabular);
        var trailing = new StackPanel { Orientation = Orientation.Horizontal, Children = { value } };
        string title = Short(item.Text("title"), 120);
        if (!Address.TryWebUri(item.Text("url"), out var link) || link.Scheme != "https")
        {
            var plain = Ui.RowContent(start, title, detail.Length > 0 ? detail : null, trailing);
            Finish(plain);
            plain.MinHeight = 46;
            if (bare) ((FrameworkElement)plain.Children[1]).Margin = new Thickness(0, 0, 14, 0);
            return plain;
        }
        var row = Ui.Row(start, title, detail.Length > 0 ? detail : null, trailing, () => open(link), picture is null ? 50 : 70);
        Finish((Grid)row.Content);
        row.Height = double.NaN;
        row.MinHeight = picture is null ? 50 : 70;
        row.Padding = new Thickness(8, 5, 8, 5);
        row.Margin = new Thickness(-8, 0, -8, 0);
        if (bare) ((FrameworkElement)((Grid)row.Content).Children[1]).Margin = new Thickness(0, 0, 14, 0);
        return row;

        // Headlines get a second line, and what is new a dot.
        void Finish(Grid content)
        {
            var texts = (StackPanel)content.Children[1];
            if (twoLines)
            {
                var headline = (TextBlock)texts.Children[0];
                headline.TextWrapping = TextWrapping.Wrap;
                headline.LineHeight = 19;
                headline.MaxHeight = 38;
            }
            if (!item.Flag("fresh") || texts.Children.Count < 2) return;
            var second = (TextBlock)texts.Children[1];
            var dot = new Border { Width = 6, Height = 6, CornerRadius = new CornerRadius(3), Margin = new Thickness(0, 0, 6, 2), VerticalAlignment = VerticalAlignment.Center }
                .Brush(Border.BackgroundProperty, "Orange").Named("Nuevo");
            second.Inlines.InsertBefore(second.Inlines.FirstInline, new InlineUIContainer(dot) { BaselineAlignment = BaselineAlignment.Center });
        }
    }

    private (FrameworkElement, Action<JsonObject>) Checklist(JsonObject part)
    {
        string id = part.Text("id");
        var rows = new StackPanel();
        var faces = new Dictionary<string, (FlatButton Row, Action<JsonObject> Update)>();
        return (rows, item =>
        {
            var items = item.Items("items").Take(30).ToList();
            var names = items.Select(entry => entry.Text("id")).ToHashSet();
            foreach (string gone in faces.Keys.Where(name => !names.Contains(name)).ToList())
            {
                rows.Children.Remove(faces[gone].Row);
                faces.Remove(gone);
            }
            for (int index = 0; index < items.Count; index++)
            {
                string name = items[index].Text("id");
                if (!faces.TryGetValue(name, out var face))
                {
                    face = faces[name] = Check(id, name);
                    rows.Children.Insert(Math.Min(index, rows.Children.Count), face.Row);
                    face.Row.Appear(-4, 180);
                }
                else if (rows.Children.IndexOf(face.Row) != index)
                {
                    rows.Children.Remove(face.Row);
                    rows.Children.Insert(Math.Min(index, rows.Children.Count), face.Row);
                }
                face.Update(items[index]);
            }
        });
    }

    private (FlatButton, Action<JsonObject>) Check(string list, string id)
    {
        bool done = false;
        var mark = Ui.Icon("check", 12);
        mark.Foreground = Brushes.White;
        var circle = new Border { Width = 20, Height = 20, CornerRadius = new CornerRadius(10), BorderThickness = new Thickness(1.5), Child = mark };
        var text = Ui.Text("", 14).OneLine();
        text.Margin = new Thickness(12, 0, 0, 0);
        var line = new DockPanel { Children = { circle, text } };
        var row = new FlatButton
        {
            Content = line, Height = 36, Padding = new Thickness(8, 0, 8, 0), Margin = new Thickness(-8, 0, -8, 0), Presses = false,
            HorizontalContentAlignment = HorizontalAlignment.Stretch
        };
        void Draw()
        {
            mark.Visibility = done ? Visibility.Visible : Visibility.Hidden;
            circle.Brush(Border.BorderBrushProperty, done ? "Orange" : "Muted");
            if (done) circle.Brush(Border.BackgroundProperty, "Orange"); else circle.Background = null;
            text.Brush(TextBlock.ForegroundProperty, done ? "Muted" : "Ink");
            text.TextDecorations = done ? TextDecorations.Strikethrough : null;
            row.Named((done ? "Hecha: " : "Pendiente: ") + text.Text);
        }
        row.Click += (_, _) =>
        {
            // The mark answers the click at once. The script confirms it right after.
            done = !done;
            Draw();
            send(list, new JsonObject { ["id"] = id, ["value"] = done });
        };
        return (row, item =>
        {
            text.Text = Short(item.Text("text"));
            row.ToolTip = text.Text.Length > 36 ? text.Text : null;
            done = item.Flag("done");
            Draw();
        });
    }

    private (FrameworkElement, Action<JsonObject>) RowPart(JsonObject part)
    {
        var grid = new Grid();
        var parts = new List<Action<JsonObject>>();
        foreach (var item in part.Items("items").Take(4))
        {
            // Icons keep their size. Everything else shares the rest.
            bool fixedWidth = item.Text("type") == "icon";
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = fixedWidth ? GridLength.Auto : new GridLength(1, GridUnitType.Star) });
            var (element, update) = item.Text("type") == "row" ? (new Grid(), _ => { }) : Build(item);
            if (parts.Count > 0) element.Margin = new Thickness(8, 0, 0, 0);
            grid.Add(element, column: parts.Count);
            parts.Add(update);
        }
        return (grid, item =>
        {
            int index = 0;
            foreach (var child in item.Items("items").Take(parts.Count)) parts[index++](child);
        });
    }

    private (FrameworkElement, Action<JsonObject>) Empty()
    {
        var title = Ui.Text("", 15, weight: 600);
        title.TextWrapping = TextWrapping.Wrap;
        var detail = Ui.Text("", 13, "Muted").Wrapped();
        detail.Margin = new Thickness(0, 4, 0, 0);
        var button = Ui.Button("Configurar", configure).Brush(Control.BackgroundProperty, "Chosen");
        button.HorizontalAlignment = HorizontalAlignment.Left;
        button.Margin = new Thickness(0, 12, 0, 0);
        return (new StackPanel { Children = { title, detail, button } }, item =>
        {
            title.Text = Short(item.Text("text"));
            detail.Text = Short(item.Text("detail"));
            detail.Visibility = detail.Text.Length > 0 ? Visibility.Visible : Visibility.Collapsed;
            button.Visibility = item.Flag("settings") ? Visibility.Visible : Visibility.Collapsed;
        });
    }
}

/// <summary>Bars from 0 to 100, or a line with its own scale. The pointer reads out each value.</summary>
internal sealed class Chart : FrameworkElement
{
    private const double LabelHeight = 18;
    private static readonly DependencyProperty InkProperty = DependencyProperty.Register("Ink", typeof(Brush), typeof(Chart), Affects());
    private static readonly DependencyProperty MutedProperty = DependencyProperty.Register("Muted", typeof(Brush), typeof(Chart), Affects());
    private static readonly DependencyProperty AccentProperty = DependencyProperty.Register("Accent", typeof(Brush), typeof(Chart), Affects());
    private static readonly DependencyProperty HollowProperty = DependencyProperty.Register("Hollow", typeof(Brush), typeof(Chart), Affects());
    private static FrameworkPropertyMetadata Affects() => new(null, FrameworkPropertyMetadataOptions.AffectsRender);

    private double[] values = [];
    private string[] labels = [];
    private string unit = "";
    private int pointed = -1;
    /// <summary>The point in orange while the pointer is elsewhere, or -1 for the last one.</summary>
    private int marked = -1;

    internal bool Line { get; init; }
    /// <summary>The value under the pointer in words, or null when the pointer leaves.</summary>
    internal event Action<string?>? Pointed;

    public Chart()
    {
        this.Brush(InkProperty, "Ink").Brush(MutedProperty, "Muted").Brush(AccentProperty, "Orange").Brush(HollowProperty, "Surface");
        MouseMove += (_, e) => Point(values.Length == 0 ? -1 : Line
            ? (int)Math.Round(e.GetPosition(this).X / Math.Max(1, ActualWidth) * (values.Length - 1))
            : (int)(e.GetPosition(this).X / Math.Max(1, ActualWidth) * values.Length));
        MouseLeave += (_, _) => Point(-1);
    }

    internal void Set(double[] updated, string[] names, string measure, int now)
    {
        if (updated.AsSpan().SequenceEqual(values) && names.AsSpan().SequenceEqual(labels) && measure == unit && now == marked) return;
        (values, labels, unit, marked) = (updated, names, measure, now);
        InvalidateVisual();
    }

    private void Point(int index)
    {
        if (index >= values.Length) index = values.Length - 1;
        if (index == pointed) return;
        pointed = index;
        InvalidateVisual();
        Pointed?.Invoke(index < 0 ? null : (index < labels.Length ? labels[index] + " · " : "") + $"{values[index]:0.##}{unit}");
    }

    protected override void OnRender(DrawingContext drawing)
    {
        // Something to hit, so the pointer is followed over the empty parts too.
        drawing.DrawRectangle(Brushes.Transparent, null, new Rect(RenderSize));
        if (values.Length == 0) return;
        var ink = (Brush)GetValue(InkProperty);
        var accent = (Brush)GetValue(AccentProperty);
        double bottom = ActualHeight - (labels.Length > 0 ? LabelHeight : 0);
        if (Line) DrawLine(drawing, ink, accent, bottom); else DrawBars(drawing, ink, accent, bottom);
        DrawLabels(drawing);
    }

    private void DrawBars(DrawingContext drawing, Brush ink, Brush accent, double bottom)
    {
        double slot = ActualWidth / values.Length, width = Math.Min(28, slot * 0.7);
        for (int index = 0; index < values.Length; index++)
        {
            double height = Math.Max(3, bottom * Math.Clamp(values[index], 0, 100) / 100);
            drawing.DrawRoundedRectangle(index == pointed ? accent : ink, null,
                new Rect(slot * index + (slot - width) / 2, bottom - height, width, height), 3, 3);
        }
    }

    private void DrawLine(DrawingContext drawing, Brush ink, Brush accent, double bottom)
    {
        const double margin = 7;
        double least = values.Min(), span = values.Max() - least;
        Point At(int index) => new(margin + (ActualWidth - 2 * margin) * (values.Length == 1 ? 0 : index / (values.Length - 1.0)),
            margin + (bottom - 2 * margin) * (span == 0 ? 0.5 : 1 - (values[index] - least) / span));
        var path = new StreamGeometry();
        using (var line = path.Open())
        {
            line.BeginFigure(At(0), false, false);
            for (int index = 1; index < values.Length; index++)
            {
                // A flat handle at each point keeps the curve between its neighbours, so it never shows a value that is not there.
                var (from, to) = (At(index - 1), At(index));
                double middle = (from.X + to.X) / 2;
                line.BezierTo(new Point(middle, from.Y), new Point(middle, to.Y), to, true, true);
            }
        }
        drawing.DrawGeometry(null, new Pen(ink, 2) { StartLineCap = PenLineCap.Round, EndLineCap = PenLineCap.Round, LineJoin = PenLineJoin.Round }, path);
        var spot = At(pointed >= 0 ? pointed : marked < 0 ? values.Length - 1 : Math.Min(marked, values.Length - 1));
        if (pointed >= 0) drawing.DrawLine(new Pen((Brush)GetValue(MutedProperty), 1) { DashStyle = new DashStyle([2, 3], 0) }, new Point(spot.X, 0), new Point(spot.X, bottom));
        drawing.DrawEllipse(accent, new Pen((Brush)GetValue(HollowProperty), 2), spot, 5, 5);
    }

    private void DrawLabels(DrawingContext drawing)
    {
        if (labels.Length == 0) return;
        double dpi = VisualTreeHelper.GetDpi(this).PixelsPerDip;
        int last = Math.Min(labels.Length, values.Length) - 1;
        var shown = Line ? new[] { 0, last / 2, last }.Distinct() : Enumerable.Range(0, last + 1);
        foreach (int index in shown)
        {
            var text = new FormattedText(labels[index], System.Globalization.CultureInfo.CurrentCulture, FlowDirection.LeftToRight,
                new Typeface(TextElement.GetFontFamily(this), FontStyles.Normal, FontWeights.Normal, FontStretches.Normal), 11, (Brush)GetValue(MutedProperty), dpi);
            double center = Line ? ActualWidth * index / Math.Max(1, last) : ActualWidth / values.Length * (index + 0.5);
            if (!Line && text.Width > ActualWidth / values.Length) continue;
            drawing.DrawText(text, new Point(Math.Clamp(center - text.Width / 2, 0, Math.Max(0, ActualWidth - text.Width)), ActualHeight - text.Height));
        }
    }
}
