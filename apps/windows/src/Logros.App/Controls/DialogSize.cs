using Microsoft.UI.Xaml;

namespace Logros.App.Controls;

/// <summary>
/// Medidas fijas de los diálogos: no crecen ni encogen según lo que muestran en cada momento.
/// </summary>
internal static class DialogSize
{
    /// <summary>Ancho del contenido de los diálogos de formulario (cabe en el máximo de 548 de <c>ContentDialog</c>).</summary>
    public const double FormWidth = 460;

    /// <summary>Alto de un área desplazable: <paramref name="preferred"/>, salvo que la ventana no dé para tanto.</summary>
    public static double ScrollHeight(XamlRoot root, double preferred, double minimum) =>
        Math.Clamp(root.Size.Height - 170, minimum, preferred);
}
