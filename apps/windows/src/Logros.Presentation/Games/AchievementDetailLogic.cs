using Logros.Core.Ffi;
using Logros.Presentation.Common;

namespace Logros.Presentation.Games;

public sealed record AchievementDetailSource(
    AchievementKey Clave, string Nombre, string Juego, string? Icono = null, Tier? Trofeo = null,
    int? Puntos = null, long? FechaMs = null, double? Rareza = null);

public sealed record AchievementDetailUi(
    string Nombre, string Descripción, string? Icono, string Juego, string? Portada, string? PortadaAlternativa, string Plataforma,
    string? Rareza, Tier? Trofeo, string? Puntos, string? Grupo, string? Fecha);

public static class AchievementDetailLogic
{
    public static AchievementDetailUi Crear(AchievementDetailSource origen, GameDetailData? datos, TimeZoneInfo zona, GameArt? arte = null)
    {
        var logro = datos?.Achievements.FirstOrDefault(logro => logro.Key == origen.Clave);
        var fecha = datos?.Unlocks.FirstOrDefault(desbloqueo => desbloqueo.Achievement == origen.Clave)?.UnlockedAtMs
            ?? origen.FechaMs;
        var grupo = datos?.Groups.FirstOrDefault(grupo => !grupo.IsBase && grupo.GroupId == logro?.GroupId);
        var rareza = logro?.GlobalRarityPercent ?? origen.Rareza;
        var plataforma = origen.Clave.Game.Platform;
        var puntos = (logro?.Points ?? origen.Puntos) is int valor && Format.PointsUnit(plataforma) is string unidad
            ? $"{Format.FormatThousands(valor)} {unidad}"
            : null;
        return new AchievementDetailUi(
            logro?.Name ?? origen.Nombre,
            logro is null ? "No se pudo cargar la descripción."
                : string.IsNullOrWhiteSpace(logro.Description) ? "Este logro no tiene descripción." : logro.Description,
            logro?.IconUrl ?? origen.Icono,
            datos?.Game.Title ?? origen.Juego,
            arte?.PortraitThumbUrl ?? arte?.PortraitUrl,
            datos?.Game.CoverUrl,
            Labels.PlatformLabel(plataforma),
            rareza is double porcentaje ? Format.RarityLabel(porcentaje) : null,
            logro?.Tier ?? origen.Trofeo,
            puntos,
            grupo?.Name,
            fecha is long instante ? Format.FormatUnlockTime(instante, zona) : null);
    }
}
