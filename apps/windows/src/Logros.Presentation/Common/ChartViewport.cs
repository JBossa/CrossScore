using Logros.Presentation.Games;
using static System.FormattableString;

namespace Logros.Presentation.Common;

public readonly record struct ChartViewport(double Start, double End)
{
    public const double DefaultMinZoom = 0.2;

    private const double Epsilon = 1e-6;
    private const double StepTolerance = 1.05;
    private const double OneSnapTolerance = 0.03;
    private static readonly double[] Steps = [0.2, 0.5, 1, 2, 4, 8, 16, 32, 64, 128, 256];

    public static ChartViewport Full => new(0.0, 1.0);

    public double Span => End - Start;
    public double Zoom => Span > 0 ? 1.0 / Span : 1.0;
    public bool IsZoomedIn => Span < 1.0 - Epsilon;
    public bool IsZoomedOut => Span > 1.0 + Epsilon;
    public bool IsZoomed => Math.Abs(Span - 1.0) > Epsilon;

    public static double MinZoomFor(int pointCount) => pointCount < 2 ? 1.0 : DefaultMinZoom;

    public static double MaxZoomFor(int pointCount, long timeSpan)
    {
        if (pointCount < 2)
            return 1.0;

        var raw = timeSpan > 0 ? (double)timeSpan : pointCount - 1;
        return Math.Clamp(raw, 2.0, Steps[^1]);
    }

    public bool CanZoomIn(double maxZoom) => maxZoom > 1.0 + Epsilon && Zoom < maxZoom - 1e-3;
    public bool CanZoomOut(double minZoom = DefaultMinZoom) => Zoom > Math.Clamp(minZoom, DefaultMinZoom, 1.0) + 1e-3;

    public ChartViewport ZoomInStep(double maxZoom, double anchorInView = 0.5, double minZoom = DefaultMinZoom)
    {
        if (!CanZoomIn(maxZoom))
            return this;

        var target = maxZoom;
        foreach (var step in Steps)
        {
            if (step > Zoom * StepTolerance)
            {
                target = Math.Min(step, maxZoom);
                break;
            }
        }
        return ZoomTo(target, maxZoom, anchorInView, minZoom);
    }

    public ChartViewport ZoomOutStep(double anchorInView = 0.5, double minZoom = DefaultMinZoom, double maxZoom = 256.0)
    {
        var lo = Math.Clamp(minZoom, DefaultMinZoom, 1.0);
        if (!CanZoomOut(lo))
            return this;

        var target = lo;
        for (var i = Steps.Length - 1; i >= 0; i--)
        {
            if (Steps[i] < Zoom / StepTolerance)
            {
                target = Math.Max(Steps[i], lo);
                break;
            }
        }
        return ZoomTo(target, maxZoom, anchorInView, lo);
    }

    public ChartViewport ZoomByFactor(double factor, double maxZoom, double anchorInView = 0.5, double minZoom = DefaultMinZoom)
    {
        var lo = Math.Clamp(minZoom, DefaultMinZoom, 1.0);
        var hi = Math.Max(1.0, maxZoom);
        if (hi <= lo + Epsilon || factor <= 0 || double.IsNaN(factor) || double.IsInfinity(factor))
            return this;

        var target = Math.Clamp(Zoom * factor, lo, hi);
        var crossingToOne =
            (Zoom > 1.0 + Epsilon && factor < 1.0 && target <= 1.0 + OneSnapTolerance && target >= 1.0 - OneSnapTolerance) ||
            (Zoom < 1.0 - Epsilon && factor > 1.0 && target >= 1.0 - OneSnapTolerance && target <= 1.0 + OneSnapTolerance);
        return crossingToOne ? Full : ZoomTo(target, hi, anchorInView, lo);
    }

    public ChartViewport ZoomTo(double targetZoom, double maxZoom, double anchorInView = 0.5, double minZoom = DefaultMinZoom)
    {
        var lo = Math.Clamp(minZoom, DefaultMinZoom, 1.0);
        var hi = Math.Max(1.0, maxZoom);
        var clampedZoom = Math.Clamp(targetZoom, lo, hi);
        if (Math.Abs(clampedZoom - 1.0) <= Epsilon)
            return Full;

        var anchor = Math.Clamp(anchorInView, 0.0, 1.0);
        var domainAnchor = Start + anchor * Span;
        var newSpan = 1.0 / clampedZoom;
        var minStart = Math.Min(0.0, 1.0 - newSpan);
        var maxStart = Math.Max(0.0, 1.0 - newSpan);
        var newStart = Math.Clamp(domainAnchor - anchor * newSpan, minStart, maxStart);
        return new ChartViewport(newStart, newStart + newSpan);
    }

    public ChartViewport PanByFraction(double deltaViewFraction)
    {
        if (!IsZoomed || double.IsNaN(deltaViewFraction) || double.IsInfinity(deltaViewFraction))
            return IsZoomed ? this : Full;

        return PanToStart(Start + deltaViewFraction * Span);
    }

    public ChartViewport PanToStart(double targetStart)
    {
        if (!IsZoomed)
            return Full;

        var minStart = Math.Min(0.0, 1.0 - Span);
        var maxStart = Math.Max(0.0, 1.0 - Span);
        var newStart = Math.Clamp(targetStart, minStart, maxStart);
        return new ChartViewport(newStart, newStart + Span);
    }

    public ChartViewport EnsureVisible(double normalizedX, double marginFraction = 0.08)
    {
        if (!IsZoomedIn)
            return this;

        var x = Math.Clamp(normalizedX, 0.0, 1.0);
        var margin = Math.Clamp(marginFraction, 0.0, 0.4) * Span;
        if (x < Start)
            return PanToStart(x - margin);
        if (x > End)
            return PanToStart(x + margin - Span);
        return this;
    }

    public string FormatZoomLabel()
    {
        if (!IsZoomed)
            return "1×";

        if (Zoom >= 1.0)
        {
            var rounded = Math.Round(Zoom);
            return Math.Abs(Zoom - rounded) < 0.05
                ? Invariant($"{(int)rounded}×")
                : $"{Format.FormatOneDecimal(Zoom)}×";
        }

        return $"{Format.FormatOneDecimal(Zoom)}×";
    }
}

public readonly record struct ChartVertex(double ViewX, double Value);

public readonly record struct VisibleChartPoint(int Index, double ViewX, int Value);

public readonly record struct ChartAxisLabels(string Start, string Mid, string End);

public sealed record ChartProjection(
    IReadOnlyList<double> NormalizedX,
    IReadOnlyList<ChartVertex> Vertices,
    IReadOnlyList<VisibleChartPoint> VisiblePoints,
    int MinY,
    int MaxY,
    double? LastPointViewX);

public static class ChartGeometry
{
    private const double Epsilon = 1e-9;
    private const long SubTwoDayWindowMs = 48L * 60 * 60 * 1000;

    public static double[] NormalizeX(IReadOnlyList<ChartPoint> points)
    {
        if (points.Count == 0)
            return [];
        if (points.Count == 1)
            return [0.5];

        var inicio = points[0].AtMs;
        var tramo = points[^1].AtMs - inicio;
        var xs = new double[points.Count];
        for (var i = 0; i < points.Count; i++)
        {
            xs[i] = tramo > 0
                ? (points[i].AtMs - inicio) / (double)tramo
                : i / (double)(points.Count - 1);
        }
        return xs;
    }

    public static ChartProjection Project(
        IReadOnlyList<ChartPoint> points,
        int fullMinY,
        int fullMaxY,
        ChartViewport viewport)
    {
        if (points.Count == 0)
            return new ChartProjection([], [], [], fullMinY, Math.Max(fullMinY + 1, fullMaxY), null);

        var xs = NormalizeX(points);
        var fullCeiling = Math.Max(fullMinY + 1, Math.Max(fullMaxY, points.Max(p => p.Cumulative)));

        if (points.Count == 1)
        {
            var single = new VisibleChartPoint(0, 0.5, points[0].Cumulative);
            return new ChartProjection(
                xs,
                [new ChartVertex(0.5, points[0].Cumulative)],
                [single],
                fullMinY,
                fullCeiling,
                0.5);
        }

        var visiblePoints = new List<VisibleChartPoint>();
        for (var i = 0; i < points.Count; i++)
        {
            if (xs[i] >= viewport.Start - Epsilon && xs[i] <= viewport.End + Epsilon)
            {
                var viewX = Math.Clamp((xs[i] - viewport.Start) / viewport.Span, 0.0, 1.0);
                visiblePoints.Add(new VisibleChartPoint(i, viewX, points[i].Cumulative));
            }
        }

        var vertices = new List<ChartVertex>(visiblePoints.Count + 2);
        var needsLeftBoundary = visiblePoints.Count == 0 || xs[visiblePoints[0].Index] > viewport.Start + Epsilon;
        if (needsLeftBoundary && viewport.Start >= xs[0] - Epsilon)
            vertices.Add(new ChartVertex(0.0, ValueAt(points, xs, viewport.Start)));

        foreach (var point in visiblePoints)
            vertices.Add(new ChartVertex(point.ViewX, point.Value));

        var needsRightBoundary = visiblePoints.Count == 0 || xs[visiblePoints[^1].Index] < viewport.End - Epsilon;
        if (needsRightBoundary && viewport.End <= xs[^1] + Epsilon)
            vertices.Add(new ChartVertex(1.0, ValueAt(points, xs, viewport.End)));

        double? lastPointViewX = xs[^1] >= viewport.Start - Epsilon && xs[^1] <= viewport.End + Epsilon
            ? Math.Clamp((xs[^1] - viewport.Start) / viewport.Span, 0.0, 1.0)
            : null;

        // El zoom amplía o acorta solo el eje horizontal del tiempo; el eje Y mantiene siempre la escala completa.
        return new ChartProjection(xs, vertices, visiblePoints, fullMinY, fullCeiling, lastPointViewX);
    }

    public static (long Start, long End) VisibleDomain(IReadOnlyList<ChartPoint> points, ChartViewport viewport)
    {
        if (points.Count == 0)
            return (0, 0);
        if (points.Count == 1)
            return (points[0].AtMs, points[0].AtMs);

        var start = points[0].AtMs;
        var span = points[^1].AtMs - start;
        if (span <= 0)
            return (start, start);

        var visStart = start + (long)Math.Round(viewport.Start * span);
        var visEnd = start + (long)Math.Round(viewport.End * span);
        return (visStart, Math.Max(visStart, visEnd));
    }

    public static bool IsSubTwoDayWindow(IReadOnlyList<ChartPoint> points, ChartViewport viewport)
    {
        if (!viewport.IsZoomed || points.Count < 2)
            return false;

        var (visStart, visEnd) = VisibleDomain(points, viewport);
        return visEnd > visStart && visEnd - visStart < SubTwoDayWindowMs;
    }

    public static ChartAxisLabels FormatTimestampAxisLabels(
        IReadOnlyList<ChartPoint> points,
        ChartViewport viewport,
        TimeZoneInfo zone,
        bool forceIncludeYear = false,
        bool showMid = true)
    {
        if (points.Count == 0)
            return new ChartAxisLabels("", "", "");
        if (points.Count == 1)
            return new ChartAxisLabels("", Format.FormatAxisDate(points[0].AtMs, zone, forceIncludeYear), "");

        var (visStart, visEnd) = VisibleDomain(points, viewport);
        var visSpan = visEnd - visStart;
        if (visSpan <= 0)
            return new ChartAxisLabels("", Format.FormatAxisDate(visStart, zone, forceIncludeYear), "");

        var visMid = visStart + visSpan / 2;
        var startLocal = Instants.ToLocal(visStart, zone);
        var endLocal = Instants.ToLocal(visEnd, zone);
        var includeYear = forceIncludeYear || startLocal.Year != endLocal.Year;

        if (viewport.IsZoomed && visSpan < SubTwoDayWindowMs)
        {
            if (DateOnly.FromDateTime(startLocal.DateTime) == DateOnly.FromDateTime(endLocal.DateTime))
            {
                var startText = $"{Format.FormatAxisDate(visStart, zone, includeYear)} {FormatShortTime(visStart, zone)}";
                var midText = showMid ? FormatShortTime(visMid, zone) : "";
                var endText = FormatShortTime(visEnd, zone);
                if (midText == endText)
                    midText = "";
                return new ChartAxisLabels(startText, midText, endText);
            }
            else
            {
                var startText = $"{Format.FormatAxisDate(visStart, zone, includeYear)} {FormatShortTime(visStart, zone)}";
                var midText = showMid ? $"{Format.FormatAxisDate(visMid, zone, includeYear)} {FormatShortTime(visMid, zone)}" : "";
                var endText = $"{Format.FormatAxisDate(visEnd, zone, includeYear)} {FormatShortTime(visEnd, zone)}";
                if (midText == startText || midText == endText)
                    midText = "";
                return new ChartAxisLabels(startText, midText, endText);
            }
        }

        var startLabel = Format.FormatAxisDate(visStart, zone, includeYear);
        var endLabel = Format.FormatAxisDate(visEnd, zone, includeYear);
        var midLabel = showMid && (points.Count >= 3 || viewport.IsZoomed)
            ? Format.FormatAxisDate(visMid, zone, includeYear)
            : "";
        if (midLabel == startLabel || midLabel == endLabel)
            midLabel = "";
        return new ChartAxisLabels(startLabel, midLabel, endLabel);
    }

    public static ChartAxisLabels FormatYearMonthAxisLabels(
        IReadOnlyList<ChartPoint> points,
        ChartViewport viewport)
    {
        if (points.Count == 0)
            return new ChartAxisLabels("", "", "");
        if (points.Count == 1)
            return new ChartAxisLabels("", FormatMonthOrdinal(points[0].AtMs), "");

        var (visStart, visEnd) = VisibleDomain(points, viewport);
        if (visStart == visEnd)
            return new ChartAxisLabels("", FormatMonthOrdinal(visStart), "");

        var startLabel = FormatMonthOrdinal(visStart);
        var endLabel = FormatMonthOrdinal(visEnd);
        var midOrd = visStart + (visEnd - visStart) / 2;
        var midLabel = viewport.IsZoomed && midOrd > visStart && midOrd < visEnd
            ? FormatMonthOrdinal(midOrd)
            : "";
        return new ChartAxisLabels(startLabel, midLabel, endLabel);
    }

    private static string FormatShortTime(long ms, TimeZoneInfo zone)
    {
        var local = Instants.ToLocal(ms, zone);
        return Invariant($"{local.Hour:D2}:{local.Minute:D2}");
    }

    private static string FormatMonthOrdinal(long ord)
    {
        var safeOrd = Math.Max(13L, ord);
        var year = (int)((safeOrd - 1) / 12);
        var month = (int)((safeOrd - 1) % 12 + 1);
        return Format.FormatYearMonthShort(year, month);
    }

    private static double ValueAt(IReadOnlyList<ChartPoint> points, double[] xs, double targetX)
    {
        if (targetX <= xs[0])
            return points[0].Cumulative;
        if (targetX >= xs[^1])
            return points[^1].Cumulative;

        for (var i = 0; i < xs.Length - 1; i++)
        {
            if (xs[i] <= targetX && targetX <= xs[i + 1])
            {
                var dx = xs[i + 1] - xs[i];
                if (dx <= 1e-12)
                    continue;
                var t = (targetX - xs[i]) / dx;
                return points[i].Cumulative + t * (points[i + 1].Cumulative - points[i].Cumulative);
            }
        }

        for (var i = 0; i < xs.Length; i++)
        {
            if (Math.Abs(xs[i] - targetX) <= 1e-12)
                return points[i].Cumulative;
        }
        return points[^1].Cumulative;
    }
}
