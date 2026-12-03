// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileScreen.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/parts/{ProfileBanner,ProfileStats,ProfileShowcase,ProfileActivity}.kt.
using System.ComponentModel;
using Logros.App.Navigation;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Navigation;
using Logros.Presentation.Profile;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;

namespace Logros.App.Views;

public sealed partial class ProfilePage : Page, IDisposable
{
    private const int LímiteExpositor = 4;
    private const string MensajeErrorExpositor = "No se pudo guardar la vitrina. Inténtalo de nuevo.";
    private PageVisit? _visita;
    private ProfileViewModel? _modelo;
    private ContentDialog? _diálogo;

    public ProfilePage()
    {
        InitializeComponent();
        SizeChanged += (_, _) => DistribuirIndicadores();
    }

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        _visita = (PageVisit)e.Parameter;
        if (_visita.Destination is Dest.Profile perfil)
        {
            _modelo = _visita.Services.CreateProfile(perfil.Platform);
            _modelo.PropertyChanged += CambióElModelo;
            Actualizar();
        }
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => Dispose();

    public void Dispose()
    {
        if (_modelo is not { } modelo)
            return;

        _modelo = null;
        _visita = null;
        _diálogo?.Hide();
        modelo.PropertyChanged -= CambióElModelo;
        modelo.Dispose();
    }

    public static double Porcentaje(double? valor) => valor ?? double.NaN;

    private void CambióElModelo(object? sender, PropertyChangedEventArgs args)
    {
        if (args.PropertyName == nameof(ProfileViewModel.State))
            Actualizar();
    }

    private void Actualizar()
    {
        var estado = _modelo?.State;
        ContenidoPerfil.Visibility = Mostrar(estado is not null);
        if (estado is null)
            return;

        Plataforma.Text = Labels.PlatformLabel(estado.Platform);
        Nombre.Text = estado.Username;
        Avatar.Url = estado.AvatarUrl;
        var steam = estado as ProfileUi.Steam;
        var psn = estado as ProfileUi.Psn;
        Fondo.Url = steam?.ImageUrl;
        Fondo.Visibility = Mostrar(!string.IsNullOrWhiteSpace(Fondo.Url));
        var extra = steam?.BadgesText ?? (estado as ProfileUi.Ra)?.BeatenText;
        PonerTexto(Insignias, extra);
        DatoPrincipal.Visibility = Mostrar(estado.PrimaryStat is not null);
        ValorPrincipal.Text = estado.PrimaryStat?.Value ?? "";
        EtiquetaPrincipal.Text = estado.PrimaryStat?.Label ?? "";
        PonerTexto(DetallePrincipal, steam?.XpText ?? psn?.ProgressText);
        ProgresoDeNivel.Visibility = Mostrar(psn?.LevelProgress is not null);
        ProgresoDeNivel.Value = psn?.LevelProgress ?? 0;

        Indicadores.Children.Clear();
        foreach (var dato in estado.Stats)
        {
            Indicadores.Children.Add(new StackPanel
            {
                Spacing = 3,
                Children =
                {
                    new TextBlock { Text = dato.Value, Style = (Style)Resources["Valor"] },
                    new TextBlock { Text = dato.Label, Style = (Style)Resources["Secundario"] },
                },
            });
        }

        SecciónTrofeos.Visibility = Mostrar(psn is not null);
        Trofeos.Children.Clear();
        if (psn is not null)
        {
            if (psn.Trophies.Count == 0)
                Trofeos.Children.Add(new TextBlock { Text = "—", Style = (Style)Resources["Secundario"] });
            foreach (var (tipo, cantidad) in psn.Trophies)
                Trofeos.Children.Add(new TextBlock { Text = $"{NombreTrofeo(tipo)}: {Format.FormatThousands(cantidad)}" });
        }
        DistribuirIndicadores();

        SecciónExpositor.Visibility = Mostrar(steam is not null);
        Expositor.ItemsSource = steam?.Showcase;
        ExpositorVacío.Visibility = Mostrar(steam?.Showcase.Count == 0);
        EditarExpositor.IsEnabled = _modelo?.ShowcaseCandidates.Count > 0;
        Actividad.ItemsSource = estado.Recent;
        ActividadVacía.Visibility = Mostrar(estado.Recent.Count == 0);
    }

    private void DistribuirIndicadores()
    {
        var columnas = ActualWidth >= 610 ? 4 : 2;
        Distribuir(Indicadores, columnas);
        Distribuir(Trofeos, columnas);
    }

    private static void Distribuir(Grid cuadrícula, int columnas)
    {
        cuadrícula.ColumnDefinitions.Clear();
        cuadrícula.RowDefinitions.Clear();
        for (var i = 0; i < columnas; i++)
            cuadrícula.ColumnDefinitions.Add(new ColumnDefinition());
        for (var i = 0; i < cuadrícula.Children.Count; i++)
        {
            if (i % columnas == 0)
                cuadrícula.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
            var celda = (FrameworkElement)cuadrícula.Children[i];
            Grid.SetRow(celda, i / columnas);
            Grid.SetColumn(celda, i % columnas);
        }
    }

    private async void AlEditarExpositor(object sender, RoutedEventArgs args)
    {
        if (_diálogo is not null || _modelo is not { State: ProfileUi.Steam steam } modelo)
            return;

        try
        {
            ErrorExpositor.IsOpen = false;
            await MostrarExpositorAsync(modelo, steam);
        }
        catch (Exception)
        {
            if (_modelo == modelo)
            {
                ErrorExpositor.Message = MensajeErrorExpositor;
                ErrorExpositor.IsOpen = true;
            }
        }
        finally { _diálogo = null; }
    }

    private async Task MostrarExpositorAsync(ProfileViewModel modelo, ProfileUi.Steam steam)
    {
        var candidatos = modelo.ShowcaseCandidates.Select(entrada => new ListViewItem
        {
            Content = entrada.Game.Title,
            Tag = entrada.Game.Key.ExternalId,
        }).ToArray();
        var orden = steam.Showcase.Select(juego => juego.Key.ExternalId).ToList();
        var lista = new ListView
        {
            SelectionMode = ListViewSelectionMode.Multiple,
            ItemsSource = candidatos,
            MaxHeight = 320,
        };
        foreach (var candidato in candidatos.Where(candidato => orden.Contains((string)candidato.Tag)))
            lista.SelectedItems.Add(candidato);

        var error = new InfoBar
        {
            IsClosable = false,
            Severity = InfoBarSeverity.Error,
            Message = MensajeErrorExpositor,
        };
        var diálogo = new ContentDialog
        {
            XamlRoot = XamlRoot,
            RequestedTheme = ActualTheme,
            Title = "Expositor de completista",
            PrimaryButtonText = "Guardar",
            CloseButtonText = "Cancelar",
            Content = new StackPanel
            {
                Spacing = 8,
                Children =
                {
                    new TextBlock
                    {
                        Text = "Elige hasta 4 juegos. Deja la selección vacía para usar el expositor automático.",
                        TextWrapping = TextWrapping.Wrap,
                    },
                    lista,
                    error,
                },
            },
        };
        var guardando = false;
        diálogo.Closing += (_, cierre) => cierre.Cancel = guardando && _modelo is not null;
        lista.SelectionChanged += (_, cambio) =>
        {
            foreach (var eliminado in cambio.RemovedItems.OfType<ListViewItem>())
                orden.Remove((string)eliminado.Tag);
            foreach (var añadido in cambio.AddedItems.OfType<ListViewItem>())
                orden.Add((string)añadido.Tag);
            diálogo.IsPrimaryButtonEnabled = orden.Count <= LímiteExpositor;
        };
        diálogo.PrimaryButtonClick += async (_, click) =>
        {
            var espera = click.GetDeferral();
            guardando = true;
            diálogo.IsPrimaryButtonEnabled = false;
            lista.IsEnabled = false;
            error.IsOpen = false;
            try
            {
                await modelo.SetShowcaseAsync(orden);
            }
            catch (Exception)
            {
                click.Cancel = true;
                error.IsOpen = true;
            }
            finally
            {
                guardando = false;
                diálogo.IsPrimaryButtonEnabled = orden.Count <= LímiteExpositor;
                lista.IsEnabled = true;
                espera.Complete();
            }
        };

        _diálogo = diálogo;
        await diálogo.ShowAsync();
    }

    private void AlAbrirJuego(object sender, RoutedEventArgs args)
    {
        if (sender is Button { Tag: GameKey clave })
            _visita?.Navigator.Push(new Dest.GameDetail(clave));
    }

    internal static string NombreTrofeo(Tier tipo) => tipo switch
    {
        Tier.Platinum => "Platino",
        Tier.Gold => "Oro",
        Tier.Silver => "Plata",
        Tier.Bronze => "Bronce",
        _ => throw new ArgumentOutOfRangeException(nameof(tipo)),
    };

    private static void PonerTexto(TextBlock bloque, string? texto)
    {
        bloque.Text = texto ?? "";
        bloque.Visibility = Mostrar(!string.IsNullOrEmpty(texto));
    }

    private static Visibility Mostrar(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;
}
