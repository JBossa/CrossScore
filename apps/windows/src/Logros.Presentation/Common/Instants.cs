// Adapta el calendario de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/Format.kt.
namespace Logros.Presentation.Common;

public static class Instants
{
    // El core representa un desbloqueo sin fecha con el inicio de la época Unix.
    public const long UnknownUnlockTimeMs = 0;

    public static DateTimeOffset ToLocal(long ms, TimeZoneInfo zone) =>
        TimeZoneInfo.ConvertTime(DateTimeOffset.FromUnixTimeMilliseconds(ms), zone);

    public static DateOnly ToLocalDate(long ms, TimeZoneInfo zone) =>
        DateOnly.FromDateTime(ToLocal(ms, zone).DateTime);
}
