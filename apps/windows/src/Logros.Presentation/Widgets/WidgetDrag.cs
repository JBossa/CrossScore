namespace Logros.Presentation.Widgets;

public sealed class WidgetDrag(uint pointerId, (int X, int Y) window, (int X, int Y) start, int thresholdX, int thresholdY)
{
    private (int X, int Y)? _last;

    public uint PointerId { get; } = pointerId;
    public bool HasMoved => _last.HasValue;

    public (int X, int Y)? MoveTo((int X, int Y) pointer)
    {
        if (pointer == _last)
            return null;

        var dx = pointer.X - start.X;
        var dy = pointer.Y - start.Y;
        if (!HasMoved && Math.Abs(dx) < thresholdX && Math.Abs(dy) < thresholdY)
            return null;

        _last = pointer;
        return (window.X + dx, window.Y + dy);
    }
}
