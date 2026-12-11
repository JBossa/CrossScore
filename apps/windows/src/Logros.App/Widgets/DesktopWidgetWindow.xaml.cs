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
using Logros.Presentation.Stats;
using Logros.Presentation.Sync;
using Logros.Presentation.Widgets;
using Microsoft.UI;
using Microsoft.UI.Composition;
using Microsoft.UI.Composition.SystemBackdrops;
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
    private const uint WmNcLButtonDown = 0x00A1;
    private const int HtCaption = 2;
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
    private StatsViewModel? _stats;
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
        servicios.Appearance.Changed += AlCambiarApariencia;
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
        var área = DisplayArea.GetFromWindowId(AppWindow.Id, DisplayAreaFallback.Nearest).WorkArea;
        var dpi = Math.Max(96u, GetDpiForWindow(WindowNative.GetWindowHandle(this)));
        int Píxeles(int valor) => (int)Math.Round(valor * dpi / 96d);
        var margen = Píxeles(16);
        var (anchoBase, altoBase) = Kind switch
        {
            DesktopWidgetKind.Stats => (324, 386),
            DesktopWidgetKind.Backlog => (312, 344),
            _ => (324, 380),
        };
        var ancho = Math.Min(Píxeles(anchoBase), Math.Max(1, área.Width - 2 * margen));
        var alto = Math.Min(Píxeles(altoBase), Math.Max(1, área.Height - 2 * margen));

        int x;
        int y;
        if (placement is { X: int guardadoX, Y: int guardadoY })
        {
            var pantalla = DisplayArea.GetFromPoint(new PointInt32(guardadoX, guardadoY), DisplayAreaFallback.Nearest).WorkArea;
            (x, y) = WidgetLayoutStore.ClampToArea(guardadoX, guardadoY, ancho, alto,
                pantalla.X, pantalla.Y, pantalla.Width, pantalla.Height);
        }
        else
        {
            (x, y) = PosiciónPorDefecto(área, ancho, alto, margen, Píxeles(12));
        }

        AppWindow.MoveAndResize(new RectInt32(x, y, ancho, alto));
    }

    private (int X, int Y) PosiciónPorDefecto(RectInt32 área, int ancho, int alto, int margen, int separación)
    {
        var derecha = área.X + área.Width - ancho - margen;
        return Kind switch
        {
            DesktopWidgetKind.Activity => (derecha, área.Y + margen),
            DesktopWidgetKind.Stats => área.Height >= alto * 2 + margen * 2 + separación
                ? (derecha, área.Y + margen + alto + separación)
                : (Math.Max(área.X + margen, derecha - ancho - separación), área.Y + margen),
            DesktopWidgetKind.Backlog => (Math.Max(área.X + margen, derecha - ancho - separación), área.Y + margen),
            _ => (derecha, área.Y + margen),
        };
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
                VistaEstadísticas.Visibility = Visibility.Visible;
                _stats = _servicios.CreateStats();
                _inicio = _servicios.CreateHome();
                _stats.PropertyChanged += CambiaronDatosStats;
                _inicio.PropertyChanged += CambiaronDatosStats;
                ActualizarStats();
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

    private void CambiaronDatosStats(object? sender, PropertyChangedEventArgs args)
    {
        if (args.PropertyName is nameof(StatsViewModel.Report) or nameof(HomeViewModel.State))
            ActualizarStats();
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

    private void ActualizarStats()
    {
        var informe = _stats?.Report;
        var inicio = _inicio?.State;
        var cargando = informe is null;
        var sinCuentas = !cargando && inicio is { Platforms.Count: 0 };
        var vacío = !cargando && !sinCuentas && informe!.Highlights is { TotalGames: 0, TotalUnlocks: 0 };

        CargandoStats.IsActive = cargando;
        CargandoStats.Visibility = Mostrar(cargando);
        VincularStats.Visibility = Mostrar(sinCuentas);
        SinStats.Visibility = Mostrar(vacío);
        ContenidoStats.Visibility = Mostrar(!cargando && !sinCuentas && !vacío);
        if (cargando || sinCuentas || vacío || informe is null)
            return;

        var resumen = informe.Highlights;
        var oscuro = Raíz.ActualTheme == ElementTheme.Dark;
        var color = StatsFormat.AccentLine(oscuro, _servicios.Appearance.Accent);
        AnilloCompletado.Foreground = new SolidColorBrush(ThemeApplier.ColorArgb(color));
        AnilloCompletado.Percent = resumen.MeanCompletion ?? double.NaN;
        StatsIniciados.Text = $"{StatsFormat.FormatLongThousands(resumen.StartedGames)} de {StatsFormat.FormatLongThousands(resumen.TotalGames)} iniciados";
        var días = resumen.LongestStreakDays == 1 ? "1 día" : Invariant($"{resumen.LongestStreakDays} días");
        StatsResumenRacha.Text = $"Mejor racha · {días}";
        StatsLogros.Text = StatsFormat.FormatLongThousands(resumen.TotalUnlocks);
        StatsPlatinos.Text = StatsFormat.FormatLongThousands(resumen.PlatinumOrFullGames);
        StatsCompletados.Text = StatsFormat.FormatLongThousands(resumen.CompletedGames);
        StatsRacha.Text = días;

        FilasPlataformas.Children.Clear();
        var plataformas = inicio?.Platforms ?? [];
        foreach (var plataforma in plataformas)
        {
            var botón = new Button
            {
                Tag = plataforma.Platform,
                Padding = new Thickness(4, 4, 4, 4),
                HorizontalAlignment = HorizontalAlignment.Stretch,
                HorizontalContentAlignment = HorizontalAlignment.Stretch,
                Style = (Style)Application.Current.Resources["SubtleButtonStyle"],
            };
            var fila = new Grid
            {
                ColumnSpacing = 8,
                ColumnDefinitions =
                {
                    new ColumnDefinition { Width = GridLength.Auto },
                    new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) },
                    new ColumnDefinition { Width = GridLength.Auto },
                },
            };
            var logo = new Image
            {
                Source = new BitmapImage(PlatformAssets.Logo(plataforma.Platform)),
                Width = 16,
                Height = 16,
                VerticalAlignment = VerticalAlignment.Center,
            };
            var nombre = new TextBlock
            {
                Text = $"{BacklogPlatforms.Label(plataforma.Platform)} · {plataforma.Line}",
                Style = (Style)Raíz.Resources["Secundario"],
                TextTrimming = TextTrimming.CharacterEllipsis,
                TextWrapping = TextWrapping.NoWrap,
                VerticalAlignment = VerticalAlignment.Center,
            };
            var porcentaje = new TextBlock
            {
                Text = SyncTexts.PercentLabel(plataforma.Completion * 100d),
                Style = (Style)Application.Current.Resources["CaptionTextBlockStyle"],
                FontWeight = Microsoft.UI.Text.FontWeights.SemiBold,
                VerticalAlignment = VerticalAlignment.Center,
            };
            PlatformTint.SetPlatform(porcentaje, plataforma.Platform);
            Grid.SetColumn(nombre, 1);
            Grid.SetColumn(porcentaje, 2);
            fila.Children.Add(logo);
            fila.Children.Add(nombre);
            fila.Children.Add(porcentaje);
            botón.Content = fila;
            botón.Click += AlAbrirPlataforma;
            FilasPlataformas.Children.Add(botón);
        }
        TarjetaPlataformas.Visibility = Mostrar(plataformas.Count > 0);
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
        if (Kind == DesktopWidgetKind.Stats)
            ActualizarStats();
    }

    private void AlCambiarApariencia()
    {
        if (Kind == DesktopWidgetKind.Stats)
            DispatcherQueue.TryEnqueue(ActualizarStats);
    }

    private async void AlCambiarVentana(AppWindow sender, AppWindowChangedEventArgs args)
    {
        if (_posicionandoInicial || !args.DidPositionChange)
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

    private void AlArrastrar(object sender, PointerRoutedEventArgs args)
    {
        if (!args.GetCurrentPoint(Raíz).Properties.IsLeftButtonPressed ||
            EsInteractivo(args.OriginalSource as DependencyObject))
            return;

        var hwnd = WindowNative.GetWindowHandle(this);
        _ = ReleaseCapture();
        _ = SendMessage(hwnd, WmNcLButtonDown, (nint)HtCaption, 0);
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
        _vida.Cancel();
        _guardarPosición.Dispose();
        _vida.Dispose();
        AppWindow.Changed -= AlCambiarVentana;
        Activated -= AlActivarVentana;
        Raíz.ActualThemeChanged -= AlCambiarTema;
        _servicios.Appearance.Changed -= AlCambiarApariencia;
        _servicios.Shell.PropertyChanged -= CambióLaBarra;
        _servicios.Backlog.Changed -= AlCambiarBacklog;
        if (_inicio is not null)
        {
            _inicio.PropertyChanged -= CambiaronDatosActividad;
            _inicio.PropertyChanged -= CambiaronDatosStats;
            _inicio.Dispose();
            _inicio = null;
        }
        if (_stats is not null)
        {
            _stats.PropertyChanged -= CambiaronDatosStats;
            _stats.Dispose();
            _stats = null;
        }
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
    private static extern bool ReleaseCapture();

    [DllImport("user32.dll", CharSet = CharSet.Unicode)]
    private static extern nint SendMessage(nint hWnd, uint msg, nint wParam, nint lParam);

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
