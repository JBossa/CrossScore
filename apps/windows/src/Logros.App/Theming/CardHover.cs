using Microsoft.UI.Input;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Animation;
using Windows.Foundation;
using Windows.UI.ViewManagement;

namespace Logros.App.Theming;

/// <summary>
/// Hover de carta coleccionable: al pasar el ratón, la carta se acerca y se inclina hacia el cursor, y un reflejo de luz
/// lo sigue sobre el foil.
/// </summary>
/// <remarks>
/// Va en un contenedor que solo recibe el puntero (<c>IsEnabled</c>); se inclina su primer hijo. Así el borde de la
/// carta inclinada no entra y sale del área del puntero y no parpadea. El reflejo es el descendiente marcado con
/// <c>Glare</c>, con un <see cref="RadialGradientBrush"/> de fondo. Con las animaciones de Windows desactivadas no hace
/// nada.
/// </remarks>
public static class CardHover
{
    public static readonly DependencyProperty IsEnabledProperty =
        DependencyProperty.RegisterAttached("IsEnabled", typeof(bool), typeof(CardHover),
            new PropertyMetadata(false, CambióActivación));

    public static bool GetIsEnabled(DependencyObject objeto) => (bool)objeto.GetValue(IsEnabledProperty);
    public static void SetIsEnabled(DependencyObject objeto, bool activo) => objeto.SetValue(IsEnabledProperty, activo);

    public static readonly DependencyProperty GlareProperty =
        DependencyProperty.RegisterAttached("Glare", typeof(bool), typeof(CardHover), new PropertyMetadata(false));

    public static bool GetGlare(DependencyObject objeto) => (bool)objeto.GetValue(GlareProperty);
    public static void SetGlare(DependencyObject objeto, bool reflejo) => objeto.SetValue(GlareProperty, reflejo);

    /// <summary>Inclinación máxima, en grados, con el cursor en una esquina.</summary>
    internal const double InclinaciónMáxima = 9;

    /// <summary>Cuánto se acerca la carta al espectador (el «levantarse» de la mano).</summary>
    private const double Elevación = 28;

    private const double OpacidadDelReflejo = 0.9;

    private static readonly Lazy<bool> AnimacionesHabilitadas = new(() => new UISettings().AnimationsEnabled);

    private static void CambióActivación(DependencyObject objeto, DependencyPropertyChangedEventArgs args)
    {
        if (objeto is not UIElement contenedor)
            return;

        if ((bool)args.NewValue)
        {
            contenedor.PointerEntered += AlEntrar;
            contenedor.PointerMoved += AlMover;
            contenedor.PointerExited += AlSalir;
            contenedor.PointerCanceled += AlSalir;
            contenedor.PointerCaptureLost += AlSalir;
        }
        else
        {
            contenedor.PointerEntered -= AlEntrar;
            contenedor.PointerMoved -= AlMover;
            contenedor.PointerExited -= AlSalir;
            contenedor.PointerCanceled -= AlSalir;
            contenedor.PointerCaptureLost -= AlSalir;
        }
    }

    /// <summary>Inclinación (alrededor de X y de Y) con el cursor en <paramref name="x"/>, <paramref name="y"/> (0..1).</summary>
    /// <remarks>El lado bajo el cursor se hunde, como si la carta se apretara con el dedo.</remarks>
    internal static (double RotaciónX, double RotaciónY) Inclinación(double x, double y) =>
        ((Math.Clamp(y, 0, 1) - 0.5) * 2 * InclinaciónMáxima, (0.5 - Math.Clamp(x, 0, 1)) * 2 * InclinaciónMáxima);

    private static void AlEntrar(object emisor, PointerRoutedEventArgs args)
    {
        if (args.Pointer.PointerDeviceType == PointerDeviceType.Touch || !AnimacionesHabilitadas.Value ||
            PartesDe(emisor) is not { } partes)
            return;

        partes.Detener();
        Seguir(emisor, args, partes);
        var entrada = new Storyboard();
        Animar(entrada, partes.Proyección, nameof(PlaneProjection.GlobalOffsetZ), Elevación, 180);
        if (partes.Reflejo is { } reflejo)
            Animar(entrada, reflejo, nameof(UIElement.Opacity), OpacidadDelReflejo, 180);
        partes.Iniciar(entrada);
    }

    private static void AlMover(object emisor, PointerRoutedEventArgs args)
    {
        if (args.Pointer.PointerDeviceType != PointerDeviceType.Touch && AnimacionesHabilitadas.Value &&
            PartesDe(emisor) is { } partes)
            Seguir(emisor, args, partes);
    }

    private static void AlSalir(object emisor, PointerRoutedEventArgs args)
    {
        if (PartesDe(emisor) is not { } partes)
            return;

        var salida = new Storyboard();
        Animar(salida, partes.Proyección, nameof(PlaneProjection.RotationX), 0, 320);
        Animar(salida, partes.Proyección, nameof(PlaneProjection.RotationY), 0, 320);
        Animar(salida, partes.Proyección, nameof(PlaneProjection.GlobalOffsetZ), 0, 320);
        if (partes.Reflejo is { } reflejo)
            Animar(salida, reflejo, nameof(UIElement.Opacity), 0, 240);
        partes.Iniciar(salida);
    }

    private static void Seguir(object emisor, PointerRoutedEventArgs args, Partes partes)
    {
        var tamaño = partes.Carta.ActualSize;
        if (tamaño.X <= 0 || tamaño.Y <= 0)
            return;

        // Se mide sobre la carta sin inclinar: la posición no depende de su propia proyección.
        var punto = args.GetCurrentPoint((UIElement)emisor).Position;
        var x = punto.X / tamaño.X;
        var y = punto.Y / tamaño.Y;
        var (rotaciónX, rotaciónY) = Inclinación(x, y);
        partes.Proyección.RotationX = rotaciónX;
        partes.Proyección.RotationY = rotaciónY;
        if (partes.Pincel is { } pincel)
        {
            var centro = new Point(Math.Clamp(x, 0, 1), Math.Clamp(y, 0, 1));
            pincel.Center = centro;
            pincel.GradientOrigin = centro;
        }
    }

    private static void Animar(Storyboard guion, DependencyObject destino, string propiedad, double valor, int milisegundos)
    {
        var animación = new DoubleAnimation
        {
            To = valor,
            Duration = TimeSpan.FromMilliseconds(milisegundos),
            EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut },
            EnableDependentAnimation = true,
        };
        Storyboard.SetTarget(animación, destino);
        Storyboard.SetTargetProperty(animación, propiedad);
        guion.Children.Add(animación);
    }

    private static Partes? PartesDe(object emisor)
    {
        if (emisor is not FrameworkElement contenedor || VisualTreeHelper.GetChildrenCount(contenedor) == 0 ||
            VisualTreeHelper.GetChild(contenedor, 0) is not FrameworkElement carta)
            return null;

        if (carta.Tag is Partes partes)
            return partes;

        var proyección = new PlaneProjection();
        carta.Projection = proyección;
        var reflejo = Buscar(carta);
        partes = new Partes(carta, proyección, reflejo, (reflejo as Microsoft.UI.Xaml.Controls.Border)?.Background as RadialGradientBrush);
        carta.Tag = partes;
        return partes;
    }

    private static FrameworkElement? Buscar(DependencyObject raíz)
    {
        for (var i = 0; i < VisualTreeHelper.GetChildrenCount(raíz); i++)
        {
            var hijo = VisualTreeHelper.GetChild(raíz, i);
            if (hijo is FrameworkElement elemento && GetGlare(elemento))
                return elemento;
            if (Buscar(hijo) is { } encontrado)
                return encontrado;
        }
        return null;
    }

    private sealed class Partes(FrameworkElement carta, PlaneProjection proyección, FrameworkElement? reflejo, RadialGradientBrush? pincel)
    {
        private Storyboard? _actual;

        public FrameworkElement Carta { get; } = carta;
        public PlaneProjection Proyección { get; } = proyección;
        public FrameworkElement? Reflejo { get; } = reflejo;
        public RadialGradientBrush? Pincel { get; } = pincel;

        /// <summary>Para la animación en curso conservando el valor que mostraba, para que nada salte.</summary>
        public void Detener()
        {
            if (_actual is null)
                return;

            var (rotaciónX, rotaciónY, elevación) = (Proyección.RotationX, Proyección.RotationY, Proyección.GlobalOffsetZ);
            var opacidad = Reflejo?.Opacity;
            _actual.Stop();
            _actual = null;
            (Proyección.RotationX, Proyección.RotationY, Proyección.GlobalOffsetZ) = (rotaciónX, rotaciónY, elevación);
            if (Reflejo is not null && opacidad is double valor)
                Reflejo.Opacity = valor;
        }

        public void Iniciar(Storyboard guion)
        {
            Detener();
            // Al terminar, el valor final queda como valor propio: así la inclinación siguiente no compite con la
            // animación que lo sostenía.
            guion.Completed += (_, _) =>
            {
                if (ReferenceEquals(_actual, guion))
                    Detener();
            };
            _actual = guion;
            guion.Begin();
        }
    }
}
