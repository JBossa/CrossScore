// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/AppRoot.kt,
// apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/shell/Sidebar.kt
// y apps/android/desktopApp/src/jvmMain/kotlin/dev/logros/desktop/Main.kt.
using System.ComponentModel;
using System.Runtime.InteropServices;
using Logros.App.Composition;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Common;
using Logros.Presentation.Navigation;
using Logros.Presentation.Shell;
using Microsoft.UI;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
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
    private readonly Dictionary<Platform, NavigationViewItem> _perfiles = [];
    private Task<AppServices>? _aperturaServicios;
    private AppServices? _servicios;
    private NavigationService? _navegación;
    private ThemeApplier? _tema;
    private bool _lista;
    private bool _cerrada;

    public MainWindow()
    {
        InitializeComponent();
        _procedimientoDeVentana = AlRecibirMensaje;
        if (!SetWindowSubclass(WindowNative.GetWindowHandle(this), _procedimientoDeVentana, 0, 0))
            Log.Warn("app", "No se pudo registrar el aviso de fin de sesión de Windows.");

        if (AppWindow.Presenter is OverlappedPresenter ventana)
        {
            ventana.PreferredMinimumWidth = Ancho;
            ventana.PreferredMinimumHeight = Alto;
        }
        AppWindow.Resize(new SizeInt32(Ancho, Alto));
        var rutaIcono = Path.Combine(AppContext.BaseDirectory, "Assets", "logros.ico");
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
        _tema = new ThemeApplier(Raíz, servicios.Appearance);
        _navegación = new NavigationService(Contenido, _navegador, servicios);
        _navegador.Changed += ActualizarSelección;
        servicios.Shell.PropertyChanged += CambióElArmazón;
        servicios.Shell.RestartToUpdateCommand.CanExecuteChanged += CambióReinicioActualización;
        ActualizarPerfiles();
        ActualizarSync();
        ActualizarAvisoDeFallo();
        ActualizarAvisoDeActualización();
        ActualizarSelección();
        Panel.Visibility = Visibility.Visible;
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
        args.Handled = _navegador.Back();

    private void AlPedirAtrás(NavigationView sender, NavigationViewBackRequestedEventArgs args) => _navegador.Back();

    private void AlInvocarElemento(NavigationView sender, NavigationViewItemInvokedEventArgs args)
    {
        var elemento = args.InvokedItemContainer;
        if (elemento == Inicio)
            _navegador.SelectSection(Section.Home, () => new Dest.Home());
        else if (elemento == Juegos)
            _navegador.SelectSection(Section.Games, () => new Dest.Games());
        else if (elemento == Estadísticas)
            _navegador.SelectSection(Section.Stats, () => new Dest.Stats());
        else if (elemento == Ajustes)
            _navegador.SelectSection(Section.Settings, () => new Dest.Settings());
        else if (elemento == AgregarPerfil)
            _navegación?.OpenAccounts();
        else if (elemento?.Tag is Platform plataforma)
            AbrirPerfil(plataforma);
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
        else if (args.PropertyName is nameof(ShellViewModel.Sync) or nameof(ShellViewModel.HasSyncErrors))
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
        foreach (var elemento in _perfiles.Values)
            Panel.MenuItems.Remove(elemento);
        _perfiles.Clear();

        foreach (var perfil in armazón.Profiles)
        {
            var etiqueta = $"{perfil.Username} · {Labels.PlatformLabel(perfil.Platform)}";
            var avatar = new PersonPicture { DisplayName = perfil.Username, Width = 28, Height = 28 };
            if (Uri.TryCreate(perfil.AvatarUrl, UriKind.Absolute, out var uri) && uri.Scheme is "http" or "https")
                avatar.ProfilePicture = new BitmapImage(uri);

            var elemento = new NavigationViewItem
            {
                Tag = perfil.Platform,
                Icon = new SymbolIcon(Symbol.Contact),
                Content = new StackPanel
                {
                    Orientation = Orientation.Horizontal,
                    Spacing = 8,
                    Children =
                    {
                        avatar,
                        new TextBlock
                        {
                            Text = etiqueta,
                            VerticalAlignment = VerticalAlignment.Center,
                            TextTrimming = TextTrimming.CharacterEllipsis,
                        },
                    },
                },
            };
            AutomationProperties.SetName(elemento, etiqueta);
            ToolTipService.SetToolTip(elemento, etiqueta);
            Panel.MenuItems.Insert(Panel.MenuItems.IndexOf(AgregarPerfil), elemento);
            _perfiles.Add(perfil.Platform, elemento);
        }

        _navegador.Prune(destino => destino switch
        {
            Dest.Profile perfil => !armazón.Linked.Contains(perfil.Platform),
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

    private void ActualizarSelección()
    {
        var perfil = _navegador.StackOf(Section.Profiles).OfType<Dest.Profile>().LastOrDefault();
        Panel.SelectedItem = _navegador.Section switch
        {
            Section.Home => Inicio,
            Section.Games => Juegos,
            Section.Stats => Estadísticas,
            Section.Settings => Ajustes,
            Section.Profiles when perfil is not null => _perfiles.GetValueOrDefault(perfil.Platform),
            _ => null,
        };
        Panel.IsBackEnabled = _navegador.CanGoBack;
    }

    private void ActualizarSync()
    {
        var armazón = _servicios!.Shell;
        EstadoSync.Text = armazón.Sync.Text;
        AvisoAjustes.Visibility = armazón.HasSyncErrors ? Visibility.Visible : Visibility.Collapsed;
        PuntoSync.Fill = new SolidColorBrush(armazón.Sync.Dot switch
        {
            SyncDot.Ok => Colors.SeaGreen,
            SyncDot.Syncing => Colors.DodgerBlue,
            SyncDot.Error => Colors.IndianRed,
            _ => Colors.Gray,
        });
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
