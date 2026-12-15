using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Windows.Foundation;

namespace Logros.App.Controls;

/// <summary>
/// Reparte todo el ancho en columnas iguales y da a cada fila la altura de su elemento más alto. Si en una sola
/// fila quedarían más estrechos que <see cref="MinColumnWidth"/>, van de dos en dos y, en último caso, en una columna.
/// </summary>
public sealed class EqualColumnsPanel : Panel
{
    public double MinColumnWidth { get; set; } = 160;
    public double Spacing { get; set; } = 12;

    protected override Size MeasureOverride(Size availableSize)
    {
        if (Children.Count == 0)
            return new Size(0, 0);

        var columnas = Columnas(availableSize.Width);
        var ancho = double.IsInfinity(availableSize.Width) ? MinColumnWidth : Ancho(availableSize.Width, columnas);
        foreach (var hijo in Children)
            hijo.Measure(new Size(ancho, double.PositiveInfinity));

        var filas = AlturasDeFila(columnas);
        return new Size(ancho * columnas + Spacing * (columnas - 1), filas.Sum() + Spacing * (filas.Length - 1));
    }

    protected override Size ArrangeOverride(Size finalSize)
    {
        if (Children.Count == 0)
            return finalSize;

        var columnas = Columnas(finalSize.Width);
        var ancho = Ancho(finalSize.Width, columnas);
        var filas = AlturasDeFila(columnas);
        double y = 0;
        for (var i = 0; i < Children.Count; i++)
        {
            var columna = i % columnas;
            Children[i].Arrange(new Rect(columna * (ancho + Spacing), y, ancho, filas[i / columnas]));
            if (columna == columnas - 1)
                y += filas[i / columnas] + Spacing;
        }
        return finalSize;
    }

    private int Columnas(double disponible)
    {
        if (Ancho(disponible, Children.Count) >= MinColumnWidth)
            return Children.Count;

        return Children.Count > 1 && Ancho(disponible, 2) >= MinColumnWidth ? 2 : 1;
    }

    private double Ancho(double disponible, int columnas) =>
        Math.Max(0, (disponible - Spacing * (columnas - 1)) / columnas);

    private double[] AlturasDeFila(int columnas) =>
        [.. Children.Chunk(columnas).Select(fila => fila.Max(hijo => hijo.DesiredSize.Height))];
}
