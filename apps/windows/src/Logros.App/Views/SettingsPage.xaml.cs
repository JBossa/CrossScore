// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/settings/SettingsScreen.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/accounts/AccountsScreen.kt.
using System.ComponentModel;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Common;
using Logros.Presentation.Navigation;
using Logros.Presentation.Settings;
using Logros.Presentation.Shell;
using Logros.Presentation.Sync;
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
    private bool _editandoClave;
    private bool _guardandoClave;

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
        AbrirRegistros.Command = ajustes.OpenLogsFolderCommand;
        if (visita.ShowAccounts)
            Loaded += MostrarCuentas;

        ActualizarSelecciones();
        ActualizarCuentas();
        ActualizarClave();
        ActualizarSync();
        ActualizarEstadísticas();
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
        AbrirRegistros.Command = null;
        ajustes.PropertyChanged -= CambiaronLosAjustes;
        visita.Services.Sync.PropertyChanged -= CambióLaSincronización;
        visita.Services.Shell.PropertyChanged -= CambióElEstado;
        ajustes.Dispose();
    }

    private void MostrarCuentas(object sender, RoutedEventArgs args)
    {
        Loaded -= MostrarCuentas;
        Cuentas.StartBringIntoView(new BringIntoViewOptions { AnimationDesired = false, VerticalAlignmentRatio = 0 });
        _filas[0].Vincular.Focus(FocusState.Programmatic);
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

        var fila = new Grid { ColumnSpacing = 8 };
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        fila.Children.Add(new StackPanel
        {
            Spacing = 2,
            Children = { new TextBlock { Text = etiqueta, FontWeight = Microsoft.UI.Text.FontWeights.SemiBold }, estado },
        });
        Grid.SetColumn(vincular, 1);
        Grid.SetColumn(desvincular, 2);
        fila.Children.Add(vincular);
        fila.Children.Add(desvincular);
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
            case nameof(SettingsViewModel.Stats):
                ActualizarEstadísticas();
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
        var guardada = ajustes.HasSgdbKey && !_editandoClave;
        ClaveGuardada.Visibility = Mostrar(guardada);
        EdiciónClave.Visibility = Mostrar(!guardada);
        CancelarClave.Visibility = Mostrar(_editandoClave);
        EstadoClave.Text = ajustes.HasInvalidSgdbKey ? "Clave no válida" : "Clave guardada";
        DescripciónClave.Text = ajustes.HasInvalidSgdbKey
            ? "SteamGridDB rechazó la clave; cámbiala para descargar carátulas."
            : "Token protegido en el almacén seguro del dispositivo.";

        var arte = ajustes.RunSnapshot.Art;
        var textoArte = arte.Total > 0 ? Invariant($"Descargando carátulas {arte.Done}/{arte.Total}…") : "Buscando carátulas…";
        ActualizarTexto(ProgresoCarátulas, arte.Active ? textoArte : null);
        BarraCarátulas.Visibility = Mostrar(arte.Active && arte.Total > 0);
        BarraCarátulas.Maximum = Math.Max(1, arte.Total);
        BarraCarátulas.Value = Math.Clamp(arte.Done, 0, BarraCarátulas.Maximum);
        DescargarCarátulas.Content = arte.Active ? "Descargando carátulas…" : "Descargar carátulas ahora";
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
        ProgresoPorPlataforma.ItemsSource = ajustes.PlatformProgress.Select(progreso =>
            $"{Labels.PlatformLabel(progreso.Platform)} · {SyncTexts.PlatformRunProgressText(progreso)}").ToArray();
        Sincronizar.IsEnabled = !ajustes.IsSyncing && !controlador.Busy;
    }

    private void ActualizarAviso() => ActualizarTexto(ResultadoSync, _visita!.Services.Shell.ShownNotice);

    private void ActualizarÚltimaSync()
    {
        var ahora = TimeProvider.System.GetUtcNow().ToUnixTimeMilliseconds();
        ÚltimaSync.Text = ShellLogic.ShellStatus(null, _ajustes!.LastSyncMs, ahora) ?? ShellLogic.NeverSyncedText;
    }

    private void ActualizarEstadísticas()
    {
        var datos = _ajustes!.Stats;
        BaseDeDatos.Visibility = Mostrar(datos is not null);
        if (datos is null)
            return;

        var estadísticas = new List<string>
        {
            $"Cuentas  {Format.FormatThousands(datos.Accounts)}",
            $"Juegos  {Format.FormatThousands(datos.GamesWithDetail)}/{Format.FormatThousands(datos.GamesTotal)} detalle",
            $"Carátulas  {Format.FormatThousands(datos.GamesWithArt)}",
            $"Logros  {Format.FormatThousands(datos.AchievementsTotal)}",
            $"Desbloqueos  {Format.FormatThousands(datos.UnlocksTotal)}",
        };
        if (datos.UnlocksUndated > 0)
            estadísticas.Add($"Sin fecha  {Format.FormatThousands(datos.UnlocksUndated)}");
        EstadísticasLocales.ItemsSource = estadísticas;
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
        ActualizarClave();
        Clave.Focus(FocusState.Programmatic);
    }

    private void AlCancelarClave(object sender, RoutedEventArgs args)
    {
        Clave.Password = "";
        _editandoClave = false;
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
        _guardandoClave = true;
        ActualizarClave();
        await GuardarAsync(operación);
        Clave.Password = "";
        _guardandoClave = _editandoClave = false;
        if (_ajustes is not null)
            ActualizarClave();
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
