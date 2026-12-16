using Logros.Core.Hosting;
using Logros.Presentation.Widgets;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class WidgetLayoutStoreTests
{
    [Fact]
    public async Task DefaultsToActivityWidgetWhenUnconfigured()
    {
        using var host = TestCores.OpenTemp();
        var state = await new WidgetLayoutStore(host).LoadAsync();

        Assert.Equal([DesktopWidgetKind.Activity], state.OpenWidgets);
        Assert.Equal(new WidgetPlacement(null, null, false), state.PlacementFor(DesktopWidgetKind.Activity));
    }

    [Fact]
    public async Task PersistsMultipleOpenWidgetsAndIndependentPlacements()
    {
        using var host = TestCores.OpenTemp();
        var store = new WidgetLayoutStore(host);

        await store.SetOpenAsync(DesktopWidgetKind.Activity, true);
        await store.SetOpenAsync(DesktopWidgetKind.Stats, true);
        await store.SetOpenAsync(DesktopWidgetKind.Showcase, true);
        await store.SetOpenAsync(DesktopWidgetKind.Backlog, true);
        await store.SavePlacementAsync(DesktopWidgetKind.Stats, new WidgetPlacement(1200, 480, AlwaysOnTop: true));
        await store.SavePlacementAsync(DesktopWidgetKind.Showcase, new WidgetPlacement(760, 480, AlwaysOnTop: true));
        await store.SavePlacementAsync(DesktopWidgetKind.Backlog, new WidgetPlacement(840, 20, AlwaysOnTop: false));
        await store.SetOpenAsync(DesktopWidgetKind.Activity, false);

        var reloaded = await new WidgetLayoutStore(host).LoadAsync();
        Assert.Equal([DesktopWidgetKind.Stats, DesktopWidgetKind.Showcase, DesktopWidgetKind.Backlog], reloaded.OpenWidgets);
        Assert.Equal(new WidgetPlacement(1200, 480, true), reloaded.PlacementFor(DesktopWidgetKind.Stats));
        Assert.Equal(new WidgetPlacement(760, 480, true), reloaded.PlacementFor(DesktopWidgetKind.Showcase));
        Assert.Equal(new WidgetPlacement(840, 20, false), reloaded.PlacementFor(DesktopWidgetKind.Backlog));
    }

    [Theory]
    [InlineData(1920, 1040, 96, true)]
    [InlineData(1920, 1040, 144, true)]
    [InlineData(1366, 728, 120, false)]
    [InlineData(2560, 1280, 192, false)]
    public void PlacesStatsBelowActivityOrLeftOfBacklog(int width, int height, int dpi, bool stacked)
    {
        var activity = WidgetLayoutStore.DefaultBounds(DesktopWidgetKind.Activity, width, height, (uint)dpi);
        var stats = WidgetLayoutStore.DefaultBounds(DesktopWidgetKind.Stats, width, height, (uint)dpi);
        var backlog = WidgetLayoutStore.DefaultBounds(DesktopWidgetKind.Backlog, width, height, (uint)dpi);
        Assert.True(backlog.X + backlog.Width < activity.X);
        Assert.InRange(stats.X, 0, width - stats.Width);
        Assert.InRange(stats.Y, 0, height - stats.Height);
        if (stacked)
        {
            Assert.True(stats.Y > activity.Y + activity.Height);
            Assert.Equal(activity.X + activity.Width, stats.X + stats.Width);
        }
        else
        {
            Assert.True(stats.X + stats.Width < backlog.X);
        }
    }

    [Fact]
    public void StatsUsesTheLargerLayoutAndScalesToFitBesideBacklog()
    {
        var full = WidgetLayoutStore.DefaultBounds(DesktopWidgetKind.Stats, 1920, 1040, 96);
        Assert.Equal((430, 258), (full.Width, full.Height));

        var compact = WidgetLayoutStore.DefaultBounds(DesktopWidgetKind.Stats, 1366, 728, 120);
        var backlog = WidgetLayoutStore.DefaultBounds(DesktopWidgetKind.Backlog, 1366, 728, 120);
        Assert.Equal(20, compact.X);
        Assert.Equal(15, backlog.X - (compact.X + compact.Width));
        Assert.Equal(Math.Round(compact.Width * 258d / 430), compact.Height);
    }

    [Theory]
    [InlineData(1920, 1040, 96, true)]
    [InlineData(1920, 1040, 144, true)]
    [InlineData(1366, 728, 120, false)]
    [InlineData(2560, 1280, 192, false)]
    public void PlacesShowcaseWithoutOverlappingOtherWidgets(int width, int height, int dpi, bool stacked)
    {
        var activity = WidgetLayoutStore.DefaultBounds(DesktopWidgetKind.Activity, width, height, (uint)dpi);
        var stats = WidgetLayoutStore.DefaultBounds(DesktopWidgetKind.Stats, width, height, (uint)dpi);
        var showcase = WidgetLayoutStore.DefaultBounds(DesktopWidgetKind.Showcase, width, height, (uint)dpi);
        var backlog = WidgetLayoutStore.DefaultBounds(DesktopWidgetKind.Backlog, width, height, (uint)dpi);

        Assert.InRange(showcase.X, 0, width - showcase.Width);
        Assert.InRange(showcase.Y, 0, height - showcase.Height);
        Assert.False(Overlaps(showcase, activity));
        Assert.False(Overlaps(showcase, stats));
        Assert.False(Overlaps(showcase, backlog));
        if (stacked)
            Assert.True(showcase.X + showcase.Width < stats.X);
        else
            Assert.True(showcase.Y > stats.Y + stats.Height);
    }

    private static bool Overlaps((int X, int Y, int Width, int Height) a, (int X, int Y, int Width, int Height) b) =>
        a.X < b.X + b.Width && a.X + a.Width > b.X && a.Y < b.Y + b.Height && a.Y + a.Height > b.Y;

    [Fact]
    public void ClampsSavedCoordinatesInsideDisplayWorkArea()
    {
        Assert.Equal((1596, 694), WidgetLayoutStore.ClampToArea(2500, 1200, 324, 386, 0, 0, 1920, 1080));
        Assert.Equal((0, 0), WidgetLayoutStore.ClampToArea(-400, -100, 324, 386, 0, 0, 1920, 1080));
        Assert.Equal((400, 200), WidgetLayoutStore.ClampToArea(400, 200, 324, 386, 0, 0, 1920, 1080));
    }

    [Fact]
    public async Task RecoversGracefullyFromCorruptSavedLayout()
    {
        using var host = TestCores.OpenTemp();
        await host.WriteAsync(core => core.PutSetting("windows.widgets.v1", "{not-json"));

        var state = await new WidgetLayoutStore(host).LoadAsync();
        Assert.Equal([DesktopWidgetKind.Activity], state.OpenWidgets);
    }
}
