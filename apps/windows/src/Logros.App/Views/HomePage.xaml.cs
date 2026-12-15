// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeScreen.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/home/parts/.
using System.Collections.ObjectModel;
using System.ComponentModel;
using Logros.App.Controls;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Home;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Navigation;
using Logros.Presentation.Shell;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Animation;
using Microsoft.UI.Xaml.Media.Imaging;
using Microsoft.UI.Xaml.Navigation;
using Windows.UI.ViewManagement;

namespace Logros.App.Views;

public sealed partial class HomePage : Page, IDisposable
{
    private PageVisit? _visita;
    private HomeViewModel? _modelo;
    private HomeUi? _estado;
    private const double ProporciónDelBanner = 1920.0 / 620;
    private readonly DispatcherQueueTimer _rotación;
    private XamlRoot? _raíz;
    private readonly bool _animacionesHabilitadas = new UISettings().AnimationsEnabled;
    private bool _reproducciónAutomática;
    private bool _cursorSobreDestacado;
    private readonly Dictionary<string, CoverImage> _arte = new(StringComparer.Ordinal);
    private readonly ObservableCollection<RecentTileUi> _recientes = [];
    private readonly ObservableCollection<ActivityRowUi> _actividad = [];
    private readonly ObservableCollection<PlatformSummaryUi> _plataformas = [];
    private readonly ObservableCollection<SyncAlertUi> _alertas = [];

    public HomePage()
    {
        InitializeComponent();
        _reproducciónAutomática = _animacionesHabilitadas;
        _rotación = DispatcherQueue.CreateTimer();
        _rotación.Interval = TimeSpan.FromSeconds(4);
        _rotación.IsRepeating = true;
        _rotación.Tick += (_, _) => MoverDestacado(1);
        Loaded += AlCargar;
        Unloaded += (_, _) => DesconectarRaíz();
        ActualizarControlDeRotación();
        Recientes.ItemsSource = _recientes;
        Actividad.ItemsSource = _actividad;
        Plataformas.ItemsSource = _plataformas;
        Alertas.ItemsSource = _alertas;
    }

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        _visita = (PageVisit)e.Parameter;
        _modelo = _visita.Services.CreateHome();
        _modelo.PropertyChanged += CambióElModelo;
        Actualizar();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => Dispose();

    public void Dispose()
    {
        DesconectarRaíz();
        if (_modelo is not { } modelo)
            return;

        _modelo = null;
        _visita = null;
        _estado = null;
        modelo.PropertyChanged -= CambióElModelo;
        modelo.Dispose();
    }

    private void CambióElModelo(object? sender, PropertyChangedEventArgs args)
    {
        if (args.PropertyName == nameof(HomeViewModel.State))
            Actualizar();
    }

    private void Actualizar()
    {
        if (_modelo?.State is not { } estado)
            return;

        var anterior = _estado;
        _estado = estado;
        ActualizarDestacado(estado, anterior);
        if (anterior is not null && (anterior with { FeaturedIndex = estado.FeaturedIndex }) == estado)
            return;

        Vincular.IsOpen = estado.Platforms.Count == 0;
        Vincular.Visibility = Mostrar(Vincular.IsOpen);
        Resumen.Visibility = Mostrar(!Vincular.IsOpen);
        Saludo.Text = estado.Greeting ?? "";
        Estado.Text = estado.StatusText;
        Media.Percent = estado.Kpis.MeanPercent ?? double.NaN;
        Platinos.Text = estado.Kpis.PlatinumOrFull;
        Completados.Text = estado.Kpis.Completed;
        Logros.Text = estado.Kpis.TotalUnlocks;
        Semanas.SetCounts(estado.WeeklyActivity);

        ObservableRows.Reconcile(_alertas, estado.Alerts, fila => fila.Platform);
        Alertas.Visibility = Mostrar(estado.Alerts.Count > 0);
        SecciónRecientes.Visibility = Mostrar(estado.Recent.Count > 0);
        ObservableRows.Reconcile(_recientes, estado.Recent, fila => fila.Key);
        SecciónActividad.Visibility = Mostrar(estado.Activity.Count > 0);
        ObservableRows.Reconcile(_actividad, estado.Activity, fila => (fila.Key, fila.Id));
        ObservableRows.Reconcile(_plataformas, estado.Platforms, fila => fila.Platform);
        Objetivo.Tag = estado.NextGoal;
        Objetivo.Visibility = Mostrar(estado.NextGoal is not null);
        SinObjetivo.Visibility = Mostrar(estado.NextGoal is null);
        PortadaObjetivo.Url = estado.NextGoal?.PortraitUrl;
        TextoObjetivo.Text = estado.NextGoal?.Text ?? "";
        ProgresoObjetivo.Value = estado.NextGoal?.Fraction ?? 0;
        if (estado.NextGoal is { } objetivo)
            PlatformTint.SetPlatform(ProgresoObjetivo, objetivo.Key.Platform);
    }

    private void ActualizarDestacado(HomeUi estado, HomeUi? anterior)
    {
        var cantidad = estado.Featured.Count;
        var cambióLaLista = !ReferenceEquals(estado.Featured, anterior?.Featured);
        if (cambióLaLista)
        {
            Destacados.Visibility = Mostrar(cantidad > 0);
            ControlesDelDestacado.Visibility = Mostrar(cantidad > 1);
            if (cantidad == 0)
                _cursorSobreDestacado = false;
            CargarArte(estado.Featured);
            ActualizarRotación();
        }

        if (cantidad == 0 || (!cambióLaLista && estado.FeaturedIndex == anterior?.FeaturedIndex))
            return;

        var destacado = estado.Featured[estado.FeaturedIndex];
        foreach (var (url, imagen) in _arte)
        {
            var visible = url == destacado.HeroUrl;
            Canvas.SetZIndex(imagen, visible ? 1 : 0);
            imagen.Opacity = visible ? 1 : 0;
        }

        var animar = _animacionesHabilitadas && IsLoaded && VerLogrosDestacado.Tag is FeaturedUi previo &&
            previo.Key != destacado.Key;
        VerLogrosDestacado.Tag = destacado;
        TítuloDelDestacado.Text = destacado.Title;
        DetalleDelDestacado.Text = destacado.ProgressText;
        if (PlatformTint.GetPlatform(PlataformaDelDestacado) is not Platform plataforma || plataforma != destacado.Platform)
        {
            LogoDelDestacado.Source = new BitmapImage(PlatformAssets.Logo(destacado.Platform));
            PlataformaDelDestacado.Text = Labels.PlatformLabel(destacado.Platform);
            PlatformTint.SetPlatform(PlataformaDelDestacado, destacado.Platform);
        }
        PlatformTint.SetProgress(ProgresoDelDestacado, destacado.Platform, destacado.IsCompleted);
        AutomationProperties.SetName(ProgresoDelDestacado, destacado.IsCompleted ? "Completado" : "Progreso del juego");
        ProgresoDelDestacado.Visibility = Mostrar(destacado.Percent.HasValue);
        ProgresoDelDestacado.Value = destacado.Percent ?? 0;
        PosiciónDelDestacado.Text = $"{estado.FeaturedIndex + 1} / {cantidad}";
        AutomationProperties.SetName(PosiciónDelDestacado, $"Destacado {estado.FeaturedIndex + 1} de {cantidad}");
        if (animar)
            EntradaDelDestacado.Begin();
    }

    private void CargarArte(IReadOnlyList<FeaturedUi> destacados)
    {
        // Mantener el arte de los destacados listo para que el giro no quite el fondo mientras carga.
        var urls = destacados.Select(juego => juego.HeroUrl).OfType<string>()
            .Where(url => !string.IsNullOrWhiteSpace(url)).ToHashSet(StringComparer.Ordinal);
        foreach (var url in _arte.Keys.Where(url => !urls.Contains(url)).ToArray())
        {
            ArteDeDestacados.Children.Remove(_arte[url]);
            _arte.Remove(url);
        }
        foreach (var url in urls.Where(url => !_arte.ContainsKey(url)))
        {
            var imagen = new CoverImage { ShowPlaceholder = false, Url = url, Opacity = 0 };
            if (_animacionesHabilitadas)
                imagen.OpacityTransition = new ScalarTransition { Duration = TimeSpan.FromMilliseconds(380) };
            ArteDeDestacados.Children.Add(imagen);
            _arte.Add(url, imagen);
        }
    }

    private void AlCambiarAnchoDelDestacado(object sender, SizeChangedEventArgs args)
    {
        var ancho = args.NewSize.Width;
        var compacto = ancho < 320;
        FondoDelDestacado.Width = ancho >= 680 ? Math.Min(1050, ancho * 0.81) : ancho;
        // El alto del arte sigue la proporción de los banners de SteamGridDB (1920×620): una captura o
        // un banner de otra proporción se recorta para llenarlo en vez de estirar el carrusel.
        ArteDeDestacados.Height = FondoDelDestacado.Width / ProporciónDelBanner;
        ArteDeDestacados.Opacity = ancho >= 680 ? 0.92 : 0.55;
        InformaciónDelDestacado.MaxWidth = Math.Max(0, ancho >= 680 ? Math.Min(600, ancho * 0.56) : ancho - 40);
        ProgresoDelDestacado.MaxWidth = InformaciónDelDestacado.MaxWidth;
        Grid.SetRow(ControlesDelDestacado, compacto ? 2 : 1);
        Grid.SetColumnSpan(ControlesDelDestacado, compacto ? 2 : 1);
        Grid.SetColumn(ControlesDelDestacado, compacto ? 0 : 1);
    }

    private void AlCargar(object sender, RoutedEventArgs args)
    {
        _raíz = XamlRoot;
        _raíz.Changed += AlCambiarRaíz;
        ActualizarRotación();
    }

    private void DesconectarRaíz()
    {
        if (_raíz is { } raíz)
            raíz.Changed -= AlCambiarRaíz;
        _raíz = null;
        _cursorSobreDestacado = false;
        _rotación.Stop();
        EntradaDelDestacado.Stop();
    }

    private void AlCambiarRaíz(XamlRoot sender, XamlRootChangedEventArgs args) => ActualizarRotación();

    private void AlEntrarAlDestacado(object sender, PointerRoutedEventArgs args)
    {
        _cursorSobreDestacado = true;
        ActualizarRotación();
    }

    private void AlSalirDelDestacado(object sender, PointerRoutedEventArgs args)
    {
        _cursorSobreDestacado = false;
        ActualizarRotación();
    }

    private void AlCambiarFocoDelDestacado(object sender, RoutedEventArgs args) => ActualizarRotación();

    private void AlAlternarRotación(object sender, RoutedEventArgs args)
    {
        _reproducciónAutomática = !_reproducciónAutomática;
        ActualizarControlDeRotación();
        ActualizarRotación();
    }

    private void ActualizarControlDeRotación()
    {
        var acción = _reproducciónAutomática ? "Pausar rotación automática" : "Reanudar rotación automática";
        IconoDeRotación.Glyph = _reproducciónAutomática ? "\uE769" : "\uE768";
        AutomationProperties.SetName(RotaciónDelDestacado, acción);
        ToolTipService.SetToolTip(RotaciónDelDestacado, acción);
    }

    private void ActualizarRotación()
    {
        var permitir = _reproducciónAutomática && _raíz?.IsHostVisible == true &&
            _estado?.Featured.Count > 1 && !_cursorSobreDestacado && VerLogrosDestacado.FocusState != FocusState.Keyboard;
        if (permitir && !_rotación.IsRunning)
            _rotación.Start();
        else if (!permitir && _rotación.IsRunning)
            _rotación.Stop();
    }

    private void AlCambiarAnchoDelResumen(object sender, SizeChangedEventArgs args)
    {
        var cuadrícula = (Grid)sender;
        var enFila = args.NewSize.Width >= 640;
        var columna = enFila ? 1 : 0;
        if (Grid.GetColumn(TarjetaSemanas) == columna)
            return;

        Grid.SetRow(TarjetaSemanas, enFila ? 0 : 1);
        Grid.SetColumn(TarjetaSemanas, columna);
        cuadrícula.ColumnDefinitions[1].Width = enFila ? new GridLength(1, GridUnitType.Star) : new GridLength(0);
        cuadrícula.ColumnSpacing = enFila ? 12 : 0;
    }

    private void AlRetrocederDestacado(object sender, RoutedEventArgs args) => MoverDestacadoManualmente(-1);

    private void AlAvanzarDestacado(object sender, RoutedEventArgs args) => MoverDestacadoManualmente(1);

    private void MoverDestacadoManualmente(int paso)
    {
        _rotación.Stop();
        MoverDestacado(paso);
        ActualizarRotación();
    }

    private void MoverDestacado(int paso)
    {
        if (_estado is not { Featured.Count: > 1 } estado || _modelo is not { } modelo)
            return;

        var cantidad = estado.Featured.Count;
        var índice = (estado.FeaturedIndex + paso + cantidad) % cantidad;
        modelo.StepFeatured(índice - estado.FeaturedIndex);
    }

    private void AlAbrirJuego(object sender, RoutedEventArgs args)
    {
        var clave = (sender as FrameworkElement)?.Tag switch
        {
            FeaturedUi destacado => destacado.Key,
            RecentTileUi reciente => reciente.Key,
            NextGoalUi objetivo => objetivo.Key,
            _ => null,
        };
        if (clave is not null)
            _visita?.Navigator.Push(new Dest.GameDetail(clave));
    }

    private async void AlAbrirLogro(object sender, RoutedEventArgs args)
    {
        if (_visita is { } visita && sender is Button { Tag: ActivityRowUi fila } botón)
            await visita.OpenAchievement(fila.Logro, botón);
    }

    private void AlAbrirPerfil(object sender, RoutedEventArgs args)
    {
        if (_visita?.Navigator is not { } navegador || ((FrameworkElement)sender).Tag is not Platform plataforma)
            return;

        var perfil = new Dest.Profile(plataforma);
        if (navegador.StackOf(Section.Profiles).FirstOrDefault() == perfil)
            navegador.SelectSection(Section.Profiles, () => perfil);
        else
            navegador.SwitchTo(perfil);
    }

    public static ImageSource LogoDe(Platform plataforma) => new BitmapImage(PlatformAssets.Logo(plataforma));

    // Sin avatar, PersonPicture muestra las iniciales del usuario.
    public static ImageSource? AvatarDe(string? url) =>
        Uri.TryCreate(url, UriKind.Absolute, out var uri) ? new BitmapImage(uri) : null;

    public static string DescribirPlataforma(Platform plataforma, string usuario, string datos) =>
        string.Join(" · ", new[] { Labels.PlatformLabel(plataforma), usuario, datos }.Where(texto => texto.Length > 0));

    private void AlAbrirAjustes(object sender, RoutedEventArgs args) => _visita?.Navigator.SwitchTo(new Dest.Settings());

    private void AlAbrirCuentas(object sender, RoutedEventArgs args) => _visita?.OpenAccounts();

    private static Visibility Mostrar(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;
}
