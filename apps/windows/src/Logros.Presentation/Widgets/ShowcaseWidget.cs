using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Logros.Presentation.Home;
using Logros.Presentation.Stats;
using Logros.Presentation.Sync;

namespace Logros.Presentation.Widgets;

public sealed record ShowcaseAccount(Platform Platform, string Username, string? AvatarUrl, int Completed, double Percent)
{
    public string PercentText => SyncTexts.PercentLabel(Percent).Replace("%", " %", StringComparison.Ordinal);
    public string CompletedText => Format.FormatThousands(Completed);
    public string Description => $"{Labels.PlatformLabel(Platform)} · {Username} · {PercentText} de media · {CompletedText} " +
        (Completed == 1 ? "juego al 100 %" : "juegos al 100 %");
    public string ShowcaseDescription => $"{Labels.PlatformLabel(Platform)} · {Username} · {CompletedText} " +
        (Completed == 1 ? "juego al 100 %" : "juegos al 100 %");
}

public sealed record ShowcaseGame(
    GameKey Key,
    string Title,
    Platform Platform,
    string? PortraitUrl,
    string? CoverUrl,
    string? HeroUrl = null)
{
    public string Description => $"{Title} · Completado en {Labels.PlatformLabel(Platform)}";
    public string? BackdropUrl => HeroUrl ?? PortraitUrl ?? CoverUrl;
}

public sealed record ShowcaseWidget(int Total, int Subsets, double? MeanCompletion, int TotalUnlocks, int LongestStreakDays,
    ShowcaseAccount[] Accounts, ShowcaseGame[] Recent)
{
    public const int MaxRecentGames = 3;

    public string SubsetsText => Subsets == 1 ? "1 subset" : $"{Format.FormatThousands(Subsets)} subsets";

    public static ShowcaseWidget Read(LogrosCore core, TimeProvider time) =>
        Build(core.Accounts(), core.GameList(), core.UnlockStats(null).Select(StatsInputs.ToStatUnlockInput).ToArray(),
            time.GetUtcNow().ToUnixTimeMilliseconds(), ZoneIds.CurrentIana());

    public static ShowcaseWidget ReadShowcase(LogrosCore core) =>
        BuildShowcase(core.Accounts(), core.GameList(),
            core.FoundArt().ToDictionary(entrada => entrada.Key, entrada => entrada.Art),
            core.GameGroupProgress().GroupBy(grupo => grupo.Game).ToDictionary(grupo => grupo.Key, grupo => grupo.ToArray()));

    internal static ShowcaseWidget Build(IReadOnlyList<Account> accounts, IReadOnlyList<GameListEntry> games,
        StatUnlockInput[] unlocks, long nowMs, string zoneId, IReadOnlyDictionary<GameKey, GameArt>? art = null,
        IReadOnlyDictionary<GameKey, GameGroupProgress[]>? groups = null)
    {
        var showcase = BuildShowcase(accounts, games, art, groups);
        var stats = LogrosFfiMethods.BuildStatsReport(null, games.Select(game => StatsInputs.ToStatGameInput(game)).ToArray(),
            unlocks, nowMs, zoneId).Highlights;
        return showcase with
        {
            MeanCompletion = stats.MeanCompletion,
            TotalUnlocks = stats.TotalUnlocks,
            LongestStreakDays = stats.LongestStreakDays,
        };
    }

    internal static ShowcaseWidget BuildShowcase(IReadOnlyList<Account> accounts, IReadOnlyList<GameListEntry> games,
        IReadOnlyDictionary<GameKey, GameArt>? art = null,
        IReadOnlyDictionary<GameKey, GameGroupProgress[]>? groups = null)
    {
        // La Vitrina exige todos los logros, incluidos los DLC. La media usa el juego base, como Estadísticas.
        var completed = GameListLogic.ApplyQuery(games, new GameListQuery { HallOfFame = true });
        var subsets = groups is not null ? GameListLogic.Podio(games, groups).Subsets : 0;
        var counts = completed.CountBy(entry => entry.Game.Key.Platform).ToDictionary();
        var byPlatform = games.ToLookup(entry => entry.Game.Key.Platform);
        var platforms = HomeLogic.CuentasOrdenadas(accounts)
            .Select(account => new ShowcaseAccount(account.Platform, account.Username, account.AvatarUrl,
                counts.GetValueOrDefault(account.Platform), GameListLogic.MediaDeObtención(byPlatform[account.Platform]) ?? 0))
            .ToArray();
        var recent = completed.Take(MaxRecentGames)
            .Select(entry =>
            {
                var found = art?.GetValueOrDefault(entry.Game.Key);
                return new ShowcaseGame(entry.Game.Key, entry.Game.Title, entry.Game.Key.Platform,
                    GameListLogic.PortraitArt(found), entry.Game.CoverUrl, found?.HeroUrl);
            })
            .ToArray();
        return new ShowcaseWidget(completed.Count, subsets, null, 0, 0, platforms, recent);
    }
}
