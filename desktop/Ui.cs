using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;

namespace Blank.Desktop;

/// <summary>A Lucide icon drawn with the color of the text around it.</summary>
internal sealed class Icon : FrameworkElement
{
    internal static readonly DependencyProperty DataProperty = DependencyProperty.Register(nameof(Data), typeof(Geometry),
        typeof(Icon), new FrameworkPropertyMetadata(null, FrameworkPropertyMetadataOptions.AffectsRender));
    internal static readonly DependencyProperty ForegroundProperty = TextElement.ForegroundProperty.AddOwner(typeof(Icon),
        new FrameworkPropertyMetadata(Brushes.Black, FrameworkPropertyMetadataOptions.AffectsRender | FrameworkPropertyMetadataOptions.Inherits));
    internal static readonly DependencyProperty FilledProperty = DependencyProperty.Register(nameof(Filled), typeof(bool),
        typeof(Icon), new FrameworkPropertyMetadata(false, FrameworkPropertyMetadataOptions.AffectsRender));

    public Geometry? Data { get => (Geometry?)GetValue(DataProperty); set => SetValue(DataProperty, value); }
    public Brush Foreground { get => (Brush)GetValue(ForegroundProperty); set => SetValue(ForegroundProperty, value); }
    public bool Filled { get => (bool)GetValue(FilledProperty); set => SetValue(FilledProperty, value); }

    public Icon()
    {
        Width = Height = 18;
        VerticalAlignment = VerticalAlignment.Center;
        IsHitTestVisible = false;
    }

    protected override void OnRender(DrawingContext drawing)
    {
        if (Data is null) return;
        drawing.PushTransform(new ScaleTransform(ActualWidth / 24, ActualHeight / 24));
        // Smaller icons get a slightly heavier line, so they weigh the same as the text beside them.
        var pen = new Pen(Foreground, 1.75 * Math.Min(1.15, 20 / Math.Max(1, ActualWidth)))
        {
            StartLineCap = PenLineCap.Round, EndLineCap = PenLineCap.Round, LineJoin = PenLineJoin.Round
        };
        drawing.DrawGeometry(Filled ? Foreground : null, pen, Data);
        drawing.Pop();
    }
}

/// <summary>A thin ring that fills clockwise, for work in progress. Negative hides it.</summary>
internal sealed class Ring : FrameworkElement
{
    internal static readonly DependencyProperty ValueProperty = DependencyProperty.Register(nameof(Value), typeof(double),
        typeof(Ring), new FrameworkPropertyMetadata(-1.0, FrameworkPropertyMetadataOptions.AffectsRender));
    internal static readonly DependencyProperty TrackProperty = DependencyProperty.Register(nameof(Track), typeof(Brush), typeof(Ring));
    internal static readonly DependencyProperty FillProperty = DependencyProperty.Register(nameof(Fill), typeof(Brush), typeof(Ring));

    internal double Thickness { get; init; } = 2;
    public double Value { get => (double)GetValue(ValueProperty); set => SetValue(ValueProperty, value); }
    public Brush? Track { get => (Brush?)GetValue(TrackProperty); set => SetValue(TrackProperty, value); }
    public Brush? Fill { get => (Brush?)GetValue(FillProperty); set => SetValue(FillProperty, value); }

    public Ring()
    {
        IsHitTestVisible = false;
        this.Brush(TrackProperty, "Line").Brush(FillProperty, "Orange");
    }

    protected override void OnRender(DrawingContext drawing)
    {
        if (Value < 0) return;
        double radius = (Math.Min(ActualWidth, ActualHeight) - Thickness) / 2;
        var center = new Point(ActualWidth / 2, ActualHeight / 2);
        drawing.DrawEllipse(null, new Pen(Track, Thickness), center, radius, radius);
        var pen = new Pen(Fill, Thickness) { StartLineCap = PenLineCap.Round, EndLineCap = PenLineCap.Round };
        if (Value >= 1) { drawing.DrawEllipse(null, pen, center, radius, radius); return; }
        if (Value == 0) return;
        double angle = Value * 2 * Math.PI;
        var arc = new StreamGeometry();
        using (var path = arc.Open())
        {
            path.BeginFigure(new Point(center.X, center.Y - radius), false, false);
            path.ArcTo(new Point(center.X + radius * Math.Sin(angle), center.Y - radius * Math.Cos(angle)),
                new Size(radius, radius), 0, Value > 0.5, SweepDirection.Clockwise, true, false);
        }
        drawing.DrawGeometry(null, pen, arc);
    }
}

internal sealed class FlatButton : Button
{
    internal static readonly DependencyProperty RadiusProperty =
        DependencyProperty.Register(nameof(Radius), typeof(CornerRadius), typeof(FlatButton));
    internal static readonly DependencyProperty PressesProperty =
        DependencyProperty.Register(nameof(Presses), typeof(bool), typeof(FlatButton), new PropertyMetadata(true));

    public CornerRadius Radius { get => (CornerRadius)GetValue(RadiusProperty); set => SetValue(RadiusProperty, value); }
    public bool Presses { get => (bool)GetValue(PressesProperty); set => SetValue(PressesProperty, value); }
}

/// <summary>Shared pieces: type, surfaces, buttons and rows. Screens should not define their own colors.</summary>
internal static class Ui
{
    internal static readonly IEasingFunction Ease = new CubicEase { EasingMode = EasingMode.EaseOut };

    internal static T Brush<T>(this T element, DependencyProperty property, string key) where T : FrameworkElement
    {
        element.SetResourceReference(property, key);
        return element;
    }

    internal static T Named<T>(this T element, string name) where T : DependencyObject
    {
        AutomationProperties.SetName(element, name);
        return element;
    }

    internal static Geometry Glyph(string name) => (Geometry)Application.Current.FindResource("icon." + name);

    internal static Icon Icon(string name, double size = 18, string? color = null)
    {
        var icon = new Icon { Data = Glyph(name), Width = size, Height = size };
        return color is null ? icon : icon.Brush(Desktop.Icon.ForegroundProperty, color);
    }

    internal static TextBlock Text(string text, double size = 14, string color = "Ink", int weight = 400) => new TextBlock
    {
        Text = text, FontSize = size, FontWeight = FontWeight.FromOpenTypeWeight(weight), VerticalAlignment = VerticalAlignment.Center
    }.Brush(TextBlock.ForegroundProperty, color);

    internal static TextBlock OneLine(this TextBlock text)
    {
        text.TextTrimming = TextTrimming.CharacterEllipsis;
        return text;
    }

    internal static TextBlock Wrapped(this TextBlock text)
    {
        text.TextWrapping = TextWrapping.Wrap;
        text.LineHeight = Math.Round(text.FontSize * 1.45);
        return text;
    }

    /// <summary>"blank." or "blank.privacy": lowercase, with the dot always in orange.</summary>
    internal static TextBlock Wordmark(double size, string suffix = "")
    {
        var text = Text("", size, weight: 600);
        var dot = new Run(".");
        dot.SetResourceReference(TextElement.ForegroundProperty, "Orange");
        text.Inlines.AddRange(new Inline[] { new Run("blank"), dot, new Run(suffix) });
        return text.Named("blank." + suffix);
    }

    internal static FlatButton IconButton(string icon, string name, Action action, double size = 36, double iconSize = 18)
    {
        var button = new FlatButton { Content = Icon(icon, iconSize), Width = size, Height = size, ToolTip = name }.Named(name);
        button.Click += (_, _) => action();
        return button;
    }

    internal static FlatButton Button(string text, Action action, bool primary = false)
    {
        var label = Text(text, 14, primary ? "Bg" : "Ink", 500);
        var button = new FlatButton { Content = label, Height = 40, MinWidth = 96, Padding = new Thickness(18, 0, 18, 0), Radius = new CornerRadius(12) }
            .Brush(Control.BackgroundProperty, primary ? "Ink" : "Surface").Named(text);
        if (primary) button.Brush(Control.ForegroundProperty, "Bg");
        button.Click += (_, _) => action();
        return button;
    }

    /// <summary>An icon, a title with an optional detail, and something at the end of the line.</summary>
    internal static FlatButton Row(UIElement lead, string title, string? detail, UIElement? trailing, Action action, double height = 56)
    {
        var button = new FlatButton
        {
            Content = RowContent(lead, title, detail, trailing), Height = height, Padding = new Thickness(14, 0, 14, 0),
            HorizontalContentAlignment = HorizontalAlignment.Stretch, Radius = new CornerRadius(12), Presses = false
        }.Named(title);
        if (detail is not null) AutomationProperties.SetHelpText(button, detail);
        button.Click += (_, _) => action();
        return button;
    }

    internal static Grid RowContent(UIElement lead, string title, string? detail, UIElement? trailing)
    {
        var grid = new Grid();
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        grid.ColumnDefinitions.Add(new ColumnDefinition());
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        var texts = new StackPanel { VerticalAlignment = VerticalAlignment.Center, Margin = new Thickness(14, 0, 14, 0) };
        texts.Children.Add(Text(title).OneLine());
        if (detail is not null)
        {
            var second = Text(detail, 12.5, "Muted").OneLine();
            second.Margin = new Thickness(0, 2, 0, 0);
            texts.Children.Add(second);
        }
        grid.Children.Add(lead);
        grid.Add(texts, column: 1);
        if (trailing is not null) grid.Add(trailing, column: 2);
        return grid;
    }

    internal static Border Card(UIElement content, double padding = 6) => new Border
    {
        Child = content, CornerRadius = new CornerRadius(16), Padding = new Thickness(padding)
    }.Brush(Border.BackgroundProperty, "Surface");

    /// <summary>A rounded field whose outline turns orange while it is being edited.</summary>
    internal static Border Field(TextBox input, double height = 44, UIElement? lead = null, UIElement? trailing = null, double radius = 12)
    {
        input.Style = (Style)Application.Current.FindResource("Input");
        var grid = new Grid();
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        grid.ColumnDefinitions.Add(new ColumnDefinition());
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        if (lead is not null) grid.Children.Add(lead);
        input.Margin = new Thickness(lead is null ? 14 : 8, 0, trailing is null ? 14 : 8, 0);
        grid.Add(input, column: 1);
        if (trailing is not null) grid.Add(trailing, column: 2);
        var field = new Border
        {
            Child = grid, Height = height, CornerRadius = new CornerRadius(radius), BorderThickness = new Thickness(1.5), Cursor = Cursors.IBeam
        }.Brush(Border.BackgroundProperty, "Surface").Brush(Border.BorderBrushProperty, "Surface");
        input.GotKeyboardFocus += (_, _) => field.Brush(Border.BorderBrushProperty, "Orange");
        input.LostKeyboardFocus += (_, _) => field.Brush(Border.BorderBrushProperty, "Surface");
        field.MouseLeftButtonDown += (_, e) => { input.Focus(); e.Handled = true; };
        return field;
    }

    /// <summary>Makes a field take several lines. It grows with its text up to a limit, and then scrolls.</summary>
    internal static T Multiline<T>(this T field, TextBox input, double least, double most) where T : Border
    {
        field.Height = double.NaN;
        input.AcceptsReturn = true;
        input.TextWrapping = TextWrapping.Wrap;
        input.VerticalScrollBarVisibility = ScrollBarVisibility.Auto;
        input.VerticalContentAlignment = VerticalAlignment.Top;
        (input.MinHeight, input.MaxHeight) = (least, most);
        input.Margin = new Thickness(input.Margin.Left, 11, input.Margin.Right, 11);
        return field;
    }

    /// <summary>Follows the text size of Windows. Set by the window, and read by everything that opens over it.</summary>
    internal static double Scale { get; set; } = 1;

    internal static T Scaled<T>(this T element) where T : FrameworkElement
    {
        element.LayoutTransform = Scale == 1 ? Transform.Identity : new ScaleTransform(Scale, Scale);
        return element;
    }

    internal static void Add(this Grid grid, UIElement child, int row = 0, int column = 0)
    {
        Grid.SetRow(child, row);
        Grid.SetColumn(child, column);
        grid.Children.Add(child);
    }

    /// <summary>Fades in while settling a few pixels. Follows the Windows setting that turns animations off.</summary>
    internal static void Appear(this UIElement element, double from = 8, int milliseconds = 200)
    {
        if (!SystemParameters.ClientAreaAnimation) return;
        var move = new TranslateTransform();
        element.RenderTransform = move;
        var time = TimeSpan.FromMilliseconds(milliseconds);
        element.BeginAnimation(UIElement.OpacityProperty, new DoubleAnimation(0, 1, time) { EasingFunction = Ease });
        move.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(from, 0, time) { EasingFunction = Ease });
    }

    /// <summary>The room left on each side of a raised surface for its shadow.</summary>
    internal const double Shadow = 24;

    /// <summary>A raised surface with a soft shadow. The shadow has its own layer, so the text stays sharp. Its size includes the shadow.</summary>
    internal static Grid Raised(UIElement content, double radius = 16)
    {
        var shadow = new Border
        {
            CornerRadius = new CornerRadius(radius),
            Effect = new System.Windows.Media.Effects.DropShadowEffect { BlurRadius = 28, ShadowDepth = 6, Direction = 270, Opacity = 0.18 }
        }.Brush(Border.BackgroundProperty, "Raised");
        var face = new Border { CornerRadius = new CornerRadius(radius), BorderThickness = new Thickness(1), Child = content }
            .Brush(Border.BackgroundProperty, "Raised").Brush(Border.BorderBrushProperty, "Line");
        return new Grid { Children = { new Grid { Margin = new Thickness(Shadow, 14, Shadow, 32), Children = { shadow, face } } } };
    }
}
