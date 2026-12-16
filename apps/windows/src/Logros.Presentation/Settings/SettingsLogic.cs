using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Sync;
using static System.FormattableString;

namespace Logros.Presentation.Settings;

public sealed record SummaryBadge(string BadgeText, bool HasAttention = false);

public static class SettingsLogic
{
    public static string AccountErrorText(SyncError error) => error.Kind switch
    {
        SyncErrorKind.Network => SyncTexts.NetworkErrorMessage,
        SyncErrorKind.RateLimited => "Demasiadas peticiones; se reintentará en la próxima sincronización.",
        SyncErrorKind.Unexpected => "Error al sincronizar.",
        SyncErrorKind.Unauthorized => "La sesión venció. Vuelve a vincular la cuenta.",
        _ => "Error al sincronizar.",
    };

    public static string AccountSubtitle(bool linked, string? username) =>
        !linked ? "Sin vincular"
        : string.IsNullOrWhiteSpace(username) ? "Cuenta vinculada"
        : username;

    public static SummaryBadge AccountsSummary(int linkedCount, int totalCount, int errorCount)
    {
        var linked = Math.Clamp(linkedCount, 0, Math.Max(0, totalCount));
        if (errorCount > 0)
        {
            var badge = errorCount == 1 ? "1 cuenta requiere atención" : Invariant($"{errorCount} cuentas requieren atención");
            return new SummaryBadge(badge, HasAttention: true);
        }

        var texto = linked switch
        {
            0 => "Ninguna vinculada",
            _ when linked == totalCount => Invariant($"{linked} de {totalCount} vinculadas"),
            1 => Invariant($"1 de {totalCount} vinculada"),
            _ => Invariant($"{linked} de {totalCount} vinculadas"),
        };
        return new SummaryBadge(texto);
    }

    public static SummaryBadge MetadataSummary(bool sgdbConnected, bool sgdbInvalid, bool igdbConnected)
    {
        var activos = (sgdbConnected ? 1 : 0) + (igdbConnected ? 1 : 0);
        if (sgdbConnected && sgdbInvalid)
            return new SummaryBadge("SteamGridDB requiere revisión", HasAttention: true);

        var badge = activos switch
        {
            0 => "Opcionales",
            1 => "1 de 2 conectados",
            _ => "2 de 2 conectados",
        };
        return new SummaryBadge(badge);
    }

    public static SummaryBadge WidgetsSummary(int openCount)
    {
        var abiertos = Math.Max(0, openCount);
        var badge = abiertos switch
        {
            0 => "Ninguno abierto",
            1 => "1 activo",
            _ => Invariant($"{abiertos} activos"),
        };
        return new SummaryBadge(badge);
    }

    public static string? DatabaseSummary(DatabaseStats? stats)
    {
        if (stats is null)
            return null;

        var juegos = stats.GamesTotal == 1 ? "1 juego" : $"{Format.FormatThousands(stats.GamesTotal)} juegos";
        var logros = stats.UnlocksTotal == 1 ? "1 logro desbloqueado" : $"{Format.FormatThousands(stats.UnlocksTotal)} logros desbloqueados";
        var portadas = stats.GamesWithArt == 1 ? "1 portada" : $"{Format.FormatThousands(stats.GamesWithArt)} portadas";
        return $"{juegos} · {logros} · {portadas}";
    }

    public static string? FormatAppVersion(Version? version)
    {
        if (version is null)
            return null;

        var build = Math.Max(0, version.Build);
        return Invariant($"v{version.Major}.{version.Minor}.{build}");
    }
}
