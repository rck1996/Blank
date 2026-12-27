using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;

namespace Blank.Desktop;

internal sealed record Suggestion(string Icon, string Title, string? Detail, string Text);

/// <summary>The list under an address field. Arrows move through it, Enter opens, Esc closes.</summary>
internal sealed class Suggestions
{
    private readonly TextBox input;
    private readonly FrameworkElement field;
    private readonly Func<string, List<Suggestion>> find;
    private readonly Action<string> open;
    private readonly StackPanel list = new() { Margin = new Thickness(6) };
    private readonly Popup popup;
    private List<Suggestion> shown = [];
    private int selected = -1;
    private bool quiet;

    internal Suggestions(TextBox input, FrameworkElement field, Grid host, Func<string, List<Suggestion>> find, Action<string> open)
    {
        this.input = input;
        this.field = field;
        this.find = find;
        this.open = open;
        popup = new Popup
        {
            AllowsTransparency = true, PlacementTarget = field, Placement = PlacementMode.Bottom, StaysOpen = true,
            Focusable = false, Child = Ui.Raised(list)
        };
        host.Children.Add(popup);
        input.TextChanged += (_, _) => { if (input.IsKeyboardFocused && !quiet) Update(); };
        input.LostKeyboardFocus += (_, _) => popup.IsOpen = false;
        input.PreviewKeyDown += KeyDown;
    }

    /// <summary>Changes the text without suggesting anything, because nobody typed it.</summary>
    internal void Show(string text)
    {
        quiet = true;
        input.Text = text;
        quiet = false;
    }

    private void Update()
    {
        string text = input.Text.Trim();
        shown = text.Length == 0 ? [] : find(text);
        selected = -1;
        list.Children.Clear();
        foreach (var item in shown)
        {
            var row = Ui.Row(Ui.Icon(item.Icon, 16, "Muted"), item.Title, item.Detail, null, () => { }, item.Detail is null ? 42 : 50);
            row.Focusable = false;
            // On press, because the release would come after the field loses the keyboard and closes the list.
            row.PreviewMouseLeftButtonDown += (_, e) => { e.Handled = true; Open(item.Text); };
            list.Children.Add(row);
        }
        var surface = ((FrameworkElement)popup.Child).Scaled();
        surface.Width = field.ActualWidth + 48;
        popup.HorizontalOffset = -24 * Ui.Scale;
        popup.VerticalOffset = -8 * Ui.Scale;
        bool opening = shown.Count > 0 && !popup.IsOpen;
        popup.IsOpen = shown.Count > 0;
        if (opening) popup.Child.Appear(-6, 140);
    }

    private void KeyDown(object sender, KeyEventArgs e)
    {
        switch (e.Key)
        {
            case Key.Enter:
                e.Handled = true;
                Open(selected >= 0 ? shown[selected].Text : input.Text);
                break;
            case Key.Down or Key.Up when popup.IsOpen:
                e.Handled = true;
                int step = e.Key == Key.Down ? 1 : -1;
                selected = selected < 0 && step < 0 ? shown.Count - 1 : (selected + step + shown.Count) % shown.Count;
                for (int index = 0; index < list.Children.Count; index++)
                {
                    var row = (FlatButton)list.Children[index];
                    if (index == selected) row.Brush(Control.BackgroundProperty, "Surface");
                    else row.Background = System.Windows.Media.Brushes.Transparent;
                }
                break;
            case Key.Escape when popup.IsOpen:
                e.Handled = true;
                popup.IsOpen = false;
                break;
        }
    }

    private void Open(string text)
    {
        popup.IsOpen = false;
        open(text);
    }
}
