// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/parts/StatsFormat.kt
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
    private const uint Éxito = 0xFF34D399;
    private const uint TextoTenue = 0xFFA39EB8;
    private static readonly uint Acento = Labels.Accent(AccentColor.Morado).Bright;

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

    public static uint RarityColor(Rarity rarity) => rarity switch
    {
        Rarity.UltraRare => Oro,
        Rarity.VeryRare => Acento,
        Rarity.Rare => Platino,
        Rarity.Uncommon => Éxito,
        Rarity.Common => TextoTenue,
        _ => throw new ArgumentOutOfRangeException(nameof(rarity)),
    };

    public static uint RankColor(Rank rank) => rank switch
    {
        Rank.S => Oro,
        Rank.A => Platino,
        Rank.B => Acento,
        Rank.C => Éxito,
        Rank.D => Plata,
        Rank.E or Rank.F => TextoTenue,
        _ => throw new ArgumentOutOfRangeException(nameof(rank)),
    };

    public static string FormatLongThousands(long n) => Format.FormatThousands(n);
}
