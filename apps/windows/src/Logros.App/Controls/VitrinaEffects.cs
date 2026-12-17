using Microsoft.UI.Xaml;
using Windows.Foundation;
using Windows.UI.ViewManagement;

namespace Logros.App.Controls;

/// <summary>
/// Cuándo animar los efectos de una carta de la Vitrina (<see cref="TwinkleSparkles"/>, <see cref="LensFlare"/>): solo
/// mientras se ve en pantalla y con las animaciones de Windows activadas.
/// </summary>
/// <remarks>
/// La cuadrícula mantiene cargadas cartas fuera de la vista, así que no basta con <c>Loaded</c>/<c>Unloaded</c>: se
/// sigue su área visible efectiva. La preferencia de animaciones se lee en cada ciclo, así que desactivarla con la
/// Vitrina abierta detiene los efectos en el siguiente.
/// </remarks>
internal static class VitrinaEffects
{
    private static readonly UISettings Ajustes = new();

    public static bool AnimacionesHabilitadas => Ajustes.AnimationsEnabled;

    /// <summary>Llama a <paramref name="montar"/> cuando <paramref name="elemento"/> entra en la vista y a <paramref name="quitar"/> cuando sale o se descarga.</summary>
    public static void Vigilar(FrameworkElement elemento, Action montar, Action quitar)
    {
        Rect? vista = null;
        // La primera vista efectiva puede llegar antes que el tamaño: con tamaño cero la carta parecería fuera de la
        // vista y nada volvería a evaluarla, así que también se evalúa al cambiar de tamaño.
        void Evaluar()
        {
            if (vista is not { } v)
                return;
            var visible = v.Width > 0 && v.Height > 0 && elemento.ActualWidth > 0 && elemento.ActualHeight > 0 &&
                          v.X < elemento.ActualWidth && v.X + v.Width > 0 &&
                          v.Y < elemento.ActualHeight && v.Y + v.Height > 0;
            if (visible)
                montar();
            else
                quitar();
        }

        elemento.EffectiveViewportChanged += (_, args) =>
        {
            vista = args.EffectiveViewport;
            Evaluar();
        };
        elemento.SizeChanged += (_, _) => Evaluar();
        elemento.Unloaded += (_, _) =>
        {
            // Al reciclar cartas puede llegar después del Loaded de su vuelta (ver ChromeShine).
            if (elemento.IsLoaded)
                return;
            vista = null;
            quitar();
        };
    }
}
