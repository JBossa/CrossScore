// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameListLogic.kt,
// con auxiliares compartidos con apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeLogic.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileLogic.kt.
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Sync;
using static System.FormattableString;

namespace Logros.Presentation.Games;

public enum GameSort { Recent, Percent, Alpha }

public enum GameFilter { All, InProgress, Completed, NotStarted }

public sealed record GameListQuery(Platform? Platform = null, GameSort Sort = GameSort.Recent, GameFilter Filter = GameFilter.All);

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
        return q.Sort switch
        {
            GameSort.Recent => filtradas as IReadOnlyList<GameListEntry> ?? filtradas.ToArray(),
            GameSort.Percent => filtradas.OrderByDescending(entrada => Format.ProgressPercent(entrada.Base))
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
        var porcentaje = Format.ProgressPercent(e.Base);
        var completado = Format.Completion(e.Base, e.PlatinumAtMs, e.RaAward, e.FirstUnlockAtMs, e.LastBaseUnlockAtMs);
        var rótulo = Labels.PlatformLabel(plataforma);
        return new GameRowUi(
            Key: e.Game.Key,
            Title: e.Game.Title,
            CoverUrl: e.Game.CoverUrl,
            CoverArtUrl: PortraitArt(art),
            Platform: plataforma,
            SubPlatform: e.Game.SubPlatform,
            Percent: porcentaje,
            ProgressText: e.Base.Total == 0 ? "—" : Invariant($"{e.Base.Earned}/{e.Base.Total}"),
            EarnedByTier: e.EarnedByTier,
            PointsText: e.Points is { } puntos ? Format.PointsLabel(plataforma, puntos) : null,
            Rank: e.Base.Total > 0 && porcentaje is double valor ? LogrosFfiMethods.Rank(valor) : null,
            CompletionText: completado is { } ? Format.CompletionText(completado) : null,
            DlcText: e.DlcGroups > 0 ? Invariant($"{e.DlcGroups} DLC · {e.Dlc.Earned}/{e.Dlc.Total}") : null,
            PlatformCaption: porcentaje.HasValue ? $"{rótulo} · {SyncTexts.PercentLabel(porcentaje)}" : rótulo);
    }

    /// <summary>
    /// Compara filas por contenido: el registro compara <see cref="GameRowUi.EarnedByTier"/> por referencia,
    /// y cada recarga crea listas nuevas aunque nada haya cambiado.
    /// </summary>
    public static bool SameRows(IReadOnlyList<GameRowUi> a, IReadOnlyList<GameRowUi> b)
    {
        if (ReferenceEquals(a, b))
            return true;
        if (a.Count != b.Count)
            return false;
        for (var i = 0; i < a.Count; i++)
        {
            var x = a[i];
            var y = b[i];
            if (!x.EarnedByTier.SequenceEqual(y.EarnedByTier) || x with { EarnedByTier = y.EarnedByTier } != y)
                return false;
        }
        return true;
    }

    internal static string? PortraitArt(GameArt? arte) => arte?.PortraitThumbUrl ?? arte?.PortraitUrl;

    internal static bool BaseCompleta(GameListEntry entrada) =>
        entrada.Base.Total > 0 && entrada.Base.Earned == entrada.Base.Total;

    internal static bool Completado(GameListEntry entrada) =>
        LogrosFfiMethods.IsCompleted(entrada.Base, entrada.PlatinumAtMs.HasValue, entrada.RaAward?.Kind);

    internal static double? MediaDeObtención(IEnumerable<GameListEntry> juegos) =>
        LogrosFfiMethods.MeanCompletion(juegos.Select(juego => juego.Base).ToArray());

    private static long Ganados(GameListEntry entrada) => (long)entrada.Base.Earned + entrada.Dlc.Earned;

    private static string TítuloEnMinúsculas(GameListEntry entrada) => entrada.Game.Title.ToLowerInvariant();
}
