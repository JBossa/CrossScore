using Logros.Core.Ffi;
using Logros.Presentation.Games;
using Xunit;

namespace Logros.Presentation.Tests;

public class AchievementDetailLogicTests
{
    private static readonly GameKey Juego = new(Platform.Psn, "astro");
    private static readonly AchievementKey Clave = new(Juego, "correcto");

    [Theory]
    [InlineData("Encuentra las tres piezas\ny vuelve al inicio.", "Encuentra las tres piezas\ny vuelve al inicio.")]
    [InlineData("", "Este logro no tiene descripción.")]
    [InlineData("  ", "Este logro no tiene descripción.")]
    public void EligeElLogroPorClaveYDescribeLosDesbloqueosOcultos(string descripción, string texto)
    {
        var datos = new GameDetailData(new Game(Juego, "Astro", "portada", null, null, null, null),
            null, null, true, [new AchievementGroup(Juego, "dlc", "Expansión", false)],
            [
                new Achievement(new AchievementKey(Juego, "otro"), "dlc", "Tesoro", "Otro", null, null, null, null, false, 0),
                new Achievement(Clave, "dlc", "Tesoro", descripción, "icono", Tier.Gold, null, 2.5, true, 1),
            ], [new Unlock(Clave, 0, null)], null, []);
        var origen = new AchievementDetailSource(Clave, "Tesoro", "Astro");

        var modelo = AchievementDetailLogic.Crear(origen, datos, TimeZoneInfo.Utc);

        Assert.Equal(texto, modelo.Descripción);
        Assert.Equal("2,5% · Ultra raro", modelo.Rareza);
        Assert.Equal("Fecha desconocida", modelo.Fecha);
        Assert.Equal("Expansión", modelo.Grupo);
        Assert.Null(modelo.Portada);
        Assert.Equal("portada", modelo.PortadaAlternativa);
        Assert.Equal("arte", AchievementDetailLogic.Crear(origen, datos, TimeZoneInfo.Utc,
            new GameArt(null, null, null, "arte", null)).Portada);
        Assert.Equal("icono", modelo.Icono);
        Assert.Equal(Tier.Gold, modelo.Trofeo);
    }

    [Fact]
    public void ConservaLosDatosDeLaFilaSiNoHayDetalle()
    {
        var clave = new AchievementKey(new GameKey(Platform.Xbox, "halo"), "p1");
        var origen = new AchievementDetailSource(clave, "Logro", "Halo", Puntos: 50, FechaMs: 1_700_000_000_000);
        var modelo = AchievementDetailLogic.Crear(origen, null, TimeZoneInfo.Utc);

        Assert.Equal("No se pudo cargar la descripción.", modelo.Descripción);
        Assert.Equal("50 G", modelo.Puntos);
        Assert.Equal("14/11/2023 · 10:13 p. m.", modelo.Fecha);
        Assert.Null(modelo.Rareza);
        Assert.Null(modelo.Grupo);
    }
}
