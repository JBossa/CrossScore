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
        await store.SetOpenAsync(DesktopWidgetKind.Backlog, true);
        await store.SavePlacementAsync(DesktopWidgetKind.Stats, new WidgetPlacement(1200, 480, AlwaysOnTop: true));
        await store.SavePlacementAsync(DesktopWidgetKind.Backlog, new WidgetPlacement(840, 20, AlwaysOnTop: false));
        await store.SetOpenAsync(DesktopWidgetKind.Activity, false);

        var reloaded = await new WidgetLayoutStore(host).LoadAsync();
        Assert.Equal([DesktopWidgetKind.Stats, DesktopWidgetKind.Backlog], reloaded.OpenWidgets);
        Assert.Equal(new WidgetPlacement(1200, 480, true), reloaded.PlacementFor(DesktopWidgetKind.Stats));
        Assert.Equal(new WidgetPlacement(840, 20, false), reloaded.PlacementFor(DesktopWidgetKind.Backlog));
    }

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
