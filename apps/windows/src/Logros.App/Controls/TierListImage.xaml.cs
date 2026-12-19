using System.Globalization;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.TierLists;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Diseño = Logros.Presentation.TierLists.TierListImageLayout;

namespace Logros.App.Controls;

public sealed partial class TierListImage : UserControl
{
    private readonly TaskCompletionSource _carga = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly HashSet<CoverImage> _pendientes = [];
    private bool _logoListo;

    internal TierListImage(TierListView vista, IReadOnlyDictionary<GameKey, string?> arte)
    {
        InitializeComponent();
        Width = Diseño.Width;
        Contenido.Margin = new Thickness(Diseño.Margin);
        Título.Text = vista.Name;
        Pie.Text = "CrossScore · " + DateTime.Today.ToString("dd/MM/yyyy", CultureInfo.InvariantCulture);
        foreach (var nivel in vista.Tiers)
            Niveles.Children.Add(CrearNivel(nivel, arte));
    }

    private Grid CrearNivel(TierListTier nivel, IReadOnlyDictionary<GameKey, string?> arte)
    {
        var fila = new Grid
        {
            Background = (Brush)Resources["FondoNivel"],
            CornerRadius = new CornerRadius(12),
            Height = Diseño.TierHeight(nivel.Games.Length),
        };
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(Diseño.LabelWidth) });
        fila.ColumnDefinitions.Add(new ColumnDefinition());
        var nombre = new TextBlock
        {
            Text = nivel.Name,
            FontSize = nivel.Name.Length switch { <= 3 => 42, <= 14 => 24, _ => 18 },
            FontWeight = Microsoft.UI.Text.FontWeights.SemiBold,
            TextAlignment = TextAlignment.Center,
            TextWrapping = TextWrapping.Wrap,
            IsTextScaleFactorEnabled = false,
            VerticalAlignment = VerticalAlignment.Center,
            Foreground = new SolidColorBrush(TierListTexts.UsesDarkText(nivel.Color)
                ? Microsoft.UI.Colors.Black : Microsoft.UI.Colors.White),
        };
        fila.Children.Add(new Border
        {
            Background = TierListColors.Pincel(nivel.Color),
            Padding = new Thickness(8),
            Child = nombre,
        });

        var portadas = new Canvas { Margin = new Thickness(Diseño.Padding) };
        Grid.SetColumn(portadas, 1);
        fila.Children.Add(portadas);
        var columnas = Diseño.CoversPerRow(Diseño.Width);
        for (var i = 0; i < nivel.Games.Length; i++)
        {
            var juego = nivel.Games[i];
            var portada = CrearPortada(juego, arte.GetValueOrDefault(juego.Game.Key));
            Canvas.SetLeft(portada, i % columnas * (Diseño.CoverWidth + Diseño.Gap));
            Canvas.SetTop(portada, i / columnas * (Diseño.CoverHeight + Diseño.Gap));
            portadas.Children.Add(portada);
        }
        return fila;
    }

    private Grid CrearPortada(TierListGame juego, string? arte)
    {
        var marco = new Grid
        {
            Width = Diseño.CoverWidth,
            Height = Diseño.CoverHeight,
            CornerRadius = new CornerRadius(5),
            Background = (Brush)Resources["FondoPortada"],
        };
        var texto = new TextBlock
        {
            Text = juego.Game.Title,
            TextWrapping = TextWrapping.Wrap,
            TextTrimming = TextTrimming.CharacterEllipsis,
            TextAlignment = TextAlignment.Center,
            IsTextScaleFactorEnabled = false,
            VerticalAlignment = VerticalAlignment.Center,
            Margin = new Thickness(5, 5, 5, juego.Completed ? 32 : 5),
        };
        var imagen = new CoverImage { ShowPlaceholder = false, IsCompleted = juego.Completed };
        if (imagen.SetSources(arte, juego.Game.CoverUrl))
        {
            _pendientes.Add(imagen);
            void AlTerminar(object? sender, EventArgs e)
            {
                imagen.ImageAvailable -= AlTerminar;
                imagen.ImageUnavailable -= AlTerminar;
                if (imagen.LoadedSource is not null)
                    texto.Visibility = Visibility.Collapsed;
                Completar(imagen);
            }
            imagen.ImageAvailable += AlTerminar;
            imagen.ImageUnavailable += AlTerminar;
        }
        marco.Children.Add(texto);
        marco.Children.Add(imagen);
        return marco;
    }

    private void AlCargarLogo(object sender, RoutedEventArgs args) => Completar(null);
    private void AlFallarLogo(object sender, ExceptionRoutedEventArgs args) => Completar(null);

    private void Completar(CoverImage? imagen)
    {
        if (imagen is null)
            _logoListo = true;
        else
            _pendientes.Remove(imagen);
        if (_logoListo && _pendientes.Count == 0)
            _carga.TrySetResult();
    }

    internal async Task EsperarPortadasAsync()
    {
        try { await _carga.Task.WaitAsync(TimeSpan.FromSeconds(10)); }
        catch (TimeoutException)
        {
            // Congela los títulos de respaldo antes de empezar a capturar.
            foreach (var pendiente in _pendientes.ToArray())
                pendiente.SetSources();
        }
    }
}
