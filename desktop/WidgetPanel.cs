using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Animation;

namespace Blank.Desktop;

/// <summary>
/// Lays cards out in columns, each one at the highest free place in order. Heights go in steps, so neighbours line up.
/// A card that changes place glides there.
/// </summary>
internal sealed class WidgetPanel : Panel
{
    internal const double Gap = 12;
    private const double Step = 48, LeastColumn = 212;
    private const int LeastSteps = 4;
    private readonly Dictionary<UIElement, Rect> places = [];

    internal static readonly DependencyProperty WideProperty = DependencyProperty.RegisterAttached("Wide", typeof(bool),
        typeof(WidgetPanel), new FrameworkPropertyMetadata(false, FrameworkPropertyMetadataOptions.AffectsParentMeasure));

    /// <summary>The card that follows the pointer. The panel leaves its place free and does not move it.</summary>
    internal UIElement? Held;
    internal int MaxColumns { get; init; } = 4;
    internal double WidestColumn { get; init; } = 304;

    private (int Count, double Width) Columns(double width)
    {
        int wanted = 0;
        foreach (UIElement child in InternalChildren) wanted += (bool)child.GetValue(WideProperty) ? 2 : 1;
        int count = Math.Clamp((int)((width + Gap) / (LeastColumn + Gap)), 1, Math.Clamp(wanted, 2, MaxColumns));
        return (count, Math.Floor((width - Gap * (count - 1)) / count));
    }

    /// <summary>More columns than cards would leave them to one side, so a few cards stay in the middle.</summary>
    private double Used(double width)
    {
        var (count, column) = Columns(width);
        return Math.Min(width, count * Math.Min(column, WidestColumn) + Gap * (count - 1));
    }

    private double Place(double width, Action<UIElement, Rect>? put)
    {
        double used = Used(width);
        var (count, column) = Columns(used);
        var bottoms = new double[count];
        foreach (UIElement child in InternalChildren)
        {
            int span = Math.Min((bool)child.GetValue(WideProperty) ? 2 : 1, count);
            double wide = span * column + (span - 1) * Gap;
            if (put is null) child.Measure(new Size(wide, double.PositiveInfinity));
            double height = Math.Max(LeastSteps, Math.Ceiling((child.DesiredSize.Height + Gap) / Step)) * Step - Gap;
            int best = 0;
            double top = double.MaxValue;
            for (int start = 0; start + span <= count; start++)
            {
                double free = bottoms.AsSpan(start, span).ToArray().Max();
                if (free < top) (best, top) = (start, free);
            }
            put?.Invoke(child, new Rect((width - used) / 2 + best * (column + Gap), top, wide, height));
            for (int index = best; index < best + span; index++) bottoms[index] = top + height + Gap;
        }
        return Math.Max(0, bottoms.Max() - Gap);
    }

    protected override Size MeasureOverride(Size available)
    {
        double width = double.IsInfinity(available.Width) ? 620 : available.Width;
        return new Size(width, Place(width, null));
    }

    protected override Size ArrangeOverride(Size size)
    {
        Place(size.Width, (child, place) =>
        {
            child.Arrange(place);
            if (places.TryGetValue(child, out var before) && child != Held && before.Location != place.Location
                && before.Width == place.Width && SystemParameters.ClientAreaAnimation) Glide(child, before.Location - place.Location);
            places[child] = place;
        });
        foreach (var gone in places.Keys.Where(child => !InternalChildren.Contains(child)).ToList()) places.Remove(gone);
        return size;
    }

    internal static void Glide(UIElement child, Vector from)
    {
        // Continues from where it is, if it was already moving.
        if (child.RenderTransform is TranslateTransform { IsFrozen: false } moving) from += new Vector(moving.X, moving.Y);
        var move = new TranslateTransform();
        child.RenderTransform = move;
        var time = TimeSpan.FromMilliseconds(260);
        move.BeginAnimation(TranslateTransform.XProperty, new DoubleAnimation(from.X, 0, time) { EasingFunction = Ui.Ease });
        move.BeginAnimation(TranslateTransform.YProperty, new DoubleAnimation(from.Y, 0, time) { EasingFunction = Ui.Ease });
    }

    /// <summary>How wide the cards are together, which is less than the panel when there are few.</summary>
    internal double CardsWidth => Used(ActualWidth);

    internal Rect PlaceOf(UIElement child) => places.GetValueOrDefault(child);

    /// <summary>The position in the order of the card at this point, or -1 between cards.</summary>
    internal int IndexAt(Point point)
    {
        for (int index = 0; index < InternalChildren.Count; index++)
            if (PlaceOf(InternalChildren[index]).Contains(point)) return index;
        return -1;
    }
}
