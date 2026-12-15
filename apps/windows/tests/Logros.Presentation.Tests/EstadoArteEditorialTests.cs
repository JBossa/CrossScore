using Logros.App.Views;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class EstadoArteEditorialTests
{
    [Theory]
    [InlineData("portada-nueva", null)]
    [InlineData(null, "banner-nuevo")]
    public void ElErrorSeLimpiaCuandoLlegaArte(string? portada, string? banner)
    {
        var estado = new EstadoArteEditorial();
        Assert.False(estado.DebeLimpiarError(EstadoArteEditorial.Error, null, null));
        Assert.True(estado.DebeLimpiarError(EstadoArteEditorial.Error, portada, banner));
        Assert.False(estado.DebeLimpiarError(EstadoArteEditorial.Error, portada, banner));
        Assert.False(estado.DebeLimpiarError(EstadoArteEditorial.Error, null, null));
    }

    [Fact]
    public void LaRecargaDeArteConservaElMensajeDeBúsqueda()
    {
        var estado = new EstadoArteEditorial();
        Assert.False(estado.DebeLimpiarError(EstadoArteEditorial.Buscando, "portada", "banner"));
        Assert.False(estado.DebeLimpiarError(EstadoArteEditorial.Error, "portada", "banner"));
    }
}
