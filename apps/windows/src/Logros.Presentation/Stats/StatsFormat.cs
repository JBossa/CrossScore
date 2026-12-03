// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/parts/StatsFormat.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/parts/DistributionCards.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/theme/Palette.kt.
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using static System.FormattableString;

namespace Logros.Presentation.Stats;

public static class StatsFormat
{
    private static readonly string[] Meses =
        ["Enero", "Febrero", "Marzo", "Abril", "Mayo", "Junio", "Julio", "Agosto", "Septiembre", "Octubre", "Noviembre", "Diciembre"];

    private const uint Oro = 0xFFE8B84A;
    private const uint Platino = 0xFF9FD3FF;
    private const uint Plata = 0xFFC0C4CC;

    public static string YearMonthShortLabel(YearMonth ym) =>
        Format.FormatYearMonthShort(ym.Year, (int)Math.Clamp(ym.Month, 1u, 12u));

    public static string YearMonthFullLabel(YearMonth ym) =>
        Invariant($"{Meses[Math.Clamp(ym.Month, 1u, 12u) - 1]} {ym.Year}");

    public static string CompletionBucketLabel(CompletionBucket bucket) => bucket switch
    {
        CompletionBucket.Zero => "0%",
        CompletionBucket.Low => "1–24%",
        CompletionBucket.MidLow => "25–49%",
        CompletionBucket.MidHigh => "50–74%",
        CompletionBucket.NearFull => "75–99%",
        CompletionBucket.Complete => "100%",
        _ => throw new ArgumentOutOfRangeException(nameof(bucket)),
    };

    public static uint RarityColor(Rarity rarity) => RarityColor(rarity, true, AccentColor.Morado);

    public static uint RarityColor(Rarity rarity, bool oscuro, AccentColor acento) => rarity switch
    {
        Rarity.UltraRare => Oro,
        Rarity.VeryRare => AccentLine(oscuro, acento),
        Rarity.Rare => Platino,
        Rarity.Uncommon => Éxito(oscuro),
        Rarity.Common => TextoTenue(oscuro),
        _ => throw new ArgumentOutOfRangeException(nameof(rarity)),
    };

    public static uint RankColor(Rank rank) => RankColor(rank, true, AccentColor.Morado);

    public static uint RankColor(Rank rank, bool oscuro, AccentColor acento) => rank switch
    {
        Rank.S => Oro,
        Rank.A => Platino,
        Rank.B => AccentLine(oscuro, acento),
        Rank.C => Éxito(oscuro),
        Rank.D => Plata,
        Rank.E or Rank.F => TextoTenue(oscuro),
        _ => throw new ArgumentOutOfRangeException(nameof(rank)),
    };

    public static uint CompletionColor(CompletionBucket bucket, bool oscuro, AccentColor acento) => bucket switch
    {
        CompletionBucket.Complete => Oro,
        CompletionBucket.NearFull => AccentLine(oscuro, acento),
        CompletionBucket.MidHigh => Platino,
        CompletionBucket.MidLow => Éxito(oscuro),
        CompletionBucket.Low => Plata,
        CompletionBucket.Zero => TextoTenue(oscuro),
        _ => throw new ArgumentOutOfRangeException(nameof(bucket)),
    };

    public static uint PlatformColor(Platform plataforma, bool oscuro) => plataforma switch
    {
        Platform.Psn => oscuro ? 0xFF4F86F7 : 0xFF2D64E6,
        Platform.Steam => oscuro ? 0xFF66C0F4 : 0xFF2A475E,
        Platform.RetroAchievements => oscuro ? 0xFFF2A33A : 0xFFB86300,
        Platform.Xbox => oscuro ? 0xFF1E9E3A : 0xFF188A35,
        _ => throw new ArgumentOutOfRangeException(nameof(plataforma)),
    };

    public static uint AccentLine(bool oscuro, AccentColor acento) =>
        oscuro ? Labels.Accent(acento).Bright : Labels.Accent(acento).Fill;

    private static uint Éxito(bool oscuro) => oscuro ? 0xFF34D399 : 0xFF12B76A;

    private static uint TextoTenue(bool oscuro) => oscuro ? 0xFFA39EB8 : 0xFF5B5670;

    public static string FormatLongThousands(long n) => Format.FormatThousands(n);
}
