// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameListLogic.kt,
// con auxiliares compartidos con apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeLogic.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileLogic.kt.
using System.Collections.ObjectModel;
using System.Globalization;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Sync;
using static System.FormattableString;

namespace Logros.Presentation.Games;

public enum GameSort { Recent, Percent, Alpha }

public enum GameFilter { All, InProgress, Completed, NotStarted }

public sealed record GameListQuery(Platform? Platform = null, GameSort Sort = GameSort.Recent, GameFilter Filter = GameFilter.All)
{
    public string Search { get; init; } = "";
    public bool HallOfFame { get; init; }
    internal bool UsesGlobalProgress => HallOfFame;
}

public sealed record GameProgressSegmentUi(
    string Title,
    bool IsBase,
    int Earned,
    int Total,
    bool IsCompleted = false)
{
    public double? Percent => Format.ProgressPercent(new Progress(Earned, Total));
}

public sealed record GameProgressBarUi(IReadOnlyList<GameProgressSegmentUi> Segments)
{
    public int TotalEarned => Segments.Sum(segmento => segmento.Earned);
    public int Total => Segments.Sum(segmento => segmento.Total);
    public bool HasMultipleSegments => Segments.Count > 1;
    public bool HasSubsets => Segments.Any(segmento => !segmento.IsBase);

    public string? BreakdownTooltip
    {
        get
        {
            if (!HasMultipleSegments || Total == 0)
                return null;

            var total = Total;
            return string.Join("\n", Segments.Select(segmento =>
            {
                var proporción = segmento.Total * 100.0 / total;
                var proporciónTexto = proporción < 1 ? "<1%" : SyncTexts.PercentLabel(proporción);
                return Invariant($"{segmento.Title} ({proporciónTexto} del total): {segmento.Earned}/{segmento.Total} ({SyncTexts.PercentLabel(segmento.Percent)})");
            }));
        }
    }
}

public sealed record GameRowUi(
    GameKey Key,
    string Title,
    string? CoverUrl,
    string? CoverArtUrl,
    Platform Platform,
    string? SubPlatform,
    double? Percent,
    string ProgressText,
    IReadOnlyList<TierCount> EarnedByTier,
    string? PointsText,
    Rank? Rank,
    string? CompletionText,
    string? DlcText,
    string PlatformCaption,
    GameProgressBarUi? ProgressBar = null,
    string? PlaytimeText = null,
    bool IsCompleted = false)
{
    private IEnumerable<GameProgressSegmentUi> SubsetsCompletados =>
        ProgressBar?.Segments.Where(segmento => !segmento.IsBase && segmento.IsCompleted) ?? [];

    public string DescripcionVitrina
    {
        get
        {
            var descripción = $"{Title} · Completado en {Labels.PlatformLabel(Platform)}";
            var subsets = string.Join(", ", SubsetsCompletados.Select(segmento => segmento.Title));
            return subsets.Length == 0 ? descripción : $"{descripción} · Subsets completados: {subsets}";
        }
    }

    public (IReadOnlyList<GameProgressSegmentUi> Visibles, int Restantes) SellosDeVitrina(int espacios)
    {
        if (espacios <= 0)
            return ([], 0);

        var subsets = SubsetsCompletados.ToArray();
        return subsets.Length <= espacios ? (subsets, 0) : (subsets[..(espacios - 1)], subsets.Length - espacios + 1);
    }
}

/// <summary>Los dos escalones del podio de la Vitrina: totales de todas las plataformas.</summary>
/// <param name="Juegos">Juegos con todos sus logros: los que se ven en la Vitrina sin filtrar.</param>
/// <param name="Subsets">DLC y subsets completados, aunque a su juego todavía le falte algo.</param>
public sealed record PodioUi(int Juegos, int Subsets)
{
    public bool Vacío => this is { Juegos: 0, Subsets: 0 };
}

public static class GameListLogic
{
    public static GameSort Next(this GameSort sort) => sort switch
    {
        GameSort.Recent => GameSort.Percent,
        GameSort.Percent => GameSort.Alpha,
        GameSort.Alpha => GameSort.Recent,
        _ => throw new ArgumentOutOfRangeException(nameof(sort)),
    };

    public static IReadOnlyList<GameListEntry> ApplyQuery(IReadOnlyList<GameListEntry> entries, GameListQuery q)
    {
        var porPlataforma = q.Platform is Platform plataforma
            ? entries.Where(entrada => entrada.Game.Key.Platform == plataforma)
            : entries;
        Func<GameListEntry, bool> completado = q.UsesGlobalProgress ? TodosLosLogros : Completado;
        var filtradas = q.HallOfFame ? porPlataforma.Where(TodosLosLogros) : q.Filter switch
        {
            GameFilter.All => porPlataforma,
            GameFilter.Completed => porPlataforma.Where(completado),
            GameFilter.NotStarted => porPlataforma.Where(entrada => !completado(entrada) && Ganados(entrada) == 0),
            GameFilter.InProgress => porPlataforma.Where(entrada => !completado(entrada) && Ganados(entrada) > 0),
            _ => throw new ArgumentOutOfRangeException(nameof(q)),
        };
        var términos = q.Search.Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries);
        if (términos.Length > 0)
        {
            var comparación = CultureInfo.InvariantCulture.CompareInfo;
            const CompareOptions opciones = CompareOptions.IgnoreCase | CompareOptions.IgnoreNonSpace;
            filtradas = filtradas.Where(entrada =>
                términos.All(término => comparación.IndexOf(entrada.Game.Title, término, opciones) >= 0));
        }

        return q.Sort switch
        {
            GameSort.Recent => filtradas as IReadOnlyList<GameListEntry> ?? filtradas.ToArray(),
            GameSort.Percent => filtradas.OrderByDescending(entrada => Format.ProgressPercent(TotalProgress(entrada)))
                .ThenBy(TítuloEnMinúsculas, StringComparer.Ordinal).ToArray(),
            GameSort.Alpha => filtradas.OrderBy(TítuloEnMinúsculas, StringComparer.Ordinal).ToArray(),
            _ => throw new ArgumentOutOfRangeException(nameof(q)),
        };
    }

    public static PodioUi Podio(IReadOnlyCollection<GameListEntry> juegos,
        IReadOnlyDictionary<GameKey, GameGroupProgress[]> grupos) => new(
        juegos.Count(TodosLosLogros),
        juegos.Sum(juego => grupos.GetValueOrDefault(juego.Game.Key)?
            .Count(grupo => !grupo.IsBase && SubsetCompletado(grupo.Progress, grupo.RaAward)) ?? 0));

    public static IReadOnlyList<Platform?> LinkedPlatformChips(IReadOnlyList<Platform> linked) =>
        [null, .. Enum.GetValues<Platform>().Where(linked.Contains).Select(plataforma => (Platform?)plataforma)];

    public static GameRowUi ToRowUi(GameListEntry e, GameArt? art = null,
        IReadOnlyList<GameGroupProgress>? groups = null, bool useGlobalProgress = false)
    {
        var plataforma = e.Game.Key.Platform;
        var progreso = useGlobalProgress ? ProgresoGlobal(e) : TotalProgress(e);
        var porcentaje = Format.ProgressPercent(progreso);
        var completados = Format.Completions(plataforma, e.Base, e.Dlc, e.PlatinumAtMs, e.RaAward,
            e.FirstUnlockAtMs, e.LastBaseUnlockAtMs, e.LastUnlockAtMs);
        var rótulo = Labels.PlatformLabel(plataforma);
        return new GameRowUi(
            Key: e.Game.Key,
            Title: e.Game.Title,
            CoverUrl: e.Game.CoverUrl,
            CoverArtUrl: PortraitArt(art),
            Platform: plataforma,
            SubPlatform: e.Game.SubPlatform,
            Percent: porcentaje,
            ProgressText: progreso.Total == 0 ? "—" : Invariant($"{progreso.Earned}/{progreso.Total}"),
            EarnedByTier: e.EarnedByTier,
            PointsText: e.Points is { } puntos ? Format.PointsLabel(plataforma, puntos) : null,
            Rank: porcentaje is double valor ? LogrosFfiMethods.Rank(valor) : null,
            CompletionText: completados.Row,
            DlcText: e.DlcGroups > 0 ? Invariant($"{e.DlcGroups} {EtiquetaDlc(plataforma, e.DlcGroups)} · {e.Dlc.Earned}/{e.Dlc.Total}") : null,
            PlatformCaption: porcentaje.HasValue ? $"{rótulo} · {SyncTexts.PercentLabel(porcentaje)}" : rótulo,
            ProgressBar: useGlobalProgress && progreso.Total == 0 ? null : CrearBarraDeProgreso(e, groups),
            PlaytimeText: Format.PlaytimeText(e.Game.PlaytimeMinutes),
            IsCompleted: useGlobalProgress ? TodosLosLogros(e) : Completado(e));
    }

    public static void ReconcileRows(ObservableCollection<GameRowUi> mostradas, IReadOnlyList<GameRowUi> filas) =>
        ObservableRows.Reconcile(mostradas, filas, fila => fila.Key, MismoContenido);

    // Cada recarga crea listas de trofeos nuevas, incluso cuando tienen el mismo contenido.
    private static bool MismoContenido(GameRowUi a, GameRowUi b) =>
        a.EarnedByTier.SequenceEqual(b.EarnedByTier) &&
        MismaBarra(a.ProgressBar, b.ProgressBar) &&
        a with { EarnedByTier = b.EarnedByTier, ProgressBar = b.ProgressBar } == b;

    private static bool MismaBarra(GameProgressBarUi? a, GameProgressBarUi? b) =>
        ReferenceEquals(a, b) ||
        (a is not null && b is not null && a.Segments.SequenceEqual(b.Segments));

    private static GameProgressBarUi? CrearBarraDeProgreso(GameListEntry entrada, IReadOnlyList<GameGroupProgress>? grupos)
    {
        if (grupos is { Count: > 0 })
        {
            var segmentos = grupos
                .Where(grupo => grupo.Progress.Total > 0)
                .Select(grupo => new GameProgressSegmentUi(
                    grupo.IsBase ? "Juego base" : grupo.Name,
                    grupo.IsBase,
                    grupo.Progress.Earned,
                    grupo.Progress.Total,
                    grupo.IsBase
                        ? LogrosFfiMethods.IsCompleted(grupo.Progress, entrada.PlatinumAtMs.HasValue,
                            (grupo.RaAward ?? entrada.RaAward)?.Kind)
                        : SubsetCompletado(grupo.Progress, grupo.RaAward)))
                .ToArray();
            if (segmentos.Length > 0)
                return new GameProgressBarUi(segmentos);
        }

        var respaldo = new List<GameProgressSegmentUi>(2);
        if (entrada.Base.Total > 0)
            respaldo.Add(new("Juego base", true, entrada.Base.Earned, entrada.Base.Total,
                LogrosFfiMethods.IsCompleted(entrada.Base, entrada.PlatinumAtMs.HasValue, entrada.RaAward?.Kind)));
        if (entrada.Dlc.Total > 0)
        {
            var etiqueta = entrada.DlcGroups switch
            {
                1 => "1 subset",
                > 1 => Invariant($"{entrada.DlcGroups} subsets"),
                _ => "Subsets",
            };
            var premio = entrada.DlcGroups == 1 ? entrada.SubsetRaAwards.FirstOrDefault() : null;
            respaldo.Add(new(etiqueta, false, entrada.Dlc.Earned, entrada.Dlc.Total,
                SubsetCompletado(entrada.Dlc, premio)));
        }
        return respaldo.Count > 0 ? new GameProgressBarUi(respaldo) : null;
    }

    // En RA los grupos extra son subsets, no DLC (igual que en Android).
    private static string EtiquetaDlc(Platform plataforma, int grupos) =>
        plataforma == Platform.RetroAchievements ? (grupos == 1 ? "subset" : "subsets") : "DLC";

    internal static string? PortraitArt(GameArt? arte) => arte?.PortraitThumbUrl ?? arte?.PortraitUrl;

    internal static bool BaseCompleta(GameListEntry entrada) =>
        entrada.Base.Total > 0 && entrada.Base.Earned == entrada.Base.Total;

    internal static bool Completado(GameListEntry entrada) =>
        Completado(entrada.Game.Key.Platform, entrada.Base, entrada.Dlc, entrada.PlatinumAtMs.HasValue, entrada.RaAward?.Kind);

    // En RA los subsets tienen su propio premio y no condicionan el del juego base.
    internal static bool Completado(Platform plataforma, Progress progresoBase, Progress dlc, bool platino, RaAwardKind? premio) =>
        ((plataforma == Platform.RetroAchievements && premio.HasValue) || dlc.Earned == dlc.Total) &&
        LogrosFfiMethods.IsCompleted(progresoBase, platino, premio);

    // Un premio de RA cuenta aunque el set se haya revisado después.
    internal static bool SubsetCompletado(Progress progreso, RaGameAward? premio) =>
        premio?.Kind is RaAwardKind.Mastered or RaAwardKind.Completed ||
        (progreso.Total > 0 && progreso.Earned >= progreso.Total);

    /// <summary>Puerto de <c>is_fully_completed</c> (core/crates/metrics/src/stats.rs).</summary>
    internal static bool TotalmenteCompletado(GameListEntry entrada) => entrada.RaAward is { } premio
        ? premio.Kind is RaAwardKind.Mastered or RaAwardKind.Completed &&
          (entrada.Game.Key.Platform == Platform.RetroAchievements || entrada.Dlc.Earned == entrada.Dlc.Total)
        : BaseCompleta(entrada) && entrada.Dlc.Earned == entrada.Dlc.Total;

    /// <summary>Premios de RA de un tipo en el juego base más sus subsets (como cuenta la web de RA).</summary>
    internal static int PremiosRa(GameListEntry juego, RaAwardKind tipo) =>
        (juego.RaAward?.Kind == tipo ? 1 : 0) + juego.SubsetRaAwards.Count(premio => premio.Kind == tipo);

    internal static Progress TotalProgress(GameListEntry entrada) =>
        new(entrada.Base.Earned + entrada.Dlc.Earned, entrada.Base.Total + entrada.Dlc.Total);

    // El resumen de RA puede omitir los subsets que el jugador todavía no ha empezado.
    private static Progress ProgresoGlobal(GameListEntry entrada) =>
        entrada.Game.Key.Platform == Platform.RetroAchievements && !entrada.HasDetail
            ? new Progress(0, 0)
            : TotalProgress(entrada);

    private static bool TodosLosLogros(GameListEntry entrada) =>
        ProgresoGlobal(entrada) is { Total: > 0 } progreso && progreso.Earned == progreso.Total;

    internal static double? MediaDeObtención(IEnumerable<GameListEntry> juegos) =>
        LogrosFfiMethods.MeanCompletion(juegos.Select(juego => juego.Base).ToArray());

    private static long Ganados(GameListEntry entrada) => (long)entrada.Base.Earned + entrada.Dlc.Earned;

    private static string TítuloEnMinúsculas(GameListEntry entrada) => entrada.Game.Title.ToLowerInvariant();
}
