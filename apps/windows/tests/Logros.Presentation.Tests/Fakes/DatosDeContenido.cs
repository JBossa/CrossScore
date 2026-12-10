using Logros.Core.Ffi;

namespace Logros.Presentation.Tests.Fakes;

internal static class DatosDeContenido
{
    public const string GrupoBase = "base";

    public static Account Cuenta(Platform plataforma, string usuario) =>
        new(plataforma, "id", usuario, null, []);

    public static Game Juego(Platform plataforma, string id, string título, string? portada = null,
        string? consola = null) =>
        new(new(plataforma, id), título, portada, null, consola, null, null);

    public static Achievement Logro(Game juego, string id, int orden = 1, string grupo = GrupoBase,
        double? rareza = null, bool oculto = false, Tier? tipo = null, int? puntos = null, string? icono = null,
        string? nombre = null) =>
        new(new(juego.Key, id), grupo, nombre ?? $"A{id}", "Descripción", icono, tipo, puntos, rareza, oculto, orden);

    public static AchievementGroup Base(Game juego) => new(juego.Key, GrupoBase, "Base", true);

    public static GameDetailInput Detalle(Game juego, long fecha, Achievement[] logros, Unlock[] desbloqueos,
        AchievementGroup[]? grupos = null, long? actividad = null) =>
        new(juego, grupos ?? [Base(juego)], logros, desbloqueos, fecha, actividad ?? fecha, null, null, []);
}
