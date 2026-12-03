// Adapta el calendario de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/Format.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeLogic.kt.
namespace Logros.Presentation.Common;

public static class Instants
{
    // El core representa un desbloqueo sin fecha con el inicio de la época Unix.
    public const long UnknownUnlockTimeMs = 0;

    public static DateTimeOffset ToLocal(long ms, TimeZoneInfo zone) =>
        TimeZoneInfo.ConvertTime(DateTimeOffset.FromUnixTimeMilliseconds(ms), zone);

    public static DateOnly ToLocalDate(long ms, TimeZoneInfo zone) =>
        DateOnly.FromDateTime(ToLocal(ms, zone).DateTime);

    internal static long AtStartOfDay(DateOnly date, TimeZoneInfo zone)
    {
        var inicio = date.ToDateTime(TimeOnly.MinValue);
        if (zone.IsInvalidTime(inicio))
            inicio = FinDelSalto(inicio, zone);

        // Si la medianoche se repite, el desfase mayor corresponde al primer instante.
        var desfase = zone.IsAmbiguousTime(inicio) ? zone.GetAmbiguousTimeOffsets(inicio).Max() : zone.GetUtcOffset(inicio);
        return new DateTimeOffset(inicio, desfase).ToUnixTimeMilliseconds();
    }

    private static DateTime FinDelSalto(DateTime inicio, TimeZoneInfo zona)
    {
        var válida = inicio.AddMinutes(1);
        while (zona.IsInvalidTime(válida))
            válida = válida.AddMinutes(1);

        // La transición puede ocurrir entre dos marcas de minuto.
        var fin = válida.Ticks;
        var inválida = fin - TimeSpan.TicksPerMinute;
        while (fin - inválida > 1)
        {
            var mitad = inválida + (fin - inválida) / 2;
            if (zona.IsInvalidTime(new DateTime(mitad)))
                inválida = mitad;
            else
                fin = mitad;
        }
        return new DateTime(fin);
    }
}
