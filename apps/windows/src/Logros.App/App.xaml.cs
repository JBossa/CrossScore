// Puerto de apps/android/desktopApp/src/jvmMain/kotlin/dev/logros/desktop/Main.kt
// y apps/android/core-bindings/src/commonMain/kotlin/dev/logros/core/rust/CoreCalls.kt.
using System.Text.Json;
using Logros.App.Composition;
using Logros.App.Views.Link;
using Logros.App.Widgets;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Widgets;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;

namespace Logros.App;

public partial class App : Application
{
    private readonly DispatcherQueue _colaUi;
    private readonly Dictionary<DesktopWidgetKind, DesktopWidgetWindow> _widgets = [];
    private MainWindow? _ventana;
    private AppServices? _servicios;
    private bool _abrirPrincipal;
    private bool _abrirWidget;
    private bool _cerrandoApp;

    public App() : this(false) { }

    internal App(bool widget)
    {
        InitializeComponent();
        _colaUi = DispatcherQueue.GetForCurrentThread();
        _abrirPrincipal = !widget;
        _abrirWidget = widget;
        UnhandledException += AlOcurrirExcepciónDeInterfaz;
        AppDomain.CurrentDomain.UnhandledException += AlOcurrirExcepciónDelDominio;
        TaskScheduler.UnobservedTaskException += AlOcurrirExcepciónDeTarea;
    }

    internal event Action? WidgetsChanged;

    internal bool HasOpenWidgets => _widgets.Count > 0;
    internal bool IsWidgetOpen(DesktopWidgetKind kind) => _widgets.ContainsKey(kind);

    internal void RequestActivation(bool widget) => _colaUi.TryEnqueue(() =>
    {
        if (widget)
            _abrirWidget = true;
        else
            _abrirPrincipal = true;
        MostrarVentanasSolicitadas();
    });

    internal void ShowWidget() => RequestActivation(widget: true);

    internal void ToggleWidget(DesktopWidgetKind kind)
    {
        if (IsWidgetOpen(kind))
            CloseWidget(kind);
        else
            OpenWidget(kind);
    }

    internal void OpenWidget(DesktopWidgetKind kind) => _ = AbrirWidgetAsync(kind, activate: true, persistOpen: true);

    internal void CloseWidget(DesktopWidgetKind kind)
    {
        if (_widgets.TryGetValue(kind, out var abierto))
            abierto.CerrarDesdeControl();
    }

    internal void CloseAllWidgets()
    {
        foreach (var widget in _widgets.Values.ToArray())
            widget.CerrarDesdeControl();
    }

    protected override async void OnLaunched(LaunchActivatedEventArgs args)
    {
        try
        {
            await Task.Run(PsnWebLoginControl.LimpiarPerfilesHuérfanos);
        }
        catch (Exception error)
        {
            // Limpieza de cortesía: nunca debe impedir el arranque (estamos en un async void).
            Log.Warn("psn", $"No se pudieron limpiar los perfiles temporales de PlayStation ({error.GetType().Name}).");
        }

        var ventana = new MainWindow();
        _ventana = ventana;
        if (ventana.FinDeSesión)
            return;

        var cierreInesperado = Log.BeginSession();

        AppServices servicios;
        try
        {
            servicios = await ventana.AbrirServiciosAsync(cierreInesperado);
        }
        catch (CoreException.UnsupportedDatabaseVersion error)
        {
            Log.Error("app", "Versión de base de datos no soportada.", error);
            SystemSessionEnd.FinishSession();
            if (!ventana.FinDeSesión)
                await ventana.MostrarErrorDeAperturaAsync("Versión de base de datos no soportada");
            return;
        }
        catch (Exception error)
        {
            Log.Error("app", "No se pudo abrir la base de datos local.", error);
            SystemSessionEnd.FinishSession();
            if (!ventana.FinDeSesión)
                await ventana.MostrarErrorDeAperturaAsync("No se pudo abrir la base de datos local.");
            return;
        }

        if (ventana.FinDeSesión)
            return;

        ventana.Conectar(servicios);
        ventana.AppWindow.Closing += AlCerrarPrincipal;
        ventana.Closed += AlDestruirPrincipal;
        _servicios = servicios;
        servicios.Scheduler.Start();
        servicios.StartUpdateChecks();
        MostrarVentanasSolicitadas();
    }

    private void MostrarVentanasSolicitadas()
    {
        if (_servicios is not { } servicios || _ventana is not { FinDeSesión: false } principal)
            return;

        if (_abrirWidget)
        {
            _abrirWidget = false;
            _ = AbrirWidgetsGuardadosAsync(servicios, principal);
        }

        if (_abrirPrincipal)
        {
            _abrirPrincipal = false;
            principal.TraerAlFrente();
        }
    }

    private async Task AbrirWidgetsGuardadosAsync(AppServices servicios, MainWindow principal)
    {
        if (_widgets.Count > 0)
        {
            foreach (var abierto in _widgets.Values.ToArray())
                abierto.Activate();
            return;
        }

        var estado = await CargarEstadoWidgetsAsync(servicios);
        if (_servicios != servicios || _ventana != principal || principal.FinDeSesión)
            return;

        var tipos = estado.OpenWidgets.Length > 0 ? estado.OpenWidgets : [DesktopWidgetKind.Activity];
        var activar = principal.AppWindow.IsVisible;
        foreach (var tipo in tipos)
            CrearYMostrarWidget(servicios, principal, tipo, estado.PlacementFor(tipo), activar);
    }

    private async Task AbrirWidgetAsync(DesktopWidgetKind kind, bool activate, bool persistOpen)
    {
        if (_servicios is not { } servicios || _ventana is not { FinDeSesión: false } principal)
            return;

        if (_widgets.TryGetValue(kind, out var abierto))
        {
            if (activate)
                abierto.Activate();
            return;
        }

        var estado = await CargarEstadoWidgetsAsync(servicios);
        if (_servicios != servicios || _ventana != principal || principal.FinDeSesión || _widgets.ContainsKey(kind))
            return;

        CrearYMostrarWidget(servicios, principal, kind, estado.PlacementFor(kind), activate);
        if (persistOpen)
            await PersistirAbiertoAsync(servicios, kind, open: true);
    }

    private void CrearYMostrarWidget(AppServices servicios, MainWindow principal, DesktopWidgetKind kind,
        WidgetPlacement placement, bool activate)
    {
        if (_widgets.ContainsKey(kind))
            return;

        var widget = new DesktopWidgetWindow(servicios, principal, kind, placement);
        _widgets[kind] = widget;
        widget.Closed += AlCerrarWidget;
        widget.AppWindow.Show(activateWindow: activate);
        WidgetsChanged?.Invoke();
    }

    private static async Task<DesktopWidgetsState> CargarEstadoWidgetsAsync(AppServices servicios)
    {
        try { return await servicios.Widgets.LoadAsync(); }
        catch (Exception error) when (error is CoreException or JsonException)
        {
            Log.Warn("widget", $"No se pudo leer la configuración de widgets ({error.GetType().Name}).");
            return DesktopWidgetsState.Default();
        }
    }

    private static async Task PersistirAbiertoAsync(AppServices servicios, DesktopWidgetKind kind, bool open)
    {
        try { await servicios.Widgets.SetOpenAsync(kind, open); }
        catch (Exception error) when (error is CoreException or JsonException)
        {
            Log.Warn("widget", $"No se pudo guardar el estado del widget ({error.GetType().Name}).");
        }
    }

    private void AlCerrarPrincipal(AppWindow sender, AppWindowClosingEventArgs args)
    {
        if (_widgets.Count == 0 || _ventana?.FinDeSesión != false)
            return;

        args.Cancel = true;
        sender.Hide();
    }

    private void AlCerrarWidget(object sender, WindowEventArgs args)
    {
        if (sender is not DesktopWidgetWindow widget)
            return;

        _widgets.Remove(widget.Kind);
        if (!_cerrandoApp && widget.ClosedByUser && _servicios is { } servicios)
            _ = PersistirAbiertoAsync(servicios, widget.Kind, open: false);

        WidgetsChanged?.Invoke();

        if (!_cerrandoApp && _widgets.Count == 0 && _ventana is { FinDeSesión: false } principal &&
            !principal.AppWindow.IsVisible)
            principal.Close();
    }

    private void AlDestruirPrincipal(object sender, WindowEventArgs args)
    {
        _cerrandoApp = true;
        _servicios = null;
        _ventana = null;
        foreach (var widget in _widgets.Values.ToArray())
            widget.Close();
        _widgets.Clear();
    }

    private static void AlOcurrirExcepciónDeInterfaz(object sender, Microsoft.UI.Xaml.UnhandledExceptionEventArgs args)
    {
        Log.Error("app", "Excepción no controlada en la interfaz.", args.Exception);
        Log.Flush();
    }

    private static void AlOcurrirExcepciónDelDominio(object sender, System.UnhandledExceptionEventArgs args)
    {
        if (args.ExceptionObject is Exception error)
            Log.Error("app", "Excepción no controlada en el proceso.", error);
        else
            Log.Error("app", $"Excepción no controlada en el proceso ({args.ExceptionObject?.GetType().Name ?? "desconocida"}).");
        Log.Flush();
    }

    private static void AlOcurrirExcepciónDeTarea(object? sender, UnobservedTaskExceptionEventArgs args)
    {
        Log.Error("app", "Excepción no observada en una tarea.", args.Exception);
        Log.Flush();
    }
}
