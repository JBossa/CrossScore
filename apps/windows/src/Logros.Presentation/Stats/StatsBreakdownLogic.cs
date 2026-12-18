using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using static System.FormattableString;

namespace Logros.Presentation.Stats;

public abstract record StatsBreakdownQuery
{
    public sealed record ByCompletionBucket(CompletionBucket Bucket) : StatsBreakdownQuery;
    public sealed record ByRank(Rank Rank) : StatsBreakdownQuery;
    public sealed record ByGameCategory(string CategoryKey, bool IsGlobal) : StatsBreakdownQuery;
    public sealed record ByRarity(Rarity Rarity) : StatsBreakdownQuery;
    public sealed record ByPlatformUnlocks(Platform Platform) : StatsBreakdownQuery;
    public sealed record ByMonth(YearMonth Month, int CompletionsInMonth = 0) : StatsBreakdownQuery;
    public sealed record ByHour(uint Hour) : StatsBreakdownQuery;
    public sealed record ByDayPeriod(DayPeriod Period) : StatsBreakdownQuery;
}

public sealed record StatsBreakdownGameItem(
    GameKey Key,
    string Title,
    string? CoverUrl,
    Platform Platform,
    string? SubPlatform,
    int Earned,
    int Total,
    double Percent,
    Rank? Rank);

public sealed record StatsBreakdownUnlockItem(
    AchievementDetailSource Source,
    Platform Platform,
    double? RarityPercent,
    Rarity? RarityCategory,
    long UnlockedAtMs,
    bool IsHardcore);

public sealed record StatsBreakdownResult(
    string Title,
    string Subtitle,
    string CountSummary,
    string SearchPlaceholder,
    string EmptyMessage,
    int TotalCount,
    int TruncatedCount,
    IReadOnlyList<StatsBreakdownGameItem> Games,
    IReadOnlyList<StatsBreakdownUnlockItem> Unlocks)
{
    public bool IsGames => Games.Count > 0 || (Unlocks.Count == 0 && SearchPlaceholder.Contains("juego", StringComparison.OrdinalIgnoreCase) && !SearchPlaceholder.Contains("logro", StringComparison.OrdinalIgnoreCase));
}

public static class StatsBreakdownLogic
{
    public const int DefaultUnlockDisplayLimit = 200;
    private const string OtraCategoría = "Otras";

    public static StatsBreakdownResult Build(
        StatsBreakdownQuery query,
        StatsSnapshot snapshot,
        TimeZoneInfo zone,
        int unlockLimit = DefaultUnlockDisplayLimit) => query switch
    {
        StatsBreakdownQuery.ByCompletionBucket q => BuildCompletionBucket(q.Bucket, snapshot.Games),
        StatsBreakdownQuery.ByRank q => BuildRank(q.Rank, snapshot.Games),
        StatsBreakdownQuery.ByGameCategory q => BuildGameCategory(q.CategoryKey, q.IsGlobal, snapshot.Games),
        StatsBreakdownQuery.ByRarity q => BuildRarity(q.Rarity, snapshot.Unlocks, unlockLimit),
        StatsBreakdownQuery.ByPlatformUnlocks q => BuildPlatformUnlocks(q.Platform, snapshot.Unlocks, unlockLimit),
        StatsBreakdownQuery.ByMonth q => BuildMonth(q.Month, q.CompletionsInMonth, snapshot.Unlocks, zone, unlockLimit),
        StatsBreakdownQuery.ByHour q => BuildHour(q.Hour, snapshot.Unlocks, zone, unlockLimit),
        StatsBreakdownQuery.ByDayPeriod q => BuildDayPeriod(q.Period, snapshot.Unlocks, zone, unlockLimit),
        _ => throw new ArgumentOutOfRangeException(nameof(query)),
    };

    public static IReadOnlyList<StatsBreakdownGameItem> FilterGames(
        IReadOnlyList<StatsBreakdownGameItem> items, string? search)
    {
        if (string.IsNullOrWhiteSpace(search))
            return items;

        var q = search.Trim();
        return items.Where(g =>
            g.Title.Contains(q, StringComparison.OrdinalIgnoreCase) ||
            (g.SubPlatform?.Contains(q, StringComparison.OrdinalIgnoreCase) == true) ||
            StatsLogic.PlatformDisplayName(g.Platform).Contains(q, StringComparison.OrdinalIgnoreCase))
            .ToArray();
    }

    public static IReadOnlyList<StatsBreakdownUnlockItem> FilterUnlocks(
        IReadOnlyList<StatsBreakdownUnlockItem> items, string? search)
    {
        if (string.IsNullOrWhiteSpace(search))
            return items;

        var q = search.Trim();
        return items.Where(u =>
            u.Source.Nombre.Contains(q, StringComparison.OrdinalIgnoreCase) ||
            u.Source.Juego.Contains(q, StringComparison.OrdinalIgnoreCase) ||
            StatsLogic.PlatformDisplayName(u.Platform).Contains(q, StringComparison.OrdinalIgnoreCase))
            .ToArray();
    }

    public static CompletionBucket ClassifyCompletionBucket(double percent) => percent switch
    {
        <= 0.0 => CompletionBucket.Zero,
        < 25.0 => CompletionBucket.Low,
        < 50.0 => CompletionBucket.MidLow,
        < 75.0 => CompletionBucket.MidHigh,
        < 100.0 => CompletionBucket.NearFull,
        _ => CompletionBucket.Complete,
    };

    public static DayPeriod ClassifyDayPeriod(int localHour) => localHour switch
    {
        >= 0 and <= 5 => DayPeriod.EarlyMorning,
        >= 6 and <= 11 => DayPeriod.Morning,
        >= 12 and <= 17 => DayPeriod.Afternoon,
        _ => DayPeriod.Night,
    };

    private static StatsBreakdownResult BuildCompletionBucket(CompletionBucket bucket, StatGameInput[] games)
    {
        var items = games
            .Where(g => g.Base.Total > 0)
            .Select(ToGameItem)
            .Where(g => ClassifyCompletionBucket(g.Percent) == bucket)
            .OrderByDescending(g => g.Percent)
            .ThenBy(g => g.Title, StringComparer.CurrentCultureIgnoreCase)
            .ToArray();

        var etiqueta = StatsFormat.CompletionBucketLabel(bucket);
        var pista = StatsLogic.CompletionBucketHint(bucket);
        return new StatsBreakdownResult(
            Title: $"Progreso {etiqueta} · {pista}",
            Subtitle: $"Juegos con un porcentaje del juego base en el tramo {etiqueta}.",
            CountSummary: FormatGameCount(items.Length),
            SearchPlaceholder: "Buscar juego…",
            EmptyMessage: "No hay juegos en este tramo de progreso.",
            TotalCount: items.Length,
            TruncatedCount: 0,
            Games: items,
            Unlocks: []);
    }

    private static StatsBreakdownResult BuildRank(Rank rank, StatGameInput[] games)
    {
        var items = games
            .Where(g => g.Base.Total > 0)
            .Select(ToGameItem)
            .Where(g => g.Rank == rank)
            .OrderByDescending(g => g.Percent)
            .ThenBy(g => g.Title, StringComparer.CurrentCultureIgnoreCase)
            .ToArray();

        var rango = StatsLogic.RankRangeCaption(rank);
        return new StatsBreakdownResult(
            Title: $"Rango {rank} ({rango})",
            Subtitle: $"Juegos calificados en rango {rank} según el avance de su juego base.",
            CountSummary: FormatGameCount(items.Length),
            SearchPlaceholder: "Buscar juego…",
            EmptyMessage: $"No hay juegos en rango {rank}.",
            TotalCount: items.Length,
            TruncatedCount: 0,
            Games: items,
            Unlocks: []);
    }

    private static StatsBreakdownResult BuildGameCategory(string key, bool isGlobal, StatGameInput[] games)
    {
        IEnumerable<StatGameInput> filtrados;
        string título;
        string subtítulo;
        if (isGlobal && Enum.TryParse<Platform>(key, true, out var platform) && Enum.IsDefined(platform))
        {
            filtrados = games.Where(g => g.Key.Platform == platform);
            título = StatsLogic.PlatformDisplayName(platform);
            subtítulo = $"Juegos registrados en tu biblioteca de {título}.";
        }
        else
        {
            filtrados = games.Where(g =>
            {
                var sub = string.IsNullOrWhiteSpace(g.SubPlatform) ? OtraCategoría : g.SubPlatform.Trim();
                return string.Equals(sub, key, StringComparison.Ordinal);
            });
            título = key;
            subtítulo = $"Juegos clasificados en la consola o subplataforma {key}.";
        }

        var items = filtrados
            .Select(ToGameItem)
            .OrderByDescending(g => g.Percent)
            .ThenBy(g => g.Title, StringComparer.CurrentCultureIgnoreCase)
            .ToArray();

        return new StatsBreakdownResult(
            Title: título,
            Subtitle: subtítulo,
            CountSummary: FormatGameCount(items.Length),
            SearchPlaceholder: "Buscar juego…",
            EmptyMessage: "No hay juegos registrados en esta categoría.",
            TotalCount: items.Length,
            TruncatedCount: 0,
            Games: items,
            Unlocks: []);
    }

    private static StatsBreakdownResult BuildRarity(Rarity rarity, StatUnlockInput[] unlocks, int limit)
    {
        var todos = unlocks
            .Where(u => u.GlobalRarityPercent is double pct && LogrosFfiMethods.Rarity(pct) == rarity)
            .OrderBy(u => u.GlobalRarityPercent!.Value)
            .ThenByDescending(u => u.UnlockedAtMs)
            .ToArray();

        var nombre = Format.RarityName(rarity);
        var rango = StatsLogic.RarityRangeCaption(rarity);
        return PackUnlocks(
            title: $"{nombre} ({rango})",
            subtitle: $"Logros desbloqueados con rareza global {rango}, ordenados del más exclusivo al menos raro.",
            emptyMessage: "No hay logros desbloqueados con esta rareza.",
            allMatching: todos,
            limit: limit);
    }

    private static StatsBreakdownResult BuildPlatformUnlocks(Platform platform, StatUnlockInput[] unlocks, int limit)
    {
        var todos = unlocks
            .Where(u => u.Key.Game.Platform == platform)
            .OrderByDescending(u => u.UnlockedAtMs)
            .ThenBy(u => u.AchievementName, StringComparer.CurrentCultureIgnoreCase)
            .ToArray();

        var nombre = StatsLogic.PlatformDisplayName(platform);
        return PackUnlocks(
            title: $"Logros en {nombre}",
            subtitle: $"Desbloqueos detallados de {nombre}, ordenados del más reciente al más antiguo.",
            emptyMessage: $"No hay desbloqueos con detalle guardados para {nombre}.",
            allMatching: todos,
            limit: limit);
    }

    private static StatsBreakdownResult BuildMonth(YearMonth month, int completions, StatUnlockInput[] unlocks, TimeZoneInfo zone, int limit)
    {
        var todos = unlocks
            .Where(u => u.UnlockedAtMs != Instants.UnknownUnlockTimeMs)
            .Where(u =>
            {
                var local = Instants.ToLocal(u.UnlockedAtMs, zone);
                return local.Year == month.Year && local.Month == month.Month;
            })
            .OrderByDescending(u => u.UnlockedAtMs)
            .ToArray();

        var nombreMes = StatsFormat.YearMonthFullLabel(month);
        var subtítulo = completions switch
        {
            <= 0 => $"Desbloqueos conseguidos durante {nombreMes}.",
            1 => $"Desbloqueos conseguidos durante {nombreMes} · incluye 1 juego completado.",
            _ => Invariant($"Desbloqueos conseguidos durante {nombreMes} · incluye {Format.FormatThousands(completions)} juegos completados."),
        };

        return PackUnlocks(
            title: nombreMes,
            subtitle: subtítulo,
            emptyMessage: $"No hubo desbloqueos registrados en {nombreMes}.",
            allMatching: todos,
            limit: limit);
    }

    private static StatsBreakdownResult BuildHour(uint hour, StatUnlockInput[] unlocks, TimeZoneInfo zone, int limit)
    {
        var h = (int)(hour % 24);
        var todos = unlocks
            .Where(u => u.UnlockedAtMs != Instants.UnknownUnlockTimeMs && Instants.ToLocal(u.UnlockedAtMs, zone).Hour == h)
            .OrderByDescending(u => u.UnlockedAtMs)
            .ToArray();

        var rango = StatsFormat.FormatHourRange(hour);
        return PackUnlocks(
            title: rango,
            subtitle: "Logros desbloqueados habitualmente en esta hora local, de los más recientes a los más antiguos.",
            emptyMessage: "No hay desbloqueos registrados en esta hora.",
            allMatching: todos,
            limit: limit);
    }

    private static StatsBreakdownResult BuildDayPeriod(DayPeriod period, StatUnlockInput[] unlocks, TimeZoneInfo zone, int limit)
    {
        var todos = unlocks
            .Where(u => u.UnlockedAtMs != Instants.UnknownUnlockTimeMs &&
                        ClassifyDayPeriod(Instants.ToLocal(u.UnlockedAtMs, zone).Hour) == period)
            .OrderByDescending(u => u.UnlockedAtMs)
            .ToArray();

        var etiqueta = StatsFormat.DayPeriodLabel(period);
        var rango = StatsFormat.DayPeriodRange(period);
        return PackUnlocks(
            title: $"{etiqueta} · {rango}",
            subtitle: $"Logros conseguidos en la franja de {etiqueta.ToLowerInvariant()}, ordenados por fecha.",
            emptyMessage: $"No hay desbloqueos registrados en la {etiqueta.ToLowerInvariant()}.",
            allMatching: todos,
            limit: limit);
    }

    private static StatsBreakdownResult PackUnlocks(
        string title,
        string subtitle,
        string emptyMessage,
        StatUnlockInput[] allMatching,
        int limit)
    {
        var máximo = Math.Max(1, limit);
        var mostrados = allMatching.Take(máximo).Select(ToUnlockItem).ToArray();
        var truncados = Math.Max(0, allMatching.Length - mostrados.Length);
        return new StatsBreakdownResult(
            Title: title,
            Subtitle: subtitle,
            CountSummary: FormatUnlockCount(allMatching.Length),
            SearchPlaceholder: "Buscar logro o juego…",
            EmptyMessage: emptyMessage,
            TotalCount: allMatching.Length,
            TruncatedCount: truncados,
            Games: [],
            Unlocks: mostrados);
    }

    private static StatsBreakdownGameItem ToGameItem(StatGameInput g)
    {
        var percent = g.Base.Total > 0 ? Math.Clamp(g.Base.Earned * 100.0 / g.Base.Total, 0.0, 100.0) : 0.0;
        var rank = g.Base.Total > 0 ? LogrosFfiMethods.Rank(percent) : (Rank?)null;
        return new StatsBreakdownGameItem(
            g.Key,
            g.Title,
            g.CoverUrl,
            g.Key.Platform,
            string.IsNullOrWhiteSpace(g.SubPlatform) ? null : g.SubPlatform.Trim(),
            g.Base.Earned,
            g.Base.Total,
            percent,
            rank);
    }

    private static StatsBreakdownUnlockItem ToUnlockItem(StatUnlockInput u)
    {
        var rarityCat = u.GlobalRarityPercent is double pct ? LogrosFfiMethods.Rarity(pct) : (Rarity?)null;
        var source = new AchievementDetailSource(
            u.Key,
            u.AchievementName,
            u.GameTitle,
            u.IconUrl,
            u.Tier,
            u.Points,
            u.UnlockedAtMs,
            u.GlobalRarityPercent);
        return new StatsBreakdownUnlockItem(
            source,
            u.Key.Game.Platform,
            u.GlobalRarityPercent,
            rarityCat,
            u.UnlockedAtMs,
            u.Key.Game.Platform == Platform.RetroAchievements && u.HardcoreAtMs is not null);
    }

    private static string FormatGameCount(int count) => count == 1
        ? "1 juego"
        : $"{Format.FormatThousands(count)} juegos";

    private static string FormatUnlockCount(int count) => count == 1
        ? "1 logro"
        : $"{Format.FormatThousands(count)} logros";
}
