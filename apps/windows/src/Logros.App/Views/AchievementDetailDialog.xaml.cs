using Logros.App.Controls;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Logros.Presentation.Stats;
using Microsoft.UI.Input;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.System;
using Windows.UI.Core;
using static System.FormattableString;

namespace Logros.App.Views;

public sealed partial class AchievementDetailDialog : ContentDialog
{
    private readonly AchievementDetailSource _origen;
    private readonly Func<GameKey, Task<(GameDetailData? Datos, GameArt? Arte)>> _leer;
    private readonly AccentColor _acento;
    private readonly bool _puedeVolver;
    private AchievementDetailUi? _actual;
    private bool _cerrado;

    internal AchievementDetailDialog(AchievementDetailSource origen,
        Func<GameKey, Task<(GameDetailData? Datos, GameArt? Arte)>> leer,
        AccentColor acento = AccentColor.Morado,
        bool canGoBack = false)
    {
        InitializeComponent();
        _origen = origen;
        _leer = leer;
        _acento = acento;
        _puedeVolver = canGoBack;
        if (canGoBack)
            SecondaryButtonText = "Volver";

        var plataforma = origen.Clave.Game.Platform;
        var logo = new BitmapImage(PlatformAssets.Logo(plataforma));
        Logo.Source = logo;
        LogoHero.Source = logo;
        PlatformTint.SetPlatform(Plataforma, plataforma);
        PlatformTint.SetPlatform(PlataformaHero, plataforma);
        ProgresoJuegoBarra.Platform = plataforma;
        ActualThemeChanged += (_, _) => AplicarTintesTema();
        Mostrar(AchievementDetailLogic.Crear(origen, null, TimeZoneInfo.Local), cargando: true);
    }

    internal bool GoBack { get; private set; }

    private bool Oscuro => ActualTheme == ElementTheme.Dark;

    private async void AlAbrir(ContentDialog sender, ContentDialogOpenedEventArgs args)
    {
        Desplazamiento.MaxHeight = DialogSize.ScrollHeight(XamlRoot, 560, 140);
        AplicarTintesTema();
        (GameDetailData? Datos, GameArt? Arte) leído = default;
        try
        {
            leído = await _leer(_origen.Clave.Game);
        }
        catch (Exception error)
        {
            Log.Error("logros", "No se pudo cargar el detalle del logro.", error);
        }

        if (!_cerrado)
            Mostrar(AchievementDetailLogic.Crear(_origen, leído.Datos, TimeZoneInfo.Local, leído.Arte), cargando: false);
    }

    private void Mostrar(AchievementDetailUi dato, bool cargando)
    {
        _actual = dato;

        BandaContexto.Visibility = MostrarVis(!string.IsNullOrWhiteSpace(dato.Contexto));
        TextoContexto.Text = dato.Contexto ?? "";

        Nombre.Text = dato.Nombre;
        Icono.Url = dato.Icono;
        PlataformaHero.Text = dato.Plataforma;

        PíldoraTrofeoHero.Visibility = MostrarVis(dato.Trofeo.HasValue);
        if (dato.Trofeo is { } trofeo)
        {
            TrofeoHero.Source = PlatformAssets.Trophy(trofeo);
            NombreTrofeoHero.Text = ProfilePage.NombreTrofeo(trofeo);
        }

        PíldoraPuntosHero.Visibility = MostrarVis(!string.IsNullOrWhiteSpace(dato.Puntos));
        PuntosHero.Text = dato.Puntos ?? "";
        PíldoraHardcore.Visibility = MostrarVis(dato.EsHardcore);
        PíldoraOculto.Visibility = MostrarVis(dato.EsOculto);

        CargandoDescripción.Visibility = MostrarVis(cargando);
        AnilloCarga.IsActive = cargando;
        Descripción.Visibility = MostrarVis(!cargando);
        Descripción.Text = dato.Descripción;

        Juego.Text = dato.Juego;
        Portada.Url = dato.Portada;
        Portada.FallbackUrl = dato.PortadaAlternativa;
        Portada.IsCompleted = dato.EsJuegoCompletado;
        Plataforma.Text = dato.Plataforma;
        PíldoraSubplataforma.Visibility = MostrarVis(!string.IsNullOrWhiteSpace(dato.Subplataforma));
        Subplataforma.Text = dato.Subplataforma ?? "";

        PanelProgresoJuego.Visibility = MostrarVis(!string.IsNullOrWhiteSpace(dato.ProgresoDelJuego));
        ProgresoJuegoTexto.Text = dato.ProgresoDelJuego ?? "";
        ProgresoJuegoBarra.Percent = dato.PorcentajeDelJuego ?? 0;
        ProgresoJuegoBarra.IsCompleted = dato.EsJuegoCompletado;

        ActualizarRarezaYMetadatos(dato);
        AplicarTintesTema();
    }

    private void ActualizarRarezaYMetadatos(AchievementDetailUi dato)
    {
        var tieneRareza = dato.Rareza is not null && dato.RarezaPorcentaje is double pct;
        PanelRareza.Visibility = MostrarVis(tieneRareza);
        if (tieneRareza && dato.RarezaPorcentaje is double porcentaje)
        {
            Rareza.Text = dato.Rareza!;
            var textoPct = Format.FormatOneDecimal(porcentaje);
            ExplicaciónRareza.Text = porcentaje < 50.0
                ? $"Solo el {textoPct}% de los jugadores ha obtenido este logro."
                : $"El {textoPct}% de los jugadores ha obtenido este logro.";
        }

        RejillaMetadatos.Children.Clear();
        if (!string.IsNullOrWhiteSpace(dato.Fecha))
            RejillaMetadatos.Children.Add(CrearFichaMetadato("\uE823", "Desbloqueo", dato.Fecha!));
        if (dato.Trofeo is { } trofeo)
            RejillaMetadatos.Children.Add(CrearFichaMetadato(null, "Categoría", ProfilePage.NombreTrofeo(trofeo), PlatformAssets.Trophy(trofeo)));
        if (!string.IsNullOrWhiteSpace(dato.Puntos))
            RejillaMetadatos.Children.Add(CrearFichaMetadato("\uE734", "Valor", dato.Puntos!));
        if (!string.IsNullOrWhiteSpace(dato.Grupo))
            RejillaMetadatos.Children.Add(CrearFichaMetadato("\uE8F1", "Expansión / DLC", dato.Grupo!));
        if (dato.EsHardcore)
            RejillaMetadatos.Children.Add(CrearFichaMetadato("\uE945", "Modo", "Desbloqueado en Hardcore"));

        RejillaMetadatos.Visibility = MostrarVis(RejillaMetadatos.Children.Count > 0);
        SecciónMetadatos.Visibility = MostrarVis(tieneRareza || RejillaMetadatos.Children.Count > 0);
    }

    private void AplicarTintesTema()
    {
        var plataforma = _origen.Clave.Game.Platform;
        var completado = _actual?.EsJuegoCompletado == true;
        if (completado)
        {
            FranjaJuego.Background = null;
            ChromeShine.SetKind(FranjaJuego, "Fill");
            ProgresoJuegoTexto.Foreground = new SolidColorBrush(ChromeShine.TextColor(Oscuro));
        }
        else
        {
            ChromeShine.SetKind(FranjaJuego, null);
            FranjaJuego.Background = PlatformTint.BrushFor(plataforma, ActualTheme);
            ProgresoJuegoTexto.ClearValue(TextBlock.ForegroundProperty);
        }

        if (_actual is not { RarezaPorcentaje: double porcentaje, CategoríaRareza: Rarity categoría })
            return;

        var color = StatsFormat.RarityColor(categoría, Oscuro, _acento);
        var pincel = new SolidColorBrush(ThemeApplier.ColorArgb(color));
        Rareza.Foreground = pincel;

        BarraRarezaContenedor.Children.Clear();
        BarraRarezaContenedor.Children.Add(new Border { Style = (Style)Resources["PistaRareza"] });

        var fracción = Math.Clamp(porcentaje / 100.0, 0.0, 1.0);
        if (fracción > 0)
        {
            var relleno = new Border
            {
                Height = 8,
                CornerRadius = new CornerRadius(4),
                MinWidth = 6,
                Background = pincel,
                HorizontalAlignment = HorizontalAlignment.Stretch,
            };
            if (fracción >= 0.999)
            {
                BarraRarezaContenedor.Children.Add(relleno);
            }
            else
            {
                var proporción = new Grid
                {
                    ColumnDefinitions =
                    {
                        new ColumnDefinition { Width = new GridLength(fracción, GridUnitType.Star) },
                        new ColumnDefinition { Width = new GridLength(1 - fracción, GridUnitType.Star) },
                    },
                };
                proporción.Children.Add(relleno);
                BarraRarezaContenedor.Children.Add(proporción);
            }
        }
    }

    private Border CrearFichaMetadato(string? glifo, string etiqueta, string valor, ImageSource? imagen = null)
    {
        FrameworkElement entrada;
        if (imagen is not null)
        {
            entrada = new Image { Source = imagen, Width = 18, Height = 18, VerticalAlignment = VerticalAlignment.Center };
        }
        else
        {
            entrada = new FontIcon
            {
                Glyph = glifo ?? "\uE946",
                FontSize = 14,
                VerticalAlignment = VerticalAlignment.Center,
            };
        }
        AutomationProperties.SetAccessibilityView(entrada, AccessibilityView.Raw);

        var textos = new StackPanel
        {
            Spacing = 2,
            VerticalAlignment = VerticalAlignment.Center,
            Children =
            {
                new TextBlock { Text = etiqueta, Style = (Style)Resources["Descripción"] },
                new TextBlock { Text = valor, Style = (Style)Resources["TextoFuerte"], FontSize = 13 },
            },
        };

        var fila = new Grid
        {
            ColumnSpacing = 10,
            ColumnDefinitions =
            {
                new ColumnDefinition { Width = GridLength.Auto },
                new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) },
            },
            Children = { entrada, textos },
        };
        Grid.SetColumn(textos, 1);

        return new Border
        {
            Style = (Style)Resources["FichaMetadato"],
            Child = fila,
        };
    }

    private void AlVolver(ContentDialog sender, ContentDialogButtonClickEventArgs args) => GoBack = true;

    private void AlCerrar(ContentDialog sender, ContentDialogClosingEventArgs args)
    {
        _cerrado = true;
        AnilloCarga.IsActive = false;
    }

    private void AlPulsarTecla(object sender, KeyRoutedEventArgs args)
    {
        if (_puedeVolver)
        {
            var alt = InputKeyboardSource.GetKeyStateForCurrentThread(VirtualKey.Menu).HasFlag(CoreVirtualKeyStates.Down);
            if (args.Key is VirtualKey.GoBack or VirtualKey.GamepadB || (alt && args.Key == VirtualKey.Left))
            {
                GoBack = true;
                args.Handled = true;
                Hide();
                return;
            }
        }

        if (args.Key is not (VirtualKey.Escape or VirtualKey.GamepadB or VirtualKey.GoBack))
            return;

        args.Handled = true;
        Hide();
    }

    private static Visibility MostrarVis(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;
}
