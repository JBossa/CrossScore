using Logros.Core.Ffi;
using Logros.Presentation.Common;
using static System.FormattableString;

namespace Logros.Presentation.Games;

public sealed record AchievementDetailSource(
    AchievementKey Clave, string Nombre, string Juego, string? Icono = null, Tier? Trofeo = null,
    int? Puntos = null, long? FechaMs = null, double? Rareza = null, string? Contexto = null);

public sealed record AchievementDetailUi(
    string Nombre, string Descripción, string? Icono, string Juego, string? Portada, string? PortadaAlternativa, string Plataforma,
    string? Rareza, Tier? Trofeo, string? Puntos, string? Grupo, string? Fecha,
    double? RarezaPorcentaje = null, Rarity? CategoríaRareza = null, bool EsHardcore = false, bool EsOculto = false,
    string? Subplataforma = null, string? ProgresoDelJuego = null, double? PorcentajeDelJuego = null, string? Contexto = null,
    bool EsJuegoCompletado = false);

public static class AchievementDetailLogic
{
    public static AchievementDetailUi Crear(AchievementDetailSource origen, GameDetailData? datos, TimeZoneInfo zona, GameArt? arte = null)
    {
        var logro = datos?.Achievements.FirstOrDefault(logro => logro.Key == origen.Clave);
        var desbloqueo = datos?.Unlocks.FirstOrDefault(d => d.Achievement == origen.Clave);
        var fecha = desbloqueo?.UnlockedAtMs ?? origen.FechaMs;
        var grupo = datos?.Groups.FirstOrDefault(grupo => !grupo.IsBase && grupo.GroupId == logro?.GroupId);
        var rareza = logro?.GlobalRarityPercent ?? origen.Rareza;
        var categoríaRareza = rareza is double pct ? LogrosFfiMethods.Rarity(pct) : (Rarity?)null;
        var plataforma = origen.Clave.Game.Platform;
        var puntos = (logro?.Points ?? origen.Puntos) is int valor && Format.PointsUnit(plataforma) is string unidad
            ? $"{Format.FormatThousands(valor)} {unidad}"
            : null;
        var esHardcore = plataforma == Platform.RetroAchievements && desbloqueo?.HardcoreAtMs is not null;
        var esOculto = logro?.Hidden == true;
        var subplataforma = string.IsNullOrWhiteSpace(datos?.Game.SubPlatform) ? null : datos!.Game.SubPlatform!.Trim();
        var (progresoJuego, porcentajeJuego, esJuegoCompletado) = CalcularProgresoDelJuego(datos);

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
            fecha is long instante ? Format.FormatUnlockTime(instante, zona) : null,
            rareza,
            categoríaRareza,
            esHardcore,
            esOculto,
            subplataforma,
            progresoJuego,
            porcentajeJuego,
            string.IsNullOrWhiteSpace(origen.Contexto) ? null : origen.Contexto.Trim(),
            esJuegoCompletado);
    }

    private static (string? Texto, double? Porcentaje, bool Completado) CalcularProgresoDelJuego(GameDetailData? datos)
    {
        if (datos is null)
            return (null, null, false);

        var total = datos.Achievements.Length;
        var ganados = datos.Unlocks.Length;
        if (total <= 0 && datos.Summary is { Total: > 0 } resumen)
        {
            total = resumen.Total;
            ganados = resumen.Earned;
        }
        if (total <= 0)
            return (null, null, false);

        var completado = ganados >= total;
        var porcentaje = Math.Clamp(ganados * 100.0 / total, 0.0, 100.0);
        var porcentajeRedondeado = (int)Math.Round(porcentaje, MidpointRounding.AwayFromZero);
        var etiqueta = total == 1 ? "1 logro" : $"{Format.FormatThousands(total)} logros";
        return (Invariant($"{Format.FormatThousands(ganados)} de {etiqueta} · {porcentajeRedondeado}%"), porcentaje, completado);
    }
}
