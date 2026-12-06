using System.Text.Json;
using System.Text.Json.Serialization;
using Logros.Core.Ffi;
using Logros.Core.Hosting;

namespace Logros.Presentation.Widgets;

[JsonConverter(typeof(JsonStringEnumConverter<DesktopWidgetKind>))]
public enum DesktopWidgetKind
{
    Activity,
    Stats,
    Backlog,
}

public static class DesktopWidgetKinds
{
    public static readonly DesktopWidgetKind[] All =
    [
        DesktopWidgetKind.Activity,
        DesktopWidgetKind.Stats,
        DesktopWidgetKind.Backlog,
    ];

    public static string Title(DesktopWidgetKind kind) => kind switch
    {
        DesktopWidgetKind.Activity => "Actividad reciente",
        DesktopWidgetKind.Stats => "Estadísticas generales",
        DesktopWidgetKind.Backlog => "Mi backlog",
        _ => throw new ArgumentOutOfRangeException(nameof(kind)),
    };

    public static string ShortTitle(DesktopWidgetKind kind) => kind switch
    {
        DesktopWidgetKind.Activity => "Actividad",
        DesktopWidgetKind.Stats => "Estadísticas",
        DesktopWidgetKind.Backlog => "Backlog",
        _ => throw new ArgumentOutOfRangeException(nameof(kind)),
    };
}

public sealed record WidgetPlacement(int? X, int? Y, bool AlwaysOnTop = false);

public sealed record DesktopWidgetsState(
    DesktopWidgetKind[] OpenWidgets,
    Dictionary<DesktopWidgetKind, WidgetPlacement> Placements)
{
    public static DesktopWidgetsState Default() => new([DesktopWidgetKind.Activity], []);

    public WidgetPlacement PlacementFor(DesktopWidgetKind kind) =>
        Placements.TryGetValue(kind, out var placement) ? placement : new WidgetPlacement(null, null, false);
}

public sealed class WidgetLayoutStore(CoreHost host)
{
    private const string SettingKey = "windows.widgets.v1";
    private readonly SemaphoreSlim _writes = new(1);

    public Task<DesktopWidgetsState> LoadAsync() => host.ReadAsync(Read);

    public Task SetOpenAsync(DesktopWidgetKind kind, bool open) => ChangeAsync(state =>
    {
        var list = state.OpenWidgets.Distinct().ToList();
        if (open)
        {
            if (!list.Contains(kind))
                list.Add(kind);
        }
        else
        {
            list.Remove(kind);
        }
        return state with { OpenWidgets = [.. list] };
    });

    public Task SavePlacementAsync(DesktopWidgetKind kind, WidgetPlacement placement) => ChangeAsync(state =>
    {
        var placements = new Dictionary<DesktopWidgetKind, WidgetPlacement>(state.Placements)
        {
            [kind] = placement,
        };
        return state with { Placements = placements };
    });

    public static (int X, int Y) ClampToArea(int x, int y, int width, int height,
        int areaX, int areaY, int areaWidth, int areaHeight)
    {
        var maxX = areaX + Math.Max(0, areaWidth - width);
        var maxY = areaY + Math.Max(0, areaHeight - height);
        return (Math.Clamp(x, areaX, maxX), Math.Clamp(y, areaY, maxY));
    }

    private async Task ChangeAsync(Func<DesktopWidgetsState, DesktopWidgetsState> update)
    {
        await _writes.WaitAsync().ConfigureAwait(false);
        try
        {
            await host.WriteAsync(core =>
            {
                var updated = update(Read(core));
                core.PutSetting(SettingKey, JsonSerializer.Serialize(updated));
            }).ConfigureAwait(false);
        }
        finally
        {
            _writes.Release();
        }
    }

    private static DesktopWidgetsState Read(LogrosCore core)
    {
        if (core.Setting(SettingKey) is not { } value)
            return DesktopWidgetsState.Default();

        try
        {
            var stored = JsonSerializer.Deserialize<StoredState>(value);
            if (stored is null)
                return DesktopWidgetsState.Default();

            var open = (stored.OpenWidgets ?? []).Where(Enum.IsDefined).Distinct().ToArray();
            var placements = new Dictionary<DesktopWidgetKind, WidgetPlacement>();
            if (stored.Placements is not null)
            {
                foreach (var (kind, placement) in stored.Placements)
                {
                    if (Enum.IsDefined(kind) && placement is not null)
                        placements[kind] = placement;
                }
            }
            return new DesktopWidgetsState(open, placements);
        }
        catch (JsonException)
        {
            return DesktopWidgetsState.Default();
        }
    }

    private sealed record StoredState(
        DesktopWidgetKind[]? OpenWidgets,
        Dictionary<DesktopWidgetKind, WidgetPlacement>? Placements);
}
