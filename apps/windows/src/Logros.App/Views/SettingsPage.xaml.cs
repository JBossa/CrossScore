// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/settings/SettingsScreen.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/accounts/AccountsScreen.kt.
using System.ComponentModel;
using System.Text.Json;
using Logros.App.Composition;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Common;
using Logros.Presentation.Navigation;
using Logros.Presentation.Settings;
using Logros.Presentation.Shell;
using Logros.Presentation.Sync;
using Logros.Presentation.Widgets;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Navigation;
using Microsoft.UI.Xaml.Shapes;
using static System.FormattableString;

namespace Logros.App.Views;

public sealed partial class SettingsPage : Page, IDisposable
{
    private static readonly ThemeMode[] OpcionesModo = Enum.GetValues<ThemeMode>();
    private static readonly AccentColor[] OpcionesAcento = Enum.GetValues<AccentColor>();
    private static readonly SyncInterval[] OpcionesIntervalo = Enum.GetValues<SyncInterval>();

    private readonly FilaCuenta[] _filas;
    private SettingsViewModel? _ajustes;
    private PageVisit? _visita;
    private bool _aplicandoSelección;
    private bool _aplicandoInicioDelWidget;
    private bool _editandoClave;
    private bool _guardandoClave;
    private bool _editandoIgdb;
    private bool _guardandoIgdb;
    private readonly CancellationTokenSource _cierreIgdb = new();
    private IReadOnlyList<string> _progreso = [];

    public SettingsPage()
    {
        InitializeComponent();
        Modos.ItemsSource = OpcionesModo.Select(Labels.ThemeModeLabel).ToArray();
        Acentos.ItemsSource = OpcionesAcento.Select(MuestraAcento).ToArray();
        Intervalos.ItemsSource = OpcionesIntervalo.Select(Labels.SyncIntervalLabel).ToArray();
        _filas =
        [
            CrearFila(Platform.RetroAchievements, "RetroAchievements", new Dest.LinkRa()),
            CrearFila(Platform.Steam, "Steam", new Dest.LinkSteam()),
            CrearFila(Platform.Psn, "PlayStation", new Dest.LinkPsn()),
            CrearFila(Platform.Xbox, "Xbox", new Dest.LinkXbox()),
        ];
    }

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        var visita = (PageVisit)e.Parameter;
        _visita = visita;
        var ajustes = visita.Services.CreateSettings();
        _ajustes = ajustes;
        ajustes.PropertyChanged += CambiaronLosAjustes;
        visita.Services.Sync.PropertyChanged += CambióLaSincronización;
        visita.Services.Shell.PropertyChanged += CambióElEstado;
        ((App)Application.Current).WidgetsChanged += ActualizarWidgetsAbiertos;
        AbrirRegistros.Command = ajustes.OpenLogsFolderCommand;
        if (visita.ShowAccounts)
            Loaded += MostrarCuentas;

        ActualizarSelecciones();
        ActualizarInicioDelWidget();
        ActualizarWidgetsAbiertos();
        ActualizarCuentas();
        ActualizarClave();
        ActualizarIgdb();
        ActualizarSync();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => Dispose();

    public void Dispose()
    {
        if (_ajustes is not { } ajustes || _visita is not { } visita)
            return;

        _ajustes = null;
        _visita = null;
        Loaded -= MostrarCuentas;
        Clave.Password = "";
        _cierreIgdb.Cancel();
        _cierreIgdb.Dispose();
        SecretoIgdb.Password = "";
        AbrirRegistros.Command = null;
        ajustes.PropertyChanged -= CambiaronLosAjustes;
        visita.Services.Sync.PropertyChanged -= CambióLaSincronización;
        visita.Services.Shell.PropertyChanged -= CambióElEstado;
        ((App)Application.Current).WidgetsChanged -= ActualizarWidgetsAbiertos;
        ajustes.Dispose();
    }

    private void ActualizarWidgetsAbiertos()
    {
        var app = (App)Application.Current;
        WidgetActividad.IsChecked = app.IsWidgetOpen(DesktopWidgetKind.Activity);
        WidgetEstadísticas.IsChecked = app.IsWidgetOpen(DesktopWidgetKind.Stats);
        WidgetVitrina.IsChecked = app.IsWidgetOpen(DesktopWidgetKind.Showcase);
        WidgetBacklog.IsChecked = app.IsWidgetOpen(DesktopWidgetKind.Backlog);
    }

    private void AlCambiarWidgetActividad(object sender, RoutedEventArgs args) =>
        CambiarWidget(DesktopWidgetKind.Activity, WidgetActividad.IsChecked == true);

    private void AlCambiarWidgetEstadísticas(object sender, RoutedEventArgs args) =>
        CambiarWidget(DesktopWidgetKind.Stats, WidgetEstadísticas.IsChecked == true);

    private void AlCambiarWidgetVitrina(object sender, RoutedEventArgs args) =>
        CambiarWidget(DesktopWidgetKind.Showcase, WidgetVitrina.IsChecked == true);

    private void AlCambiarWidgetBacklog(object sender, RoutedEventArgs args) =>
        CambiarWidget(DesktopWidgetKind.Backlog, WidgetBacklog.IsChecked == true);

    private static void CambiarWidget(DesktopWidgetKind kind, bool abrir)
    {
        var app = (App)Application.Current;
        if (abrir)
            app.OpenWidget(kind);
        else
            app.CloseWidget(kind);
    }

    private void ActualizarInicioDelWidget()
    {
        _aplicandoInicioDelWidget = true;
        InicioDelWidget.IsOn = WidgetStartup.Current.Enabled;
        _aplicandoInicioDelWidget = false;
    }

    private void AlCambiarInicioDelWidget(object sender, RoutedEventArgs args)
    {
        if (_aplicandoInicioDelWidget || _visita is null)
            return;

        ActualizarTexto(ErrorWidget, null);
        try
        {
            WidgetStartup.Current.SetEnabled(InicioDelWidget.IsOn);
        }
        catch (Exception error)
        {
            Log.Error("widget", "No se pudo configurar el inicio del widget.", error);
            ActualizarInicioDelWidget();
            ActualizarTexto(ErrorWidget, "No se pudo guardar el inicio automático del widget.");
        }
    }

    private void ActualizarIgdb()
    {
        var conectado = _visita?.Services.Igdb.IsConfigured == true;
        EstadoIgdb.Text = conectado ? "Conectado" : "Sin conectar";
        EditarIgdb.Content = conectado ? "Editar conexión" : "Configurar";
        EditarIgdb.Visibility = Mostrar(!_editandoIgdb);
        DesconectarIgdb.Visibility = Mostrar(conectado && !_editandoIgdb);
        EdiciónIgdb.Visibility = Mostrar(_editandoIgdb);
        EditarIgdb.IsEnabled = DesconectarIgdb.IsEnabled = CancelarIgdb.IsEnabled = !_guardandoIgdb;
        ClienteIgdb.IsEnabled = SecretoIgdb.IsEnabled = !_guardandoIgdb;
        ActualizarBotónIgdb();
    }

    private void AlEditarIgdb(object sender, RoutedEventArgs args)
    {
        _editandoIgdb = true;
        ActualizarTexto(ErrorIgdb, null);
        ActualizarIgdb();
        ClienteIgdb.Focus(FocusState.Programmatic);
    }

    private void AlCancelarIgdb(object sender, RoutedEventArgs args)
    {
        ClienteIgdb.Text = SecretoIgdb.Password = "";
        _editandoIgdb = false;
        ActualizarTexto(ErrorIgdb, null);
        ActualizarIgdb();
        EditarIgdb.Focus(FocusState.Programmatic);
    }

    private void AlIntroducirIgdb(object sender, RoutedEventArgs args) => ActualizarBotónIgdb();

    private void ActualizarBotónIgdb()
    {
        if (_visita is not null)
            ConectarIgdb.IsEnabled = !_guardandoIgdb && !string.IsNullOrWhiteSpace(ClienteIgdb.Text) &&
                !string.IsNullOrWhiteSpace(SecretoIgdb.Password);
    }

    private async void AlConectarIgdb(object sender, RoutedEventArgs args) =>
        await CambiarIgdbAsync(conectar: true);

    private async void AlDesconectarIgdb(object sender, RoutedEventArgs args) =>
        await CambiarIgdbAsync(conectar: false);

    private async Task CambiarIgdbAsync(bool conectar)
    {
        if (_visita?.Services.Igdb is not { } igdb)
            return;

        _guardandoIgdb = true;
        ActualizarIgdb();
        ActualizarTexto(ErrorIgdb, null);
        string? mensaje = null;
        try
        {
            if (conectar)
            {
                await igdb.ConnectAsync(ClienteIgdb.Text, SecretoIgdb.Password, _cierreIgdb.Token);
                _visita?.Services.Catalog.Refresh();
            }
            else
                await igdb.DisconnectAsync(_cierreIgdb.Token);
            ClienteIgdb.Text = SecretoIgdb.Password = "";
            _editandoIgdb = false;
        }
        catch (ArgumentException)
        {
            mensaje = "Ingresa el Client ID y el secreto de Twitch.";
        }
        catch (OperationCanceledException) when (_visita is null) { }
        catch (Exception error) when (error is HttpRequestException or JsonException or IOException
            or UnauthorizedAccessException or OperationCanceledException or System.Security.Cryptography.CryptographicException)
        {
            mensaje = "No se pudo actualizar la conexión. Revisa las credenciales y la conexión a Twitch.";
        }
        finally
        {
            _guardandoIgdb = false;
            if (_visita is not null)
            {
                ActualizarIgdb();
                ActualizarTexto(ErrorIgdb, mensaje);
            }
        }
    }

    private void MostrarCuentas(object sender, RoutedEventArgs args)
    {
        Loaded -= MostrarCuentas;
        IrACuentas();
    }

    internal void IrACuentas()
    {
        Cuentas.StartBringIntoView(new BringIntoViewOptions { AnimationDesired = false, VerticalAlignmentRatio = 0 });
        var vinculadas = _visita?.Services.Shell.Linked;
        var disponible = _filas.FirstOrDefault(fila => vinculadas?.Contains(fila.Plataforma) == false);
        (disponible ?? _filas[0]).Vincular.Focus(FocusState.Programmatic);
    }

    private void AlCambiarAnchoDeApariencia(object sender, SizeChangedEventArgs args)
    {
        var columnas = args.NewSize.Width >= 460 ? 3 : args.NewSize.Width >= 310 ? 2 : 1;
        Modos.MaxColumns = Acentos.MaxColumns = columnas;
    }

    private static RadioButton MuestraAcento(AccentColor valor)
    {
        var (etiqueta, relleno, brillante) = Labels.Accent(valor);
        var radio = new RadioButton
        {
            MinWidth = 0,
            Content = new StackPanel
            {
                Orientation = Orientation.Horizontal,
                Spacing = 6,
                Children =
                {
                    new Ellipse
                    {
                        Width = 14, Height = 14, StrokeThickness = 1,
                        Fill = new SolidColorBrush(ThemeApplier.ColorArgb(relleno)),
                        Stroke = new SolidColorBrush(ThemeApplier.ColorArgb(brillante)),
                    },
                    new TextBlock { Text = etiqueta },
                },
            },
        };
        AutomationProperties.SetName(radio, etiqueta);
        return radio;
    }

    private FilaCuenta CrearFila(Platform plataforma, string etiqueta, Dest destino)
    {
        var estado = new TextBlock { Style = (Style)Resources["TextoSecundario"] };
        var vincular = new Button { Content = "Vincular", VerticalAlignment = VerticalAlignment.Center };
        var desvincular = new Button { Content = "Desvincular", VerticalAlignment = VerticalAlignment.Center };
        vincular.Click += (_, _) => _visita?.Navigator.Push(destino);
        desvincular.Click += async (_, _) => await GuardarAsync(ajustes => ajustes.UnlinkAsync(plataforma));

        var fila = new Grid { ColumnSpacing = 8, RowSpacing = 6 };
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        fila.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        fila.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        var título = new TextBlock { Text = etiqueta, FontWeight = Microsoft.UI.Text.FontWeights.SemiBold,
            TextWrapping = TextWrapping.Wrap };
        PlatformTint.SetPlatform(título, plataforma);
        var texto = new StackPanel
        {
            Spacing = 2,
            Children = { título, estado },
        };
        var acciones = new StackPanel { Spacing = 6, Orientation = Orientation.Horizontal, Children = { vincular, desvincular } };
        fila.Children.Add(texto);
        fila.Children.Add(acciones);
        fila.SizeChanged += (_, cambio) =>
        {
            var enFila = cambio.NewSize.Width >= 590;
            Grid.SetColumnSpan(texto, enFila ? 1 : 2);
            Grid.SetColumn(acciones, enFila ? 1 : 0);
            Grid.SetColumnSpan(acciones, enFila ? 1 : 2);
            Grid.SetRow(acciones, enFila ? 0 : 1);
        };
        Grid.SetColumnSpan(texto, 2);
        Grid.SetColumnSpan(acciones, 2);
        Grid.SetRow(acciones, 1);
        FilasDeCuentas.Children.Add(fila);
        return new FilaCuenta(plataforma, etiqueta, estado, vincular, desvincular);
    }

    private void CambiaronLosAjustes(object? sender, PropertyChangedEventArgs args)
    {
        switch (args.PropertyName)
        {
            case nameof(SettingsViewModel.Mode):
            case nameof(SettingsViewModel.Accent):
            case nameof(SettingsViewModel.SyncInterval):
            case nameof(SettingsViewModel.VerboseLogging):
                ActualizarSelecciones();
                break;
            case nameof(SettingsViewModel.Linked):
            case nameof(SettingsViewModel.Accounts):
            case nameof(SettingsViewModel.SyncErrors):
            case nameof(SettingsViewModel.IsUnlinking):
            case nameof(SettingsViewModel.Error):
                ActualizarCuentas();
                break;
            case nameof(SettingsViewModel.IsSyncing):
                ActualizarCuentas();
                ActualizarClave();
                ActualizarSync();
                break;
            case nameof(SettingsViewModel.HasSgdbKey):
            case nameof(SettingsViewModel.HasInvalidSgdbKey):
                ActualizarClave();
                break;
            case nameof(SettingsViewModel.RunSnapshot):
                ActualizarClave();
                ActualizarSync();
                break;
            case nameof(SettingsViewModel.LastSyncMs):
                ActualizarSync();
                break;
        }
    }

    private void CambióLaSincronización(object? sender, PropertyChangedEventArgs args)
    {
        if (args.PropertyName == nameof(SyncController.Busy))
            ActualizarSync();
    }

    private void CambióElEstado(object? sender, PropertyChangedEventArgs args)
    {
        if (args.PropertyName == nameof(ShellViewModel.Sync))
            ActualizarÚltimaSync();
        else if (args.PropertyName == nameof(ShellViewModel.ShownNotice))
            ActualizarAviso();
    }

    private void ActualizarSelecciones()
    {
        var ajustes = _ajustes!;
        _aplicandoSelección = true;
        try
        {
            Modos.SelectedIndex = Array.IndexOf(OpcionesModo, ajustes.Mode);
            Acentos.SelectedIndex = Array.IndexOf(OpcionesAcento, ajustes.Accent);
            Intervalos.SelectedIndex = Array.IndexOf(OpcionesIntervalo, ajustes.SyncInterval);
            RegistroDetallado.IsOn = ajustes.VerboseLogging;
        }
        finally
        {
            _aplicandoSelección = false;
        }
    }

    private void ActualizarCuentas()
    {
        var ajustes = _ajustes!;
        foreach (var fila in _filas)
        {
            var vinculada = ajustes.Linked.Contains(fila.Plataforma);
            var nombre = ajustes.Accounts.FirstOrDefault(cuenta => cuenta.Platform == fila.Plataforma)?.Username;
            var error = ajustes.SyncErrors.FirstOrDefault(entrada => entrada.Platform == fila.Plataforma)?.Error;
            fila.Estado.Text = vinculada ? EstadoCuenta(nombre, error) : "No vinculada";
            fila.Estado.Style = (Style)Resources[vinculada && error is not null ? "TextoError" : "TextoSecundario"];
            var vincular = vinculada ? "Volver a vincular" : "Vincular";
            fila.Vincular.Content = vincular;
            AutomationProperties.SetName(fila.Vincular, $"{vincular} {fila.Etiqueta}");
            AutomationProperties.SetName(fila.Desvincular, $"Desvincular {fila.Etiqueta}");
            fila.Vincular.IsEnabled = !ajustes.IsSyncing;
            fila.Desvincular.IsEnabled = !ajustes.IsSyncing && !ajustes.IsUnlinking;
            fila.Desvincular.Visibility = Mostrar(vinculada);
        }

        EsperaCuentas.Visibility = Mostrar(ajustes.IsSyncing);
        ActualizarTexto(ErrorCuenta, ajustes.Error);
    }

    private static string EstadoCuenta(string? nombre, SyncError? error) => error?.Kind switch
    {
        SyncErrorKind.Network => SyncTexts.NetworkErrorMessage,
        SyncErrorKind.RateLimited => "Demasiadas peticiones; se reintentará en la próxima sincronización.",
        SyncErrorKind.Unexpected => "Error al sincronizar",
        SyncErrorKind.Unauthorized => "Vuelve a vincular la cuenta",
        _ => nombre is null ? "Vinculada" : $"Vinculada como {nombre}",
    };

    private void ActualizarClave()
    {
        var ajustes = _ajustes!;
        var conectado = ajustes.HasSgdbKey;
        ClaveGuardada.Visibility = Mostrar(conectado && !_editandoClave);
        EdiciónClave.Visibility = Mostrar(_editandoClave);
        CambiarClave.Visibility = Mostrar(!_editandoClave);
        QuitarClave.Visibility = Mostrar(conectado && !_editandoClave);
        CambiarClave.Content = conectado ? "Editar conexión" : "Configurar";
        EstadoClave.Text = ajustes.HasInvalidSgdbKey ? "SteamGridDB rechazó la clave" : conectado ? "Conectado" : "Sin conectar";

        var arte = ajustes.RunSnapshot.Art;
        var textoArte = arte.Total > 0 ? Invariant($"Descargando carátulas {arte.Done}/{arte.Total}…") : "Buscando carátulas…";
        ActualizarTexto(ProgresoCarátulas, arte.Active ? textoArte : null);
        BarraCarátulas.Visibility = Mostrar(arte.Active && arte.Total > 0);
        BarraCarátulas.Maximum = Math.Max(1, arte.Total);
        BarraCarátulas.Value = Math.Clamp(arte.Done, 0, BarraCarátulas.Maximum);
        DescargarCarátulas.IsEnabled = !ajustes.IsSyncing && !ajustes.HasInvalidSgdbKey && !_guardandoClave;
        CambiarClave.IsEnabled = QuitarClave.IsEnabled = !ajustes.IsSyncing && !_guardandoClave;
        Clave.IsEnabled = CancelarClave.IsEnabled = !_guardandoClave;
        GuardarClave.IsEnabled = !_guardandoClave && !string.IsNullOrWhiteSpace(Clave.Password);
    }

    private void ActualizarSync()
    {
        var ajustes = _ajustes!;
        var controlador = _visita!.Services.Sync;
        ActualizarÚltimaSync();
        ActualizarAviso();
        var avances = ajustes.PlatformProgress.Select(progreso =>
            $"{Labels.PlatformLabel(progreso.Platform)} · {SyncTexts.PlatformRunProgressText(progreso)}").ToArray();
        if (!_progreso.SequenceEqual(avances))
            ProgresoPorPlataforma.ItemsSource = _progreso = avances;
        Sincronizar.IsEnabled = !ajustes.IsSyncing && !controlador.Busy;
    }

    private void ActualizarAviso() => ActualizarTexto(ResultadoSync, _visita!.Services.Shell.ShownNotice);

    private void ActualizarÚltimaSync()
    {
        var ahora = TimeProvider.System.GetUtcNow().ToUnixTimeMilliseconds();
        ÚltimaSync.Text = ShellLogic.ShellStatus(null, _ajustes!.LastSyncMs, ahora) ?? ShellLogic.NeverSyncedText;
    }

    private async void AlCambiarModo(object sender, SelectionChangedEventArgs args)
    {
        if (!_aplicandoSelección && _ajustes is { } ajustes && Modos.SelectedIndex >= 0 &&
            OpcionesModo[Modos.SelectedIndex] != ajustes.Mode)
            await GuardarAsync(vm => vm.SetModeAsync(OpcionesModo[Modos.SelectedIndex]));
    }

    private async void AlCambiarAcento(object sender, SelectionChangedEventArgs args)
    {
        if (!_aplicandoSelección && _ajustes is { } ajustes && Acentos.SelectedIndex >= 0 &&
            OpcionesAcento[Acentos.SelectedIndex] != ajustes.Accent)
            await GuardarAsync(vm => vm.SetAccentAsync(OpcionesAcento[Acentos.SelectedIndex]));
    }

    private async void AlCambiarIntervalo(object sender, SelectionChangedEventArgs args)
    {
        if (!_aplicandoSelección && _ajustes is { } ajustes && Intervalos.SelectedIndex >= 0 &&
            OpcionesIntervalo[Intervalos.SelectedIndex] != ajustes.SyncInterval)
            await GuardarAsync(vm => vm.SetSyncIntervalAsync(OpcionesIntervalo[Intervalos.SelectedIndex]));
    }

    private void AlCambiarRegistroDetallado(object sender, RoutedEventArgs args)
    {
        if (!_aplicandoSelección && _ajustes is { } ajustes && RegistroDetallado.IsOn != ajustes.VerboseLogging)
            ajustes.VerboseLogging = RegistroDetallado.IsOn;
    }

    private void AlSincronizar(object sender, RoutedEventArgs args) => _ajustes?.SyncNow();
    private void AlDescargarCarátulas(object sender, RoutedEventArgs args) => _ajustes?.SyncArtNow();

    private void AlCambiarClave(object sender, RoutedEventArgs args)
    {
        _editandoClave = true;
        ActualizarTexto(ErrorClave, null);
        ActualizarClave();
        Clave.Focus(FocusState.Programmatic);
    }

    private void AlCancelarClave(object sender, RoutedEventArgs args)
    {
        Clave.Password = "";
        _editandoClave = false;
        ActualizarTexto(ErrorClave, null);
        ActualizarClave();
        CambiarClave.Focus(FocusState.Programmatic);
    }

    private void AlIntroducirClave(object sender, RoutedEventArgs args)
    {
        if (_ajustes is not null)
            GuardarClave.IsEnabled = !_guardandoClave && !string.IsNullOrWhiteSpace(Clave.Password);
    }

    private async void AlGuardarClave(object sender, RoutedEventArgs args) =>
        await CambiarClaveAsync(ajustes => ajustes.SaveSgdbKeyAsync(Clave.Password));

    private async void AlQuitarClave(object sender, RoutedEventArgs args) =>
        await CambiarClaveAsync(ajustes => ajustes.RemoveSgdbKeyAsync());

    private async Task CambiarClaveAsync(Func<SettingsViewModel, Task> operación)
    {
        if (_ajustes is not { } ajustes)
            return;

        _guardandoClave = true;
        ActualizarClave();
        ActualizarTexto(ErrorClave, null);
        try
        {
            await operación(ajustes);
            Clave.Password = "";
            _editandoClave = false;
        }
        catch (Exception error)
        {
            Log.Error("settings", "No se pudo actualizar la conexión de SteamGridDB.", error);
            if (_ajustes == ajustes)
                ActualizarTexto(ErrorClave, "No se pudo actualizar la conexión.");
        }
        finally
        {
            _guardandoClave = false;
            if (_ajustes == ajustes)
                ActualizarClave();
        }
    }

    private async Task GuardarAsync(Func<SettingsViewModel, Task> operación)
    {
        if (_ajustes is not { } ajustes)
            return;

        ActualizarTexto(ErrorAjustes, null);
        try { await operación(ajustes); }
        catch (Exception error)
        {
            Log.Error("settings", "No se pudo actualizar el ajuste.", error);
            if (_ajustes == ajustes)
            {
                ActualizarSelecciones();
                ActualizarTexto(ErrorAjustes, "No se pudo guardar el ajuste.");
            }
        }
    }

    private static Visibility Mostrar(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;

    private static void ActualizarTexto(TextBlock bloque, string? texto)
    {
        bloque.Text = texto ?? "";
        bloque.Visibility = Mostrar(!string.IsNullOrEmpty(texto));
    }

    private sealed record FilaCuenta(Platform Plataforma, string Etiqueta, TextBlock Estado, Button Vincular, Button Desvincular);
}
