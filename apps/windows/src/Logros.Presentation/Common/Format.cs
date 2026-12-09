// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/Format.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileLogic.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/parts/StatsFormat.kt.
using System.Globalization;
using Logros.Core.Ffi;
using static System.FormattableString;

namespace Logros.Presentation.Common;

public enum CompletionKind { Platinum, Full, RaCompleted, RaMastered, All }

public sealed record Completion(CompletionKind Kind, long FirstAtMs, long DoneAtMs);

public sealed record CompletionTexts(
    string? Row,
    string? Primary,
    string? Secondary,
    Completion? PrimaryCompletion,
    Completion? SecondaryCompletion = null);

public static class Format
{
    private const string FechaDesconocida = "Fecha desconocida";
    private static readonly string[] Meses = ["ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic"];
    private static readonly NumberFormatInfo Miles = new() { NumberGroupSeparator = "." };

    public static string FormatThousands(int n) => FormatThousands((long)n);

    internal static string FormatThousands(long n) => n.ToString("N0", Miles);

    internal static int? IntStat(Account cuenta, string clave) =>
        int.TryParse(cuenta.NativeStats.GetValueOrDefault(clave), NumberStyles.AllowLeadingSign,
            CultureInfo.InvariantCulture, out var valor) ? valor : null;

    public static string FormatDate(long atMs, TimeZoneInfo zone)
    {
        if (atMs == Instants.UnknownUnlockTimeMs)
            return FechaDesconocida;

        var fecha = Instants.ToLocalDate(atMs, zone);
        return Invariant($"{fecha.Day}/{fecha.Month}/{fecha.Year}");
    }

    public static string FormatAxisDate(long atMs, TimeZoneInfo zone, bool includeYear = false)
    {
        if (atMs == Instants.UnknownUnlockTimeMs)
            return "—";

        var fecha = Instants.ToLocalDate(atMs, zone);
        var mes = Meses[fecha.Month - 1];
        return includeYear ? Invariant($"{fecha.Day} {mes} {fecha.Year % 100}") : Invariant($"{fecha.Day} {mes}");
    }

    public static string FormatYearMonthShort(int year, int month) =>
        Invariant($"{Meses[Math.Clamp(month, 1, 12) - 1]} {year % 100}");

    public static string FormatOneDecimal(double value)
    {
        var décimas = long.CreateSaturating(Math.Max(value, 0) * 10 + 0.5);
        return Invariant($"{décimas / 10},{décimas % 10}");
    }

    public static string? PlaytimeText(int? minutes) =>
        PlaytimeDurationText(minutes) is { } duración
            ? $"{duración} {(minutes is < 60 ? "jugados" : "jugadas")}"
            : null;

    internal static string? PlaytimeDurationText(int? minutes) => minutes switch
    {
        null or <= 0 => null,
        < 60 => Invariant($"{minutes} min"),
        _ => $"{FormatOneDecimal(minutes.Value / 60.0)} h",
    };

    public static string FormatUnlockTime(long atMs, TimeZoneInfo zone)
    {
        if (atMs == Instants.UnknownUnlockTimeMs)
            return FechaDesconocida;

        var fecha = Instants.ToLocal(atMs, zone);
        var hora = (fecha.Hour + 11) % 12 + 1;
        var sufijo = fecha.Hour < 12 ? "a. m." : "p. m.";
        return Invariant($"{fecha.Day}/{fecha.Month}/{fecha.Year} · {hora}:{fecha.Minute:D2} {sufijo}");
    }

    public static string RarityName(Rarity r) => r switch
    {
        Rarity.UltraRare => "Ultra raro",
        Rarity.VeryRare => "Muy raro",
        Rarity.Rare => "Raro",
        Rarity.Uncommon => "Poco común",
        Rarity.Common => "Común",
        _ => throw new ArgumentOutOfRangeException(nameof(r)),
    };

    public static string RarityLabel(double? percent) =>
        percent is double valor ? $"{FormatOneDecimal(valor)}% · {RarityName(LogrosFfiMethods.Rarity(valor))}" : "—";

    public static string? PointsLabel(Platform p, Progress points) =>
        PointsUnit(p) is string unidad ? $"{FormatThousands(points.Earned)}/{FormatThousands(points.Total)} {unidad}" : null;

    internal static string? PointsUnit(Platform plataforma) => plataforma switch
    {
        Platform.Xbox => "G",
        Platform.RetroAchievements => "pts",
        _ => null,
    };

    public static Completion? Completion(Progress @base, long? platinumAtMs, RaGameAward? raAward,
        long? firstUnlockAtMs, long? lastBaseUnlockAtMs)
    {
        if (firstUnlockAtMs is not long primero)
            return null;

        var completado = raAward switch
        {
            { Kind: RaAwardKind.Completed } => new Completion(CompletionKind.RaCompleted, primero, raAward.AtMs),
            { Kind: RaAwardKind.Mastered } => new Completion(CompletionKind.RaMastered, primero, raAward.AtMs),
            not null => null,
            _ when platinumAtMs is long platino => new Completion(CompletionKind.Platinum, primero, platino),
            _ when lastBaseUnlockAtMs is long último && LogrosFfiMethods.IsCompleted(@base, false, null) =>
                new Completion(CompletionKind.Full, primero, último),
            _ => null,
        };
        return completado is { } && completado.DoneAtMs >= primero ? completado : null;
    }

    public static string CompletionText(Completion c) =>
        $"{CompletionLabel(c.Kind)} en {CompletionDurationText(c)}";

    internal static string CompletionDurationText(Completion c) =>
        LogrosFfiMethods.FormatDurationEs(c.DoneAtMs - c.FirstAtMs);

    public static Completion? FullCompletion(Platform plataforma, Progress @base, Progress dlc, RaGameAward? raAward,
        long? firstUnlockAtMs, long? lastUnlockAtMs)
    {
        if (plataforma == Platform.RetroAchievements || raAward is not null ||
            @base.Total == 0 || @base.Earned != @base.Total || dlc.Earned != dlc.Total ||
            firstUnlockAtMs is not long primero || lastUnlockAtMs is not long último || último < primero)
            return null;

        return new Completion(CompletionKind.All, primero, último);
    }

    public static CompletionTexts Completions(Platform plataforma, Progress @base, Progress dlc, long? platinumAtMs, RaGameAward? raAward,
        long? firstUnlockAtMs, long? lastBaseUnlockAtMs, long? lastUnlockAtMs)
    {
        var completadoBase = Completion(@base, platinumAtMs, raAward, firstUnlockAtMs, lastBaseUnlockAtMs);
        var completadoTotal = FullCompletion(plataforma, @base, dlc, raAward, firstUnlockAtMs, lastUnlockAtMs);
        if (completadoTotal is { } total && (dlc.Total > 0 || completadoBase?.Kind != CompletionKind.Platinum))
        {
            var textoTotal = CompletionText(total);
            var platino = completadoBase is { Kind: CompletionKind.Platinum } ? completadoBase : null;
            var textoPlatino = platino is not null ? CompletionText(platino) : null;
            return new CompletionTexts(textoTotal, textoTotal, textoPlatino, total, platino);
        }

        var textoBase = completadoBase is { } hitoBase ? CompletionText(hitoBase) : null;
        return new CompletionTexts(completadoBase?.Kind == CompletionKind.Full ? null : textoBase, textoBase, null, completadoBase);
    }

    internal static string CompletionLabel(CompletionKind tipo) => tipo switch
    {
        CompletionKind.Platinum => "Platino",
        CompletionKind.Full => "100% base",
        CompletionKind.All => "Completado",
        CompletionKind.RaCompleted => Labels.AwardLabel(RaAwardKind.Completed),
        CompletionKind.RaMastered => Labels.AwardLabel(RaAwardKind.Mastered),
        _ => throw new ArgumentOutOfRangeException(nameof(tipo)),
    };

    // La frontera expone el promedio filtrado, pero el porcentaje de una fila incluye el 0 %.
    internal static double? ProgressPercent(Progress progreso) =>
        progreso.Total == 0 ? null : progreso.Earned * 100.0 / progreso.Total;
}
