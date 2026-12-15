namespace Logros.App.Views;

internal sealed class EstadoArteEditorial
{
    public const string Buscando = "Buscando portada y banner…";
    public const string Error = "No se pudo actualizar la portada.";

    private (string? Portada, string? Banner) _arte;

    public bool DebeLimpiarError(string? mensaje, string? portada, string? banner)
    {
        var llegóArte = (portada is not null && portada != _arte.Portada) ||
            (banner is not null && banner != _arte.Banner);
        _arte = (portada, banner);
        return llegóArte && mensaje == Error;
    }
}
