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
    Showcase,
    Backlog,
}

public static class DesktopWidgetKinds
{
    public static readonly DesktopWidgetKind[] All =
    [
        DesktopWidgetKind.Activity,
        DesktopWidgetKind.Stats,
        DesktopWidgetKind.Showcase,
        DesktopWidgetKind.Backlog,
    ];

    public static string Title(DesktopWidgetKind kind) => kind switch
    {
        DesktopWidgetKind.Activity => "Actividad reciente",
        DesktopWidgetKind.Stats => "Estadísticas generales",
        DesktopWidgetKind.Showcase => "Vitrina",
        DesktopWidgetKind.Backlog => "Mi backlog",
        _ => throw new ArgumentOutOfRangeException(nameof(kind)),
    };

    public static string ShortTitle(DesktopWidgetKind kind) => kind switch
    {
        DesktopWidgetKind.Activity => "Actividad",
        DesktopWidgetKind.Stats => "Estadísticas",
        DesktopWidgetKind.Showcase => "Vitrina",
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

    public static (int X, int Y, int Width, int Height) DefaultBounds(DesktopWidgetKind kind,
        int areaWidth, int areaHeight, uint dpi)
    {
        int Px(int value) => (int)Math.Round(value * dpi / 96d);
        const int activityWidth = 324, activityHeight = 380, backlogWidth = 312;
        const int statsWidth = 430, statsHeight = 258;
        const int showcaseWidth = 430, showcaseHeight = 258;
        var (width, height) = kind switch
        {
            DesktopWidgetKind.Stats => (statsWidth, statsHeight),
            DesktopWidgetKind.Showcase => (showcaseWidth, showcaseHeight),
            DesktopWidgetKind.Backlog => (backlogWidth, 344),
            _ => (activityWidth, activityHeight),
        };
        var margin = Px(16);
        var gap = Px(12);
        width = Math.Min(Px(width), Math.Max(1, areaWidth - 2 * margin));
        height = Math.Min(Px(height), Math.Max(1, areaHeight - 2 * margin));
        var x = areaWidth - margin - width;
        var y = margin;
        if (kind == DesktopWidgetKind.Backlog)
            x -= Px(activityWidth) + gap;
        if (kind == DesktopWidgetKind.Stats)
        {
            // Debajo de Actividad cuando cabe, a la izquierda del backlog en pantallas bajas.
            if (areaHeight >= Px(activityHeight) + gap + height + 2 * margin)
                y += Px(activityHeight) + gap;
            else
            {
                // Ajusta el anillo y los perfiles juntos cuando hay que alinear los tres widgets.
                var right = areaWidth - margin - Px(activityWidth) - Px(backlogWidth) - 2 * gap;
                width = Math.Min(width, Math.Max(Px(activityWidth), right - margin));
                height = Math.Min(height, (int)Math.Round(width * (double)statsHeight / statsWidth));
                x = right - width;
            }
        }
        if (kind == DesktopWidgetKind.Showcase)
        {
            var stats = DefaultBounds(DesktopWidgetKind.Stats, areaWidth, areaHeight, dpi);
            if (stats.Y > margin)
            {
                // Estadísticas va debajo de Actividad: la Vitrina se coloca a su izquierda, debajo del backlog.
                y = stats.Y;
                var right = stats.X - gap;
                if (right - width >= margin)
                {
                    x = right - width;
                }
                else
                {
                    width = Math.Min(width, Math.Max(Px(activityWidth), right - margin));
                    height = Math.Min(height, (int)Math.Round(width * (double)showcaseHeight / showcaseWidth));
                    x = right - width;
                }
            }
            else
            {
                // Estadísticas va a la izquierda del backlog: la Vitrina se coloca debajo de Estadísticas.
                var right = stats.X + stats.Width;
                if (right - width < margin)
                {
                    width = Math.Min(width, Math.Max(Px(activityWidth), right - margin));
                    height = Math.Min(height, (int)Math.Round(width * (double)showcaseHeight / showcaseWidth));
                }
                x = right - width;
                y = stats.Y + stats.Height + gap;
                if (y + height > areaHeight - margin)
                    y = Math.Max(margin, areaHeight - margin - height);
            }
        }
        return (Math.Max(0, x), y, width, height);
    }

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
