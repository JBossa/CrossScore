using System.Globalization;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Xunit;

namespace Logros.Presentation.Tests;

public class ChartViewportTests
{
    private static readonly TimeZoneInfo Utc = TimeZoneInfo.Utc;

    [Fact]
    public void MinAndMaxZoomFor_AdaptToPointCountAndDomainSpan()
    {
        Assert.Equal(1.0, ChartViewport.MinZoomFor(0));
        Assert.Equal(1.0, ChartViewport.MinZoomFor(1));
        Assert.Equal(ChartViewport.DefaultMinZoom, ChartViewport.MinZoomFor(2));

        Assert.Equal(1.0, ChartViewport.MaxZoomFor(0, 0));
        Assert.Equal(1.0, ChartViewport.MaxZoomFor(1, 0));
        Assert.Equal(2.0, ChartViewport.MaxZoomFor(2, 1));
        Assert.Equal(11.0, ChartViewport.MaxZoomFor(12, 11));
        Assert.Equal(256.0, ChartViewport.MaxZoomFor(29, 5L * 86_400_000));
        Assert.Equal(5.0, ChartViewport.MaxZoomFor(6, 0));
    }

    [Fact]
    public void ZoomSteps_AdvanceInAndOutAcrossOneCleanly()
    {
        var vp = ChartViewport.Full;
        const double maxZoom = 12.0;

        Assert.False(vp.IsZoomed);
        Assert.True(vp.CanZoomOut());
        Assert.True(vp.CanZoomIn(maxZoom));
        Assert.Equal("1×", vp.FormatZoomLabel());

        // Zoom out por debajo de 1× hasta el límite 0,2×.
        vp = vp.ZoomOutStep();
        Assert.Equal(0.5, vp.Zoom, 6);
        Assert.True(vp.IsZoomedOut);
        Assert.False(vp.IsZoomedIn);
        Assert.Equal("0,5×", vp.FormatZoomLabel());
        Assert.Equal(-0.5, vp.Start, 6);
        Assert.Equal(1.5, vp.End, 6);

        vp = vp.ZoomOutStep();
        Assert.Equal(0.2, vp.Zoom, 6);
        Assert.Equal("0,2×", vp.FormatZoomLabel());
        Assert.False(vp.CanZoomOut());

        // Vuelve a subir a 0,5× -> 1× -> 2× -> ... -> 12×.
        vp = vp.ZoomInStep(maxZoom);
        Assert.Equal(0.5, vp.Zoom, 6);

        vp = vp.ZoomInStep(maxZoom);
        Assert.Equal(ChartViewport.Full, vp);
        Assert.False(vp.IsZoomed);

        vp = vp.ZoomInStep(maxZoom);
        Assert.Equal(2.0, vp.Zoom, 6);
        Assert.True(vp.IsZoomedIn);
        Assert.Equal("2×", vp.FormatZoomLabel());
        Assert.Equal(0.25, vp.Start, 6);
        Assert.Equal(0.75, vp.End, 6);

        vp = vp.ZoomInStep(maxZoom).ZoomInStep(maxZoom).ZoomInStep(maxZoom);
        Assert.Equal(12.0, vp.Zoom, 6);
        Assert.Equal("12×", vp.FormatZoomLabel());
        Assert.False(vp.CanZoomIn(maxZoom));

        vp = vp.ZoomOutStep().ZoomOutStep().ZoomOutStep().ZoomOutStep();
        Assert.Equal(ChartViewport.Full, vp);
    }

    [Fact]
    public void ZoomTo_KeepsAnchorPointStationaryInBothDirections()
    {
        var vp = ChartViewport.Full;
        const double anchor = 0.85;
        var zoomedIn = vp.ZoomTo(4.0, 64.0, anchor);
        Assert.Equal(anchor, (0.85 - zoomedIn.Start) / zoomedIn.Span, 6);
        Assert.True(zoomedIn.Start >= 0.0 && zoomedIn.End <= 1.0);

        var zoomedOut = vp.ZoomTo(0.5, 64.0, anchor);
        Assert.Equal(anchor, (0.85 - zoomedOut.Start) / zoomedOut.Span, 6);
        Assert.True(zoomedOut.Start <= 0.0 && zoomedOut.End >= 1.0);
    }

    [Fact]
    public void ZoomByFactor_AccumulatesGentleGesturesInAndOutAndSnapsWhenCrossingOne()
    {
        var gentleIn = ChartViewport.Full.ZoomByFactor(1.015, 64.0, 0.5);
        Assert.True(gentleIn.IsZoomedIn);
        Assert.Equal(1.015, gentleIn.Zoom, 6);

        var gentleOut = ChartViewport.Full.ZoomByFactor(0.985, 64.0, 0.5);
        Assert.True(gentleOut.IsZoomedOut);
        Assert.Equal(0.985, gentleOut.Zoom, 6);

        // Volver hacia 1× desde arriba o desde abajo encaja limpiamente en Full.
        var snappedFromAbove = ChartViewport.Full.ZoomByFactor(1.5, 64.0, 0.5).ZoomByFactor(1.0 / 1.49, 64.0, 0.5);
        Assert.Equal(ChartViewport.Full, snappedFromAbove);

        var snappedFromBelow = ChartViewport.Full.ZoomByFactor(0.5, 64.0, 0.5).ZoomByFactor(1.98, 64.0, 0.5);
        Assert.Equal(ChartViewport.Full, snappedFromBelow);
    }

    [Fact]
    public void PanAndEnsureVisible_ClampToDomainAndFollowSelection()
    {
        var vp = ChartViewport.Full.ZoomTo(4.0, 64.0, 0.5); // [0.375, 0.625]
        var left = vp.PanByFraction(-10.0);
        Assert.Equal(0.0, left.Start, 6);
        Assert.Equal(0.25, left.End, 6);

        var right = left.PanByFraction(10.0);
        Assert.Equal(0.75, right.Start, 6);
        Assert.Equal(1.0, right.End, 6);

        Assert.Equal(right, right.EnsureVisible(0.9));
        var followed = right.EnsureVisible(0.2);
        Assert.True(followed.Start <= 0.2 && followed.End >= 0.2);

        // En zoom out (0,5×), el desplazamiento mantiene siempre los datos [0, 1] dentro de la vista.
        var zoomedOut = ChartViewport.Full.ZoomTo(0.5, 64.0, 0.5);
        var pannedOutLeft = zoomedOut.PanByFraction(-10.0);
        Assert.Equal(-1.0, pannedOutLeft.Start, 6);
        Assert.Equal(1.0, pannedOutLeft.End, 6);
        var pannedOutRight = zoomedOut.PanByFraction(10.0);
        Assert.Equal(0.0, pannedOutRight.Start, 6);
        Assert.Equal(2.0, pannedOutRight.End, 6);
    }

    [Fact]
    public void Project_ZoomedOutCompressesCurveHorizontallyWithoutFakeBoundaries()
    {
        var t0 = Instante("2026-12-08T00:00:00Z");
        var day = 86_400_000L;
        ChartPoint[] points =
        [
            new(t0, 1),
            new(t0 + 2 * day, 4),
            new(t0 + 5 * day, 29),
        ];

        var proj = ChartGeometry.Project(points, 0, 29, new ChartViewport(-0.5, 1.5));
        Assert.Equal(0, proj.MinY);
        Assert.Equal(29, proj.MaxY);
        Assert.Equal(3, proj.Vertices.Count);
        Assert.Equal(3, proj.VisiblePoints.Count);
        Assert.Equal(0.25, proj.Vertices[0].ViewX, 6);
        Assert.Equal(0.75, proj.Vertices[^1].ViewX, 6);
        Assert.Equal(0.75, proj.LastPointViewX!.Value, 6);

        var labels = ChartGeometry.FormatTimestampAxisLabels(points, new ChartViewport(-0.5, 1.5), Utc);
        Assert.Equal("5 dic", labels.Start);
        Assert.Equal("10 dic", labels.Mid);
        Assert.Equal("15 dic", labels.End);
    }

    [Fact]
    public void Project_ZoomedIntoGapInterpolatesBothBoundariesAndKeepsFullYAxis()
    {
        var t0 = Instante("2026-12-08T00:00:00Z");
        var day = 86_400_000L;
        ChartPoint[] points =
        [
            new(t0, 0),
            new(t0 + 10 * day, 100),
        ];

        var proj = ChartGeometry.Project(points, 0, 100, new ChartViewport(0.2, 0.4));
        Assert.Empty(proj.VisiblePoints);
        Assert.Null(proj.LastPointViewX);
        Assert.Equal(2, proj.Vertices.Count);
        Assert.Equal(0.0, proj.Vertices[0].ViewX, 6);
        Assert.Equal(20.0, proj.Vertices[0].Value, 6);
        Assert.Equal(1.0, proj.Vertices[1].ViewX, 6);
        Assert.Equal(40.0, proj.Vertices[1].Value, 6);
        Assert.Equal(0, proj.MinY);
        Assert.Equal(100, proj.MaxY);
    }

    [Fact]
    public void Project_ZoomedRightBurstKeepsFullYAxisAndEndMarker()
    {
        var t0 = Instante("2026-12-08T00:00:00Z");
        var day = 86_400_000L;
        ChartPoint[] points =
        [
            new(t0, 1),
            new(t0 + 4 * day, 10),
            new(t0 + 5 * day, 29),
        ];

        var proj = ChartGeometry.Project(points, 0, 29, new ChartViewport(0.8, 1.0));
        Assert.Equal(0, proj.MinY);
        Assert.Equal(29, proj.MaxY);
        Assert.Equal(1.0, proj.LastPointViewX!.Value, 6);
        Assert.Equal(2, proj.VisiblePoints.Count);
    }

    [Fact]
    public void FormatTimestampAxisLabels_AddsTimeOfDayWhenZoomedUnderTwoDays()
    {
        var t0 = Instante("2026-12-08T00:00:00Z");
        var day = 86_400_000L;
        ChartPoint[] points =
        [
            new(t0, 1),
            new(t0 + 2 * day, 3),
            new(t0 + 5 * day, 29),
        ];

        var full = ChartGeometry.FormatTimestampAxisLabels(points, ChartViewport.Full, Utc);
        Assert.Equal("8 dic", full.Start);
        Assert.Equal("10 dic", full.Mid);
        Assert.Equal("13 dic", full.End);
        Assert.False(ChartGeometry.IsSubTwoDayWindow(points, ChartViewport.Full));

        var sameDayVp = new ChartViewport(0.85, 0.95);
        Assert.True(ChartGeometry.IsSubTwoDayWindow(points, sameDayVp));
        var sameDay = ChartGeometry.FormatTimestampAxisLabels(points, sameDayVp, Utc);
        Assert.Equal("12 dic 6:00 a. m.", sameDay.Start);
        Assert.Equal("12:00 p. m.", sameDay.Mid);
        Assert.Equal("6:00 p. m.", sameDay.End);
    }

    [Fact]
    public void FormatYearMonthAxisLabels_UpdatesRangeOnZoomInAndZoomOut()
    {
        ChartPoint[] points =
        [
            new(2025 * 12L + 1, 10),
            new(2025 * 12L + 7, 40),
            new(2026 * 12L + 1, 90),
        ];

        var full = ChartGeometry.FormatYearMonthAxisLabels(points, ChartViewport.Full);
        Assert.Equal("ene 25", full.Start);
        Assert.Equal("", full.Mid);
        Assert.Equal("ene 26", full.End);

        var rightHalf = ChartGeometry.FormatYearMonthAxisLabels(points, new ChartViewport(0.5, 1.0));
        Assert.Equal("jul 25", rightHalf.Start);
        Assert.Equal("oct 25", rightHalf.Mid);
        Assert.Equal("ene 26", rightHalf.End);

        var zoomedOut = ChartGeometry.FormatYearMonthAxisLabels(points, new ChartViewport(-0.5, 1.5));
        Assert.Equal("jul 24", zoomedOut.Start);
        Assert.Equal("jul 25", zoomedOut.Mid);
        Assert.Equal("jul 26", zoomedOut.End);
    }

    [Fact]
    public void MaxZoomForTimestamps_AllowsMinuteResolutionAcrossMultiYearSpans()
    {
        Assert.Equal(1.0, ChartViewport.MaxZoomForTimestamps(1, 0));
        var twoYearsMs = 730L * 86_400_000;
        var maxZoom = ChartViewport.MaxZoomForTimestamps(500, twoYearsMs);
        Assert.Equal(ChartViewport.MaxTimestampZoom, maxZoom);

        // Los pasos dinámicos escalan en potencias de 2 más allá de 256× y formatean miles.
        var vp = ChartViewport.Full.ZoomTo(256.0, maxZoom, 0.5);
        Assert.Equal("256×", vp.FormatZoomLabel());
        vp = vp.ZoomInStep(maxZoom);
        Assert.Equal(512.0, vp.Zoom, 6);
        vp = vp.ZoomInStep(maxZoom);
        Assert.Equal(1024.0, vp.Zoom, 6);
        Assert.Equal("1.024×", vp.FormatZoomLabel());
        Assert.Equal(512.0, vp.ZoomOutStep().Zoom, 6);
    }

    [Fact]
    public void FormatTimestampAxisLabels_ShowsHoursAt1xForShortSpansAndSecondsUnderFiveMinutes()
    {
        var t0 = Instante("2026-12-08T10:00:00Z");
        ChartPoint[] sameDay = [new(t0, 1), new(t0 + 6 * 3_600_000L, 5)];
        Assert.True(ChartGeometry.IsSubTwoDayWindow(sameDay, ChartViewport.Full));
        var labels = ChartGeometry.FormatTimestampAxisLabels(sameDay, ChartViewport.Full, Utc);
        Assert.Equal("8 dic 10:00 a. m.", labels.Start);
        Assert.Equal("1:00 p. m.", labels.Mid);
        Assert.Equal("4:00 p. m.", labels.End);

        ChartPoint[] subFiveMin = [new(t0, 1), new(t0 + 120_000L, 4)];
        var secLabels = ChartGeometry.FormatTimestampAxisLabels(subFiveMin, ChartViewport.Full, Utc);
        Assert.Equal("8 dic 10:00:00 a. m.", secLabels.Start);
        Assert.Equal("10:01:00 a. m.", secLabels.Mid);
        Assert.Equal("10:02:00 a. m.", secLabels.End);

        ChartPoint[] single = [new(t0 + 900_000L, 1)];
        var singleLabels = ChartGeometry.FormatTimestampAxisLabels(single, ChartViewport.Full, Utc);
        Assert.Equal("", singleLabels.Start);
        Assert.Equal("8 dic 10:15 a. m.", singleLabels.Mid);
        Assert.Equal("", singleLabels.End);
    }

    [Fact]
    public void Project_DownsamplesLargeSeriesAndNearestPointIndexFindsClosest()
    {
        var t0 = Instante("2026-01-01T00:00:00Z");
        var points = Enumerable.Range(0, 2000)
            .Select(i => new ChartPoint(t0 + i * 3_600_000L, i + 1))
            .ToArray();

        var proj = ChartGeometry.Project(points, 0, 2000, ChartViewport.Full);
        Assert.Equal(2000, proj.NormalizedX.Count);
        Assert.True(proj.Vertices.Count <= 510);
        Assert.Equal(0.0, proj.Vertices[0].ViewX, 6);
        Assert.Equal(1.0, proj.Vertices[^1].ViewX, 6);
        Assert.Equal(1.0, proj.Vertices[0].Value, 6);
        Assert.Equal(2000.0, proj.Vertices[^1].Value, 6);

        Assert.Equal(0, ChartGeometry.NearestPointIndex(proj.NormalizedX, ChartViewport.Full, 0.0));
        Assert.Equal(1999, ChartGeometry.NearestPointIndex(proj.NormalizedX, ChartViewport.Full, 1.0));
        var mid = ChartGeometry.NearestPointIndex(proj.NormalizedX, ChartViewport.Full, 0.5);
        Assert.NotNull(mid);
        Assert.InRange(mid.Value, 999, 1000);
    }

    private static long Instante(string iso) =>
        DateTimeOffset.Parse(iso, CultureInfo.InvariantCulture).ToUnixTimeMilliseconds();
}
