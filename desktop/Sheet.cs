using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;

namespace Blank.Desktop;

/// <summary>A question or a small form over the window, which dims behind it. Esc or a click outside cancels.</summary>
internal sealed class Sheet : Window
{
    private readonly StackPanel body = new() { Margin = new Thickness(24) };
    private readonly StackPanel actions = new() { Orientation = Orientation.Horizontal, HorizontalAlignment = HorizontalAlignment.Right, Margin = new Thickness(0, 22, 0, 0) };
    private readonly TextBlock problem = Ui.Text("", 12.5, "Orange").Wrapped();
    private readonly FrameworkElement area;

    internal Sheet(Window owner, FrameworkElement area, string title, string? text = null)
    {
        this.area = area;
        Owner = owner;
        Title = title;
        Resources.MergedDictionaries.Add(owner.Resources);
        FontFamily = owner.FontFamily;
        WindowStyle = WindowStyle.None;
        // Over a minimized window nobody would see the sheet, and the window could not be brought back until it was answered.
        Native.Restore(owner);
        owner.Activate();
        ResizeMode = ResizeMode.NoResize;
        AllowsTransparency = true;
        Background = Brushes.Transparent;
        ShowInTaskbar = false;

        body.Children.Add(Ui.Text(title, 19, weight: 600));
        if (text is not null)
        {
            var detail = Ui.Text(text, 14, "Muted").Wrapped();
            detail.Margin = new Thickness(0, 8, 0, 0);
            body.Children.Add(detail);
        }
        problem.Margin = new Thickness(0, 10, 0, 0);
        problem.Visibility = Visibility.Collapsed;

        var shade = new Border
        {
            Background = new SolidColorBrush(Color.FromArgb(0x59, 0x1a, 0x1a, 0x18)),
            CornerRadius = new CornerRadius(owner.WindowState == WindowState.Maximized ? 0 : 8)
        };
        shade.MouseLeftButtonDown += (_, _) => Close();
        var card = Ui.Raised(body, 20).Scaled();
        card.Width = 460 + Ui.Shadow * 2;
        card.VerticalAlignment = VerticalAlignment.Center;
        card.HorizontalAlignment = HorizontalAlignment.Center;
        Content = new Grid { Children = { shade, card } };

        SourceInitialized += (_, _) => Cover();
        Loaded += (_, _) =>
        {
            Cover();
            body.Children.Add(problem);
            body.Children.Add(actions);
            if (SystemParameters.ClientAreaAnimation)
                shade.BeginAnimation(OpacityProperty, new DoubleAnimation(0, 1, TimeSpan.FromMilliseconds(140)));
            card.Appear(14, 220);
        };
        PreviewKeyDown += (_, e) =>
        {
            if (e.Key != Key.Escape) return;
            e.Handled = true;
            Close();
        };
    }

    private void Cover() => Native.Cover(this, area.PointToScreen(new Point()), area.PointToScreen(new Point(area.ActualWidth, area.ActualHeight)));

    /// <summary>A field with one entry per line, and buttons that add the suggested ones.</summary>
    internal Func<string> AddLines(string label, string value, string hint, IReadOnlyList<(string Text, string Value)> suggestions)
    {
        var input = AddField(label, value, hint, 4000);
        ((Border)body.Children[^1]).Multiline(input, 64, 200);
        if (suggestions.Count == 0) return () => input.Text;
        var choices = new WrapPanel { Margin = new Thickness(0, 10, 0, 0) };
        foreach (var (text, line) in suggestions)
        {
            var add = Ui.Button("+ " + text, () =>
            {
                if (input.Text.Split('\n').Any(entry => entry.Trim() == line)) return;
                input.Text = (input.Text.TrimEnd() + "\n" + line).TrimStart();
                input.CaretIndex = input.Text.Length;
            });
            add.MinWidth = 0;
            add.Height = 32;
            add.Padding = new Thickness(12, 0, 12, 0);
            add.Margin = new Thickness(0, 0, 6, 6);
            choices.Children.Add(add);
        }
        body.Children.Add(choices);
        return () => input.Text;
    }

    internal TextBox AddField(string label, string value, string hint, int limit)
    {
        var name = Ui.Text(label, 13, "Muted", 500);
        name.Margin = new Thickness(0, 16, 0, 6);
        var input = new TextBox { Text = value, Tag = hint, MaxLength = limit, FontSize = 14 }.Named(label);
        body.Children.Add(name);
        body.Children.Add(Ui.Field(input));
        if (body.Children.OfType<Border>().Count() == 1) Loaded += (_, _) => { input.Focus(); input.SelectAll(); };
        return input;
    }

    /// <summary>Adds a set of choices, of which one is selected. Returns how to read it.</summary>
    internal Func<string> AddChoice(string label, string[] options, string value)
    {
        var name = Ui.Text(label, 13, "Muted", 500);
        name.Margin = new Thickness(0, 16, 0, 6);
        var choices = new WrapPanel();
        string chosen = value;
        void Draw()
        {
            choices.Children.Clear();
            foreach (string option in options)
            {
                var button = Ui.Button(option, () => { chosen = option; Draw(); }, primary: option == chosen);
                button.MinWidth = 0;
                button.Height = 34;
                button.Padding = new Thickness(13, 0, 13, 0);
                button.Margin = new Thickness(0, 0, 6, 6);
                choices.Children.Add(button);
            }
        }
        Draw();
        body.Children.Add(name);
        body.Children.Add(choices);
        return () => chosen;
    }

    /// <summary>Adds a button. When <paramref name="accept"/> returns a message, the sheet shows it and stays open.</summary>
    internal Sheet Action(string label, Func<string?>? accept = null, bool primary = false)
    {
        var button = Ui.Button(label, () =>
        {
            if (accept is null) { Close(); return; }
            if (accept() is { } message)
            {
                problem.Text = message;
                problem.Visibility = Visibility.Visible;
                return;
            }
            DialogResult = true;
        }, primary);
        button.IsDefault = primary;
        button.Margin = new Thickness(actions.Children.Count == 0 ? 0 : 8, 0, 0, 0);
        actions.Children.Add(button);
        return this;
    }

    internal static bool Ask(Window owner, FrameworkElement area, string title, string text, string yes, string no = "Cancelar") =>
        new Sheet(owner, area, title, text).Action(no).Action(yes, () => null, primary: true).ShowDialog() == true;
}
