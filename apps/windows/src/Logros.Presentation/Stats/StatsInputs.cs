// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/StatsViewModel.kt.
using Logros.Core.Ffi;
using Logros.Presentation.Games;

namespace Logros.Presentation.Stats;

public static class StatsInputs
{
    public static StatGameInput ToStatGameInput(GameListEntry e, GameArt? art = null) =>
        new(e.Game.Key, e.Game.Title, e.Game.SubPlatform, e.Base, e.Dlc, e.PlatinumAtMs, e.FirstUnlockAtMs,
            e.LastBaseUnlockAtMs, e.RaAward, e.SubsetRaAwards, GameListLogic.PortraitArt(art) ?? e.Game.CoverUrl);

    public static StatUnlockInput ToStatUnlockInput(UnlockStatRow r) =>
        new(r.Key, r.GameTitle, r.AchievementName, r.Tier, r.Points, r.GlobalRarityPercent,
            r.UnlockedAtMs, r.HardcoreAtMs, r.IconUrl);
}
