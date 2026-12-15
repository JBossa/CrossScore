using Logros.App.Theming;
using Logros.Presentation.Games;
using Logros.Presentation.Stats;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;

namespace Logros.App.Controls;

public sealed partial class InsigniasVitrina : UserControl
{
    public static readonly DependencyProperty JuegoProperty =
        DependencyProperty.Register(nameof(Juego), typeof(GameRowUi), typeof(InsigniasVitrina),
            new PropertyMetadata(null, (objeto, _) => ((InsigniasVitrina)objeto).ActualizarJuego()));

    private int _espacios = -1;

    public InsigniasVitrina()
    {
        InitializeComponent();
        SizeChanged += (_, _) => ActualizarSellos();
    }

    public GameRowUi? Juego
    {
        get => (GameRowUi?)GetValue(JuegoProperty);
        set => SetValue(JuegoProperty, value);
    }

    private void ActualizarJuego()
    {
        Placa.Visibility = Juego is null ? Visibility.Collapsed : Visibility.Visible;
        Pila.Visibility = Juego is { IsCompleted: true } ? Visibility.Visible : Visibility.Collapsed;
        if (Juego is { Platform: var plataforma })
        {
            Logo.UriSource = PlatformAssets.LogoVitrina(plataforma);
            var color = ThemeApplier.ColorArgb(StatsFormat.PlatformColor(plataforma, oscuro: true));
            color.A = 140;
            Placa.BorderBrush = new SolidColorBrush(color);
        }
        else
            Logo.UriSource = null;

        // Una carta reciclada puede conservar las mismas medidas y recibir otros subsets.
        _espacios = -1;
        ActualizarSellos();
    }

    private void ActualizarSellos()
    {
        var reserva = Placa.Margin.Top + Sello.Height + Pila.Margin.Bottom;
        if (ActualWidth < Pila.Margin.Left + Sello.Width + Placa.Width + Placa.Margin.Right)
            reserva += Placa.Height + Pila.Spacing;
        var paso = SubsetCompletionSeal.Diámetro + Sellos.Spacing;
        var espacios = ActualWidth < Sello.Width + 2 * Pila.Margin.Left ? 0
            : Math.Max(0, (int)((ActualHeight - reserva) / paso));
        if (_espacios == espacios)
            return;

        _espacios = espacios;
        Sellos.Children.Clear();
        if (Juego is { IsCompleted: true } juego)
        {
            var (visibles, restantes) = juego.SellosDeVitrina(espacios);
            if (restantes > 0)
                Sellos.Children.Add(new SubsetCompletionSeal(restantes));

            // El primer subset queda junto al sello principal.
            foreach (var _ in visibles.Reverse())
                Sellos.Children.Add(new SubsetCompletionSeal());
        }
        Sellos.Visibility = Sellos.Children.Count == 0 ? Visibility.Collapsed : Visibility.Visible;
    }
}
