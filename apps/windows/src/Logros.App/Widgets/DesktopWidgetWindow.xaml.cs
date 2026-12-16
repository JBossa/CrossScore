using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Runtime.InteropServices;
using System.Text.Json;
using Logros.App.Composition;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Logros.Presentation.Home;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Shell;
using Logros.Presentation.Sync;
using Logros.Presentation.Widgets;
using Microsoft.UI;
using Microsoft.UI.Composition;
using Microsoft.UI.Composition.SystemBackdrops;
using Microsoft.UI.Input;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.Graphics;
using WinRT;
using WinRT.Interop;
using static System.FormattableString;

namespace Logros.App.Widgets;

public sealed record BacklogWidgetRow(string Rank, string Name, string? CoverUrl, string PlatformText, ImageSource? PlatformIcon)
{
    public Visibility HasPlatformIcon => PlatformIcon is not null ? Visibility.Visible : Visibility.Collapsed;
}

public sealed partial class DesktopWidgetWindow : Window
{
    private const int BacklogMaxItems = 6;
    private const int SmCxDrag = 68;
    private const int SmCyDrag = 69;
    private const uint WmNcCalcSize = 0x0083;
    private const uint WmNcDestroy = 0x0082;
    private const uint SwpNoSize = 0x0001;
    private const uint SwpNoMove = 0x0002;
    private const uint SwpNoZOrder = 0x0004;
    private const uint SwpNoActivate = 0x0010;
    private const uint SwpFrameChanged = 0x0020;
    private const int DwmwaUseImmersiveDarkMode = 20;
    private const int DwmwaWindowCornerPreference = 33;
    private const int DwmwaBorderColor = 34;
    private const int DwmwcpRound = 2;
    private const int DwmwaColorNone = unchecked((int)0xFFFFFFFE);

    private readonly AppServices _servicios;
    private readonly MainWindow _principal;
    private readonly ThemeApplier _tema;
    private readonly OverlappedPresenter _presentador;
    private readonly SubclassProc _procedimientoDeVentana;
    private readonly CancellationTokenSource _vida = new();
    private readonly SearchDebouncer _guardarPosición = new(TimeSpan.FromMilliseconds(350));
    private readonly ObservableCollection<ActivityRowUi> _logros = [];
    private DesktopAcrylicController? _acrílico;
    private SystemBackdropConfiguration? _configAcrílico;
    private HomeViewModel? _inicio;
    private IDisposable? _vitrina;
    private WidgetDrag? _arrastre;
    private bool _posicionandoInicial;
    private bool _menúAbierto;

    internal DesktopWidgetWindow(AppServices servicios, MainWindow principal, DesktopWidgetKind kind, WidgetPlacement placement)
    {
        InitializeComponent();
        Kind = kind;
        _servicios = servicios;
        _principal = principal;
        Title = $"CrossScore · {DesktopWidgetKinds.Title(kind)}";
        TítuloWidget.Text = DesktopWidgetKinds.ShortTitle(kind);
        var rutaIcono = Path.Combine(AppContext.BaseDirectory, "Assets", "crossscore.ico");
        if (File.Exists(rutaIcono))
            AppWindow.SetIcon(rutaIcono);

        _tema = new ThemeApplier(Raíz, servicios.Appearance, AppWindow.TitleBar);
        _presentador = OverlappedPresenter.Create();
        _procedimientoDeVentana = AlRecibirMensaje;
        if (!SetWindowSubclass(WindowNative.GetWindowHandle(this), _procedimientoDeVentana, 0, 0))
            Log.Warn("widget", "No se pudo quitar el marco de la ventana del widget.");
        ConfigurarVentanaSinBordes(placement);
        ConfigurarFondoAcrílico();
        AplicarEstiloSinBordesDwm();
        Activated += AlActivarVentana;
        Raíz.ActualThemeChanged += AlCambiarTema;
        servicios.Shell.PropertyChanged += CambióLaBarra;
        AppWindow.Changed += AlCambiarVentana;
        Closed += AlCerrar;

        InicializarContenido();
        ActualizarBarra();
    }

    internal DesktopWidgetKind Kind { get; }
    internal bool ClosedByUser { get; private set; }

    internal void CerrarDesdeControl() => CerrarPorUsuario();

    private void ConfigurarVentanaSinBordes(WidgetPlacement placement)
    {
        _presentador.IsMaximizable = false;
        _presentador.IsMinimizable = false;
        _presentador.IsResizable = false;
        _presentador.SetBorderAndTitleBar(hasBorder: false, hasTitleBar: false);
        _presentador.IsAlwaysOnTop = placement.AlwaysOnTop;
        AppWindow.SetPresenter(_presentador);
        AppWindow.IsShownInSwitchers = false;
        Fijar.IsChecked = placement.AlwaysOnTop;

        _posicionandoInicial = true;
        try
        {
            ColocarVentana(placement);
        }
        finally
        {
            _posicionandoInicial = false;
        }
    }

    private void AplicarEstiloSinBordesDwm()
    {
        var hwnd = WindowNative.GetWindowHandle(this);

        // Obliga a Windows a recalcular el marco; AlRecibirMensaje lo deja en cero.
        _ = SetWindowPos(hwnd, 0, 0, 0, 0, 0, SwpNoMove | SwpNoSize | SwpNoZOrder | SwpNoActivate | SwpFrameChanged);

        var márgenes = new Margins { Left = -1, Right = -1, Top = -1, Bottom = -1 };
        _ = DwmExtendFrameIntoClientArea(hwnd, ref márgenes);

        var oscuro = Raíz.ActualTheme == ElementTheme.Dark ? 1 : 0;
        _ = DwmSetWindowAttribute(hwnd, DwmwaUseImmersiveDarkMode, ref oscuro, sizeof(int));
        var redondeado = DwmwcpRound;
        _ = DwmSetWindowAttribute(hwnd, DwmwaWindowCornerPreference, ref redondeado, sizeof(int));
        var sinBorde = DwmwaColorNone;
        _ = DwmSetWindowAttribute(hwnd, DwmwaBorderColor, ref sinBorde, sizeof(int));
    }

    private void AlActivarVentana(object sender, WindowActivatedEventArgs args) => AplicarEstiloSinBordesDwm();

    // El presentador de WinUI vuelve a poner WS_DLGFRAME aunque se pida sin borde, y Windows pinta ese
    // marco no cliente de blanco. Responder 0 a WM_NCCALCSIZE hace que el área cliente ocupe toda la ventana.
    private nint AlRecibirMensaje(nint hwnd, uint mensaje, nuint wParam, nint lParam, nuint id, nuint datos)
    {
        if (mensaje == WmNcCalcSize)
            return 0;
        if (mensaje == WmNcDestroy)
            _ = RemoveWindowSubclass(hwnd, _procedimientoDeVentana, id);
        return DefSubclassProc(hwnd, mensaje, wParam, lParam);
    }

    private void ConfigurarFondoAcrílico()
    {
        if (DesktopAcrylicController.IsSupported())
        {
            _configAcrílico = new SystemBackdropConfiguration
            {
                // Mantiene el efecto translúcido incluso cuando el widget reposa en segundo plano sobre el escritorio.
                IsInputActive = true,
                Theme = TemaDelFondo(Raíz.ActualTheme),
            };
            _acrílico = new DesktopAcrylicController
            {
                Kind = DesktopAcrylicKind.Thin,
            };
            _acrílico.AddSystemBackdropTarget(this.As<ICompositionSupportsSystemBackdrop>());
            _acrílico.SetSystemBackdropConfiguration(_configAcrílico);
        }
        else
        {
            Raíz.Background = (Brush)Application.Current.Resources["SolidBackgroundFillColorBaseBrush"];
        }
    }

    private void ColocarVentana(WidgetPlacement placement)
    {
        var área = placement is { X: int guardadoX, Y: int guardadoY }
            ? DisplayArea.GetFromPoint(new PointInt32(guardadoX, guardadoY), DisplayAreaFallback.Nearest).WorkArea
            : DisplayArea.GetFromWindowId(AppWindow.Id, DisplayAreaFallback.Nearest).WorkArea;
        var dpi = Math.Max(96u, GetDpiForWindow(WindowNative.GetWindowHandle(this)));
        var (x, y, ancho, alto) = WidgetLayoutStore.DefaultBounds(Kind, área.Width, área.Height, dpi);
        (x, y) = WidgetLayoutStore.ClampToArea(placement.X ?? área.X + x, placement.Y ?? área.Y + y,
            ancho, alto, área.X, área.Y, área.Width, área.Height);
        AppWindow.MoveAndResize(new RectInt32(x, y, ancho, alto));
    }

    private void InicializarContenido()
    {
        switch (Kind)
        {
            case DesktopWidgetKind.Activity:
                VistaActividad.Visibility = Visibility.Visible;
                Logros.ItemsSource = _logros;
                _inicio = _servicios.CreateHome();
                _inicio.PropertyChanged += CambiaronDatosActividad;
                ActualizarActividad();
                break;

            case DesktopWidgetKind.Stats:
                ConfigurarBarraFlotante();
                VistaEstadísticas.Visibility = Visibility.Visible;
                CargandoStats.IsActive = true;
                _vitrina = _servicios.ObserveStats(ActualizarEstadísticas);
                break;

            case DesktopWidgetKind.Showcase:
                ConfigurarBarraFlotante();
                VistaVitrina.Visibility = Visibility.Visible;
                AplicarEstiloVitrina();
                CargandoVitrina.IsActive = true;
                _vitrina = _servicios.ObserveShowcase(ActualizarVitrina);
                break;

            case DesktopWidgetKind.Backlog:
                VistaBacklog.Visibility = Visibility.Visible;
                _servicios.Backlog.Changed += AlCambiarBacklog;
                _ = CargarBacklogAsync();
                break;
        }
    }

    private void CambiaronDatosActividad(object? sender, PropertyChangedEventArgs args)
    {
        if (args.PropertyName == nameof(HomeViewModel.State))
            ActualizarActividad();
    }

    private void CambióLaBarra(object? sender, PropertyChangedEventArgs args)
    {
        if (args.PropertyName is nameof(ShellViewModel.Sync) or nameof(ShellViewModel.IsSyncing) or nameof(ShellViewModel.Profiles))
            ActualizarBarra();
    }

    private void AlCambiarBacklog() => DispatcherQueue.TryEnqueue(() => _ = CargarBacklogAsync());

    private void ActualizarActividad()
    {
        var estado = _inicio?.State;
        CargandoActividad.IsActive = estado is null;
        CargandoActividad.Visibility = Mostrar(estado is null);
        VincularActividad.Visibility = Mostrar(estado is { Platforms.Count: 0 });
        SinJuegos.Visibility = Mostrar(estado is { Platforms.Count: > 0, Featured.Count: 0 });
        if (estado is null)
            return;

        var último = estado.Featured.FirstOrDefault();
        Juego.Visibility = Mostrar(último is not null);
        if (último is not null)
        {
            var arte = estado.Recent.FirstOrDefault(fila => fila.Key == último.Key);
            Carátula.SetSources(arte?.PortraitUrl, arte?.CoverUrl);
            AbrirJuego.Tag = último.Key;
            TítuloJuego.Text = último.Title;
            ProgresoJuego.Text = $"{Labels.PlatformLabel(último.Platform)} · {último.ProgressText}";
            Avance.Visibility = Mostrar(último.Percent.HasValue);
            Avance.Value = último.Percent ?? 0;
            PlatformTint.SetProgress(Avance, último.Platform, último.IsCompleted);
        }

        Meta.Visibility = Mostrar(estado.NextGoal is { } meta && meta.Key != último?.Key);
        Meta.Tag = estado.NextGoal?.Key;
        TextoMeta.Text = estado.NextGoal?.Text ?? "";

        ObservableRows.Reconcile(_logros, estado.Activity.Take(3).ToArray(), fila => (fila.Key, fila.Id));
        Actividad.Visibility = Mostrar(_logros.Count > 0);
    }

    private void ConfigurarBarraFlotante()
    {
        PanelWidget.VerticalAlignment = VerticalAlignment.Top;
        PanelWidget.HorizontalAlignment = HorizontalAlignment.Right;
        PanelWidget.Padding = new Thickness(4);
        TítuloWidget.Visibility = Visibility.Collapsed;
        ContenidoDesplazable.Visibility = Visibility.Collapsed;
    }

    private void ActualizarEstadísticas(ShowcaseWidget vitrina)
    {
        CargandoStats.IsActive = false;
        CargandoStats.Visibility = Visibility.Collapsed;
        VincularStats.Visibility = Mostrar(vitrina.Accounts.Length == 0);
        ContenidoStats.Visibility = Mostrar(vitrina.Accounts.Length > 0);
        AnilloCompletado.Percent = vitrina.MeanCompletion ?? double.NaN;
        var media = SyncTexts.PercentLabel(vitrina.MeanCompletion);
        StatsMedia.Text = media.TrimEnd('%');
        StatsSímbolo.Text = media.EndsWith('%') ? "%" : "";
        Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(ProgresoGlobal, $"Ver estadísticas, progreso medio global {media}");

        StatsCompletados.Text = Format.FormatThousands(vitrina.Total);
        UnidadCompletados.Text = vitrina.Total == 1 ? "juego\nal 100 %" : "juegos\nal 100 %";
        Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(ResumenStats,
            $"Abrir la vitrina, {StatsCompletados.Text} {UnidadCompletados.Text.Replace('\n', ' ')}");
        StatsLogros.Text = Format.FormatThousands(vitrina.TotalUnlocks);
        UnidadLogros.Text = vitrina.TotalUnlocks == 1 ? "logro" : "logros";
        StatsRacha.Text = Format.FormatThousands(vitrina.LongestStreakDays);
        UnidadRacha.Text = vitrina.LongestStreakDays == 1 ? "día de racha récord" : "días de racha récord";
        if (FilasPlataformas.ItemsSource is not ShowcaseAccount[] cuentas || !cuentas.SequenceEqual(vitrina.Accounts))
            FilasPlataformas.ItemsSource = vitrina.Accounts;
    }

    private void ActualizarVitrina(ShowcaseWidget vitrina)
    {
        CargandoVitrina.IsActive = false;
        CargandoVitrina.Visibility = Visibility.Collapsed;
        VincularVitrina.Visibility = Mostrar(vitrina.Accounts.Length == 0);
        ContenidoVitrina.Visibility = Mostrar(vitrina.Accounts.Length > 0);

        VitrinaTotal.Text = Format.FormatThousands(vitrina.Total);
        VitrinaUnidad.Text = vitrina.Total == 1 ? "Juego al 100 %" : "Juegos al 100 %";
        Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(ResumenVitrina,
            $"Abrir la vitrina, {VitrinaTotal.Text} {VitrinaUnidad.Text}");
        PíldoraSubsetsVitrina.Visibility = Mostrar(vitrina.Subsets > 0);
        if (vitrina.Subsets > 0)
            VitrinaSubsets.Text = vitrina.SubsetsText;

        var recientes = vitrina.Recent;
        VitrinaSinJuegos.Visibility = Mostrar(recientes.Length == 0);
        GaleríaVitrina.Visibility = Mostrar(recientes.Length > 0);

        ConfigurarCartaVitrina(CartaVitrina1, PortadaVitrina1, recientes.Length > 0 ? recientes[0] : null);
        ConfigurarCartaVitrina(CartaVitrina2, PortadaVitrina2, recientes.Length > 1 ? recientes[1] : null);
        ConfigurarCartaVitrina(CartaVitrina3, PortadaVitrina3, recientes.Length > 2 ? recientes[2] : null);

        // Con 2 portadas se forma un par equilibrado; con 3, un tríptico simétrico alrededor de la #1.
        TransformCarta1.TranslateX = recientes.Length == 2 ? 26 : 0;
        TransformCarta2.TranslateX = recientes.Length == 2 ? -42 : -69;
        TransformCarta2.Rotation = recientes.Length == 2 ? -5 : -6;
        TransformCarta3.TranslateX = 69;
        TransformCarta3.Rotation = 6;

        if (PlataformasVitrina.ItemsSource is not ShowcaseAccount[] cuentas || !cuentas.SequenceEqual(vitrina.Accounts))
            PlataformasVitrina.ItemsSource = vitrina.Accounts;
    }

    private static void ConfigurarCartaVitrina(Button botón, Controls.CoverImage portada, ShowcaseGame? juego)
    {
        botón.Visibility = Mostrar(juego is not null);
        if (juego is null)
            return;

        botón.Tag = juego.Key;
        Microsoft.UI.Xaml.Automation.AutomationProperties.SetName(botón, juego.Description);
        ToolTipService.SetToolTip(botón, juego.Description);
        portada.SetSources(juego.PortraitUrl, juego.CoverUrl);
    }

    public static ImageSource? AvatarCuenta(string? url) =>
        Uri.TryCreate(url, UriKind.Absolute, out var uri)
            ? new BitmapImage { DecodePixelType = DecodePixelType.Logical, DecodePixelWidth = 44, UriSource = uri }
            : null;

    public static Uri LogoCuenta(Platform plataforma) => PlatformAssets.LogoVitrina(plataforma);
    public static bool LogoMonocromo(Platform plataforma) => plataforma is Platform.Psn or Platform.Xbox;
    public static double OpacidadConteo(int completados) => completados > 0 ? 1.0 : 0.6;

    private void AplicarEstiloVitrina()
    {
        var oscuro = Raíz.ActualTheme == ElementTheme.Dark;
        ReflejoRepisaInicio.Color = ThemeApplier.ColorArgb(oscuro ? 0x3ADAE6F4u : 0x284B5565u);
        ReflejoRepisaFin.Color = ThemeApplier.ColorArgb(oscuro ? 0x00DAE6F4u : 0x004B5565u);
        RepisaVitrinaBorde.Color = ThemeApplier.ColorArgb(oscuro ? 0x52DCE4F0u : 0x446B7280u);
        RepisaVitrinaBorde2.Color = ThemeApplier.ColorArgb(oscuro ? 0x52DCE4F0u : 0x446B7280u);
        RepisaVitrinaCentro.Color = ThemeApplier.ColorArgb(oscuro ? 0xC8F0F4FAu : 0x904B5565u);

        var sombraAla = new SolidColorBrush(ThemeApplier.ColorArgb(oscuro ? 0x44000000u : 0x16000000u));
        SombraCarta2.Background = sombraAla;
        SombraCarta3.Background = sombraAla;
        var veloAla = new SolidColorBrush(ThemeApplier.ColorArgb(oscuro ? 0x22000000u : 0x0A000000u));
        VeloCarta2.Background = veloAla;
        VeloCarta3.Background = veloAla;
        SombraCarta1Exterior.Background = new SolidColorBrush(ThemeApplier.ColorArgb(oscuro ? 0x44000000u : 0x10000000u));
        SombraCarta1Interior.Background = new SolidColorBrush(ThemeApplier.ColorArgb(oscuro ? 0x5C000000u : 0x1C000000u));
    }

    private async Task CargarBacklogAsync()
    {
        try
        {
            var lista = await _servicios.Backlog.LoadAsync();
            if (_vida.IsCancellationRequested)
                return;

            CargandoBacklog.IsActive = false;
            CargandoBacklog.Visibility = Visibility.Collapsed;
            BacklogVacío.Visibility = Mostrar(lista.Length == 0);
            TarjetaBacklog.Visibility = Mostrar(lista.Length > 0);
            if (lista.Length == 0)
                return;

            ListaBacklog.ItemsSource = lista.Take(BacklogMaxItems).Select((entry, i) => new BacklogWidgetRow(
                Invariant($"{i + 1}"),
                entry.Game.Name,
                entry.Game.CoverUrl,
                entry.PlanText,
                entry.AppPlatform is { } plataforma ? new BitmapImage(PlatformAssets.Logo(plataforma)) : null)).ToArray();

            var restantes = lista.Length - BacklogMaxItems;
            MásEnBacklog.Content = restantes == 1 ? "+1 juego más en Backlog" : Invariant($"+{restantes} juegos más en Backlog");
            MásEnBacklog.Visibility = Mostrar(restantes > 0);
        }
        catch (Exception error) when (error is CoreException or JsonException)
        {
            if (!_vida.IsCancellationRequested)
            {
                Log.Error("widget", "No se pudo cargar el backlog en el widget.", error);
                CargandoBacklog.IsActive = false;
                CargandoBacklog.Visibility = Visibility.Collapsed;
                BacklogVacío.Visibility = Visibility.Visible;
            }
        }
    }

    private void ActualizarBarra()
    {
        var estado = _servicios.Shell.Sync;
        ToolTipService.SetToolTip(PuntoSync, estado.Text);
        PuntoSync.Fill = new SolidColorBrush(estado.Dot switch
        {
            SyncDot.Ok => Colors.SeaGreen,
            SyncDot.Syncing => Colors.DodgerBlue,
            SyncDot.Error => Colors.IndianRed,
            _ => Colors.Gray,
        });
        Sincronizar.IsEnabled = !_servicios.Shell.IsSyncing && _servicios.Shell.Linked.Count > 0;
    }

    private void AlCambiarTema(FrameworkElement sender, object args)
    {
        if (_configAcrílico is not null)
            _configAcrílico.Theme = TemaDelFondo(Raíz.ActualTheme);
        AplicarEstiloSinBordesDwm();
        if (Kind == DesktopWidgetKind.Showcase)
            AplicarEstiloVitrina();
    }

    private async void AlCambiarVentana(AppWindow sender, AppWindowChangedEventArgs args)
    {
        if (_posicionandoInicial || _arrastre is not null || !args.DidPositionChange)
            return;

        if (!await _guardarPosición.WaitAsync(_vida.Token))
            return;

        await GuardarUbicaciónAsync();
    }

    private async Task GuardarUbicaciónAsync()
    {
        try
        {
            var pos = AppWindow.Position;
            await _servicios.Widgets.SavePlacementAsync(Kind, new WidgetPlacement(pos.X, pos.Y, _presentador.IsAlwaysOnTop));
        }
        catch (Exception error) when (error is CoreException or JsonException)
        {
            Log.Warn("widget", $"No se pudo guardar la posición del widget ({error.GetType().Name}).");
        }
    }

    private void AlEntrarPuntero(object sender, PointerRoutedEventArgs args) => Controles.Opacity = 1;

    private void AlSalirPuntero(object sender, PointerRoutedEventArgs args)
    {
        if (!_menúAbierto)
            Controles.Opacity = 0.35;
    }

    private void AlIniciarArrastre(object sender, PointerRoutedEventArgs args)
    {
        if (_arrastre is not null || !args.GetCurrentPoint(Raíz).Properties.IsLeftButtonPressed ||
            EsInteractivo(args.OriginalSource as DependencyObject) || !Raíz.CapturePointer(args.Pointer))
            return;

        var ventana = AppWindow.Position;
        var dpi = GetDpiForWindow(WindowNative.GetWindowHandle(this));
        _arrastre = new WidgetDrag(args.Pointer.PointerId, (ventana.X, ventana.Y), PunteroEnPantalla(args),
            GetSystemMetricsForDpi(SmCxDrag, dpi), GetSystemMetricsForDpi(SmCyDrag, dpi));
    }

    private (int X, int Y) PunteroEnPantalla(PointerRoutedEventArgs args)
    {
        // El origen de XAML cambia al mover la ventana. Usa píxeles de pantalla para evitar saltos.
        if (args.Pointer.PointerDeviceType == PointerDeviceType.Mouse && GetCursorPos(out var cursor))
            return (cursor.X, cursor.Y);

        var punto = args.GetCurrentPoint(Raíz).Position;
        var escala = Raíz.XamlRoot.RasterizationScale;
        var origen = AppWindow.Position;
        return (origen.X + (int)Math.Round(punto.X * escala), origen.Y + (int)Math.Round(punto.Y * escala));
    }

    private void AlMoverPuntero(object sender, PointerRoutedEventArgs args)
    {
        if (_arrastre is not { } arrastre || arrastre.PointerId != args.Pointer.PointerId)
            return;

        if (!args.GetCurrentPoint(Raíz).Properties.IsLeftButtonPressed)
        {
            AlTerminarArrastre(sender, args);
            return;
        }

        if (arrastre.MoveTo(PunteroEnPantalla(args)) is { } destino)
        {
            args.Handled = true;
            AppWindow.Move(new PointInt32(destino.X, destino.Y));
        }
    }

    private void AlTerminarArrastre(object sender, PointerRoutedEventArgs args)
    {
        if (_arrastre is not { } arrastre || arrastre.PointerId != args.Pointer.PointerId)
            return;

        _arrastre = null;
        Raíz.ReleasePointerCapture(args.Pointer);
        if (arrastre.HasMoved)
            _ = GuardarUbicaciónAsync();
    }

    private void AlAbrirMenú(object sender, RoutedEventArgs args)
    {
        if (sender is FrameworkElement origen)
            MostrarMenúDeWidgets(origen, null);
    }

    private void AlMostrarMenúContextual(object sender, RightTappedRoutedEventArgs args)
    {
        args.Handled = true;
        MostrarMenúDeWidgets(Raíz, args.GetPosition(Raíz));
    }

    private void MostrarMenúDeWidgets(FrameworkElement objetivo, Windows.Foundation.Point? punto)
    {
        var app = (App)Application.Current;
        var menú = new MenuFlyout();
        foreach (var tipo in DesktopWidgetKinds.All)
        {
            var item = new ToggleMenuFlyoutItem
            {
                Text = DesktopWidgetKinds.Title(tipo),
                IsChecked = app.IsWidgetOpen(tipo),
            };
            item.Click += (_, _) => app.ToggleWidget(tipo);
            menú.Items.Add(item);
        }
        menú.Items.Add(new MenuFlyoutSeparator());
        if (Kind == DesktopWidgetKind.Stats)
        {
            var estadísticas = new MenuFlyoutItem { Text = "Ver estadísticas" };
            estadísticas.Click += (_, _) => _principal.OpenWidgetStats();
            menú.Items.Add(estadísticas);
        }
        else if (Kind == DesktopWidgetKind.Showcase)
        {
            var vitrina = new MenuFlyoutItem { Text = "Abrir vitrina" };
            vitrina.Click += (_, _) => _principal.OpenWidgetShowcase();
            menú.Items.Add(vitrina);
        }
        var abrir = new MenuFlyoutItem { Text = "Abrir CrossScore" };
        abrir.Click += (_, _) => _principal.TraerAlFrente();
        menú.Items.Add(abrir);
        var cerrar = new MenuFlyoutItem { Text = "Cerrar este widget" };
        cerrar.Click += (_, _) => CerrarPorUsuario();
        menú.Items.Add(cerrar);

        menú.Opened += (_, _) =>
        {
            _menúAbierto = true;
            Controles.Opacity = 1;
        };
        menú.Closed += (_, _) =>
        {
            _menúAbierto = false;
            Controles.Opacity = 0.35;
        };

        if (punto is { } p)
            menú.ShowAt(objetivo, p);
        else
            menú.ShowAt(objetivo);
    }

    private void AlAbrirSección(object sender, DoubleTappedRoutedEventArgs args)
    {
        switch (Kind)
        {
            case DesktopWidgetKind.Stats:
                _principal.OpenWidgetStats();
                break;
            case DesktopWidgetKind.Showcase:
                _principal.OpenWidgetShowcase();
                break;
            case DesktopWidgetKind.Backlog:
                _principal.OpenWidgetBacklog();
                break;
            default:
                _principal.TraerAlFrente();
                break;
        }
    }

    private void AlAbrirJuego(object sender, RoutedEventArgs args)
    {
        if (sender is Button { Tag: GameKey key })
            _principal.OpenWidgetGame(key);
    }

    private void AlAbrirPlataforma(object sender, RoutedEventArgs args)
    {
        if (sender is Button { Tag: Platform plataforma })
            _principal.OpenWidgetProfile(plataforma);
    }

    private void AlAbrirVitrina(object sender, RoutedEventArgs args) => _principal.OpenWidgetShowcase();
    private void AlAbrirStats(object sender, RoutedEventArgs args) => _principal.OpenWidgetStats();
    private void AlAbrirBacklog(object sender, RoutedEventArgs args) => _principal.OpenWidgetBacklog();
    private void AlVincular(object sender, RoutedEventArgs args) => _principal.OpenWidgetAccounts();
    private void AlSincronizar(object sender, RoutedEventArgs args) => _servicios.Sync.SyncNow();

    private void AlFijar(object sender, RoutedEventArgs args)
    {
        _presentador.IsAlwaysOnTop = Fijar.IsChecked == true;
        _ = GuardarUbicaciónAsync();
    }

    private void AlCerrarWidget(object sender, RoutedEventArgs args) => CerrarPorUsuario();

    private void CerrarPorUsuario()
    {
        ClosedByUser = true;
        Close();
    }

    private void AlCerrar(object sender, WindowEventArgs args)
    {
        _arrastre = null;
        _vida.Cancel();
        _guardarPosición.Dispose();
        _vida.Dispose();
        AppWindow.Changed -= AlCambiarVentana;
        Activated -= AlActivarVentana;
        Raíz.ActualThemeChanged -= AlCambiarTema;
        _servicios.Shell.PropertyChanged -= CambióLaBarra;
        _servicios.Backlog.Changed -= AlCambiarBacklog;
        if (_inicio is not null)
        {
            _inicio.PropertyChanged -= CambiaronDatosActividad;
            _inicio.Dispose();
            _inicio = null;
        }
        _vitrina?.Dispose();
        _acrílico?.Dispose();
        _acrílico = null;
        _configAcrílico = null;
        _tema.Dispose();
    }

    private static bool EsInteractivo(DependencyObject? origen)
    {
        var actual = origen;
        while (actual is not null)
        {
            if (actual is ButtonBase or ScrollBar or TextBox)
                return true;
            actual = VisualTreeHelper.GetParent(actual);
        }
        return false;
    }

    private static SystemBackdropTheme TemaDelFondo(ElementTheme tema) => tema switch
    {
        ElementTheme.Dark => SystemBackdropTheme.Dark,
        ElementTheme.Light => SystemBackdropTheme.Light,
        _ => SystemBackdropTheme.Default,
    };

    private static Visibility Mostrar(bool mostrar) => mostrar ? Visibility.Visible : Visibility.Collapsed;

    [StructLayout(LayoutKind.Sequential)]
    private struct Margins
    {
        public int Left;
        public int Right;
        public int Top;
        public int Bottom;
    }

    [DllImport("user32.dll")]
    private static extern uint GetDpiForWindow(nint hwnd);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool SetWindowPos(nint hwnd, nint insertAfter, int x, int y, int cx, int cy, uint flags);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool GetCursorPos(out PointInt32 point);

    [DllImport("user32.dll")]
    private static extern int GetSystemMetricsForDpi(int index, uint dpi);

    [DllImport("dwmapi.dll")]
    private static extern int DwmSetWindowAttribute(nint hwnd, int attribute, ref int value, int size);

    [DllImport("dwmapi.dll")]
    private static extern int DwmExtendFrameIntoClientArea(nint hwnd, ref Margins margins);

    private delegate nint SubclassProc(nint hwnd, uint message, nuint wParam, nint lParam, nuint id, nuint data);

    [DllImport("comctl32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool SetWindowSubclass(nint hwnd, SubclassProc callback, nuint id, nuint data);

    [DllImport("comctl32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool RemoveWindowSubclass(nint hwnd, SubclassProc callback, nuint id);

    [DllImport("comctl32.dll")]
    private static extern nint DefSubclassProc(nint hwnd, uint message, nuint wParam, nint lParam);
}
