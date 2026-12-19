// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/Sidebar.kt
// y apps/android/desktopApp/src/jvmMain/kotlin/dev/logros/desktop/Main.kt.
using System.ComponentModel;
using System.Runtime.InteropServices;
using Logros.App.Composition;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.App.Views;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Common;
using Logros.Presentation.Navigation;
using Logros.Presentation.Shell;
using Logros.Presentation.Widgets;
using Microsoft.UI;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.Graphics;
using WinRT.Interop;

namespace Logros.App;

public sealed partial class MainWindow : Window
{
    private const int Ancho = 1280;
    private const int Alto = 720;
    private const uint WmNcDestroy = 0x0082;
    private readonly SubclassProc _procedimientoDeVentana;
    private readonly Navigator _navegador = new();
    private readonly Dictionary<Platform, FilaPerfil> _perfiles = [];
    private Task<AppServices>? _aperturaServicios;
    private AppServices? _servicios;
    private NavigationService? _navegación;
    private ThemeApplier? _tema;
    private GameSearchDialog? _búsqueda;
    private Visibility _detallesDelPanel = Visibility.Collapsed;
    private bool _lista;
    private bool _cerrada;

    public MainWindow()
    {
        InitializeComponent();
        Panel.RegisterPropertyChangedCallback(NavigationView.IsPaneOpenProperty, (_, _) =>
        {
            if (!Panel.IsPaneOpen)
                ActualizarPanel(false);
        });
        Panel.ActualThemeChanged += (_, _) =>
        {
            foreach (var (plataforma, fila) in _perfiles)
                fila.ColorDePlataforma.Color = PlatformTint.BrushFor(plataforma, Panel.ActualTheme).Color;
        };
        _procedimientoDeVentana = AlRecibirMensaje;
        if (!SetWindowSubclass(WindowNative.GetWindowHandle(this), _procedimientoDeVentana, 0, 0))
            Log.Warn("app", "No se pudo registrar el aviso de fin de sesión de Windows.");

        if (AppWindow.Presenter is OverlappedPresenter ventana)
        {
            ventana.PreferredMinimumWidth = 640;
            ventana.PreferredMinimumHeight = 420;
        }
        var área = DisplayArea.GetFromWindowId(AppWindow.Id, DisplayAreaFallback.Nearest).WorkArea;
        AppWindow.Resize(new SizeInt32(Math.Min(Ancho, área.Width), Math.Min(Alto, área.Height)));
        var rutaIcono = Path.Combine(AppContext.BaseDirectory, "Assets", "crossscore.ico");
        if (File.Exists(rutaIcono))
            AppWindow.SetIcon(rutaIcono);
    }

    internal bool FinDeSesión { get; private set; }

    internal Task<AppServices> AbrirServiciosAsync(bool cierreInesperado) =>
        _aperturaServicios = AppServices.OpenAsync(DispatcherQueue, cierreInesperado);

    private nint AlRecibirMensaje(nint hwnd, uint mensaje, nuint wParam, nint lParam, nuint id, nuint datos)
    {
        if (mensaje == WmNcDestroy)
            _ = RemoveWindowSubclass(hwnd, _procedimientoDeVentana, id);
        else if (!FinDeSesión && SystemSessionEnd.IsConfirmed(mensaje, wParam))
        {
            FinDeSesión = true;
            var apertura = _aperturaServicios;
            SystemSessionEnd.WaitForShutdown(async () =>
            {
                if (apertura is null)
                {
                    SystemSessionEnd.FinishSession();
                    return;
                }

                var servicios = await apertura.ConfigureAwait(false);
                await servicios.ShutdownCleanAsync().ConfigureAwait(false);
            });
        }

        return DefSubclassProc(hwnd, mensaje, wParam, lParam);
    }

    internal void Conectar(AppServices servicios)
    {
        _servicios = servicios;
        _tema = new ThemeApplier(Raíz, servicios.Appearance, AppWindow.TitleBar);
        _navegación = new NavigationService(Contenido, _navegador, servicios);
        _navegador.Changed += ActualizarSelección;
        servicios.Shell.PropertyChanged += CambióElArmazón;
        servicios.Shell.RestartToUpdateCommand.CanExecuteChanged += CambióReinicioActualización;
        ActualizarPerfiles();
        ActualizarAgregarPerfil();
        ActualizarSync();
        ActualizarAvisoDeFallo();
        ActualizarAvisoDeActualización();
        ActualizarSelección();
        Panel.Visibility = Visibility.Visible;
        ActualizarPanel(Panel.IsPaneOpen);
        _lista = true;
    }

    internal void TraerAlFrente()
    {
        if (_cerrada || !_lista)
            return;

        var hwnd = WindowNative.GetWindowHandle(this);
        if (IsIconic(hwnd))
            _ = ShowWindow(hwnd, SwRestore);
        else if (AppWindow.Presenter is OverlappedPresenter { State: OverlappedPresenterState.Minimized } presentador)
            presentador.Restore();
        AppWindow.Show();
        Activate();
        if (!SetForegroundWindow(hwnd))
        {
            _ = SetWindowPos(hwnd, HwndTopMost, 0, 0, 0, 0, SwpNoMove | SwpNoSize | SwpNoActivate);
            _ = SetWindowPos(hwnd, HwndNoTopMost, 0, 0, 0, 0, SwpNoMove | SwpNoSize | SwpNoActivate);
            _ = SetForegroundWindow(hwnd);
        }
    }

    internal void OpenWidgetGame(GameKey key)
    {
        var destino = new Dest.GameDetail(key);
        if (_navegador.Current != destino)
        {
            if (_navegador.Section != Section.Games)
                _navegador.SwitchTo(new Dest.Games());
            if (_navegador.Current is Dest.GameDetail)
                _navegador.ReplaceTop(destino);
            else
                _navegador.Push(destino);
        }
        TraerAlFrente();
    }

    internal void OpenWidgetAccounts()
    {
        _navegación?.OpenAccounts();
        TraerAlFrente();
    }

    internal void OpenWidgetShowcase()
    {
        _navegador.SwitchTo(new Dest.HallOfFame());
        TraerAlFrente();
    }

    internal void OpenWidgetStats()
    {
        _navegador.SelectSection(Section.Stats, () => new Dest.Stats());
        TraerAlFrente();
    }

    internal void OpenWidgetBacklog()
    {
        _navegador.SelectSection(Section.Backlog, () => new Dest.Backlog());
        TraerAlFrente();
    }

    internal void OpenWidgetProfile(Platform plataforma)
    {
        AbrirPerfil(plataforma);
        TraerAlFrente();
    }

    internal async Task MostrarErrorDeAperturaAsync(string texto)
    {
        var diálogo = new ContentDialog
        {
            Title = Title,
            Content = texto,
            CloseButtonText = "Cerrar",
            DefaultButton = ContentDialogButton.Close,
        };
        Grid.SetRowSpan(diálogo, 2);
        Raíz.Children.Add(diálogo);
        var cargado = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        Raíz.Loaded += AlCargar;
        Activate();
        try
        {
            if (!Raíz.IsLoaded)
                await cargado.Task;

            await diálogo.ShowAsync(ContentDialogPlacement.InPlace);
        }
        finally
        {
            Raíz.Loaded -= AlCargar;
            Close();
        }

        void AlCargar(object sender, RoutedEventArgs args) => cargado.TrySetResult();
    }

    private void AlCargarInicio(object sender, RoutedEventArgs args)
    {
        Inicio.Loaded -= AlCargarInicio;
        Inicio.Focus(FocusState.Programmatic);
    }

    private void AlActivar(object sender, WindowActivatedEventArgs args)
    {
        if (!FinDeSesión && args.WindowActivationState != WindowActivationState.Deactivated)
            _servicios?.Scheduler.Start();
    }

    private void AlCerrar(object sender, WindowEventArgs args)
    {
        _cerrada = true;
        if (_servicios is not { } servicios)
            return;

        _servicios = null;
        try
        {
            AppWindow.Hide();
            _búsqueda?.Dispose();
            servicios.Shell.PropertyChanged -= CambióElArmazón;
            servicios.Shell.RestartToUpdateCommand.CanExecuteChanged -= CambióReinicioActualización;
            _navegador.Changed -= ActualizarSelección;
            _navegación?.Dispose();
            _tema?.Dispose();
        }
        finally
        {
            if (!FinDeSesión)
                servicios.Dispose();
        }
    }

    private void AlPulsarF5(KeyboardAccelerator sender, KeyboardAcceleratorInvokedEventArgs args)
    {
        if (_servicios is not { } servicios)
            return;

        servicios.Sync.SyncNow();
        args.Handled = true;
    }

    private void AlPulsarEscape(KeyboardAccelerator sender, KeyboardAcceleratorInvokedEventArgs args) =>
        args.Handled = VolverOCerrarDetalle();

    private void AlVolverConTeclado(KeyboardAccelerator sender, KeyboardAcceleratorInvokedEventArgs args) =>
        args.Handled = VolverOCerrarDetalle();

    private bool VolverOCerrarDetalle() =>
        _navegación?.CerrarDetalleDelLogro() == true || _búsqueda is null && _navegador.Back();

    private void AlAbrirPanel(NavigationView sender, object args) => ActualizarPanel(true);
    private void AlCerrarPanel(NavigationView sender, NavigationViewPaneClosingEventArgs args) => ActualizarPanel(false);
    private void AlPanelCerrado(NavigationView sender, object args) => ActualizarPanel(false);

    private void ActualizarPanel(bool abierto)
    {
        _detallesDelPanel = abierto ? Visibility.Visible : Visibility.Collapsed;
        if (ResumenSync is not null)
            ResumenSync.Visibility = _detallesDelPanel;
        foreach (var fila in _perfiles.Values)
            fila.Detalles.Visibility = _detallesDelPanel;
    }

    private void AlPedirAtrás(NavigationView sender, NavigationViewBackRequestedEventArgs args) => VolverOCerrarDetalle();

    private async void AlInvocarElemento(NavigationView sender, NavigationViewItemInvokedEventArgs args)
    {
        var elemento = args.InvokedItemContainer;
        if (elemento == Inicio)
            _navegador.SwitchTo(new Dest.Home());
        else if (elemento == Juegos)
            _navegador.SelectSection(Section.Games, () => new Dest.Games());
        else if (elemento == HallOfFame)
            _navegador.SelectSection(Section.HallOfFame, () => new Dest.HallOfFame());
        else if (elemento == Backlog)
            _navegador.SelectSection(Section.Backlog, () => new Dest.Backlog());
        else if (elemento == TierLists)
            _navegador.SelectSection(Section.TierLists, () => new Dest.TierLists());
        else if (elemento == Estadísticas)
            _navegador.SelectSection(Section.Stats, () => new Dest.Stats());
        else if (elemento == BuscarJuegos)
            await AbrirBúsquedaDeJuegosAsync();
        else if (elemento == Widget)
            MostrarMenúDeWidgets();
        else if (elemento == Ajustes)
            _navegador.SelectSection(Section.Settings, () => new Dest.Settings());
        else if (elemento == AgregarPerfil)
            _navegación?.OpenAccounts();
        else if (elemento?.Tag is Platform plataforma)
            AbrirPerfil(plataforma);
    }

    private void MostrarMenúDeWidgets()
    {
        var app = (App)Application.Current;
        var menú = new MenuFlyout();
        foreach (var tipo in DesktopWidgetKinds.All)
        {
            var opción = new ToggleMenuFlyoutItem
            {
                Text = DesktopWidgetKinds.Title(tipo),
                IsChecked = app.IsWidgetOpen(tipo),
            };
            opción.Click += (_, _) => app.ToggleWidget(tipo);
            menú.Items.Add(opción);
        }
        if (app.HasOpenWidgets)
        {
            menú.Items.Add(new MenuFlyoutSeparator());
            var cerrar = new MenuFlyoutItem { Text = "Cerrar todos" };
            cerrar.Click += (_, _) => app.CloseAllWidgets();
            menú.Items.Add(cerrar);
        }
        menú.ShowAt(Widget);
    }

    private async Task AbrirBúsquedaDeJuegosAsync()
    {
        if (_búsqueda is not null || _navegación?.AchievementDetailOpen == true || _servicios is not { } servicios)
            return;

        using var búsqueda = new GameSearchDialog(servicios.CreateGameList())
        {
            XamlRoot = Raíz.XamlRoot,
            RequestedTheme = Raíz.ActualTheme,
        };
        _búsqueda = búsqueda;
        try
        {
            await búsqueda.ShowAsync();
            if (_cerrada)
                return;
            if (búsqueda.CatalogQuery is { } consulta)
                _navegador.SwitchTo(new Dest.Backlog(consulta));
            else if (búsqueda.SelectedGame is { } clave && _navegador.Current != new Dest.GameDetail(clave))
                _navegador.Push(new Dest.GameDetail(clave));
        }
        finally
        {
            _búsqueda = null;
        }
    }

    private void AbrirPerfil(Platform plataforma)
    {
        var destino = new Dest.Profile(plataforma);
        if (_navegador.Section == Section.Profiles && _navegador.Current == destino)
            return;

        if (_navegador.StackOf(Section.Profiles).FirstOrDefault() == destino)
            _navegador.SelectSection(Section.Profiles, () => destino);
        else
            _navegador.SwitchTo(destino);
    }

    private void CambióElArmazón(object? sender, PropertyChangedEventArgs args)
    {
        if (args.PropertyName == nameof(ShellViewModel.Profiles))
        {
            ActualizarPerfiles();
            ActualizarSelección();
        }
        else if (args.PropertyName == nameof(ShellViewModel.CanAddProfile))
        {
            ActualizarAgregarPerfil();
        }
        else if (args.PropertyName is nameof(ShellViewModel.Sync) or nameof(ShellViewModel.HasSyncErrors) or nameof(ShellViewModel.IsSyncing))
        {
            ActualizarSync();
        }
        else if (args.PropertyName == nameof(ShellViewModel.ShowCrashNotice))
        {
            ActualizarAvisoDeFallo();
        }
        else if (args.PropertyName is nameof(ShellViewModel.UpdateVersion) or nameof(ShellViewModel.UpdateText))
        {
            ActualizarAvisoDeActualización();
        }
    }

    private void ActualizarAvisoDeFallo()
    {
        var armazón = _servicios!.Shell;
        AvisoDeFallo.Message = armazón.CrashNoticeText;
        AvisoDeFallo.IsOpen = armazón.ShowCrashNotice;
    }

    private void AlCerrarAvisoDeFallo(InfoBar sender, InfoBarClosedEventArgs args) =>
        _servicios?.Shell.DismissCrashNotice();

    private void ActualizarAvisoDeActualización()
    {
        var armazón = _servicios!.Shell;
        var disponible = !string.IsNullOrEmpty(armazón.UpdateVersion);
        AvisoDeActualización.Message = armazón.UpdateText;
        ReiniciarActualización.IsEnabled = armazón.RestartToUpdateCommand.CanExecute(null);
        AvisoDeActualización.IsOpen = disponible;
    }

    private void CambióReinicioActualización(object? sender, EventArgs args)
    {
        if (_servicios is { } servicios)
            ReiniciarActualización.IsEnabled = servicios.Shell.RestartToUpdateCommand.CanExecute(null);
    }

    private void AlReiniciarParaActualizar(object sender, RoutedEventArgs args)
    {
        if (_servicios?.Shell.RestartToUpdateCommand is { } comando && comando.CanExecute(null))
            comando.Execute(null);
    }

    private void ActualizarPerfiles()
    {
        var armazón = _servicios!.Shell;
        foreach (var plataforma in _perfiles.Keys.Where(plataforma => !armazón.Linked.Contains(plataforma)).ToArray())
        {
            Panel.MenuItems.Remove(_perfiles[plataforma].Elemento);
            _perfiles.Remove(plataforma);
        }

        for (var i = 0; i < armazón.Profiles.Count; i++)
        {
            var perfil = armazón.Profiles[i];
            if (!_perfiles.TryGetValue(perfil.Platform, out var fila))
            {
                var avatar = new PersonPicture { Width = 30, Height = 30, VerticalAlignment = VerticalAlignment.Center };
                var usuario = new TextBlock { Style = (Style)Raíz.Resources["UsuarioDelPanel"] };
                var colorDePlataforma = PlatformTint.BrushFor(perfil.Platform, Panel.ActualTheme);
                var plataforma = new TextBlock
                {
                    Text = Labels.PlatformLabel(perfil.Platform),
                    Style = (Style)Raíz.Resources["PlataformaDelPanel"],
                    Foreground = colorDePlataforma,
                };
                var identidad = new StackPanel
                {
                    VerticalAlignment = VerticalAlignment.Center,
                    Children = { usuario, plataforma },
                };
                var detalles = new Grid
                {
                    ColumnDefinitions = { new ColumnDefinition { Width = GridLength.Auto }, new ColumnDefinition() },
                    ColumnSpacing = 10,
                    Padding = new Thickness(0, 6, 8, 6),
                    Visibility = _detallesDelPanel,
                    Children = { avatar, identidad },
                };
                Grid.SetColumn(identidad, 1);
                AutomationProperties.SetAccessibilityView(detalles, AccessibilityView.Raw);
                var elemento = new NavigationViewItem
                {
                    Tag = perfil.Platform,
                    Style = (Style)Raíz.Resources["ElementoDelPanel"],
                    Icon = new BitmapIcon { UriSource = PlatformAssets.Logo(perfil.Platform), ShowAsMonochrome = false },
                    Content = detalles,
                };
                elemento.Resources["NavigationViewSelectionIndicatorForeground"] = colorDePlataforma;
                fila = new FilaPerfil(elemento, detalles, avatar, usuario, colorDePlataforma);
                _perfiles.Add(perfil.Platform, fila);
                Panel.MenuItems.Insert(Panel.MenuItems.IndexOf(CabeceraPerfiles) + i + 1, elemento);
            }

            if (fila.Datos == perfil)
                continue;

            var etiqueta = $"{perfil.Username} · {Labels.PlatformLabel(perfil.Platform)}";
            fila.Usuario.Text = perfil.Username;
            fila.Avatar.DisplayName = perfil.Username;
            if (fila.Datos?.AvatarUrl != perfil.AvatarUrl)
            {
                fila.Avatar.ProfilePicture =
                    Uri.TryCreate(perfil.AvatarUrl, UriKind.Absolute, out var uri) && uri.Scheme is "http" or "https"
                        ? new BitmapImage(uri)
                        : null;
            }
            fila.Datos = perfil;
            AutomationProperties.SetName(fila.Elemento, etiqueta);
            ToolTipService.SetToolTip(fila.Elemento, etiqueta);
        }
        _navegador.Prune(destino => destino switch
        {
            Dest.Profile perfil => !armazón.Linked.Contains(perfil.Platform),
            Dest.PlatformGames biblioteca => !armazón.Linked.Contains(biblioteca.Platform),
            Dest.GameDetail juego => !armazón.Linked.Contains(juego.Key.Platform),
            _ => false,
        });
        if (_navegador.Section == Section.Profiles &&
            _navegador.Current is Dest.Profile actual && !armazón.Linked.Contains(actual.Platform))
        {
            _navegador.SwitchTo(new Dest.Home());
            _navegador.ResetSection(Section.Profiles);
        }
    }

    private void ActualizarAgregarPerfil() =>
        AgregarPerfil.Visibility = _servicios!.Shell.CanAddProfile ? Visibility.Visible : Visibility.Collapsed;

    private void ActualizarSelección()
    {
        var perfil = _navegador.StackOf(Section.Profiles).OfType<Dest.Profile>().LastOrDefault();
        Panel.SelectedItem = _navegador.Section switch
        {
            Section.Home => Inicio,
            Section.Games => Juegos,
            Section.HallOfFame => HallOfFame,
            Section.Backlog => Backlog,
            Section.TierLists => TierLists,
            Section.Stats => Estadísticas,
            Section.Settings => Ajustes,
            Section.Profiles when perfil is not null => _perfiles.GetValueOrDefault(perfil.Platform)?.Elemento,
            _ => null,
        };
        Panel.IsBackEnabled = _navegador.CanGoBack;
    }

    private void ActualizarSync()
    {
        var armazón = _servicios!.Shell;
        EstadoSync.Text = armazón.Sync.Text;
        ToolTipService.SetToolTip(EstadoSync, armazón.Sync.Text);
        AvisoAjustes.Visibility = armazón.HasSyncErrors ? Visibility.Visible : Visibility.Collapsed;
        PuntoSync.Fill = new SolidColorBrush(armazón.Sync.Dot switch
        {
            SyncDot.Ok => Colors.SeaGreen,
            SyncDot.Syncing => Colors.DodgerBlue,
            SyncDot.Error => Colors.IndianRed,
            _ => Colors.Gray,
        });
    }

    private sealed record FilaPerfil(NavigationViewItem Elemento, Grid Detalles, PersonPicture Avatar, TextBlock Usuario,
        SolidColorBrush ColorDePlataforma)
    {
        public SidebarProfile? Datos { get; set; }
    }

    private const int SwRestore = 9;
    private const uint SwpNoSize = 0x0001;
    private const uint SwpNoMove = 0x0002;
    private const uint SwpNoActivate = 0x0010;
    private static readonly IntPtr HwndTopMost = new(-1);
    private static readonly IntPtr HwndNoTopMost = new(-2);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool IsIconic(IntPtr hWnd);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool ShowWindow(IntPtr hWnd, int nCmdShow);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool SetWindowPos(IntPtr hWnd, IntPtr hWndInsertAfter, int x, int y, int cx, int cy, uint uFlags);

    [DllImport("user32.dll")]
    [return: MarshalAs(UnmanagedType.Bool)]
    private static extern bool SetForegroundWindow(IntPtr hWnd);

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
