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

    private static uint Oro(bool oscuro) => oscuro ? 0xFFE8B84A : 0xFF8A5A00;
    private static uint Platino(bool oscuro) => oscuro ? 0xFF9FD3FF : 0xFF28648C;
    private static uint Plata(bool oscuro) => oscuro ? 0xFFC0C4CC : 0xFF566274;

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

    public static string DayPeriodLabel(DayPeriod period) => period switch
    {
        DayPeriod.EarlyMorning => "Madrugada",
        DayPeriod.Morning => "Mañana",
        DayPeriod.Afternoon => "Tarde",
        DayPeriod.Night => "Noche",
        _ => throw new ArgumentOutOfRangeException(nameof(period)),
    };

    public static string DayPeriodRange(DayPeriod period) => period switch
    {
        DayPeriod.EarlyMorning => "12:00 a. m. – 6:00 a. m.",
        DayPeriod.Morning => "6:00 a. m. – 12:00 p. m.",
        DayPeriod.Afternoon => "12:00 p. m. – 6:00 p. m.",
        DayPeriod.Night => "6:00 p. m. – 12:00 a. m.",
        _ => throw new ArgumentOutOfRangeException(nameof(period)),
    };

    public static string DayPeriodShortRange(DayPeriod period) => period switch
    {
        DayPeriod.EarlyMorning => "12–6 a. m.",
        DayPeriod.Morning => "6 a. m.–12 p. m.",
        DayPeriod.Afternoon => "12–6 p. m.",
        DayPeriod.Night => "6 p. m.–12 a. m.",
        _ => throw new ArgumentOutOfRangeException(nameof(period)),
    };

    public static uint DayPeriodColor(DayPeriod period, bool oscuro, AccentColor acento) => period switch
    {
        DayPeriod.EarlyMorning => Platino(oscuro),
        DayPeriod.Morning => Éxito(oscuro),
        DayPeriod.Afternoon => Oro(oscuro),
        DayPeriod.Night => AccentLine(oscuro, acento),
        _ => throw new ArgumentOutOfRangeException(nameof(period)),
    };

    public static string FormatHourRange(uint hour)
    {
        var h = (int)(hour % 24);
        var siguiente = (h + 1) % 24;
        return $"{Hora12(h, conMinutos: true)} – {Hora12(siguiente, conMinutos: true)}";
    }

    public static string FormatHourShort(uint hour) => Hora12((int)(hour % 24), conMinutos: false);

    private static string Hora12(int hora24, bool conMinutos)
    {
        var hora = (hora24 + 11) % 12 + 1;
        var sufijo = hora24 < 12 ? "a. m." : "p. m.";
        return conMinutos ? Invariant($"{hora}:00 {sufijo}") : Invariant($"{hora} {sufijo}");
    }

    public static uint RarityColor(Rarity rarity) => RarityColor(rarity, true, AccentColor.Morado);

    public static uint RarityColor(Rarity rarity, bool oscuro, AccentColor acento) => rarity switch
    {
        Rarity.UltraRare => Oro(oscuro),
        Rarity.VeryRare => AccentLine(oscuro, acento),
        Rarity.Rare => Platino(oscuro),
        Rarity.Uncommon => Éxito(oscuro),
        Rarity.Common => TextoTenue(oscuro),
        _ => throw new ArgumentOutOfRangeException(nameof(rarity)),
    };

    public static uint RankColor(Rank rank) => RankColor(rank, true, AccentColor.Morado);

    public static uint RankColor(Rank rank, bool oscuro, AccentColor acento) => rank switch
    {
        Rank.S => Oro(oscuro),
        Rank.A => Platino(oscuro),
        Rank.B => AccentLine(oscuro, acento),
        Rank.C => Éxito(oscuro),
        Rank.D => Plata(oscuro),
        Rank.E or Rank.F => TextoTenue(oscuro),
        _ => throw new ArgumentOutOfRangeException(nameof(rank)),
    };

    public static uint CompletionColor(CompletionBucket bucket, bool oscuro, AccentColor acento) => bucket switch
    {
        CompletionBucket.Complete => Oro(oscuro),
        CompletionBucket.NearFull => AccentLine(oscuro, acento),
        CompletionBucket.MidHigh => Platino(oscuro),
        CompletionBucket.MidLow => Éxito(oscuro),
        CompletionBucket.Low => Plata(oscuro),
        CompletionBucket.Zero => TextoTenue(oscuro),
        _ => throw new ArgumentOutOfRangeException(nameof(bucket)),
    };

    public static uint PlatformColor(Platform plataforma, bool oscuro) => plataforma switch
    {
        Platform.Psn => oscuro ? 0xFF72ACFF : 0xFF245AB5,
        Platform.Steam => oscuro ? 0xFF7BCBEE : 0xFF176582,
        Platform.RetroAchievements => oscuro ? 0xFFF5B95A : 0xFF875000,
        Platform.Xbox => oscuro ? 0xFF78CF73 : 0xFF216B2B,
        _ => throw new ArgumentOutOfRangeException(nameof(plataforma)),
    };

    public static uint AccentLine(bool oscuro, AccentColor acento) =>
        oscuro ? Labels.Accent(acento).Bright : Labels.Accent(acento).Fill;

    private static uint Éxito(bool oscuro) => oscuro ? 0xFF34D399 : 0xFF16704B;

    private static uint TextoTenue(bool oscuro) => oscuro ? 0xFFA39EB8 : 0xFF5B5670;

    public static string FormatLongThousands(long n) => Format.FormatThousands(n);
}
