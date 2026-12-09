// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileScreen.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/parts/{ProfileBanner,ProfileStats,ProfileShowcase,ProfileActivity}.kt.
using System.Collections.ObjectModel;
using System.ComponentModel;
using Logros.App.Controls;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Navigation;
using Logros.Presentation.Profile;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;

namespace Logros.App.Views;

public sealed partial class ProfilePage : Page, IDisposable
{
    private PageVisit? _visita;
    private ProfileViewModel? _modelo;
    private ProfileUi? _estado;
    private readonly ObservableCollection<ProfileActivityRowUi> _actividad = [];
    private int _columnas;
    private int? _límiteRecientes = 10;

    public ProfilePage()
    {
        InitializeComponent();
        Actividad.ItemsSource = _actividad;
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
        _estado = null;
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
        var anterior = _estado;
        _estado = estado;
        if (estado is null)
            return;

        Plataforma.Text = Labels.PlatformLabel(estado.Platform);
        if (anterior is null || anterior.Platform != estado.Platform)
        {
            LogoDePlataforma.Source = new Microsoft.UI.Xaml.Media.Imaging.BitmapImage(PlatformAssets.Logo(estado.Platform));
            PlatformTint.SetPlatform(Plataforma, estado.Platform);
            PlatformTint.SetPlatform(ValorPrincipal, estado.Platform);
            PlatformTint.SetPlatform(ProgresoDeNivel, estado.Platform);
        }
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

        if (anterior is null || !anterior.Stats.SequenceEqual(estado.Stats))
        {
            Indicadores.Children.Clear();
            foreach (var dato in estado.Stats)
            {
                Indicadores.Children.Add(new MetricTile(SímboloIndicador(dato.Label), dato.Label, dato.Value, estado.Platform,
                    dato.Label == "Platinos" ? PlatformAssets.Trophy(Tier.Platinum) : null));
            }
            Distribuir(Indicadores, ColumnasIndicadores);
        }

        SecciónTrofeos.Visibility = Mostrar(psn is not null);
        if (psn is not null && (anterior is not ProfileUi.Psn anteriorPsn || !anteriorPsn.Trophies.SequenceEqual(psn.Trophies)))
        {
            Trofeos.Children.Clear();
            if (psn.Trophies.Count == 0)
                Trofeos.Children.Add(new TextBlock { Text = "—", Style = (Style)Resources["Secundario"] });
            foreach (var (tipo, cantidad) in psn.Trophies)
                Trofeos.Children.Add(new MetricTile("\uE735", NombreTrofeo(tipo), Format.FormatThousands(cantidad),
                    imagen: PlatformAssets.Trophy(tipo)));
            Distribuir(Trofeos, ColumnasIndicadores);
        }

        ActualizarActividad();
    }

    private void ActualizarActividad()
    {
        if (_estado is not { } estado)
            return;

        var totalRecientes = estado.RecentAll.Count;
        SelectorTamaño.Visibility = Mostrar(totalRecientes > 0);
        var visibles = ProfileLogic.TakeRecent(estado.RecentAll, _límiteRecientes);
        ObservableRows.Reconcile(_actividad, visibles, fila => fila.Key, ProfileLogic.SameActivityRow);
        ActividadVacía.Visibility = Mostrar(totalRecientes == 0);
    }

    private void AlCambiarTamañoPágina(object sender, SelectionChangedEventArgs args)
    {
        if (TamañoPágina?.SelectedItem is not ComboBoxItem { Tag: string valor } || !int.TryParse(valor, out var tamaño))
            return;

        var nuevo = tamaño > 0 ? tamaño : (int?)null;
        if (_límiteRecientes == nuevo)
            return;

        _límiteRecientes = nuevo;
        ActualizarActividad();
    }

    private int ColumnasIndicadores => ContenidoPerfil.ActualWidth >= 640 ? 4 : 2;

    private void AlCambiarAnchoDelPerfil(object sender, SizeChangedEventArgs args)
    {
        DistribuirIndicadores();
        var enFila = args.NewSize.Width >= 560;
        Grid.SetColumn(ControlesActividad, enFila ? 1 : 0);
        Grid.SetRow(ControlesActividad, enFila ? 0 : 1);
        ControlesActividad.HorizontalAlignment = enFila ? HorizontalAlignment.Right : HorizontalAlignment.Left;
        ControlesActividad.Margin = enFila ? new Thickness() : new Thickness(0, 6, 0, 0);
    }

    private static string SímboloIndicador(string etiqueta) => etiqueta switch
    {
        "Juegos" => "\uE7FC",
        "Juegos completados" or "Al 100%" or "Completados" => "\uE73E",
        "Platinos" or "Trofeos totales" or "Masterizados" => "\uE735",
        "Gamerscore" or "Puntos (hardcore)" or "Puntos (softcore)" => "\uE718",
        "Últimas 2 semanas" => "\uE823",
        _ => "\uE9D9",
    };

    private void AlCambiarAnchoDeCabecera(object sender, SizeChangedEventArgs args)
    {
        var enFila = args.NewSize.Width >= 540;
        Grid.SetColumn(DatoPrincipal, enFila ? 2 : 1);
        Grid.SetRow(DatoPrincipal, enFila ? 0 : 1);
        DatoPrincipal.HorizontalAlignment = enFila ? HorizontalAlignment.Right : HorizontalAlignment.Left;
    }

    private void DistribuirIndicadores()
    {
        var columnas = ColumnasIndicadores;
        if (_columnas == columnas)
            return;
        _columnas = columnas;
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

    private void AlAbrirJuego(object sender, RoutedEventArgs args)
    {
        if (sender is Button { Tag: GameKey clave })
            _visita?.Navigator.Push(new Dest.GameDetail(clave));
    }

    private void AlAbrirBiblioteca(object sender, RoutedEventArgs args)
    {
        if (_estado is { } perfil)
            _visita?.Navigator.Push(new Dest.PlatformGames(perfil.Platform));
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
