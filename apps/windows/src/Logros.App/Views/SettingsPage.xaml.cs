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
using Microsoft.UI;
using Microsoft.UI.Text;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Microsoft.UI.Xaml.Navigation;
using Microsoft.UI.Xaml.Shapes;
using Windows.Foundation;
using Windows.UI;
using Windows.UI.ViewManagement;
using static System.FormattableString;

namespace Logros.App.Views;

public sealed partial class SettingsPage : Page, IDisposable
{
    private static readonly ThemeMode[] OpcionesModo = Enum.GetValues<ThemeMode>();
    private static readonly AccentColor[] OpcionesAcento = Enum.GetValues<AccentColor>();
    private static readonly SyncInterval[] OpcionesIntervalo = Enum.GetValues<SyncInterval>();

    private readonly TarjetaCuenta[] _cuentas;
    private readonly TarjetaTema[] _temas;
    private readonly MuestraAcento[] _acentos;
    private readonly BotónIntervalo[] _intervalos;
    private readonly TarjetaWidget[] _widgets;
    private readonly AccessibilitySettings _accesibilidad = new();

    private SettingsViewModel? _ajustes;
    private PageVisit? _visita;
    private bool _aplicandoSelección;
    private bool _aplicandoInicioDelWidget;
    private bool _aplicandoWidgets;
    private bool _editandoClave;
    private bool _guardandoClave;
    private bool _editandoIgdb;
    private bool _guardandoIgdb;
    private readonly CancellationTokenSource _cierreIgdb = new();

    public SettingsPage()
    {
        InitializeComponent();

        _cuentas =
        [
            CrearTarjetaCuenta(Platform.RetroAchievements, "RetroAchievements", new Dest.LinkRa()),
            CrearTarjetaCuenta(Platform.Steam, "Steam", new Dest.LinkSteam()),
            CrearTarjetaCuenta(Platform.Psn, "PlayStation", new Dest.LinkPsn()),
            CrearTarjetaCuenta(Platform.Xbox, "Xbox", new Dest.LinkXbox()),
        ];

        _temas = OpcionesModo.Select(CrearTarjetaTema).ToArray();
        _acentos = OpcionesAcento.Select(CrearMuestraAcento).ToArray();
        _intervalos = OpcionesIntervalo.Select(CrearBotónIntervalo).ToArray();
        _widgets =
        [
            CrearTarjetaWidget(DesktopWidgetKind.Activity, "\uE81C", "Actividad reciente",
                "Juego en curso, próximo objetivo y últimos logros."),
            CrearTarjetaWidget(DesktopWidgetKind.Stats, "\uE9D9", "Estadísticas generales",
                "Anillo global al 100 %, racha máxima y progreso."),
            CrearTarjetaWidget(DesktopWidgetKind.Showcase, "\uE734", "Vitrina",
                "Juegos completados, portadas recientes y desglose."),
            CrearTarjetaWidget(DesktopWidgetKind.Backlog, "\uE8FD", "Mi backlog",
                "Tus próximos juegos ordenados por prioridad."),
        ];

        CargarInformaciónDeApp();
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
        visita.Services.Shell.RestartToUpdateCommand.CanExecuteChanged += CambióReinicioActualización;
        ((App)Application.Current).WidgetsChanged += ActualizarWidgetsAbiertos;
        ActualThemeChanged += AlCambiarTemaReal;
        AbrirRegistros.Command = ajustes.OpenLogsFolderCommand;
        if (visita.ShowAccounts)
            Loaded += MostrarCuentas;

        ActualizarSelecciones();
        ActualizarInicioDelWidget();
        ActualizarWidgetsAbiertos();
        ActualizarCuentas();
        ActualizarClave();
        ActualizarIgdb();
        ActualizarResumenMetadatos();
        ActualizarSync();
        ActualizarBaseDeDatos();
        ActualizarAvisoActualización();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => Dispose();

    public void Dispose()
    {
        if (_ajustes is not { } ajustes || _visita is not { } visita)
            return;

        _ajustes = null;
        _visita = null;
        Loaded -= MostrarCuentas;
        ActualThemeChanged -= AlCambiarTemaReal;
        Clave.Password = "";
        _cierreIgdb.Cancel();
        _cierreIgdb.Dispose();
        SecretoIgdb.Password = "";
        AbrirRegistros.Command = null;
        ajustes.PropertyChanged -= CambiaronLosAjustes;
        visita.Services.Sync.PropertyChanged -= CambióLaSincronización;
        visita.Services.Shell.PropertyChanged -= CambióElEstado;
        visita.Services.Shell.RestartToUpdateCommand.CanExecuteChanged -= CambióReinicioActualización;
        ((App)Application.Current).WidgetsChanged -= ActualizarWidgetsAbiertos;
        ajustes.Dispose();
    }

    internal void IrACuentas()
    {
        Cuentas.StartBringIntoView(new BringIntoViewOptions { AnimationDesired = false, VerticalAlignmentRatio = 0 });
        var vinculadas = _visita?.Services.Shell.Linked;
        var disponible = _cuentas.FirstOrDefault(fila => vinculadas?.Contains(fila.Plataforma) == false);
        (disponible ?? _cuentas[0]).Vincular.Focus(FocusState.Programmatic);
    }

    private void MostrarCuentas(object sender, RoutedEventArgs args)
    {
        Loaded -= MostrarCuentas;
        IrACuentas();
    }

    private void AlCambiarTemaReal(FrameworkElement sender, object args)
    {
        if (_ajustes is null || _visita is null)
            return;

        ActualizarCuentas();
        ActualizarWidgetsAbiertos();
        ActualizarClave();
        ActualizarIgdb();
        ActualizarResumenMetadatos();
        ActualizarSync();
    }

    private void CargarInformaciónDeApp()
    {
        var rutaIcono = System.IO.Path.Combine(AppContext.BaseDirectory, "Assets", "crossscore.ico");
        if (File.Exists(rutaIcono))
            IconoApp.Source = new BitmapImage(new Uri(rutaIcono));

        var versión = SettingsLogic.FormatAppVersion(typeof(SettingsPage).Assembly.GetName().Version);
        if (!string.IsNullOrEmpty(versión))
        {
            TextoVersión.Text = versión;
            PíldoraVersión.Visibility = Visibility.Visible;
        }
    }

    // ─── Construcción de tarjetas y controles interactivos ────────────────

    private TarjetaCuenta CrearTarjetaCuenta(Platform plataforma, string etiqueta, Dest destino)
    {
        var franja = new Border { Style = (Style)Resources["FranjaCuentaInactiva"] };

        var avatar = new PersonPicture { Width = 38, Height = 38, VerticalAlignment = VerticalAlignment.Center };
        var anilloAvatar = new Border
        {
            Width = 44,
            Height = 44,
            CornerRadius = new CornerRadius(22),
            BorderThickness = new Thickness(2),
            Padding = new Thickness(1),
            Child = avatar,
        };
        PlatformTint.SetPlatform(anilloAvatar, plataforma);

        var logoMini = new Border
        {
            Style = (Style)Resources["LogoMiniCuenta"],
            Child = new Image
            {
                Source = new BitmapImage(PlatformAssets.Logo(plataforma)),
                Width = 13,
                Height = 13,
                Stretch = Stretch.Uniform,
            },
        };
        var identidadVinculada = new Grid
        {
            Width = 46,
            Height = 46,
            VerticalAlignment = VerticalAlignment.Center,
            Visibility = Visibility.Collapsed,
            Children = { anilloAvatar, logoMini },
        };
        AutomationProperties.SetAccessibilityView(identidadVinculada, AccessibilityView.Raw);

        var identidadSinVincular = new Border
        {
            Style = (Style)Resources["IdentidadSinVincular"],
            Child = new Image
            {
                Source = new BitmapImage(PlatformAssets.Logo(plataforma)),
                Width = 24,
                Height = 24,
                Stretch = Stretch.Uniform,
            },
        };
        AutomationProperties.SetAccessibilityView(identidadSinVincular, AccessibilityView.Raw);

        var título = new TextBlock
        {
            Text = etiqueta,
            Style = (Style)Application.Current.Resources["BodyStrongTextBlockStyle"],
            TextWrapping = TextWrapping.NoWrap,
            TextTrimming = TextTrimming.CharacterEllipsis,
        };
        var subtítulo = new TextBlock
        {
            Style = (Style)Resources["DescripciónAjuste"],
            TextWrapping = TextWrapping.NoWrap,
            TextTrimming = TextTrimming.CharacterEllipsis,
        };
        var textos = new StackPanel
        {
            VerticalAlignment = VerticalAlignment.Center,
            Spacing = 2,
            Children = { título, subtítulo },
        };

        var puntoEstado = new Ellipse { Width = 6, Height = 6, VerticalAlignment = VerticalAlignment.Center };
        var textoEstado = new TextBlock { FontSize = 11, FontWeight = FontWeights.SemiBold, VerticalAlignment = VerticalAlignment.Center };
        var píldoraEstado = new Border
        {
            CornerRadius = new CornerRadius(10),
            Padding = new Thickness(8, 3, 8, 3),
            VerticalAlignment = VerticalAlignment.Top,
            Child = new StackPanel
            {
                Orientation = Orientation.Horizontal,
                Spacing = 5,
                Children = { puntoEstado, textoEstado },
            },
        };

        var cabecera = new Grid { ColumnSpacing = 12 };
        cabecera.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        cabecera.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        cabecera.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        var contenedorIdentidad = new Grid { Children = { identidadSinVincular, identidadVinculada } };
        cabecera.Children.Add(contenedorIdentidad);
        cabecera.Children.Add(textos);
        cabecera.Children.Add(píldoraEstado);
        Grid.SetColumn(textos, 1);
        Grid.SetColumn(píldoraEstado, 2);

        var iconoError = new FontIcon
        {
            Glyph = "\uE7BA",
            FontSize = 13,
            VerticalAlignment = VerticalAlignment.Top,
            Margin = new Thickness(0, 2, 0, 0),
        };
        var textoError = new TextBlock
        {
            Style = (Style)Application.Current.Resources["CaptionTextBlockStyle"],
            TextWrapping = TextWrapping.Wrap,
        };
        var filaError = new Grid { ColumnSpacing = 8 };
        filaError.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        filaError.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        filaError.Children.Add(iconoError);
        filaError.Children.Add(textoError);
        Grid.SetColumn(textoError, 1);
        var avisoError = new Border
        {
            CornerRadius = new CornerRadius(8),
            Padding = new Thickness(10, 7, 10, 7),
            Margin = new Thickness(0, 10, 0, 0),
            Visibility = Visibility.Collapsed,
            Child = filaError,
        };

        var iconoVincular = new FontIcon { FontSize = 12, VerticalAlignment = VerticalAlignment.Center };
        var textoVincular = new TextBlock { VerticalAlignment = VerticalAlignment.Center };
        var vincular = new Button
        {
            CornerRadius = new CornerRadius(8),
            Padding = new Thickness(12, 6, 12, 6),
            Content = new StackPanel
            {
                Orientation = Orientation.Horizontal,
                Spacing = 6,
                Children = { iconoVincular, textoVincular },
            },
        };
        vincular.Click += (_, _) => _visita?.Navigator.Push(destino);

        var confirmarDesvincular = new Button
        {
            Content = "Desvincular",
            Style = (Style)Application.Current.Resources["AccentButtonStyle"],
            CornerRadius = new CornerRadius(8),
        };
        var cancelarDesvincular = new Button
        {
            Content = "Cancelar",
            CornerRadius = new CornerRadius(8),
        };
        var flyoutDesvincular = new Flyout
        {
            Content = new StackPanel
            {
                MaxWidth = 260,
                Spacing = 10,
                Children =
                {
                    new TextBlock
                    {
                        Text = $"¿Desvincular {etiqueta}?",
                        Style = (Style)Application.Current.Resources["BodyStrongTextBlockStyle"],
                    },
                    new TextBlock
                    {
                        Text = "Se borrarán las credenciales guardadas en este equipo. Podrás volver a vincularla cuando quieras.",
                        Style = (Style)Resources["DescripciónAjuste"],
                    },
                    new StackPanel
                    {
                        Orientation = Orientation.Horizontal,
                        Spacing = 8,
                        Children = { confirmarDesvincular, cancelarDesvincular },
                    },
                },
            },
        };
        confirmarDesvincular.Click += async (_, _) =>
        {
            flyoutDesvincular.Hide();
            await GuardarAsync(ajustes => ajustes.UnlinkAsync(plataforma));
        };
        cancelarDesvincular.Click += (_, _) => flyoutDesvincular.Hide();

        var desvincular = new Button
        {
            Content = "Desvincular",
            Style = (Style)Application.Current.Resources["SubtleButtonStyle"],
            CornerRadius = new CornerRadius(8),
            Padding = new Thickness(10, 6, 10, 6),
            Flyout = flyoutDesvincular,
        };

        var acciones = new Grid { Margin = new Thickness(0, 12, 0, 0), ColumnSpacing = 8 };
        acciones.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        acciones.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        acciones.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        acciones.Children.Add(vincular);
        acciones.Children.Add(desvincular);
        Grid.SetColumn(desvincular, 2);

        var cuerpo = new Grid { Padding = new Thickness(16, 14, 16, 14) };
        cuerpo.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        cuerpo.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
        cuerpo.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        cuerpo.Children.Add(cabecera);
        cuerpo.Children.Add(avisoError);
        cuerpo.Children.Add(acciones);
        Grid.SetRow(avisoError, 1);
        Grid.SetRow(acciones, 2);

        var contenedor = new Grid();
        contenedor.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        contenedor.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        contenedor.Children.Add(franja);
        contenedor.Children.Add(cuerpo);
        Grid.SetColumn(cuerpo, 1);

        var tarjeta = new Border
        {
            Style = (Style)Resources["Tarjeta"],
            Padding = new Thickness(0),
            Child = contenedor,
        };
        FilasDeCuentas.Children.Add(tarjeta);

        return new TarjetaCuenta(plataforma, etiqueta, franja, identidadVinculada, identidadSinVincular, avatar,
            subtítulo, píldoraEstado, puntoEstado, textoEstado, avisoError, iconoError, textoError,
            vincular, iconoVincular, textoVincular, desvincular);
    }

    private TarjetaTema CrearTarjetaTema(ThemeMode modo)
    {
        var etiqueta = Labels.ThemeModeLabel(modo);
        var glifo = modo switch
        {
            ThemeMode.Light => "\uE706",
            ThemeMode.Dark => "\uE708",
            _ => "\uE7F4",
        };

        var vistaPrevia = CrearMiniaturaTema(modo);
        var insigniaSelección = new Border
        {
            Style = (Style)Resources["InsigniaCheckAcento"],
            Visibility = Visibility.Collapsed,
            Child = new FontIcon { Glyph = "\uE73E", Style = (Style)Resources["CheckSobreAcento"] },
        };
        var cajaMiniatura = new Grid
        {
            Height = 66,
            CornerRadius = new CornerRadius(8),
            Children = { vistaPrevia, insigniaSelección },
        };

        var icono = new FontIcon { Glyph = glifo, FontSize = 12, VerticalAlignment = VerticalAlignment.Center };
        var texto = new TextBlock
        {
            Text = etiqueta,
            Style = (Style)Application.Current.Resources["CaptionTextBlockStyle"],
            VerticalAlignment = VerticalAlignment.Center,
        };
        var pie = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 6,
            HorizontalAlignment = HorizontalAlignment.Center,
            Children = { icono, texto },
        };

        var veloActivo = new Border
        {
            Style = (Style)Resources["VeloAcentoTema"],
            Visibility = Visibility.Collapsed,
        };

        var marco = new Border
        {
            Style = (Style)Resources["MarcoTemaNormal"],
            Child = new Grid
            {
                Children =
                {
                    veloActivo,
                    new StackPanel
                    {
                        Padding = new Thickness(8, 8, 8, 10),
                        Spacing = 8,
                        Children = { cajaMiniatura, pie },
                    },
                },
            },
        };

        var botón = new Button
        {
            Style = (Style)Resources["BotónTarjetaTema"],
            Content = marco,
        };
        AutomationProperties.SetName(botón, $"Tema {etiqueta}");
        botón.Click += async (_, _) =>
        {
            if (!_aplicandoSelección && _ajustes is { } ajustes && ajustes.Mode != modo)
                await GuardarAsync(vm => vm.SetModeAsync(modo));
        };

        Modos.Children.Add(botón);
        return new TarjetaTema(modo, botón, marco, veloActivo, insigniaSelección, texto);
    }

    private FrameworkElement CrearMiniaturaTema(ThemeMode modo)
    {
        if (modo == ThemeMode.System)
        {
            var división = new Grid();
            división.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            división.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });

            var ladoClaro = CrearPanelMiniTema(oscuro: false, compacto: true);
            var ladoOscuro = CrearPanelMiniTema(oscuro: true, compacto: true);
            división.Children.Add(ladoClaro);
            división.Children.Add(ladoOscuro);
            Grid.SetColumn(ladoOscuro, 1);

            var líneaMedia = new Border
            {
                Width = 1,
                HorizontalAlignment = HorizontalAlignment.Right,
                Background = new SolidColorBrush(Color.FromArgb(60, 128, 128, 128)),
            };
            división.Children.Add(líneaMedia);

            return new Border
            {
                CornerRadius = new CornerRadius(8),
                BorderThickness = new Thickness(1),
                BorderBrush = new SolidColorBrush(Color.FromArgb(45, 128, 128, 128)),
                Child = división,
            };
        }

        var oscuro = modo == ThemeMode.Dark;
        return new Border
        {
            CornerRadius = new CornerRadius(8),
            BorderThickness = new Thickness(1),
            BorderBrush = new SolidColorBrush(oscuro ? Color.FromArgb(36, 255, 255, 255) : Color.FromArgb(30, 0, 0, 0)),
            Child = CrearPanelMiniTema(oscuro, compacto: false),
        };
    }

    private Grid CrearPanelMiniTema(bool oscuro, bool compacto)
    {
        var fondo = oscuro ? Color.FromArgb(255, 27, 29, 36) : Color.FromArgb(255, 243, 245, 249);
        var barra = oscuro ? Color.FromArgb(255, 19, 21, 27) : Color.FromArgb(255, 229, 233, 240);
        var tarjeta = oscuro ? Color.FromArgb(255, 40, 43, 54) : Color.FromArgb(255, 255, 255, 255);
        var línea = oscuro ? Color.FromArgb(72, 255, 255, 255) : Color.FromArgb(56, 30, 41, 59);
        var estiloBarraAcento = (Style)Resources["BarraAcentoMini"];

        var grid = new Grid { Background = new SolidColorBrush(fondo) };
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(compacto ? 16 : 22) });
        grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });

        var panelIzq = new StackPanel
        {
            Background = new SolidColorBrush(barra),
            Padding = new Thickness(4, 8, 4, 6),
            Spacing = 4,
            Children =
            {
                new Border { Height = 4, CornerRadius = new CornerRadius(2), Style = estiloBarraAcento },
                new Border { Height = 3, CornerRadius = new CornerRadius(1.5), Background = new SolidColorBrush(línea) },
                new Border { Height = 3, CornerRadius = new CornerRadius(1.5), Background = new SolidColorBrush(línea), Opacity = 0.6 },
            },
        };

        var contenido = new StackPanel
        {
            Padding = new Thickness(6, 8, 6, 6),
            Spacing = 5,
            Children =
            {
                new Border
                {
                    Height = 16,
                    CornerRadius = new CornerRadius(4),
                    Background = new SolidColorBrush(tarjeta),
                    Padding = new Thickness(5, 4, 5, 4),
                    Child = new Border
                    {
                        Height = 4,
                        Width = compacto ? 14 : 22,
                        HorizontalAlignment = HorizontalAlignment.Left,
                        CornerRadius = new CornerRadius(2),
                        Style = estiloBarraAcento,
                    },
                },
                new Border
                {
                    Height = 22,
                    CornerRadius = new CornerRadius(4),
                    Background = new SolidColorBrush(tarjeta),
                    Padding = new Thickness(5, 5, 5, 5),
                    Child = new StackPanel
                    {
                        Spacing = 3,
                        Children =
                        {
                            new Border { Height = 3, CornerRadius = new CornerRadius(1.5), Background = new SolidColorBrush(línea) },
                            new Border
                            {
                                Height = 3,
                                Width = compacto ? 16 : 28,
                                HorizontalAlignment = HorizontalAlignment.Left,
                                CornerRadius = new CornerRadius(1.5),
                                Background = new SolidColorBrush(línea),
                                Opacity = 0.55,
                            },
                        },
                    },
                },
            },
        };

        grid.Children.Add(panelIzq);
        grid.Children.Add(contenido);
        Grid.SetColumn(contenido, 1);
        return grid;
    }

    private MuestraAcento CrearMuestraAcento(AccentColor acento)
    {
        var (etiqueta, relleno, brillante) = Labels.Accent(acento);
        var colorRelleno = ThemeApplier.ColorArgb(relleno);
        var colorBrillante = ThemeApplier.ColorArgb(brillante);

        var anillo = new Ellipse
        {
            Style = (Style)Resources["AnilloMuestraAcento"],
            Visibility = Visibility.Collapsed,
        };

        var disco = new Border
        {
            Width = 32,
            Height = 32,
            CornerRadius = new CornerRadius(16),
            BorderThickness = new Thickness(1),
            BorderBrush = new SolidColorBrush(Color.FromArgb(64, 255, 255, 255)),
            Background = new LinearGradientBrush
            {
                StartPoint = new Point(0, 0),
                EndPoint = new Point(1, 1),
                GradientStops =
                {
                    new GradientStop { Color = colorBrillante, Offset = 0 },
                    new GradientStop { Color = colorRelleno, Offset = 0.38 },
                },
            },
        };

        var check = new FontIcon
        {
            Glyph = "\uE73E",
            FontSize = 13,
            Foreground = new SolidColorBrush(Colors.White),
            Visibility = Visibility.Collapsed,
        };

        var botón = new Button
        {
            Style = (Style)Resources["BotónMuestraAcento"],
            Content = new Grid
            {
                Width = 44,
                Height = 44,
                Children = { anillo, disco, check },
            },
        };
        ToolTipService.SetToolTip(botón, etiqueta);
        AutomationProperties.SetName(botón, $"Color de acento {etiqueta}");
        botón.Click += async (_, _) =>
        {
            if (!_aplicandoSelección && _ajustes is { } ajustes && ajustes.Accent != acento)
                await GuardarAsync(vm => vm.SetAccentAsync(acento));
        };

        Acentos.Children.Add(botón);
        return new MuestraAcento(acento, etiqueta, botón, anillo, check);
    }

    private BotónIntervalo CrearBotónIntervalo(SyncInterval intervalo)
    {
        var etiqueta = Labels.SyncIntervalLabel(intervalo);
        var botón = new ToggleButton
        {
            Style = (Style)Resources["BotónFrecuencia"],
            Content = etiqueta,
        };
        AutomationProperties.SetName(botón, $"Sincronización {etiqueta}");
        botón.Click += async (_, _) =>
        {
            if (_aplicandoSelección || _ajustes is not { } ajustes)
                return;

            if (ajustes.SyncInterval == intervalo)
            {
                botón.IsChecked = true;
                return;
            }
            await GuardarAsync(vm => vm.SetSyncIntervalAsync(intervalo));
        };

        Intervalos.Children.Add(botón);
        return new BotónIntervalo(intervalo, botón);
    }

    private TarjetaWidget CrearTarjetaWidget(DesktopWidgetKind tipo, string glifo, string título, string descripción)
    {
        var fondoIconoActivo = new Border
        {
            Style = (Style)Resources["FondoIconoWidgetActivo"],
            Visibility = Visibility.Collapsed,
        };
        var fondoIconoInactivo = new Border
        {
            Style = (Style)Resources["FondoIconoWidgetInactivo"],
        };
        var icono = new FontIcon
        {
            Glyph = glifo,
            Style = (Style)Resources["IconoWidgetNormal"],
        };
        var cajaIcono = new Grid
        {
            Width = 38,
            Height = 38,
            VerticalAlignment = VerticalAlignment.Center,
            Children = { fondoIconoInactivo, fondoIconoActivo, icono },
        };
        AutomationProperties.SetAccessibilityView(cajaIcono, AccessibilityView.Raw);

        var textoTítulo = new TextBlock
        {
            Text = título,
            Style = (Style)Application.Current.Resources["BodyStrongTextBlockStyle"],
            TextWrapping = TextWrapping.Wrap,
        };
        var textoDesc = new TextBlock
        {
            Text = descripción,
            Style = (Style)Resources["DescripciónAjuste"],
        };
        var textos = new StackPanel
        {
            VerticalAlignment = VerticalAlignment.Center,
            Spacing = 2,
            Children = { textoTítulo, textoDesc },
        };

        var interruptor = new ToggleSwitch
        {
            Style = (Style)Resources["InterruptorCompacto"],
        };
        AutomationProperties.SetName(interruptor, $"Mostrar widget {título}");
        interruptor.Toggled += (_, _) =>
        {
            if (!_aplicandoWidgets)
                CambiarWidget(tipo, interruptor.IsOn);
        };

        var fila = new Grid { ColumnSpacing = 12, Padding = new Thickness(14, 12, 14, 12) };
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        fila.Children.Add(cajaIcono);
        fila.Children.Add(textos);
        fila.Children.Add(interruptor);
        Grid.SetColumn(textos, 1);
        Grid.SetColumn(interruptor, 2);

        var veloHover = new Border
        {
            Style = (Style)Resources["VeloHoverWidget"],
            Opacity = 0,
        };

        var veloActivo = new Border
        {
            Style = (Style)Resources["VeloAcentoWidget"],
            Visibility = Visibility.Collapsed,
        };

        var tarjeta = new Border
        {
            Style = (Style)Resources["TarjetaWidgetNormal"],
            Child = new Grid { Children = { veloActivo, veloHover, fila } },
        };

        tarjeta.PointerEntered += (_, _) => veloHover.Opacity = 1;
        tarjeta.PointerExited += (_, _) => veloHover.Opacity = 0;
        tarjeta.PointerCanceled += (_, _) => veloHover.Opacity = 0;
        tarjeta.Tapped += (_, e) =>
        {
            if (EsDescendienteDe(e.OriginalSource as DependencyObject, interruptor))
                return;
            CambiarWidget(tipo, !interruptor.IsOn);
        };

        RejillaWidgets.Children.Add(tarjeta);
        return new TarjetaWidget(tipo, tarjeta, veloActivo, fondoIconoActivo, icono, interruptor);
    }

    private static bool EsDescendienteDe(DependencyObject? origen, DependencyObject contenedor)
    {
        while (origen is not null)
        {
            if (ReferenceEquals(origen, contenedor))
                return true;
            origen = VisualTreeHelper.GetParent(origen);
        }
        return false;
    }

    // ─── Eventos responsivos ───────────────────────────────────────────────

    private void AlCambiarAnchoCabecera(object sender, SizeChangedEventArgs args)
    {
        var enFila = args.NewSize.Width >= 660;
        Grid.SetColumn(ControlesSyncCabecera, enFila ? 1 : 0);
        Grid.SetColumnSpan(ControlesSyncCabecera, enFila ? 1 : 2);
        Grid.SetRow(ControlesSyncCabecera, enFila ? 0 : 1);
        ControlesSyncCabecera.HorizontalAlignment = enFila ? HorizontalAlignment.Right : HorizontalAlignment.Left;
    }

    private void AlCambiarAnchoSync(object sender, SizeChangedEventArgs args)
    {
        var enFila = args.NewSize.Width >= 520;
        Grid.SetColumn(Sincronizar, enFila ? 2 : 0);
        Grid.SetColumnSpan(Sincronizar, enFila ? 1 : 3);
        Grid.SetRow(Sincronizar, enFila ? 0 : 1);
        Sincronizar.HorizontalAlignment = enFila ? HorizontalAlignment.Right : HorizontalAlignment.Left;
    }

    private void AlCambiarAnchoDeApariencia(object sender, SizeChangedEventArgs args)
    {
        var dosColumnas = args.NewSize.Width >= 780;
        if (dosColumnas)
        {
            RejillaApariencia.ColumnDefinitions[0].Width = new GridLength(1, GridUnitType.Star);
            RejillaApariencia.ColumnDefinitions[1].Width = GridLength.Auto;
            RejillaApariencia.ColumnDefinitions[2].Width = new GridLength(1, GridUnitType.Star);
            Grid.SetColumn(BloqueTema, 0);
            Grid.SetColumnSpan(BloqueTema, 1);
            Grid.SetRow(BloqueTema, 0);
            Grid.SetColumn(BloqueAcento, 2);
            Grid.SetColumnSpan(BloqueAcento, 1);
            Grid.SetRow(BloqueAcento, 0);
            DivisorAparienciaVertical.Visibility = Visibility.Visible;
            DivisorAparienciaHorizontal.Visibility = Visibility.Collapsed;
        }
        else
        {
            RejillaApariencia.ColumnDefinitions[0].Width = new GridLength(1, GridUnitType.Star);
            RejillaApariencia.ColumnDefinitions[1].Width = new GridLength(0);
            RejillaApariencia.ColumnDefinitions[2].Width = new GridLength(0);
            Grid.SetColumn(BloqueTema, 0);
            Grid.SetColumnSpan(BloqueTema, 3);
            Grid.SetRow(BloqueTema, 0);
            Grid.SetColumn(BloqueAcento, 0);
            Grid.SetColumnSpan(BloqueAcento, 3);
            Grid.SetRow(BloqueAcento, 2);
            DivisorAparienciaVertical.Visibility = Visibility.Collapsed;
            DivisorAparienciaHorizontal.Visibility = Visibility.Visible;
        }
    }

    private void AlCambiarAnchoServicio(object sender, SizeChangedEventArgs args)
    {
        if (sender is not Grid cabecera)
            return;

        var acciones = ReferenceEquals(cabecera, CabeceraSgdb) ? AccionesSgdb : AccionesIgdb;
        var enFila = args.NewSize.Width >= 660;
        Grid.SetColumn(acciones, enFila ? 2 : 0);
        Grid.SetColumnSpan(acciones, enFila ? 1 : 3);
        Grid.SetRow(acciones, enFila ? 0 : 1);
        acciones.HorizontalAlignment = enFila ? HorizontalAlignment.Right : HorizontalAlignment.Left;
    }

    private void AlCambiarAnchoCamposIgdb(object sender, SizeChangedEventArgs args)
    {
        var dosColumnas = args.NewSize.Width >= 500;
        CamposIgdb.ColumnDefinitions[1].Width = dosColumnas ? new GridLength(1, GridUnitType.Star) : new GridLength(0);
        Grid.SetColumn(SecretoIgdb, dosColumnas ? 1 : 0);
        Grid.SetColumnSpan(ClienteIgdb, dosColumnas ? 1 : 2);
        Grid.SetColumnSpan(SecretoIgdb, dosColumnas ? 1 : 2);
        Grid.SetRow(SecretoIgdb, dosColumnas ? 0 : 1);
    }

    private void AlCambiarAnchoAcercaDe(object sender, SizeChangedEventArgs args)
    {
        var enFila = args.NewSize.Width >= 520;
        Grid.SetColumn(BotónActualizar, enFila ? 2 : 0);
        Grid.SetColumnSpan(BotónActualizar, enFila ? 1 : 3);
        Grid.SetRow(BotónActualizar, enFila ? 0 : 1);
        BotónActualizar.HorizontalAlignment = enFila ? HorizontalAlignment.Right : HorizontalAlignment.Left;
    }

    // ─── Widgets ───────────────────────────────────────────────────────────

    private void ActualizarWidgetsAbiertos()
    {
        var app = (App)Application.Current;
        var tarjetaActiva = (Style)Resources["TarjetaWidgetActiva"];
        var tarjetaNormal = (Style)Resources["TarjetaWidgetNormal"];
        var iconoActivo = (Style)Resources["IconoWidgetActivo"];
        var iconoNormal = (Style)Resources["IconoWidgetNormal"];

        _aplicandoWidgets = true;
        var abiertos = 0;
        try
        {
            foreach (var tarjeta in _widgets)
            {
                var activo = app.IsWidgetOpen(tarjeta.Tipo);
                if (activo)
                    abiertos++;

                tarjeta.Interruptor.IsOn = activo;
                tarjeta.VeloActivo.Visibility = Mostrar(activo);
                tarjeta.FondoIconoActivo.Visibility = Mostrar(activo);
                tarjeta.Contenedor.Style = activo ? tarjetaActiva : tarjetaNormal;
                tarjeta.Icono.Style = activo ? iconoActivo : iconoNormal;
            }
        }
        finally
        {
            _aplicandoWidgets = false;
        }

        CerrarTodosWidgets.Visibility = Mostrar(abiertos > 0);
        var resumen = SettingsLogic.WidgetsSummary(abiertos);
        var tono = abiertos > 0 ? TonoPíldora.Acento : TonoPíldora.Neutro;
        AplicarPíldora(PíldoraWidgets, PuntoWidgets, ResumenWidgets, tono, resumen.BadgeText);
    }

    private static void CambiarWidget(DesktopWidgetKind kind, bool abrir)
    {
        var app = (App)Application.Current;
        if (abrir)
            app.OpenWidget(kind);
        else
            app.CloseWidget(kind);
    }

    private void AlCerrarTodosLosWidgets(object sender, RoutedEventArgs args) =>
        ((App)Application.Current).CloseAllWidgets();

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

        MostrarAviso(ErrorWidget, null);
        try
        {
            WidgetStartup.Current.SetEnabled(InicioDelWidget.IsOn);
        }
        catch (Exception error)
        {
            Log.Error("widget", "No se pudo configurar el inicio del widget.", error);
            ActualizarInicioDelWidget();
            MostrarAviso(ErrorWidget, "No se pudo guardar el inicio automático del widget.");
        }
    }

    // ─── IGDB ──────────────────────────────────────────────────────────────

    private void ActualizarIgdb()
    {
        var conectado = _visita?.Services.Igdb.IsConfigured == true;
        AplicarPíldora(PíldoraEstadoIgdb, PuntoEstadoIgdb, EstadoIgdb,
            conectado ? TonoPíldora.Éxito : TonoPíldora.Neutro,
            conectado ? "Conectado" : "Sin conectar");
        EditarIgdb.Content = ContenidoBotón(conectado ? "\uE70F" : "\uE8D7", conectado ? "Editar" : "Configurar");
        EditarIgdb.Visibility = Mostrar(!_editandoIgdb);
        DesconectarIgdb.Visibility = Mostrar(conectado && !_editandoIgdb);
        EdiciónIgdb.Visibility = Mostrar(_editandoIgdb);
        EditarIgdb.IsEnabled = DesconectarIgdb.IsEnabled = CancelarIgdb.IsEnabled = !_guardandoIgdb;
        ClienteIgdb.IsEnabled = SecretoIgdb.IsEnabled = !_guardandoIgdb;
        ActualizarBotónIgdb();
        ActualizarResumenMetadatos();
    }

    private void AlEditarIgdb(object sender, RoutedEventArgs args)
    {
        _editandoIgdb = true;
        MostrarAviso(ErrorIgdb, null);
        ActualizarIgdb();
        ClienteIgdb.Focus(FocusState.Programmatic);
    }

    private void AlCancelarIgdb(object sender, RoutedEventArgs args)
    {
        ClienteIgdb.Text = SecretoIgdb.Password = "";
        _editandoIgdb = false;
        MostrarAviso(ErrorIgdb, null);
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
        MostrarAviso(ErrorIgdb, null);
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
                MostrarAviso(ErrorIgdb, mensaje);
            }
        }
    }

    // ─── Eventos de ViewModel y estado reactivo ────────────────────────────

    private void CambiaronLosAjustes(object? sender, PropertyChangedEventArgs args)
    {
        switch (args.PropertyName)
        {
            case nameof(SettingsViewModel.Mode):
            case nameof(SettingsViewModel.SyncInterval):
            case nameof(SettingsViewModel.VerboseLogging):
                ActualizarSelecciones();
                break;
            case nameof(SettingsViewModel.Accent):
                ActualizarSelecciones();
                ActualizarCuentas();
                ActualizarWidgetsAbiertos();
                ActualizarResumenMetadatos();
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
                ActualizarBaseDeDatos();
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
        if (args.PropertyName is nameof(ShellViewModel.Sync) or nameof(ShellViewModel.HasSyncErrors) or nameof(ShellViewModel.IsSyncing))
            ActualizarÚltimaSync();
        else if (args.PropertyName == nameof(ShellViewModel.ShownNotice))
            ActualizarAviso();
        else if (args.PropertyName is nameof(ShellViewModel.UpdateVersion) or nameof(ShellViewModel.UpdateText))
            ActualizarAvisoActualización();
    }

    private void CambióReinicioActualización(object? sender, EventArgs args) => ActualizarAvisoActualización();

    private void ActualizarSelecciones()
    {
        var ajustes = _ajustes!;
        var marcoActivo = (Style)Resources["MarcoTemaActivo"];
        var marcoNormal = (Style)Resources["MarcoTemaNormal"];

        _aplicandoSelección = true;
        try
        {
            foreach (var tema in _temas)
            {
                var seleccionado = tema.Modo == ajustes.Mode;
                tema.Marco.Style = seleccionado ? marcoActivo : marcoNormal;
                tema.VeloActivo.Visibility = Mostrar(seleccionado);
                tema.InsigniaSelección.Visibility = Mostrar(seleccionado);
                tema.Etiqueta.FontWeight = seleccionado ? FontWeights.SemiBold : FontWeights.Normal;
            }

            foreach (var muestra in _acentos)
            {
                var seleccionado = muestra.Acento == ajustes.Accent;
                muestra.Anillo.Visibility = Mostrar(seleccionado);
                muestra.Check.Visibility = Mostrar(seleccionado);
                if (seleccionado)
                    NombreAcentoActivo.Text = muestra.Etiqueta;
            }

            foreach (var intervalo in _intervalos)
                intervalo.Botón.IsChecked = intervalo.Intervalo == ajustes.SyncInterval;

            var textoFrecuencia = Labels.SyncIntervalLabel(ajustes.SyncInterval);
            EtiquetaFrecuencia.Text = ajustes.SyncInterval == SyncInterval.Manual ? "Solo manual" : $"Cada {textoFrecuencia}";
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
        var oscuro = ActualTheme == ElementTheme.Dark;
        var estiloAcento = (Style)Application.Current.Resources["AccentButtonStyle"];
        var erroresVinculados = 0;

        foreach (var fila in _cuentas)
        {
            var vinculada = ajustes.Linked.Contains(fila.Plataforma);
            var cuenta = ajustes.Accounts.FirstOrDefault(c => c.Platform == fila.Plataforma);
            var error = ajustes.SyncErrors.FirstOrDefault(entrada => entrada.Platform == fila.Plataforma)?.Error;
            if (vinculada && error is not null)
                erroresVinculados++;

            if (vinculada)
                fila.Franja.Background = PlatformTint.BrushFor(fila.Plataforma, ActualTheme);
            else
                fila.Franja.ClearValue(Border.BackgroundProperty);

            fila.IdentidadVinculada.Visibility = Mostrar(vinculada);
            fila.IdentidadSinVincular.Visibility = Mostrar(!vinculada);
            if (vinculada)
            {
                fila.Avatar.DisplayName = cuenta?.Username ?? fila.Etiqueta;
                if (fila.ÚltimoAvatarUrl != cuenta?.AvatarUrl)
                {
                    fila.ÚltimoAvatarUrl = cuenta?.AvatarUrl;
                    fila.Avatar.ProfilePicture =
                        Uri.TryCreate(cuenta?.AvatarUrl, UriKind.Absolute, out var uri) && uri.Scheme is "http" or "https"
                            ? new BitmapImage(uri)
                            : null;
                }
            }

            fila.Subtítulo.Text = SettingsLogic.AccountSubtitle(vinculada, cuenta?.Username);

            var tonoEstado = !vinculada ? TonoPíldora.Neutro
                : error is not null ? TonoPíldora.Error
                : TonoPíldora.Éxito;
            var etiquetaEstado = !vinculada ? "Sin vincular"
                : error is not null ? "Atención"
                : "Conectada";
            AplicarPíldora(fila.PíldoraEstado, fila.PuntoEstado, fila.TextoEstado, tonoEstado, etiquetaEstado);

            if (vinculada && error is not null)
            {
                fila.TextoError.Text = SettingsLogic.AccountErrorText(error);
                var paletaError = PaletaDe(TonoPíldora.Error, oscuro);
                fila.AvisoError.Background = new SolidColorBrush(paletaError.Fondo);
                fila.IconoError.Foreground = new SolidColorBrush(paletaError.Texto);
                fila.TextoError.Foreground = new SolidColorBrush(paletaError.Texto);
                fila.AvisoError.Visibility = Visibility.Visible;
            }
            else
            {
                fila.AvisoError.Visibility = Visibility.Collapsed;
            }

            var acción = vinculada ? "Volver a vincular" : "Vincular cuenta";
            fila.IconoVincular.Glyph = vinculada ? "\uE72C" : "\uE710";
            fila.TextoVincular.Text = acción;
            fila.Vincular.Style = vinculada && error?.Kind == SyncErrorKind.Unauthorized ? estiloAcento : null;
            AutomationProperties.SetName(fila.Vincular, $"{acción} {fila.Etiqueta}");
            AutomationProperties.SetName(fila.Desvincular, $"Desvincular {fila.Etiqueta}");
            fila.Vincular.IsEnabled = !ajustes.IsSyncing;
            fila.Desvincular.IsEnabled = !ajustes.IsSyncing && !ajustes.IsUnlinking;
            fila.Desvincular.Visibility = Mostrar(vinculada);
        }

        EsperaCuentas.Visibility = Mostrar(ajustes.IsSyncing);
        MostrarAviso(ErrorCuenta, ajustes.Error);

        var resumen = SettingsLogic.AccountsSummary(ajustes.Linked.Count, _cuentas.Length, erroresVinculados);
        var tonoResumen = resumen.HasAttention ? TonoPíldora.Error
            : ajustes.Linked.Count == _cuentas.Length ? TonoPíldora.Éxito
            : ajustes.Linked.Count > 0 ? TonoPíldora.Acento
            : TonoPíldora.Neutro;
        AplicarPíldora(PíldoraCuentas, PuntoCuentas, ResumenCuentas, tonoResumen, resumen.BadgeText);
    }

    private void ActualizarClave()
    {
        var ajustes = _ajustes!;
        var conectado = ajustes.HasSgdbKey;
        EdiciónClave.Visibility = Mostrar(_editandoClave);
        CambiarClave.Visibility = Mostrar(!_editandoClave);
        QuitarClave.Visibility = Mostrar(conectado && !_editandoClave);
        DescargarCarátulas.Visibility = Mostrar(conectado && !_editandoClave);
        CambiarClave.Content = ContenidoBotón(conectado ? "\uE70F" : "\uE8D7", conectado ? "Editar" : "Configurar");

        var tono = ajustes.HasInvalidSgdbKey ? TonoPíldora.Error
            : conectado ? TonoPíldora.Éxito
            : TonoPíldora.Neutro;
        var textoEstado = ajustes.HasInvalidSgdbKey ? "Clave rechazada"
            : conectado ? "Conectado"
            : "Sin conectar";
        AplicarPíldora(PíldoraEstadoClave, PuntoEstadoClave, EstadoClave, tono, textoEstado);

        var arte = ajustes.RunSnapshot.Art;
        PanelProgresoCarátulas.Visibility = Mostrar(arte.Active);
        if (arte.Active)
        {
            ProgresoCarátulas.Text = arte.Total > 0
                ? Invariant($"Descargando carátulas ({arte.Done} de {arte.Total})…")
                : "Buscando carátulas en SteamGridDB…";
            BarraCarátulas.IsIndeterminate = arte.Total <= 0;
            BarraCarátulas.Maximum = Math.Max(1, arte.Total);
            BarraCarátulas.Value = Math.Clamp(arte.Done, 0, BarraCarátulas.Maximum);
        }

        DescargarCarátulas.IsEnabled = !ajustes.IsSyncing && !ajustes.HasInvalidSgdbKey && !_guardandoClave;
        CambiarClave.IsEnabled = QuitarClave.IsEnabled = !ajustes.IsSyncing && !_guardandoClave;
        Clave.IsEnabled = CancelarClave.IsEnabled = !_guardandoClave;
        GuardarClave.IsEnabled = !_guardandoClave && !string.IsNullOrWhiteSpace(Clave.Password);
        ActualizarResumenMetadatos();
    }

    private void ActualizarResumenMetadatos()
    {
        if (_ajustes is null || _visita is null)
            return;

        var resumen = SettingsLogic.MetadataSummary(_ajustes.HasSgdbKey, _ajustes.HasInvalidSgdbKey,
            _visita.Services.Igdb.IsConfigured);
        var tono = resumen.HasAttention ? TonoPíldora.Error
            : _ajustes.HasSgdbKey && _visita.Services.Igdb.IsConfigured ? TonoPíldora.Éxito
            : _ajustes.HasSgdbKey || _visita.Services.Igdb.IsConfigured ? TonoPíldora.Acento
            : TonoPíldora.Neutro;
        AplicarPíldora(PíldoraMetadatos, PuntoMetadatos, ResumenMetadatos, tono, resumen.BadgeText);
    }

    private void ActualizarSync()
    {
        var ajustes = _ajustes!;
        var controlador = _visita!.Services.Sync;
        ActualizarÚltimaSync();
        ActualizarAviso();

        var plataformas = ajustes.PlatformProgress;
        PanelProgresoSync.Visibility = Mostrar(plataformas.Count > 0);
        ProgresoPorPlataforma.Children.Clear();
        var oscuro = ActualTheme == ElementTheme.Dark;
        foreach (var progreso in plataformas)
            ProgresoPorPlataforma.Children.Add(CrearFilaProgresoPlataforma(progreso, oscuro));

        var habilitado = !ajustes.IsSyncing && !controlador.Busy;
        Sincronizar.IsEnabled = habilitado;
        SincronizarCabecera.IsEnabled = habilitado;
    }

    private FrameworkElement CrearFilaProgresoPlataforma(PlatformRunProgress progreso, bool oscuro)
    {
        var logo = new Image
        {
            Source = new BitmapImage(PlatformAssets.Logo(progreso.Platform)),
            Width = 16,
            Height = 16,
            Stretch = Stretch.Uniform,
            VerticalAlignment = VerticalAlignment.Center,
        };
        var nombre = new TextBlock
        {
            Text = Labels.PlatformLabel(progreso.Platform),
            Style = (Style)Application.Current.Resources["BodyStrongTextBlockStyle"],
            VerticalAlignment = VerticalAlignment.Center,
        };
        var detalle = new TextBlock
        {
            Text = SyncTexts.PlatformRunProgressText(progreso),
            Style = (Style)Resources["TextoDetalleProgreso"],
        };
        if (progreso.Phase == SyncPhase.Failed)
            detalle.Foreground = new SolidColorBrush(PaletaDe(TonoPíldora.Error, oscuro).Texto);

        FrameworkElement indicador = progreso.Phase switch
        {
            SyncPhase.Done => new FontIcon
            {
                Glyph = "\uE73E",
                FontSize = 13,
                Foreground = new SolidColorBrush(PaletaDe(TonoPíldora.Éxito, oscuro).Texto),
                VerticalAlignment = VerticalAlignment.Center,
            },
            SyncPhase.Failed => new FontIcon
            {
                Glyph = "\uE783",
                FontSize = 13,
                Foreground = new SolidColorBrush(PaletaDe(TonoPíldora.Error, oscuro).Texto),
                VerticalAlignment = VerticalAlignment.Center,
            },
            SyncPhase.Stopped => new FontIcon
            {
                Glyph = "\uE7BA",
                FontSize = 13,
                Foreground = new SolidColorBrush(PaletaDe(TonoPíldora.Aviso, oscuro).Texto),
                VerticalAlignment = VerticalAlignment.Center,
            },
            _ => new ProgressRing
            {
                Width = 14,
                Height = 14,
                IsActive = true,
                VerticalAlignment = VerticalAlignment.Center,
            },
        };

        var fila = new Grid { ColumnSpacing = 10 };
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
        fila.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
        fila.Children.Add(logo);
        fila.Children.Add(nombre);
        fila.Children.Add(detalle);
        fila.Children.Add(indicador);
        Grid.SetColumn(nombre, 1);
        Grid.SetColumn(detalle, 2);
        Grid.SetColumn(indicador, 3);

        if (progreso.Phase == SyncPhase.Details && progreso.Total > 0)
        {
            var barra = new ProgressBar
            {
                Maximum = Math.Max(1, progreso.Total),
                Value = Math.Clamp(progreso.Done, 0, Math.Max(1, progreso.Total)),
            };
            PlatformTint.SetPlatform(barra, progreso.Platform);
            return new StackPanel { Spacing = 5, Children = { fila, barra } };
        }

        return fila;
    }

    private void ActualizarAviso() => ActualizarTexto(ResultadoSync, _visita!.Services.Shell.ShownNotice);

    private void ActualizarÚltimaSync()
    {
        var ahora = TimeProvider.System.GetUtcNow().ToUnixTimeMilliseconds();
        var armazón = _visita!.Services.Shell;
        var texto = _ajustes!.IsSyncing
            ? "Sincronizando tus cuentas…"
            : ShellLogic.ShellStatus(null, _ajustes.LastSyncMs, ahora) ?? ShellLogic.NeverSyncedText;
        ÚltimaSync.Text = texto;

        var tono = armazón.Sync.Dot switch
        {
            SyncDot.Ok => TonoPíldora.Éxito,
            SyncDot.Syncing => TonoPíldora.Sync,
            SyncDot.Error => TonoPíldora.Error,
            _ => TonoPíldora.Neutro,
        };
        AplicarPíldora(PíldoraSyncCabecera, PuntoSyncCabecera, TextoSyncCabecera, tono, armazón.Sync.Text);
        ToolTipService.SetToolTip(PíldoraSyncCabecera, armazón.Sync.Text);

        var paleta = PaletaDe(tono, ActualTheme == ElementTheme.Dark);
        FondoEstadoSync.Background = new SolidColorBrush(paleta.Fondo);
        var sincronizando = armazón.Sync.Dot == SyncDot.Syncing;
        AnilloEstadoSync.IsActive = sincronizando;
        AnilloEstadoSync.Visibility = Mostrar(sincronizando);
        IconoEstadoSync.Visibility = Mostrar(!sincronizando);
        IconoEstadoSync.Foreground = new SolidColorBrush(paleta.Texto);
        IconoEstadoSync.Glyph = armazón.Sync.Dot switch
        {
            SyncDot.Ok => "\uE73E",
            SyncDot.Error => "\uE7BA",
            _ => "\uE823",
        };
    }

    private void ActualizarBaseDeDatos()
    {
        var resumen = SettingsLogic.DatabaseSummary(_ajustes?.Stats);
        ActualizarTexto(ResumenBaseDatos, resumen);
    }

    private void ActualizarAvisoActualización()
    {
        if (_visita is not { } visita)
            return;

        var armazón = visita.Services.Shell;
        var disponible = !string.IsNullOrEmpty(armazón.UpdateVersion);
        BotónActualizar.Visibility = Mostrar(disponible);
        BotónActualizar.IsEnabled = armazón.RestartToUpdateCommand.CanExecute(null);
        if (disponible)
            TextoBotónActualizar.Text = $"Actualizar a {armazón.UpdateVersion}";
    }

    private void AlReiniciarParaActualizar(object sender, RoutedEventArgs args)
    {
        if (_visita?.Services.Shell.RestartToUpdateCommand is { } comando && comando.CanExecute(null))
            comando.Execute(null);
    }

    // ─── Acciones de usuario ───────────────────────────────────────────────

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
        MostrarAviso(ErrorClave, null);
        ActualizarClave();
        Clave.Focus(FocusState.Programmatic);
    }

    private void AlCancelarClave(object sender, RoutedEventArgs args)
    {
        Clave.Password = "";
        _editandoClave = false;
        MostrarAviso(ErrorClave, null);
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
        MostrarAviso(ErrorClave, null);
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
                MostrarAviso(ErrorClave, "No se pudo actualizar la conexión.");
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

        MostrarAviso(ErrorAjustes, null);
        try { await operación(ajustes); }
        catch (Exception error)
        {
            Log.Error("settings", "No se pudo actualizar el ajuste.", error);
            if (_ajustes == ajustes)
            {
                ActualizarSelecciones();
                MostrarAviso(ErrorAjustes, "No se pudo guardar el ajuste.");
            }
        }
    }

    // ─── Utilidades visuales ───────────────────────────────────────────────

    private Color ColorAcentoActual()
    {
        var acento = _ajustes?.Accent ?? AccentColor.Morado;
        var (_, relleno, brillante) = Labels.Accent(acento);
        return ThemeApplier.ColorArgb(ActualTheme == ElementTheme.Dark ? brillante : relleno);
    }

    private void AplicarPíldora(Border píldora, Ellipse? punto, TextBlock texto, TonoPíldora tono, string etiqueta)
    {
        texto.Text = etiqueta;
        if (_accesibilidad.HighContrast)
        {
            píldora.Background = (Brush)Application.Current.Resources["CardBackgroundFillColorDefaultBrush"];
            píldora.BorderBrush = (Brush)Application.Current.Resources["TextFillColorPrimaryBrush"];
            píldora.BorderThickness = new Thickness(1);
            var primerPlano = (Brush)Application.Current.Resources["TextFillColorPrimaryBrush"];
            texto.Foreground = primerPlano;
            if (punto is not null)
                punto.Fill = primerPlano;
            return;
        }

        píldora.BorderThickness = new Thickness(0);
        if (tono == TonoPíldora.Acento)
        {
            var colorAcento = ColorAcentoActual();
            píldora.Background = new SolidColorBrush(Color.FromArgb(36, colorAcento.R, colorAcento.G, colorAcento.B));
            var pincelAcento = new SolidColorBrush(colorAcento);
            texto.Foreground = pincelAcento;
            if (punto is not null)
                punto.Fill = pincelAcento;
            return;
        }

        var paleta = PaletaDe(tono, ActualTheme == ElementTheme.Dark);
        píldora.Background = new SolidColorBrush(paleta.Fondo);
        texto.Foreground = new SolidColorBrush(paleta.Texto);
        if (punto is not null)
            punto.Fill = new SolidColorBrush(paleta.Punto);
    }

    private static (Color Fondo, Color Texto, Color Punto) PaletaDe(TonoPíldora tono, bool oscuro) => tono switch
    {
        TonoPíldora.Éxito => oscuro
            ? (Color.FromArgb(38, 34, 197, 94), Color.FromArgb(255, 74, 222, 128), Color.FromArgb(255, 74, 222, 128))
            : (Color.FromArgb(30, 22, 163, 74), Color.FromArgb(255, 21, 128, 61), Color.FromArgb(255, 22, 163, 74)),
        TonoPíldora.Error => oscuro
            ? (Color.FromArgb(42, 239, 68, 68), Color.FromArgb(255, 248, 113, 113), Color.FromArgb(255, 248, 113, 113))
            : (Color.FromArgb(30, 220, 38, 38), Color.FromArgb(255, 185, 28, 28), Color.FromArgb(255, 220, 38, 38)),
        TonoPíldora.Aviso => oscuro
            ? (Color.FromArgb(42, 245, 158, 11), Color.FromArgb(255, 251, 191, 36), Color.FromArgb(255, 251, 191, 36))
            : (Color.FromArgb(36, 217, 119, 6), Color.FromArgb(255, 180, 83, 9), Color.FromArgb(255, 217, 119, 6)),
        TonoPíldora.Sync => oscuro
            ? (Color.FromArgb(42, 59, 130, 246), Color.FromArgb(255, 96, 165, 250), Color.FromArgb(255, 96, 165, 250))
            : (Color.FromArgb(30, 37, 99, 235), Color.FromArgb(255, 29, 78, 216), Color.FromArgb(255, 37, 99, 235)),
        _ => oscuro
            ? (Color.FromArgb(22, 255, 255, 255), Color.FromArgb(204, 255, 255, 255), Color.FromArgb(148, 255, 255, 255))
            : (Color.FromArgb(16, 0, 0, 0), Color.FromArgb(176, 0, 0, 0), Color.FromArgb(128, 0, 0, 0)),
    };

    private static StackPanel ContenidoBotón(string glifo, string texto) => new()
    {
        Orientation = Orientation.Horizontal,
        Spacing = 6,
        VerticalAlignment = VerticalAlignment.Center,
        Children =
        {
            new FontIcon { Glyph = glifo, FontSize = 13, VerticalAlignment = VerticalAlignment.Center },
            new TextBlock { Text = texto, VerticalAlignment = VerticalAlignment.Center },
        },
    };

    private static Visibility Mostrar(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;

    private static void ActualizarTexto(TextBlock bloque, string? texto)
    {
        bloque.Text = texto ?? "";
        bloque.Visibility = Mostrar(!string.IsNullOrEmpty(texto));
    }

    private static void MostrarAviso(InfoBar aviso, string? mensaje)
    {
        aviso.Message = mensaje ?? "";
        aviso.IsOpen = !string.IsNullOrEmpty(mensaje);
    }

    private enum TonoPíldora { Neutro, Éxito, Error, Aviso, Sync, Acento }

    private sealed record TarjetaTema(
        ThemeMode Modo,
        Button Botón,
        Border Marco,
        Border VeloActivo,
        Border InsigniaSelección,
        TextBlock Etiqueta);

    private sealed record MuestraAcento(
        AccentColor Acento,
        string Etiqueta,
        Button Botón,
        Ellipse Anillo,
        FontIcon Check);

    private sealed record BotónIntervalo(SyncInterval Intervalo, ToggleButton Botón);

    private sealed record TarjetaWidget(
        DesktopWidgetKind Tipo,
        Border Contenedor,
        Border VeloActivo,
        Border FondoIconoActivo,
        FontIcon Icono,
        ToggleSwitch Interruptor);

    private sealed class TarjetaCuenta(
        Platform plataforma,
        string etiqueta,
        Border franja,
        Grid identidadVinculada,
        Border identidadSinVincular,
        PersonPicture avatar,
        TextBlock subtítulo,
        Border píldoraEstado,
        Ellipse puntoEstado,
        TextBlock textoEstado,
        Border avisoError,
        FontIcon iconoError,
        TextBlock textoError,
        Button vincular,
        FontIcon iconoVincular,
        TextBlock textoVincular,
        Button desvincular)
    {
        public Platform Plataforma { get; } = plataforma;
        public string Etiqueta { get; } = etiqueta;
        public Border Franja { get; } = franja;
        public Grid IdentidadVinculada { get; } = identidadVinculada;
        public Border IdentidadSinVincular { get; } = identidadSinVincular;
        public PersonPicture Avatar { get; } = avatar;
        public TextBlock Subtítulo { get; } = subtítulo;
        public Border PíldoraEstado { get; } = píldoraEstado;
        public Ellipse PuntoEstado { get; } = puntoEstado;
        public TextBlock TextoEstado { get; } = textoEstado;
        public Border AvisoError { get; } = avisoError;
        public FontIcon IconoError { get; } = iconoError;
        public TextBlock TextoError { get; } = textoError;
        public Button Vincular { get; } = vincular;
        public FontIcon IconoVincular { get; } = iconoVincular;
        public TextBlock TextoVincular { get; } = textoVincular;
        public Button Desvincular { get; } = desvincular;
        public string? ÚltimoAvatarUrl { get; set; }
    }
}
