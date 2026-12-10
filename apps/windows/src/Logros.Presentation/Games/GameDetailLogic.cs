// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameDetailLogic.kt.
using System.Collections.Frozen;
using System.Globalization;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Sync;

namespace Logros.Presentation.Games;

public enum AchievementSort { Date, Rarity, Type }

public sealed record DetailOptions(
    int Tab = 0,
    AchievementSort Sort = AchievementSort.Date,
    bool HideEarned = false,
    IReadOnlySet<AchievementKey>? Revealed = null,
    AchievementKey? Focused = null)
{
    public IReadOnlySet<AchievementKey> Revealed { get; init; } = Revealed ?? FrozenSet<AchievementKey>.Empty;
}

public sealed record DetailTab(
    string GroupId, string Title, Progress Progress, double? Percent = null, RaGameAward? RaAward = null)
{
    public int Remaining => Math.Max(0, Progress.Total - Progress.Earned);

    // Un premio de RA (masterizado/completado) cuenta aunque el set se haya revisado después.
    public bool IsCompleted => RaAward?.Kind is RaAwardKind.Mastered or RaAwardKind.Completed ||
        (Progress.Total > 0 && Progress.Earned >= Progress.Total);
    public string PercentText => SyncTexts.PercentLabel(Percent);
}

public sealed record AchievementRowUi(
    AchievementKey Key,
    string Name,
    string Description,
    string? IconUrl,
    Tier? Tier,
    string? PointsText,
    bool Earned,
    bool Hardcore,
    string? TimeText,
    string RarityText,
    bool Masked,
    double? RarityPercent = null,
    bool Hidden = false);

public sealed record RarityCount(Rarity Rarity, int Earned, int Total);

public sealed record TierCountUi(Tier Tier, int Earned, int Total);

public sealed record GameMetricsSummary
{
    public int TotalEarned { get; init; }
    public int TotalAchievements { get; init; }
    public int DatedUnlocks { get; init; }
    public int UndatedUnlocks { get; init; }
    public string? LastUnlockText { get; init; }
    public string? ActiveSpanText { get; init; }
    public string? PaceText { get; init; }
    public IReadOnlyList<RarityCount> RarityBreakdown { get; init; } = [];
    public int UnknownRarityEarned { get; init; }
    public int UnknownRarityTotal { get; init; }
    public IReadOnlyList<TierCountUi> TierBreakdown { get; init; } = [];
    public string? ChartStartLabel { get; init; }
    public string? ChartMidLabel { get; init; }
    public string? ChartEndLabel { get; init; }
    public int ChartMaxY { get; init; } = 1;
}

public sealed record DetailMilestone(string Label, string DateText);

public sealed record DetailCompletionDuration(CompletionKind Kind, string Label, string DurationText);

public sealed record DetailHeader(
    string Title,
    Platform Platform,
    string Subtitle,
    string? CoverUrl,
    string? HeroUrl,
    string? LogoUrl,
    double? Percent,
    Progress Base,
    Progress Total,
    string TotalText,
    IReadOnlyList<TierCount> EarnedByTier,
    string? PointsText,
    string? CompletionText,
    string? DatesText,
    Rank? Rank,
    string? FirstUnlockText = null,
    DetailMilestone? Milestone = null,
    string? CoverArtUrl = null,
    string? LastPlayedText = null,
    string? PlaytimeText = null,
    string? SubPlatform = null,
    string? SecondaryCompletionText = null,
    DetailCompletionDuration? CompletionDuration = null,
    DetailCompletionDuration? SecondaryCompletionDuration = null,
    string? AccountName = null);

public sealed record ChartPoint(long AtMs, int Cumulative);

public sealed record DetailUi(
    DetailHeader Header,
    bool HasDetail,
    IReadOnlyList<DetailTab> Tabs,
    int SelectedTab,
    AchievementSort Sort,
    bool HideEarned,
    IReadOnlyList<AchievementRowUi> Rows,
    AchievementRowUi? RarestEarned,
    IReadOnlyList<ChartPoint> Chart)
{
    public IReadOnlyList<AchievementKey> UnearnedHiddenKeys { get; init; } = [];
    public bool AllHiddenRevealed { get; init; }
    public GameMetricsSummary Metrics { get; init; } = new();
    public IReadOnlyList<AchievementRowUi> RecentUnlocks { get; init; } = [];
    public IReadOnlyList<AchievementRowUi> PendingPreview { get; init; } = [];
    public bool CanFilterPending => Tabs.Count > 0 && PestañaConPendientes(Tabs[SelectedTab]);
    public bool HasMultipleSubsets => Tabs.Count > 1;
    public int CompletedSubsetsCount => Tabs.Count(tab => tab.IsCompleted);
    public DetailTab? SelectedTabInfo => Tabs.Count > 0 ? Tabs[SelectedTab] : null;

    internal static bool PestañaConPendientes(DetailTab tab) => tab.Progress.Earned < tab.Progress.Total;
}

public static class GameDetailLogic
{
    private const int LímiteDeVistaPrevia = 3;

    public static AchievementSort Next(this AchievementSort sort) => sort switch
    {
        AchievementSort.Date => AchievementSort.Rarity,
        AchievementSort.Rarity => AchievementSort.Type,
        AchievementSort.Type => AchievementSort.Date,
        _ => throw new ArgumentOutOfRangeException(nameof(sort)),
    };

    public static DetailUi BuildDetailUi(GameDetailData data, DetailOptions options, TimeZoneInfo zone, GameArt? art = null)
    {
        var plataforma = data.Game.Key.Platform;
        var idsDeGrupo = data.Groups.Select(grupo => grupo.GroupId).ToHashSet(StringComparer.Ordinal);
        var logros = data.Achievements.Where(logro => idsDeGrupo.Contains(logro.GroupId)).ToArray();
        var porGrupo = logros.ToLookup(logro => logro.GroupId, StringComparer.Ordinal);
        var desbloqueos = data.Unlocks.ToDictionary(desbloqueo => desbloqueo.Achievement);

        bool Ganado(Achievement logro) => desbloqueos.ContainsKey(logro.Key);
        AchievementRowUi Fila(Achievement logro) =>
            CrearFila(logro, desbloqueos.GetValueOrDefault(logro.Key), options.Revealed, plataforma, zone);

        var premiosDeGrupo = new Dictionary<string, RaGameAward>(StringComparer.Ordinal);
        foreach (var premio in data.GroupAwards)
            premiosDeGrupo[premio.GroupId] = premio.Award;
        var pestañas = data.HasDetail
            ? data.Groups.Select(grupo =>
            {
                var progreso = new Progress(porGrupo[grupo.GroupId].Count(Ganado), porGrupo[grupo.GroupId].Count());
                var premio = grupo.IsBase ? data.RaAward : premiosDeGrupo.GetValueOrDefault(grupo.GroupId);
                return new DetailTab(grupo.GroupId, grupo.IsBase ? "Juego base" : grupo.Name, progreso,
                    Format.ProgressPercent(progreso), premio);
            }).ToArray()
            : [];
        var seleccionada = pestañas.Length == 0 ? 0 : Math.Clamp(options.Tab, 0, pestañas.Length - 1);
        var soloPendientes = options.HideEarned && pestañas.Length > 0 && DetailUi.PestañaConPendientes(pestañas[seleccionada]);
        AchievementRowUi[] filas = [];
        if (pestañas.Length > 0)
        {
            var enPestaña = porGrupo[pestañas[seleccionada].GroupId];
            if (soloPendientes)
                enPestaña = enPestaña.Where(logro => !Ganado(logro));
            filas = Ordenar(enPestaña, options.Sort, desbloqueos).Select(Fila).ToArray();
        }

        var másRaro = logros.Where(logro => logro.GlobalRarityPercent.HasValue && Ganado(logro))
            .MinBy(logro => (logro.GlobalRarityPercent, logro.DisplayOrder));
        var fechas = FechasConocidas(logros, desbloqueos).Order().ToArray();
        var gráfica = fechas.Select((fecha, i) => new ChartPoint(fecha, i + 1)).ToArray();
        var últimos = Ordenar(logros, AchievementSort.Date, desbloqueos)
            .Where(logro => FechaConocida(desbloqueos.GetValueOrDefault(logro.Key)).HasValue)
            .Take(LímiteDeVistaPrevia).Select(Fila).ToArray();
        var pendientes = logros.Where(logro => !Ganado(logro))
            .OrderBy(logro => logro.Hidden)
            .ThenBy(logro => logro.DisplayOrder)
            .Take(LímiteDeVistaPrevia).Select(Fila).ToArray();

        var grupoBase = data.Groups.FirstOrDefault(grupo => grupo.IsBase);
        var cabecera = CrearCabecera(data, grupoBase is null ? [] : porGrupo[grupoBase.GroupId].ToArray(),
            logros, desbloqueos, fechas.Length == 0 ? null : fechas[0], zone, art);
        var ocultos = logros.Where(logro => logro.Hidden && !Ganado(logro)).Select(logro => logro.Key).ToArray();

        return new DetailUi(cabecera, data.HasDetail, pestañas, seleccionada, options.Sort,
            soloPendientes, filas, másRaro is null ? null : Fila(másRaro), gráfica)
        {
            UnearnedHiddenKeys = ocultos,
            AllHiddenRevealed = ocultos.Length > 0 && ocultos.All(options.Revealed.Contains),
            Metrics = CrearMétricas(logros, Ganado, fechas, zone),
            RecentUnlocks = últimos,
            PendingPreview = pendientes,
        };
    }

    private static AchievementRowUi CrearFila(Achievement logro, Unlock? desbloqueo,
        IReadOnlySet<AchievementKey> revelados, Platform plataforma, TimeZoneInfo zona)
    {
        var oculto = logro.Hidden && desbloqueo is null && !revelados.Contains(logro.Key);
        var puntos = logro.Points is int valor && Format.PointsUnit(plataforma) is string unidad
            ? $"{Format.FormatThousands(valor)} {unidad}"
            : null;
        return new AchievementRowUi(
            Key: logro.Key,
            Name: oculto ? "Logro oculto" : logro.Name,
            Description: oculto ? "Pulsa Enter para revelarlo" : logro.Description,
            IconUrl: logro.IconUrl,
            Tier: logro.Tier,
            PointsText: puntos,
            Earned: desbloqueo is not null,
            Hardcore: desbloqueo?.HardcoreAtMs is not null,
            TimeText: desbloqueo is null ? null : Format.FormatUnlockTime(desbloqueo.UnlockedAtMs, zona),
            RarityText: Format.RarityLabel(logro.GlobalRarityPercent),
            Masked: oculto,
            RarityPercent: logro.GlobalRarityPercent,
            Hidden: logro.Hidden);
    }

    private static IEnumerable<Achievement> Ordenar(IEnumerable<Achievement> logros, AchievementSort orden,
        IReadOnlyDictionary<AchievementKey, Unlock> desbloqueos)
    {
        var ordenados = orden switch
        {
            AchievementSort.Date => logros.OrderByDescending(logro => FechaConocida(desbloqueos.GetValueOrDefault(logro.Key)))
                .ThenByDescending(logro => desbloqueos.ContainsKey(logro.Key)),
            AchievementSort.Rarity => logros.OrderBy(logro => !logro.GlobalRarityPercent.HasValue)
                .ThenBy(logro => logro.GlobalRarityPercent),
            AchievementSort.Type => logros.OrderBy(logro => !logro.Tier.HasValue)
                .ThenBy(logro => logro.Tier)
                .ThenByDescending(logro => logro.Points ?? int.MinValue),
            _ => throw new ArgumentOutOfRangeException(nameof(orden)),
        };
        return ordenados.ThenBy(logro => logro.DisplayOrder);
    }

    private static long? FechaConocida(Unlock? desbloqueo) =>
        desbloqueo is { UnlockedAtMs: not Instants.UnknownUnlockTimeMs } ? desbloqueo.UnlockedAtMs : null;

    private static IEnumerable<long> FechasConocidas(IEnumerable<Achievement> logros,
        IReadOnlyDictionary<AchievementKey, Unlock> desbloqueos) =>
        logros.Select(logro => FechaConocida(desbloqueos.GetValueOrDefault(logro.Key)))
            .Where(fecha => fecha.HasValue)
            .Select(fecha => fecha.GetValueOrDefault());

    private static DetailHeader CrearCabecera(GameDetailData datos, Achievement[] grupoBase,
        Achievement[] logros, IReadOnlyDictionary<AchievementKey, Unlock> desbloqueos,
        long? primeraFecha, TimeZoneInfo zona, GameArt? arte)
    {
        var juego = datos.Game;
        var plataforma = juego.Key.Platform;
        var ganados = grupoBase.Where(logro => desbloqueos.ContainsKey(logro.Key)).ToArray();
        var progresoBase = datos.HasDetail ? new Progress(ganados.Length, grupoBase.Length) : datos.Summary ?? new Progress(0, 0);
        var progreso = datos.HasDetail ? new Progress(logros.Count(logro => desbloqueos.ContainsKey(logro.Key)), logros.Length)
            : progresoBase;
        var progresoDlc = new Progress(progreso.Earned - progresoBase.Earned, progreso.Total - progresoBase.Total);
        var porcentaje = Format.ProgressPercent(progreso);
        var tiposGanados = logros.Where(logro => logro.Tier.HasValue && desbloqueos.ContainsKey(logro.Key))
            .GroupBy(logro => logro.Tier.GetValueOrDefault())
            .Select(grupo => new TierCount(grupo.Key, grupo.Count())).ToArray();
        var puntos = grupoBase.Any(logro => logro.Points.HasValue)
            ? Format.PointsLabel(plataforma, new Progress(ganados.Sum(logro => logro.Points ?? 0),
                grupoBase.Sum(logro => logro.Points ?? 0)))
            : null;

        var primeraFechaVisible = primeraFecha.HasValue || logros.Any(logro => desbloqueos.ContainsKey(logro.Key))
            ? Format.FormatDate(primeraFecha ?? Instants.UnknownUnlockTimeMs, zona)
            : null;
        var últimaFechaBase = FechasConocidas(ganados, desbloqueos).Select(fecha => (long?)fecha).Max();
        var últimaFecha = FechasConocidas(logros, desbloqueos).Select(fecha => (long?)fecha).Max();
        var platinos = logros.Where(logro => logro.Tier == Tier.Platinum && desbloqueos.ContainsKey(logro.Key)).ToArray();
        var fechaPlatino = FechasConocidas(platinos, desbloqueos).Select(fecha => (long?)fecha).Min();
        var completados = Format.Completions(plataforma, progresoBase, progresoDlc, fechaPlatino, datos.RaAward,
            primeraFecha, últimaFechaBase, últimaFecha);
        var hito = datos.RaAward switch
        {
            _ when completados.PrimaryCompletion is { Kind: CompletionKind.All } total => Hito(total.Kind, total.DoneAtMs),
            { Kind: RaAwardKind.Mastered or RaAwardKind.Completed } premio =>
                new DetailMilestone(Labels.AwardLabel(premio.Kind), Format.FormatDate(premio.AtMs, zona)),
            not null => null,
            _ when platinos.Length > 0 => Hito(CompletionKind.Platinum, fechaPlatino),
            _ when LogrosFfiMethods.IsCompleted(progresoBase, false, null) => Hito(CompletionKind.Full, últimaFechaBase),
            _ => null,
        };

        string? fechas = null;
        if (primeraFecha.HasValue)
        {
            var primerLogro = plataforma == Platform.Psn ? "Primer trofeo" : "Primer logro";
            fechas = $"{primerLogro} {primeraFechaVisible}";
            if (completados.PrimaryCompletion is { } completado)
                fechas += $" · {Format.CompletionLabel(completado.Kind)} {Format.FormatDate(completado.DoneAtMs, zona)}";
        }

        // PSN y RetroAchievements también usan este campo para actividad de logros.
        var últimaPartida = plataforma is Platform.Steam or Platform.Xbox && juego.LastPlayedAtMs is long fechaPartida
            ? Format.FormatDate(fechaPartida, zona) : null;

        return new DetailHeader(
            Title: juego.Title,
            Platform: plataforma,
            Subtitle: string.Join(" · ", new[] { juego.SubPlatform, datos.AccountName }.OfType<string>()),
            CoverUrl: juego.CoverUrl,
            HeroUrl: arte?.HeroUrl,
            LogoUrl: arte?.LogoUrl,
            Percent: porcentaje,
            Base: progresoBase,
            Total: progreso,
            TotalText: progreso.Total == 0 ? "—" : progreso.Total.ToString(CultureInfo.InvariantCulture),
            EarnedByTier: tiposGanados,
            PointsText: puntos,
            CompletionText: completados.Primary ?? (platinos.Length > 0 ? "Platino obtenido" : null),
            DatesText: fechas,
            Rank: porcentaje is double valor ? LogrosFfiMethods.Rank(valor) : null,
            FirstUnlockText: primeraFechaVisible,
            Milestone: hito,
            CoverArtUrl: GameListLogic.PortraitArt(arte),
            LastPlayedText: últimaPartida,
            PlaytimeText: Format.PlaytimeDurationText(juego.PlaytimeMinutes),
            SubPlatform: juego.SubPlatform,
            SecondaryCompletionText: completados.Secondary,
            CompletionDuration: Duración(completados.PrimaryCompletion),
            SecondaryCompletionDuration: Duración(completados.SecondaryCompletion),
            AccountName: datos.AccountName);

        DetailMilestone Hito(CompletionKind tipo, long? fecha) =>
            new(Format.CompletionLabel(tipo), Format.FormatDate(fecha ?? Instants.UnknownUnlockTimeMs, zona));

        static DetailCompletionDuration? Duración(Completion? completado) => completado is null
            ? null
            : new(completado.Kind, Format.CompletionLabel(completado.Kind), Format.CompletionDurationText(completado));
    }

    private static GameMetricsSummary CrearMétricas(Achievement[] logros, Func<Achievement, bool> ganado,
        long[] fechas, TimeZoneInfo zona)
    {
        var totalGanados = logros.Count(ganado);
        var rarezas = logros.ToLookup(logro =>
            logro.GlobalRarityPercent is double valor ? LogrosFfiMethods.Rarity(valor) : (Rarity?)null);
        var porTipo = logros.ToLookup(logro => logro.Tier);

        var primera = fechas.Length > 0 ? fechas[0] : (long?)null;
        var última = fechas.Length > 0 ? fechas[^1] : (long?)null;
        var duración = fechas.Length > 0 ? fechas[^1] - fechas[0] : 0;
        string? ritmo = null;
        if (duración > 0)
        {
            var horasEnteras = duración / 3_600_000;
            var porDía = fechas.Length / Math.Max(1.0, horasEnteras / 24.0);
            ritmo = porDía >= 1.0
                ? $"{Format.FormatOneDecimal(porDía)} / día"
                : $"{Format.FormatOneDecimal(porDía * 7.0)} / sem.";
        }

        var variosAños = primera is long inicio && última is long fin &&
            Instants.ToLocalDate(inicio, zona).Year != Instants.ToLocalDate(fin, zona).Year;
        return new GameMetricsSummary
        {
            TotalEarned = totalGanados,
            TotalAchievements = logros.Length,
            DatedUnlocks = fechas.Length,
            UndatedUnlocks = Math.Max(0, totalGanados - fechas.Length),
            LastUnlockText = última is long fecha ? Format.FormatDate(fecha, zona) : null,
            ActiveSpanText = duración > 0 ? LogrosFfiMethods.FormatDurationEs(duración) : null,
            PaceText = ritmo,
            RarityBreakdown = Enum.GetValues<Rarity>()
                .Where(rareza => rarezas.Contains(rareza))
                .Select(rareza => new RarityCount(rareza, rarezas[rareza].Count(ganado), rarezas[rareza].Count())).ToArray(),
            UnknownRarityEarned = rarezas[null].Count(ganado),
            UnknownRarityTotal = rarezas[null].Count(),
            TierBreakdown = Enum.GetValues<Tier>()
                .Where(tipo => porTipo.Contains(tipo))
                .Select(tipo => new TierCountUi(tipo, porTipo[tipo].Count(ganado), porTipo[tipo].Count())).ToArray(),
            ChartStartLabel = primera.HasValue ? Format.FormatAxisDate(fechas[0], zona, variosAños) : null,
            ChartMidLabel = fechas.Length >= 3 ? Format.FormatAxisDate(fechas[0] + duración / 2, zona, variosAños) : null,
            ChartEndLabel = fechas.Length >= 2 ? Format.FormatAxisDate(fechas[^1], zona, variosAños) : null,
            ChartMaxY = Math.Max(1, Math.Max(logros.Length, fechas.Length)),
        };
    }
}
