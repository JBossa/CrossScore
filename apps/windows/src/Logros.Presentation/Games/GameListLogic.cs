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
    string PlatformCaption);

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
        var filtradas = q.Filter switch
        {
            GameFilter.All => porPlataforma,
            GameFilter.Completed => porPlataforma.Where(Completado),
            GameFilter.NotStarted => porPlataforma.Where(entrada => !Completado(entrada) && Ganados(entrada) == 0),
            GameFilter.InProgress => porPlataforma.Where(entrada => !Completado(entrada) && Ganados(entrada) > 0),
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

    public static IReadOnlyList<Platform?> LinkedPlatformChips(IReadOnlyList<Platform> linked) =>
        [null, .. Enum.GetValues<Platform>().Where(linked.Contains).Select(plataforma => (Platform?)plataforma)];

    public static GameRowUi ToRowUi(GameListEntry e, GameArt? art = null)
    {
        var plataforma = e.Game.Key.Platform;
        var progreso = TotalProgress(e);
        var porcentaje = Format.ProgressPercent(progreso);
        var completado = Format.Completion(e.Base, e.PlatinumAtMs, e.RaAward, e.FirstUnlockAtMs, e.LastBaseUnlockAtMs);
        var textoCompletado = completado is { } hito && (hito.Kind != CompletionKind.Full || e.Dlc.Total == 0)
            ? Format.CompletionText(hito) : null;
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
            CompletionText: textoCompletado,
            DlcText: e.DlcGroups > 0 ? Invariant($"{e.DlcGroups} DLC · {e.Dlc.Earned}/{e.Dlc.Total}") : null,
            PlatformCaption: porcentaje.HasValue ? $"{rótulo} · {SyncTexts.PercentLabel(porcentaje)}" : rótulo);
    }

    public static void ReconcileRows(ObservableCollection<GameRowUi> mostradas, IReadOnlyList<GameRowUi> filas) =>
        ObservableRows.Reconcile(mostradas, filas, fila => fila.Key, MismoContenido);

    // Cada recarga crea listas de trofeos nuevas, incluso cuando tienen el mismo contenido.
    private static bool MismoContenido(GameRowUi a, GameRowUi b) =>
        a.EarnedByTier.SequenceEqual(b.EarnedByTier) && a with { EarnedByTier = b.EarnedByTier } == b;

    internal static string? PortraitArt(GameArt? arte) => arte?.PortraitThumbUrl ?? arte?.PortraitUrl;

    internal static bool BaseCompleta(GameListEntry entrada) =>
        entrada.Base.Total > 0 && entrada.Base.Earned == entrada.Base.Total;

    internal static bool Completado(GameListEntry entrada) =>
        entrada.Dlc.Earned == entrada.Dlc.Total &&
        LogrosFfiMethods.IsCompleted(entrada.Base, entrada.PlatinumAtMs.HasValue, entrada.RaAward?.Kind);

    internal static Progress TotalProgress(GameListEntry entrada) =>
        new(entrada.Base.Earned + entrada.Dlc.Earned, entrada.Base.Total + entrada.Dlc.Total);

    internal static double? MediaDeObtención(IEnumerable<GameListEntry> juegos) =>
        LogrosFfiMethods.MeanCompletion(juegos.Select(juego => juego.Base).ToArray());

    private static long Ganados(GameListEntry entrada) => (long)entrada.Base.Earned + entrada.Dlc.Earned;

    private static string TítuloEnMinúsculas(GameListEntry entrada) => entrada.Game.Title.ToLowerInvariant();
}
