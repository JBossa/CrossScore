// Adapta a Windows la zona local que usa apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/StatsViewModel.kt.
using System.Globalization;

namespace Logros.Core.Hosting;

public static class ZoneIds
{
    public static string ToCoreZoneId(TimeZoneInfo zone)
    {
        if (zone.HasIanaId)
            return zone.Id;
        if (TimeZoneInfo.TryConvertWindowsIdToIanaId(zone.Id, out var iana))
            return iana;

        var desfase = zone.BaseUtcOffset;
        var signo = desfase < TimeSpan.Zero ? "-" : "+";
        return string.Create(CultureInfo.InvariantCulture, $"UTC{signo}{desfase.Duration():hh\\:mm}");
    }

    public static string CurrentIana() => ToCoreZoneId(TimeZoneInfo.Local);
}
