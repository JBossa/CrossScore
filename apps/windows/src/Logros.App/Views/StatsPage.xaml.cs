using System.ComponentModel;
using Logros.App.Controls;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Logros.Presentation.Navigation;
using Logros.Presentation.Stats;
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
using Windows.UI;
using static Logros.Presentation.Stats.StatsFormat;
using static System.FormattableString;

namespace Logros.App.Views;

public sealed partial class StatsPage : Page, IDisposable
{
    private const string SinLogros = "Sin desbloqueos registrados.";
    private const string SinMedibles = "Sin juegos con logros medibles.";
    private const double AlturaMáximaBarraMes = 92d;
    private const double AlturaMáximaBarraHora = 90d;

    private readonly TimeZoneInfo _zona = TimeZoneInfo.Local;
    private readonly List<(Platform? Plataforma, ToggleButton Botón)> _botonesPlataforma = [];
    private readonly List<(Platform Plataforma, Border Franja)> _franjasPlataforma = [];
    private PageVisit? _visita;
    private StatsViewModel? _modelo;
    private StatsReport? _informe;
    private StatsTab _pestaña = StatsTab.Overview;
    private StatsPeriod _periodo = StatsPeriod.TwelveMonths;
    private MonthlyActivityPoint? _mesFijado;
    private MonthlyActivityPoint? _mesHover;
    private uint? _horaFijada;
    private uint? _horaHover;
    private bool _aplicandoFiltro;
    private bool _aplicandoPeriodo;
    private int _columnasTarjetas;
    private ContentDialog? _diálogo;

    public StatsPage()
    {
        InitializeComponent();
        LogoEvoluciónPsn.Source = ImagenDePlataforma(Platform.Psn);
        foreach (var elemento in new FrameworkElement[] { NivelPsn, PorcentajePsn, ProgresoPsn, GráficoPsn })
            PlatformTint.SetPlatform(elemento, Platform.Psn);
        ActualThemeChanged += (_, _) => ActualizarColores();
        DistribuirTarjetasBiblioteca(1);
        AplicarPestaña(StatsTab.Overview);
    }

    private bool Oscuro => ActualTheme == ElementTheme.Dark;
    private AccentColor Acento => _visita?.Services.Appearance.Accent ?? AccentColor.Morado;
    private Style EstiloSecundario => (Style)Resources["Secundario"];
    private Style EstiloPista => (Style)Resources["PistaBarra"];

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        _visita = (PageVisit)e.Parameter;
        _modelo = _visita.Services.CreateStats();
        _modelo.PropertyChanged += CambióElModelo;
        _visita.Services.Appearance.Changed += ActualizarColores;
        ActualizarFiltroPlataformas();
        ActualizarInforme();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => Dispose();

    public void Dispose()
    {
        if (_diálogo is { } diálogo)
        {
            _diálogo = null;
            diálogo.Hide();
        }
        if (_visita is { } visita)
            visita.Services.Appearance.Changed -= ActualizarColores;
        _visita = null;
        if (_modelo is { } modelo)
        {
            modelo.PropertyChanged -= CambióElModelo;
            modelo.Dispose();
            _modelo = null;
        }
        _informe = null;
    }

    private void CambióElModelo(object? sender, PropertyChangedEventArgs args)
    {
        if (args.PropertyName == nameof(StatsViewModel.AvailablePlatforms))
            ActualizarFiltroPlataformas();
        if (args.PropertyName == nameof(StatsViewModel.SelectedPlatform))
            MarcarPlataformaActiva();
        if (args.PropertyName is nameof(StatsViewModel.Report) or nameof(StatsViewModel.SelectedPlatform))
            ActualizarInforme();
    }

    // ─── Cabecera, pestañas y filtro de plataforma ─────────────────────────

    private void ActualizarFiltroPlataformas()
    {
        if (_modelo is not { } modelo)
            return;

        _botonesPlataforma.Clear();
        PíldorasPlataforma.Children.Clear();

        var plataformas = modelo.AvailablePlatforms;
        PanelFiltroPlataformas.Visibility = Mostrar(plataformas.Count > 1);
        if (plataformas.Count <= 1)
        {
            ActualizarLayoutNavegación(BarraNavegación.ActualWidth);
            return;
        }

        AgregarPíldoraPlataforma(null, "Todas", iconoGlifo: "\uE8A9");
        foreach (var plataforma in plataformas)
            AgregarPíldoraPlataforma(plataforma, StatsLogic.PlatformShortFilterName(plataforma));

        MarcarPlataformaActiva();
        ActualizarLayoutNavegación(BarraNavegación.ActualWidth);
    }

    private void AgregarPíldoraPlataforma(Platform? plataforma, string etiqueta, string? iconoGlifo = null)
    {
        var contenido = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 6,
            VerticalAlignment = VerticalAlignment.Center,
        };
        if (plataforma is { } p)
        {
            contenido.Children.Add(Logo(p, 15));
        }
        else if (iconoGlifo is not null)
        {
            var icono = new FontIcon { Glyph = iconoGlifo, FontSize = 12, VerticalAlignment = VerticalAlignment.Center };
            AutomationProperties.SetAccessibilityView(icono, AccessibilityView.Raw);
            contenido.Children.Add(icono);
        }
        contenido.Children.Add(new TextBlock
        {
            Text = etiqueta,
            FontSize = 13,
            VerticalAlignment = VerticalAlignment.Center,
        });

        var botón = new ToggleButton
        {
            Style = (Style)Resources["BotónPíldora"],
            Content = contenido,
        };
        AutomationProperties.SetName(botón, plataforma is { } pl
            ? $"Filtrar estadísticas por {StatsLogic.PlatformDisplayName(pl)}"
            : "Ver estadísticas de todas las plataformas");

        botón.Click += (_, _) =>
        {
            if (_aplicandoFiltro)
                return;
            if (_modelo?.SelectedPlatform == plataforma)
            {
                botón.IsChecked = true;
                return;
            }
            _modelo?.SetPlatform(plataforma);
        };

        _botonesPlataforma.Add((plataforma, botón));
        PíldorasPlataforma.Children.Add(botón);
    }

    private void MarcarPlataformaActiva()
    {
        _aplicandoFiltro = true;
        var seleccionada = _modelo?.SelectedPlatform;
        foreach (var (plataforma, botón) in _botonesPlataforma)
            botón.IsChecked = plataforma == seleccionada;
        _aplicandoFiltro = false;
        ActualizarCabeceraDeAlcance();
    }

    private void ActualizarCabeceraDeAlcance()
    {
        var cabecera = StatsLogic.BuildScopeHeader(_informe, _modelo?.SelectedPlatform);
        SubtítuloCabecera.Text = cabecera.Subtitle;
        TextoAlcance.Text = cabecera.SummaryPill;

        var color = _modelo?.SelectedPlatform is { } p
            ? PlatformColor(p, Oscuro)
            : AccentLine(Oscuro, Acento);
        var colorValor = ThemeApplier.ColorArgb(color);
        PuntoAlcance.Fill = new SolidColorBrush(colorValor);
        PíldoraAlcance.Background = new SolidColorBrush(Color.FromArgb(Oscuro ? (byte)36 : (byte)24, colorValor.R, colorValor.G, colorValor.B));
        PíldoraAlcance.BorderBrush = new SolidColorBrush(Color.FromArgb(Oscuro ? (byte)84 : (byte)64, colorValor.R, colorValor.G, colorValor.B));
    }

    private void AlCambiarSección(SelectorBar sender, SelectorBarSelectionChangedEventArgs args)
    {
        if (VistaResumen is null || VistaActividad is null || VistaBiblioteca is null || VistaRécords is null)
            return;

        var nueva = sender.SelectedItem == PestañaActividad ? StatsTab.Activity
            : sender.SelectedItem == PestañaBiblioteca ? StatsTab.Library
            : sender.SelectedItem == PestañaRécords ? StatsTab.Records
            : StatsTab.Overview;
        AplicarPestaña(nueva);
    }

    private void NavegarAPestaña(StatsTab destino, FrameworkElement? enfocarElemento = null)
    {
        SelectorSección.SelectedItem = destino switch
        {
            StatsTab.Activity => PestañaActividad,
            StatsTab.Library => PestañaBiblioteca,
            StatsTab.Records => PestañaRécords,
            _ => PestañaResumen,
        };
        AplicarPestaña(destino);

        if (enfocarElemento is not null)
        {
            DispatcherQueue.TryEnqueue(() =>
            {
                if (enfocarElemento.Visibility == Visibility.Visible)
                    enfocarElemento.StartBringIntoView();
            });
        }
    }

    private void AplicarPestaña(StatsTab pestaña)
    {
        _pestaña = pestaña;
        VistaResumen.Visibility = Mostrar(pestaña == StatsTab.Overview);
        VistaActividad.Visibility = Mostrar(pestaña == StatsTab.Activity);
        VistaBiblioteca.Visibility = Mostrar(pestaña == StatsTab.Library);
        VistaRécords.Visibility = Mostrar(pestaña == StatsTab.Records);

        if (Desplazador.VerticalOffset > 0)
            Desplazador.ChangeView(null, 0, null, disableAnimation: true);

        if (Informe.ActualWidth > 0)
            OrganizarSecciones(Informe.ActualWidth);
    }

    private void AlIrABiblioteca(object sender, RoutedEventArgs e) => NavegarAPestaña(StatsTab.Library);

    private void AlVincularCuenta(object sender, RoutedEventArgs e) => _visita?.OpenAccounts();

    private async void AlAbrirGuía(object sender, RoutedEventArgs e)
    {
        if (_diálogo is not null || XamlRoot is null)
            return;

        var diálogo = new StatsGuideDialog(Acento)
        {
            XamlRoot = XamlRoot,
            RequestedTheme = ActualTheme,
        };
        _diálogo = diálogo;
        try
        {
            await diálogo.ShowAsync();
        }
        finally
        {
            if (ReferenceEquals(_diálogo, diálogo))
                _diálogo = null;
        }
    }

    private async void AlAbrirDetalleMes(object sender, RoutedEventArgs e)
    {
        if (_mesFijado is not { Unlocks: > 0 } mes || _informe is not { } datos)
            return;

        var color = datos.Filter is { } filtro ? PlatformColor(filtro, Oscuro) : AccentLine(Oscuro, Acento);
        await AbrirDesgloseAsync(
            new StatsBreakdownQuery.ByMonth(mes.Month, mes.Completions),
            color,
            origen: BotónDetalleMes,
            glifo: "\uE787");
    }

    private async void AlAbrirDetalleHora(object sender, RoutedEventArgs e)
    {
        if (_horaFijada is not uint hora || _informe is not { } datos)
            return;

        var color = datos.Filter is { } filtro ? PlatformColor(filtro, Oscuro) : AccentLine(Oscuro, Acento);
        await AbrirDesgloseAsync(
            new StatsBreakdownQuery.ByHour(hora),
            color,
            origen: BotónDetalleHora,
            glifo: "\uE823");
    }

    private async Task AbrirDesgloseAsync(
        StatsBreakdownQuery consulta,
        uint color,
        Button? origen = null,
        string? glifo = null,
        string? insignia = null,
        ImageSource? logo = null,
        bool esGrupoFoil = false)
    {
        if (_diálogo is not null || _visita is not { } visita || XamlRoot is null || _modelo?.Snapshot is not { } instantánea)
            return;

        var resultado = StatsBreakdownLogic.Build(consulta, instantánea, _zona);
        string? búsquedaActual = null;

        while (_visita == visita && XamlRoot is not null)
        {
            var diálogo = new StatsBreakdownDialog(resultado, color, Acento, glifo, insignia, logo, esGrupoFoil, búsquedaActual)
            {
                XamlRoot = XamlRoot,
                RequestedTheme = ActualTheme,
            };
            _diálogo = diálogo;
            try
            {
                await diálogo.ShowAsync();
            }
            finally
            {
                if (ReferenceEquals(_diálogo, diálogo))
                    _diálogo = null;
            }

            if (_visita != visita)
                return;

            if (diálogo.SelectedGame is { } juego)
            {
                visita.Navigator.Push(new Dest.GameDetail(juego));
                return;
            }

            if (diálogo.SelectedAchievement is not { } logro)
                break;

            búsquedaActual = diálogo.SearchText;
            var detalle = new AchievementDetailDialog(logro, visita.Services.ReadGameDetailAsync, Acento, canGoBack: true)
            {
                XamlRoot = XamlRoot,
                RequestedTheme = ActualTheme,
            };
            _diálogo = detalle;
            ContentDialogResult respuesta;
            try
            {
                respuesta = await detalle.ShowAsync();
            }
            finally
            {
                if (ReferenceEquals(_diálogo, detalle))
                    _diálogo = null;
            }

            if (_visita != visita)
                return;

            if (respuesta == ContentDialogResult.Primary)
            {
                visita.Navigator.Push(new Dest.GameDetail(logro.Clave.Game));
                return;
            }

            if (detalle.GoBack || respuesta == ContentDialogResult.Secondary)
                continue;

            break;
        }

        if (origen is { IsLoaded: true })
            origen.Focus(FocusState.Programmatic);
    }

    // ─── Carga y refresco principal del informe ────────────────────────────

    private void ActualizarInforme()
    {
        var datos = _modelo?.Report;
        var esperando = datos is null || datos.Filter != _modelo?.SelectedPlatform;
        var vacío = !esperando && datos!.Highlights is { TotalGames: 0, TotalUnlocks: 0 };

        EstadoCargando.Visibility = Mostrar(esperando);
        EstadoVacío.Visibility = Mostrar(vacío);
        BarraNavegación.Visibility = Mostrar(!vacío);
        Desplazador.Visibility = Mostrar(!esperando && !vacío);
        ActualizarCabeceraDeAlcance();

        if (esperando || vacío || datos is null || ReferenceEquals(datos, _informe))
            return;

        if (_informe?.Filter != datos.Filter || !datos.MonthlyActivity.Contains(_mesFijado))
            _mesFijado = null;
        _mesHover = null;

        if (_informe?.Filter != datos.Filter || datos.TimeOfDay.PeakHour is null)
            _horaFijada = null;
        _horaHover = null;

        _informe = datos;
        ActualizarHero(datos);
        ActualizarInsightsRápidos(datos);
        ActualizarAcumulado(datos);
        ActualizarRécords(datos.Highlights);
        ActualizarDesglose(datos);
        ActualizarPsn(datos.PsnLevelTimeline);
        OrganizarSecciones(Informe.ActualWidth);
        ActualizarColores();
    }

    private void ActualizarHero(StatsReport datos)
    {
        var resumen = datos.Highlights;
        CompletadoMedio.Percent = resumen.MeanCompletion ?? double.NaN;
        Iniciados.Text = StatsLogic.StartedGamesSummary(resumen);

        if (datos.Filter is { } plataforma)
        {
            LogoAlcanceHero.Source = ImagenDePlataforma(plataforma);
            LogoAlcanceHero.Visibility = Visibility.Visible;
            EtiquetaAlcanceHero.Text = StatsLogic.PlatformDisplayName(plataforma);
        }
        else
        {
            LogoAlcanceHero.Visibility = Visibility.Collapsed;
            EtiquetaAlcanceHero.Text = "Resumen global";
        }

        var insight = StatsLogic.BuildHeroInsight(datos);
        BandaInsightHero.Visibility = Mostrar(!string.IsNullOrWhiteSpace(insight));
        FraseInsightHero.Text = insight ?? "";

        LogrosTotales.Text = Cantidad(resumen.TotalUnlocks);
        DetalleLogrosTotales.Text = StatsLogic.UnlocksCaption(resumen);
        Platinos.Text = Cantidad(resumen.PlatinumOrFullGames);
        Completados.Text = Cantidad(resumen.CompletedGames);
        Racha.Text = StatsLogic.StreakText(resumen.LongestStreakDays);
        DetalleRacha.Text = StatsLogic.StreakCaption(resumen.LongestStreakDays);
    }

    private void ActualizarInsightsRápidos(StatsReport datos)
    {
        RejillaInsights.Children.Clear();
        foreach (var item in StatsLogic.BuildQuickInsights(datos))
            RejillaInsights.Children.Add(CrearTarjetaInsight(item));
    }

    private Button CrearTarjetaInsight(StatsQuickInsight item)
    {
        var cajaIcono = new Grid { Width = 32, Height = 32, VerticalAlignment = VerticalAlignment.Center };
        AutomationProperties.SetAccessibilityView(cajaIcono, AccessibilityView.Raw);
        cajaIcono.Children.Add(new Border
        {
            CornerRadius = new CornerRadius(8),
            Style = (Style)Resources["PanelInset"],
            Padding = new Thickness(0),
        });
        cajaIcono.Children.Add(new FontIcon
        {
            Glyph = item.Glyph,
            FontSize = 14,
            HorizontalAlignment = HorizontalAlignment.Center,
            VerticalAlignment = VerticalAlignment.Center,
        });

        var flecha = new FontIcon
        {
            Glyph = "\uE76C",
            FontSize = 11,
            VerticalAlignment = VerticalAlignment.Center,
            Opacity = 0.65,
        };
        AutomationProperties.SetAccessibilityView(flecha, AccessibilityView.Raw);

        var encabezado = new Grid
        {
            ColumnSpacing = 10,
            ColumnDefinitions =
            {
                new ColumnDefinition { Width = GridLength.Auto },
                new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) },
                new ColumnDefinition { Width = GridLength.Auto },
            },
        };
        encabezado.Children.Add(cajaIcono);
        var etiqueta = Secundario(item.Eyebrow);
        etiqueta.FontSize = 12;
        etiqueta.VerticalAlignment = VerticalAlignment.Center;
        Grid.SetColumn(etiqueta, 1);
        encabezado.Children.Add(etiqueta);
        Grid.SetColumn(flecha, 2);
        encabezado.Children.Add(flecha);

        var titular = TextoFuerte(item.Headline);
        titular.FontSize = 15;
        titular.TextTrimming = TextTrimming.CharacterEllipsis;
        titular.MaxLines = 2;

        var detalle = Secundario(item.Detail);
        detalle.FontSize = 12;
        detalle.TextTrimming = TextTrimming.CharacterEllipsis;
        detalle.MaxLines = 2;

        var pila = new StackPanel
        {
            Spacing = 6,
            Children = { encabezado, titular, detalle },
        };

        var botón = new Button
        {
            Style = (Style)Resources["BotónInsight"],
            Content = pila,
        };
        AutomationProperties.SetName(botón, $"{item.Eyebrow}: {item.Headline}. {item.Detail}");
        ToolTipService.SetToolTip(botón, $"Abrir sección {NombrePestaña(item.TargetTab)}");
        botón.Click += (_, _) => NavegarAPestaña(item.TargetTab);
        return botón;
    }

    private static string NombrePestaña(StatsTab pestaña) => pestaña switch
    {
        StatsTab.Activity => "Actividad",
        StatsTab.Library => "Biblioteca",
        StatsTab.Records => "Récords",
        _ => "Resumen",
    };

    private void ActualizarColores()
    {
        ActualizarCabeceraDeAlcance();
        if (_informe is not { } datos)
            return;

        uint? colorDePlataforma = datos.Filter is { } filtro ? PlatformColor(filtro, Oscuro) : null;
        var colorDeSerie = colorDePlataforma ?? AccentLine(Oscuro, Acento);
        CompletadoMedio.IsChrome = datos.Filter is null;
        CompletadoMedio.Foreground = GráficoAcumulado.Foreground = Pincel(colorDeSerie);
        if (colorDePlataforma is { } color)
            EtiquetaAlcanceHero.Foreground = Pincel(color);
        else
            EtiquetaAlcanceHero.ClearValue(TextBlock.ForegroundProperty);

        ActualizarDistribuciones(datos, colorDePlataforma, colorDeSerie);
        foreach (var (plataforma, franja) in _franjasPlataforma)
            franja.Background = PlatformTint.BrushFor(plataforma, ActualTheme);
        ActualizarMensual();
        ActualizarActividadHoraria();
    }

    // ─── Distribuciones (Biblioteca + resumen multiplataforma) ─────────────

    private void ActualizarDistribuciones(StatsReport datos, uint? colorDePlataforma, uint colorDeSerie)
    {
        // 1. Rareza
        var segsRareza = datos.Rarity.Slices
            .Select(t => new DistributionSegment(Format.RarityName(t.Key), t.Count, t.Fraction,
                colorDePlataforma ?? RarityColor(t.Key, Oscuro, Acento)))
            .ToArray();
        PonerBarraApilada(BarraApiladaRareza, segsRareza);

        Rareza.Children.Clear();
        foreach (var tramo in datos.Rarity.Slices)
        {
            var color = colorDePlataforma ?? RarityColor(tramo.Key, Oscuro, Acento);
            var barra = CrearBarraDistribución(
                Format.RarityName(tramo.Key),
                tramo.Count,
                tramo.Fraction,
                color,
                subtítulo: StatsLogic.RarityRangeCaption(tramo.Key));
            Rareza.Children.Add(EnvolverBarraInteractiva(
                barra,
                tramo.Count,
                new StatsBreakdownQuery.ByRarity(tramo.Key),
                color,
                glifo: "\uE734"));
        }
        if (datos.Rarity.UnknownCount > 0)
        {
            var nota = Secundario($"Sin dato de rareza global: {Cantidad(datos.Rarity.UnknownCount)}");
            nota.FontSize = 12;
            nota.Margin = new Thickness(6, 4, 0, 0);
            Rareza.Children.Add(nota);
        }
        if (Rareza.Children.Count == 0)
            Rareza.Children.Add(Secundario(SinLogros));

        // 2. Progreso por juego (Completion buckets)
        var segsCompletado = datos.CompletionBuckets
            .Select(t => new DistributionSegment(CompletionBucketLabel(t.Key), t.Count, t.Fraction,
                colorDePlataforma ?? CompletionColor(t.Key, Oscuro, Acento), EsFoil: t.Key == CompletionBucket.Complete))
            .ToArray();
        PonerBarraApilada(BarraApiladaCompletado, segsCompletado);
        PonerElementos(DistribuciónDeCompletado, datos.CompletionBuckets.Select(tramo =>
        {
            var esFoil = tramo.Key == CompletionBucket.Complete;
            var color = colorDePlataforma ?? CompletionColor(tramo.Key, Oscuro, Acento);
            var barra = CrearBarraDistribución(
                CompletionBucketLabel(tramo.Key),
                tramo.Count,
                tramo.Fraction,
                color,
                subtítulo: StatsLogic.CompletionBucketHint(tramo.Key),
                esFoil: esFoil);
            return EnvolverBarraInteractiva(
                barra,
                tramo.Count,
                new StatsBreakdownQuery.ByCompletionBucket(tramo.Key),
                color,
                glifo: "\uE73E",
                esGrupoFoil: esFoil);
        }), SinMedibles);

        // 3. Rangos S-F (con insignia de letra)
        var segsRangos = datos.Ranks
            .Select(t => new DistributionSegment($"Rango {t.Key}", t.Count, t.Fraction,
                colorDePlataforma ?? RankColor(t.Key, Oscuro, Acento), EsFoil: t.Key == Rank.S))
            .ToArray();
        PonerBarraApilada(BarraApiladaRangos, segsRangos);
        PonerElementos(Rangos, datos.Ranks.Select(tramo =>
        {
            var esFoil = tramo.Key == Rank.S;
            var color = colorDePlataforma ?? RankColor(tramo.Key, Oscuro, Acento);
            var barra = CrearBarraDistribución(
                $"Rango {tramo.Key}",
                tramo.Count,
                tramo.Fraction,
                color,
                subtítulo: StatsLogic.RankRangeCaption(tramo.Key),
                insignia: tramo.Key.ToString(),
                esFoil: esFoil);
            return EnvolverBarraInteractiva(
                barra,
                tramo.Count,
                new StatsBreakdownQuery.ByRank(tramo.Key),
                color,
                insignia: tramo.Key.ToString(),
                esGrupoFoil: esFoil);
        }), SinMedibles);

        // 4. Juegos por plataforma / consola
        TítuloCategorías.Text = datos.Filter is null ? "Juegos por plataforma" : "Juegos por consola / subplataforma";
        SubtítuloCategorías.Text = datos.Filter is null
            ? "Distribución de tu biblioteca entre tus plataformas vinculadas."
            : $"Consolas y subplataformas registradas en {StatsLogic.PlatformDisplayName(datos.Filter.Value)}.";

        var topCategorías = datos.GamesByCategory.Take(10).ToArray();
        var segsCategorías = topCategorías.Select(tramo =>
        {
            var esPlataforma = datos.Filter is null && Enum.TryParse<Platform>(tramo.Key, true, out var pl) && Enum.IsDefined(pl);
            var nombre = esPlataforma && Enum.TryParse<Platform>(tramo.Key, true, out var plat)
                ? StatsLogic.PlatformDisplayName(plat)
                : tramo.Key;
            var color = esPlataforma && Enum.TryParse<Platform>(tramo.Key, true, out var platC)
                ? PlatformColor(platC, Oscuro)
                : colorDeSerie;
            return new DistributionSegment(nombre, tramo.Count, tramo.Fraction, color);
        }).ToArray();
        PonerBarraApilada(BarraApiladaCategorías, segsCategorías);

        PonerElementos(Categorías, topCategorías.Select(tramo => CrearFilaCategoría(tramo, datos.Filter is null, colorDeSerie)),
            "Sin juegos registrados.");

        // 5. Logros por plataforma (global con >1 plataforma)
        var mostrarMultiplataforma = datos.Filter is null && datos.UnlocksByPlatform.Length > 1;
        LogrosPorPlataforma.Visibility = Mostrar(mostrarMultiplataforma);
        var segsLogrosPlat = datos.UnlocksByPlatform
            .Select(t => new DistributionSegment(StatsLogic.PlatformDisplayName(t.Key), t.Count, t.Fraction,
                PlatformColor(t.Key, Oscuro)))
            .ToArray();
        PonerBarraApilada(BarraApiladaLogrosPlataforma, segsLogrosPlat);
        PonerElementos(DistribuciónPorPlataforma, datos.UnlocksByPlatform.Select(tramo => CrearFilaLogrosPlataforma(tramo)), SinLogros);

        // 6. Bloque resumen entre plataformas en pestaña Resumen
        TarjetaResumenPlataformas.Visibility = Mostrar(mostrarMultiplataforma);
        if (mostrarMultiplataforma)
        {
            PonerBarraApilada(BarraApiladaJuegosResumen, segsCategorías);
            PonerElementos(ResumenJuegosPlataforma,
                topCategorías.Select(tramo => CrearFilaCategoría(tramo, isGlobal: true, colorDeSerie)),
                "Sin juegos registrados.");

            PonerBarraApilada(BarraApiladaLogrosResumen, segsLogrosPlat);
            PonerElementos(ResumenLogrosPlataforma, datos.UnlocksByPlatform.Select(tramo => CrearFilaLogrosPlataforma(tramo)), SinLogros);
        }
    }

    private FrameworkElement CrearFilaCategoría(CategorySlice tramo, bool isGlobal, uint colorDeSerie)
    {
        if (isGlobal && Enum.TryParse<Platform>(tramo.Key, true, out var plataforma) && Enum.IsDefined(plataforma))
        {
            var logo = ImagenDePlataforma(plataforma);
            var color = PlatformColor(plataforma, Oscuro);
            var barra = CrearBarraDistribución(
                StatsLogic.PlatformDisplayName(plataforma),
                tramo.Count,
                tramo.Fraction,
                color,
                logo: logo);
            return EnvolverBarraInteractiva(
                barra,
                tramo.Count,
                new StatsBreakdownQuery.ByGameCategory(tramo.Key, IsGlobal: true),
                color,
                logo: logo);
        }

        var barraConsola = CrearBarraDistribución(tramo.Key, tramo.Count, tramo.Fraction, colorDeSerie);
        return EnvolverBarraInteractiva(
            barraConsola,
            tramo.Count,
            new StatsBreakdownQuery.ByGameCategory(tramo.Key, IsGlobal: false),
            colorDeSerie,
            glifo: "\uE7FC");
    }

    private FrameworkElement CrearFilaLogrosPlataforma(PlatformSlice tramo)
    {
        var logo = ImagenDePlataforma(tramo.Key);
        var color = PlatformColor(tramo.Key, Oscuro);
        var barra = CrearBarraDistribución(
            StatsLogic.PlatformDisplayName(tramo.Key),
            tramo.Count,
            tramo.Fraction,
            color,
            logo: logo);
        return EnvolverBarraInteractiva(
            barra,
            tramo.Count,
            new StatsBreakdownQuery.ByPlatformUnlocks(tramo.Key),
            color,
            logo: logo);
    }

    private FrameworkElement EnvolverBarraInteractiva(
        DistributionBar barra,
        int cantidad,
        StatsBreakdownQuery consulta,
        uint color,
        string? glifo = null,
        string? insignia = null,
        ImageSource? logo = null,
        bool esGrupoFoil = false)
    {
        if (cantidad <= 0)
        {
            barra.Margin = new Thickness(6, 4, 6, 4);
            return barra;
        }

        var botón = new Button
        {
            Style = (Style)Resources["BotónFilaDistribución"],
            Content = barra,
        };
        var nombre = AutomationProperties.GetName(barra);
        AutomationProperties.SetName(botón, $"{nombre} · Ver detalle");
        ToolTipService.SetToolTip(botón, $"{nombre}\nHaz clic para explorar los elementos");
        botón.Click += async (_, _) => await AbrirDesgloseAsync(consulta, color, botón, glifo, insignia, logo, esGrupoFoil);
        return botón;
    }

    private DistributionBar CrearBarraDistribución(
        string etiqueta,
        int cantidad,
        double fracción,
        uint color,
        ImageSource? logo = null,
        double? maxAnchoEtiqueta = null,
        string? subtítulo = null,
        string? insignia = null,
        bool esFoil = false) =>
        new(etiqueta, cantidad, fracción, color, logo, maxAnchoEtiqueta, subtítulo, insignia, Oscuro,
            EstiloSecundario, EstiloPista, esFoil);

    private static void PonerBarraApilada(Grid contenedor, IEnumerable<DistributionSegment> segmentos)
    {
        contenedor.Children.Clear();
        var barra = new SegmentedDistributionBar(segmentos);
        contenedor.Visibility = barra.Visibility;
        if (barra.Visibility == Visibility.Visible)
            contenedor.Children.Add(barra);
    }

    private void PonerElementos(StackPanel panel, IEnumerable<FrameworkElement> elementos, string vacío)
    {
        panel.Children.Clear();
        foreach (var elemento in elementos)
            panel.Children.Add(elemento);
        if (panel.Children.Count == 0)
            panel.Children.Add(Secundario(vacío));
    }

    // ─── Progresión acumulada ──────────────────────────────────────────────

    private void ActualizarAcumulado(StatsReport datos)
    {
        var líneaTemporal = datos.CumulativeTimeline;
        var serieMensual = datos.CumulativeProgression;
        var sinFecha = datos.Highlights.UndatedUnlocks;
        var usaTimestamp = líneaTemporal.Length > 0;
        var tieneFechas = usaTimestamp || serieMensual.Length > 0;

        InsigniaSinFechaAcumulada.Visibility = Mostrar(sinFecha > 0);
        if (sinFecha > 0)
        {
            TextoSinFechaAcumulada.Text = sinFecha == 1 ? "1 sin fecha" : $"{Cantidad(sinFecha)} sin fecha";
            ToolTipService.SetToolTip(InsigniaSinFechaAcumulada,
                sinFecha == 1
                    ? "1 logro sin fecha registrada queda fuera de la línea temporal."
                    : $"{Cantidad(sinFecha)} logros sin fecha registrada quedan fuera de la línea temporal.");
        }

        var descripciónAccesible = usaTimestamp
            ? "Progresión acumulada de logros por fecha y hora"
            : "Progresión acumulada de logros por mes";

        SerieAcumulada.Visibility = Mostrar(tieneFechas);
        SinFechas.Visibility = Mostrar(!tieneFechas);
        if (!tieneFechas)
            return;

        if (usaTimestamp)
        {
            var puntos = líneaTemporal.Select(punto => new ChartPoint(punto.AtMs, punto.TotalUnlocks)).ToArray();
            var inicio = puntos[0].AtMs;
            GráficoAcumulado.SetSeries(
                puntos,
                0,
                puntos[^1].Cumulative,
                descripciónAccesible,
                (punto, _) =>
                {
                    var días = Math.Max(1.0, (punto.AtMs - inicio) / 86_400_000.0);
                    return $"{Format.FormatUnlockTime(punto.AtMs, _zona)} · {Cantidad(punto.Cumulative)} acumulados · {Format.FormatOneDecimal(punto.Cumulative / días)} logros/día";
                },
                (pts, vp) => ChartGeometry.FormatTimestampAxisLabels(pts, vp, _zona, forceIncludeYear: true, showMid: true),
                ChartGeometry.IsSubTwoDayWindow,
                esTimestamp: true);
            return;
        }

        var puntosMensuales = serieMensual.Select(mes => new ChartPoint(mes.Month.Year * 12L + mes.Month.Month, mes.TotalUnlocks)).ToArray();
        var mesesPorPunto = serieMensual.ToDictionary(mes => mes.Month.Year * 12L + mes.Month.Month, mes => mes.Month);
        GráficoAcumulado.SetSeries(
            puntosMensuales,
            0,
            puntosMensuales[^1].Cumulative,
            descripciónAccesible,
            (punto, _) =>
            {
                var meses = Math.Max(1, punto.AtMs - puntosMensuales[0].AtMs + 1);
                return $"{YearMonthFullLabel(mesesPorPunto[punto.AtMs])} · {Cantidad(punto.Cumulative)} acumulados · {Format.FormatOneDecimal(punto.Cumulative / (double)meses)} logros/mes";
            },
            ChartGeometry.FormatYearMonthAxisLabels);
    }

    // ─── Actividad mensual (barras limpias con hover, fijado y línea media) ─

    private void AlElegirPeriodo(object sender, RoutedEventArgs args)
    {
        if (_aplicandoPeriodo || sender is not ToggleButton botón ||
            BtnPeriodo6 is null || BtnPeriodo12 is null || BtnPeriodoTodo is null)
            return;

        var elegido = botón == BtnPeriodo6 ? StatsPeriod.SixMonths
            : botón == BtnPeriodoTodo ? StatsPeriod.All
            : StatsPeriod.TwelveMonths;

        _aplicandoPeriodo = true;
        BtnPeriodo6.IsChecked = elegido == StatsPeriod.SixMonths;
        BtnPeriodo12.IsChecked = elegido == StatsPeriod.TwelveMonths;
        BtnPeriodoTodo.IsChecked = elegido == StatsPeriod.All;
        _aplicandoPeriodo = false;

        if (_periodo == elegido)
            return;

        _periodo = elegido;
        _mesFijado = null;
        _mesHover = null;
        ActualizarMensual();
    }

    private void ActualizarMensual()
    {
        if (_informe is not { } datos)
            return;

        var ventana = StatsLogic.SummarizeMonthlyWindow(datos.MonthlyActivity, _periodo);
        var meses = ventana.Points;
        var conDatos = meses.Length > 0;
        SerieMensual.Visibility = Mostrar(conDatos);
        SinMensual.Visibility = Mostrar(!conDatos);
        if (!conDatos)
            return;

        if (_mesFijado is { } fijado && !meses.Contains(fijado))
            _mesFijado = null;

        var mediaTexto = Format.FormatOneDecimal(ventana.AverageUnlocks);
        var máximo = Math.Max(1, ventana.BestMonth?.Unlocks ?? 1);
        TotalMensual.Text = Cantidad(ventana.TotalUnlocks);
        MediaMensual.Text = $"{mediaTexto} / mes";
        MejorMes.Visibility = Mostrar(ventana.BestMonth is not null);
        ValorMejorMes.Text = ventana.BestMonth is { } mejor
            ? $"{YearMonthShortLabel(mejor.Month)} ({Cantidad(mejor.Unlocks)})"
            : "—";
        CompletadosPeriodo.Text = ventana.TotalCompletions == 1
            ? "1 juego"
            : $"{Cantidad(ventana.TotalCompletions)} juegos";
        LeyendaCompletadosMes.Visibility = Mostrar(ventana.TotalCompletions > 0);

        var resumenBase = $"Promedio: {mediaTexto} logros/mes · Pasa el cursor o haz clic en un mes para inspeccionarlo.";

        void RefrescarLecturaMensual()
        {
            var activo = _mesHover ?? _mesFijado;
            ResumenMensual.Text = activo is { } sel ? StatsLogic.DescribeMonth(sel) : resumenBase;
            InsigniaFijadoMes.Visibility = Mostrar(_mesFijado is not null && _mesHover is null);
            BotónDetalleMes.Visibility = Mostrar(_mesFijado is { Unlocks: > 0 });
        }

        Meses.Children.Clear();
        Meses.ColumnDefinitions.Clear();

        var colorBase = datos.Filter is { } plataforma ? PlatformColor(plataforma, Oscuro) : AccentLine(Oscuro, Acento);
        var pincelFuerte = Pincel(colorBase);
        var pincelSuave = Pincel((colorBase & 0x00FFFFFFu) | 0xA8000000u);
        var pincelHover = Pincel((colorBase & 0x00FFFFFFu) | 0xDC000000u);
        var pincelVacío = Pincel(Oscuro ? 0x2EFFFFFFu : 0x22000000u);

        var barrasUI = new List<(MonthlyActivityPoint Mes, Border Cuerpo)>(meses.Length);

        void AplicarEstilosBarrasMes()
        {
            foreach (var (m, cuerpo) in barrasUI)
            {
                if (m.Unlocks == 0)
                {
                    cuerpo.Background = pincelVacío;
                }
                else if (_mesFijado == m || (_mesFijado is null && _mesHover is null && ventana.BestMonth == m))
                {
                    cuerpo.Background = pincelFuerte;
                }
                else if (_mesHover == m)
                {
                    cuerpo.Background = pincelHover;
                }
                else
                {
                    cuerpo.Background = pincelSuave;
                }
            }
        }

        var pasoEtiqueta = meses.Length <= 8 ? 1 : meses.Length <= 14 ? 2 : Math.Max(3, meses.Length / 6);

        for (var i = 0; i < meses.Length; i++)
        {
            var mes = meses[i];
            Meses.ColumnDefinitions.Add(new ColumnDefinition { MinWidth = meses.Length <= 12 ? 36 : 28 });

            var alturaBarra = mes.Unlocks == 0
                ? 3d
                : Math.Max(6d, AlturaMáximaBarraMes * mes.Unlocks / máximo);

            var cuerpo = new Border
            {
                Height = alturaBarra,
                CornerRadius = new CornerRadius(5, 5, 2, 2),
                HorizontalAlignment = HorizontalAlignment.Stretch,
                Margin = new Thickness(4, 0, 4, 0),
            };
            barrasUI.Add((mes, cuerpo));

            var contenidoColumna = new StackPanel
            {
                VerticalAlignment = VerticalAlignment.Bottom,
                Spacing = 4,
                Margin = new Thickness(0, 0, 0, 4),
            };
            if (mes.Completions > 0)
            {
                contenidoColumna.Children.Add(new Ellipse
                {
                    Style = (Style)Resources["PuntoCompletadoMes"],
                });
            }
            contenidoColumna.Children.Add(cuerpo);

            var botón = new Button
            {
                Style = (Style)Resources["BotónBarra"],
                Content = contenidoColumna,
            };
            var detalle = StatsLogic.DescribeMonth(mes);
            AutomationProperties.SetName(botón, detalle);
            ToolTipService.SetToolTip(botón, detalle);

            botón.PointerEntered += (_, _) =>
            {
                _mesHover = mes;
                RefrescarLecturaMensual();
                AplicarEstilosBarrasMes();
            };
            botón.PointerExited += (_, _) =>
            {
                if (_mesHover == mes)
                    _mesHover = null;
                RefrescarLecturaMensual();
                AplicarEstilosBarrasMes();
            };
            botón.Click += (_, _) =>
            {
                _mesFijado = _mesFijado == mes ? null : mes;
                _mesHover = null;
                RefrescarLecturaMensual();
                AplicarEstilosBarrasMes();
            };

            Grid.SetColumn(botón, i);
            Meses.Children.Add(botón);

            if (i == 0 || i == meses.Length - 1 || i % pasoEtiqueta == 0)
            {
                // Evita colisión visual justo antes de la última etiqueta.
                if (i != meses.Length - 1 && i > meses.Length - 1 - Math.Max(1, pasoEtiqueta / 2) && meses.Length > 8)
                    continue;

                var etiqueta = Secundario(YearMonthShortLabel(mes.Month));
                etiqueta.FontSize = 11;
                etiqueta.TextWrapping = TextWrapping.NoWrap;
                etiqueta.TextAlignment = TextAlignment.Center;
                etiqueta.Margin = new Thickness(0, 4, 0, 0);
                Grid.SetColumn(etiqueta, i);
                Grid.SetRow(etiqueta, 1);
                Meses.Children.Add(etiqueta);
            }
        }

        // Línea horizontal de referencia para la media mensual.
        if (ventana.AverageUnlocks > 0)
        {
            var alturaMedia = 4d + Math.Clamp(AlturaMáximaBarraMes * ventana.AverageUnlocks / máximo, 4d, AlturaMáximaBarraMes);
            var líneaMedia = new Border
            {
                Height = 1,
                VerticalAlignment = VerticalAlignment.Bottom,
                Margin = new Thickness(2, 0, 2, Math.Round(alturaMedia)),
                Background = Pincel(Oscuro ? 0x45FFFFFFu : 0x38000000u),
                IsHitTestVisible = false,
            };
            AutomationProperties.SetAccessibilityView(líneaMedia, AccessibilityView.Raw);
            Grid.SetRow(líneaMedia, 0);
            Grid.SetColumnSpan(líneaMedia, meses.Length);
            Meses.Children.Add(líneaMedia);

            var etiquetaMedia = Secundario("Media");
            etiquetaMedia.FontSize = 10;
            etiquetaMedia.Opacity = 0.72;
            etiquetaMedia.HorizontalAlignment = HorizontalAlignment.Right;
            etiquetaMedia.VerticalAlignment = VerticalAlignment.Bottom;
            etiquetaMedia.Margin = new Thickness(0, 0, 4, Math.Round(alturaMedia) + 2);
            etiquetaMedia.IsHitTestVisible = false;
            AutomationProperties.SetAccessibilityView(etiquetaMedia, AccessibilityView.Raw);
            Grid.SetRow(etiquetaMedia, 0);
            Grid.SetColumnSpan(etiquetaMedia, meses.Length);
            Meses.Children.Add(etiquetaMedia);
        }

        RefrescarLecturaMensual();
        AplicarEstilosBarrasMes();
    }

    // ─── Actividad por hora del día (24h + franjas) ────────────────────────

    private void ActualizarActividadHoraria()
    {
        if (_informe is not { } datos)
            return;

        var actividad = datos.TimeOfDay;
        var sinFecha = datos.Highlights.UndatedUnlocks;
        NotaHoraria.Visibility = Mostrar(sinFecha > 0);
        if (sinFecha > 0)
        {
            NotaHoraria.Text = sinFecha == 1
                ? "1 logro sin fecha queda fuera del cálculo por hora."
                : $"{Cantidad(sinFecha)} logros sin fecha quedan fuera del cálculo por hora.";
        }

        var totalConFecha = actividad.Hours.Sum(h => h.Unlocks);
        var conDatos = totalConFecha > 0 && actividad.Hours.Length > 0;
        ContenidoHorario.Visibility = Mostrar(conDatos);
        SinActividadHoraria.Visibility = Mostrar(!conDatos);

        var cronotipo = conDatos ? StatsLogic.ClassifyChronotype(actividad) : null;
        PíldoraCronotipo.Visibility = Mostrar(cronotipo is not null);
        if (cronotipo is not null)
        {
            IconoCronotipo.Glyph = cronotipo.Glyph;
            TextoCronotipo.Text = cronotipo.Label;
        }

        if (!conDatos)
            return;

        var pico = actividad.PeakHour ?? actividad.Hours.MaxBy(h => h.Unlocks);
        var franjaFavorita = actividad.PeakPeriod ?? actividad.Periods.MaxBy(p => p.Count);

        if (pico is not null)
        {
            var pctPico = Math.Round(pico.Unlocks * 100.0 / totalConFecha, MidpointRounding.AwayFromZero);
            ValorHoraPico.Text = FormatHourRange(pico.Hour);
            DetalleHoraPico.Text = Invariant($"{Cantidad(pico.Unlocks)} logros · {pctPico}% del total con fecha");
        }
        else
        {
            ValorHoraPico.Text = "—";
            DetalleHoraPico.Text = "";
        }

        if (franjaFavorita is not null)
        {
            var pctFranja = Math.Round(franjaFavorita.Fraction * 100, MidpointRounding.AwayFromZero);
            ValorFranjaFavorita.Text = Invariant($"{DayPeriodLabel(franjaFavorita.Key)} ({pctFranja}%)");
            DetalleFranjaFavorita.Text = $"{DayPeriodRange(franjaFavorita.Key)} · {Cantidad(franjaFavorita.Count)} logros";
        }
        else
        {
            ValorFranjaFavorita.Text = "—";
            DetalleFranjaFavorita.Text = "";
        }

        var resumenBase = pico is not null
            ? $"Mayor actividad entre {FormatHourRange(pico.Hour)}. Pasa el cursor o haz clic en una hora para fijarla."
            : "Pasa el cursor o haz clic en una hora para ver el detalle.";

        void RefrescarLecturaHoraria()
        {
            var horaActiva = _horaHover ?? _horaFijada;
            var punto = horaActiva is uint sel ? actividad.Hours.FirstOrDefault(h => h.Hour == sel) : null;
            ResumenHorario.Text = punto is not null ? StatsLogic.DescribeHour(punto, totalConFecha) : resumenBase;
            InsigniaFijadoHora.Visibility = Mostrar(_horaFijada is not null && _horaHover is null);
            var puntoFijado = _horaFijada is uint f ? actividad.Hours.FirstOrDefault(h => h.Hour == f) : null;
            BotónDetalleHora.Visibility = Mostrar(puntoFijado is { Unlocks: > 0 });
        }

        uint? colorDePlataforma = datos.Filter is { } filtro ? PlatformColor(filtro, Oscuro) : null;
        var colorSerie = colorDePlataforma ?? AccentLine(Oscuro, Acento);
        var pincelFuerte = Pincel(colorSerie);
        var pincelHover = Pincel((colorSerie & 0x00FFFFFFu) | 0xDC000000u);
        var pincelSuave = Pincel((colorSerie & 0x00FFFFFFu) | 0xA2000000u);
        var pincelVacío = Pincel(Oscuro ? 0x2EFFFFFFu : 0x22000000u);

        var máximo = Math.Max(1, actividad.Hours.Max(h => h.Unlocks));
        Horas.Children.Clear();
        Horas.ColumnDefinitions.Clear();

        var barrasHoras = new List<(HourlyActivityPoint Punto, Border Cuerpo)>(actividad.Hours.Length);

        void AplicarEstilosHoras()
        {
            foreach (var (h, cuerpo) in barrasHoras)
            {
                if (h.Unlocks == 0)
                {
                    cuerpo.Background = pincelVacío;
                }
                else if (_horaFijada == h.Hour || (_horaFijada is null && _horaHover is null && pico?.Hour == h.Hour))
                {
                    cuerpo.Background = pincelFuerte;
                }
                else if (_horaHover == h.Hour)
                {
                    cuerpo.Background = pincelHover;
                }
                else
                {
                    cuerpo.Background = pincelSuave;
                }
            }
        }

        for (var i = 0; i < actividad.Hours.Length; i++)
        {
            var punto = actividad.Hours[i];
            Horas.ColumnDefinitions.Add(new ColumnDefinition { MinWidth = 16 });

            var alturaBarra = punto.Unlocks == 0
                ? 3d
                : Math.Max(5d, AlturaMáximaBarraHora * punto.Unlocks / máximo);

            var cuerpo = new Border
            {
                Height = alturaBarra,
                CornerRadius = new CornerRadius(4, 4, 2, 2),
                HorizontalAlignment = HorizontalAlignment.Stretch,
                Margin = new Thickness(2, 0, 2, 4),
            };
            barrasHoras.Add((punto, cuerpo));

            var botón = new Button
            {
                Style = (Style)Resources["BotónBarra"],
                Content = cuerpo,
            };
            var detalle = StatsLogic.DescribeHour(punto, totalConFecha);
            AutomationProperties.SetName(botón, detalle);
            ToolTipService.SetToolTip(botón, detalle);

            botón.PointerEntered += (_, _) =>
            {
                _horaHover = punto.Hour;
                RefrescarLecturaHoraria();
                AplicarEstilosHoras();
            };
            botón.PointerExited += (_, _) =>
            {
                if (_horaHover == punto.Hour)
                    _horaHover = null;
                RefrescarLecturaHoraria();
                AplicarEstilosHoras();
            };
            botón.Click += (_, _) =>
            {
                _horaFijada = _horaFijada == punto.Hour ? null : punto.Hour;
                _horaHover = null;
                RefrescarLecturaHoraria();
                AplicarEstilosHoras();
            };

            Grid.SetColumn(botón, i);
            Horas.Children.Add(botón);
        }

        if (actividad.Hours.Length == 24)
        {
            (uint Hora, int Columna, int Span, TextAlignment Alineación)[] marcas =
            [
                (0u, 0, 4, TextAlignment.Left),
                (6u, 4, 5, TextAlignment.Center),
                (12u, 10, 5, TextAlignment.Center),
                (18u, 17, 3, TextAlignment.Center),
                (23u, 20, 4, TextAlignment.Right),
            ];
            foreach (var (hora, columna, span, alineación) in marcas)
            {
                var etiqueta = Secundario(FormatHourShort(hora));
                etiqueta.FontSize = 11;
                etiqueta.TextWrapping = TextWrapping.NoWrap;
                etiqueta.TextAlignment = alineación;
                etiqueta.Margin = new Thickness(0, 6, 0, 0);
                Grid.SetColumn(etiqueta, columna);
                Grid.SetColumnSpan(etiqueta, span);
                Grid.SetRow(etiqueta, 1);
                Horas.Children.Add(etiqueta);
            }
        }

        RefrescarLecturaHoraria();
        AplicarEstilosHoras();

        var segsFranjas = actividad.Periods
            .Select(t => new DistributionSegment(DayPeriodLabel(t.Key), t.Count, t.Fraction,
                colorDePlataforma ?? DayPeriodColor(t.Key, Oscuro, Acento)))
            .ToArray();
        PonerBarraApilada(BarraApiladaFranjas, segsFranjas);
        PonerElementos(FranjasHorarias, actividad.Periods.Select(tramo =>
        {
            var color = colorDePlataforma ?? DayPeriodColor(tramo.Key, Oscuro, Acento);
            var barra = CrearBarraDistribución(
                DayPeriodLabel(tramo.Key),
                tramo.Count,
                tramo.Fraction,
                color,
                maxAnchoEtiqueta: 124,
                subtítulo: DayPeriodShortRange(tramo.Key));
            return EnvolverBarraInteractiva(
                barra,
                tramo.Count,
                new StatsBreakdownQuery.ByDayPeriod(tramo.Key),
                color,
                glifo: "\uE823");
        }), SinLogros);
    }

    // ─── Evolución de nivel de PlayStation ─────────────────────────────────

    private void ActualizarPsn(PsnLevelTimeline? datos)
    {
        EvoluciónPsn.Visibility = Mostrar(datos is not null);
        if (datos is null)
            return;

        var actual = datos.CurrentFromAll;
        var máximo = actual.Level >= 999;
        var avance = máximo ? 100 : actual.ProgressPercent;
        NivelPsn.Text = Cantidad(actual.Level);
        PorcentajePsn.Text = Invariant($"{Math.Round(avance, MidpointRounding.AwayFromZero)}%");
        SiguienteNivelPsn.Text = máximo ? "Nivel máximo" : Invariant($"Hacia el nivel {actual.Level + 1}");
        ProgresoPsn.Value = avance;

        NotaPsn.Visibility = Mostrar(datos.UndatedTrophies > 0);
        NotaPsn.Text = datos.UndatedTrophies == 1
            ? "Un trofeo sin fecha cuenta para el nivel actual y queda fuera del gráfico."
            : $"{Cantidad(datos.UndatedTrophies)} trofeos sin fecha cuentan para el nivel actual y quedan fuera del gráfico.";
        if (datos.CurrentFromDated.Level != actual.Level)
            NotaPsn.Text += $" Nivel calculado con fechas: {Cantidad(datos.CurrentFromDated.Level)}.";

        var hitos = datos.Milestones;
        SeriePsn.Visibility = Mostrar(hitos.Length >= 2);
        SinSeriePsn.Visibility = Mostrar(hitos.Length < 2);
        if (hitos.Length >= 2)
        {
            var puntos = hitos.Select(hito => new ChartPoint(hito.AtMs, hito.Level)).ToArray();
            GráficoPsn.SetSeries(
                puntos,
                hitos[0].Level,
                hitos[^1].Level,
                "Evolución de nivel de PlayStation",
                (punto, _) => $"{Format.FormatUnlockTime(punto.AtMs, _zona)} · Nivel {Cantidad(punto.Cumulative)}",
                (pts, vp) => ChartGeometry.FormatTimestampAxisLabels(pts, vp, _zona, forceIncludeYear: true, showMid: true),
                ChartGeometry.IsSubTwoDayWindow,
                esTimestamp: true);
        }

        ÚltimosNiveles.Children.Clear();
        PanelHitosPsn.Visibility = Mostrar(hitos.Length > 0);
        foreach (var hito in hitos.TakeLast(5).Reverse())
        {
            var nivel = Invariant($"Nv. {hito.Level}");
            var fecha = Format.FormatUnlockTime(hito.AtMs, _zona);

            var insigniaTexto = TextoFuerte(nivel);
            insigniaTexto.FontSize = 12;
            PlatformTint.SetPlatform(insigniaTexto, Platform.Psn);
            var píldoraNivel = new Border
            {
                Style = (Style)Resources["PíldoraSuave"],
                Padding = new Thickness(9, 4, 9, 4),
                CornerRadius = new CornerRadius(8),
                VerticalAlignment = VerticalAlignment.Center,
                Child = insigniaTexto,
            };

            var partida = Secundario($"{hito.GameTitle} · {fecha}");
            partida.FontSize = 12;
            var textoHito = new StackPanel
            {
                Spacing = 2,
                VerticalAlignment = VerticalAlignment.Center,
                Children = { TextoFuerte(hito.TrophyName), partida },
            };

            var fila = FilaConDetalleYFlecha(píldoraNivel, textoHito);
            var logroHito = new AchievementDetailSource(
                hito.TrophyKey,
                hito.TrophyName,
                hito.GameTitle,
                FechaMs: hito.AtMs,
                Contexto: Invariant($"Hito de PlayStation · Alcanzaste el nivel {Cantidad(hito.Level)} con este trofeo"));
            var botónHito = BotónDeEstadística(fila, $"{nivel} · {hito.TrophyName} · {partida.Text}");
            botónHito.Click += async (_, _) =>
            {
                if (_visita is { } visita)
                    await visita.OpenAchievement(logroHito, botónHito);
            };
            ÚltimosNiveles.Children.Add(botónHito);
        }
    }

    // ─── Récords y Top logros más raros ────────────────────────────────────

    private void ActualizarRécords(StatsHighlights datos)
    {
        Récords.Children.Clear();
        LogrosRaros.Children.Clear();

        if (datos.FastestCompletion is { } rápido)
            Récords.Children.Add(CrearRécord(rápido, "Más rápido", "\uE945", esRápido: true));
        if (datos.SlowestCompletion is { } largo)
            Récords.Children.Add(CrearRécord(largo, "Más largo", "\uE823", esRápido: false));

        for (var i = 0; i < datos.RarestUnlocks.Length; i++)
            LogrosRaros.Children.Add(CrearLogroRaro(datos.RarestUnlocks[i], i + 1));

        PanelRécords.Visibility = Mostrar(Récords.Children.Count > 0);
        PanelLogrosRaros.Visibility = Mostrar(LogrosRaros.Children.Count > 0);
        SinRécords.Visibility = Mostrar(!StatsLogic.HasAnyRecords(datos));
    }

    private Button CrearRécord(CompletionRecord dato, string insigniaTexto, string glifo, bool esRápido)
    {
        var duración = LogrosFfiMethods.FormatDurationEs(dato.DurationMs);

        var píldoraTipo = new Border
        {
            Style = (Style)Resources[esRápido ? "PíldoraRécordRápido" : "PíldoraRécordLargo"],
            Child = new StackPanel
            {
                Orientation = Orientation.Horizontal,
                Spacing = 5,
                Children =
                {
                    new FontIcon
                    {
                        Glyph = glifo,
                        Style = (Style)Resources[esRápido ? "IconoRécordRápido" : "IconoRécordLargo"],
                    },
                    new TextBlock
                    {
                        Text = insigniaTexto,
                        Style = (Style)Resources[esRápido ? "TextoRécordRápido" : "TextoRécordLargo"],
                    },
                },
            },
        };

        var valor = TextoFuerte(duración, "ValorDeRécord");
        var título = TextoFuerte(dato.Title);
        título.TextTrimming = TextTrimming.CharacterEllipsis;
        título.MaxLines = 2;

        var ficha = new StackPanel
        {
            VerticalAlignment = VerticalAlignment.Center,
            Spacing = 5,
            Children = { píldoraTipo, valor, título, Marca(dato.Game.Platform, 14) },
        };

        var portada = new CoverImage
        {
            Url = dato.CoverUrl,
            Width = 56,
            Height = 78,
            IsCompleted = true,
            ImageStretch = Stretch.Uniform,
        };

        var fila = FilaConDetalleYFlecha(portada, ficha, separación: 14);
        var etiquetaAccesible = esRápido ? "Completado más rápido" : "Completado más largo";
        return Enlace(dato.Game, fila, $"{etiquetaAccesible} · {duración} · {dato.Title}");
    }

    private Button CrearLogroRaro(RareUnlockHighlight dato, int posición)
    {
        var plataforma = dato.Key.Game.Platform;
        var categoríaRareza = LogrosFfiMethods.Rarity(dato.RarityPercent);
        var rarezaTexto = Format.RarityName(categoríaRareza);
        var porcentajeTexto = $"{Format.FormatOneDecimal(dato.RarityPercent)}%";

        var insigniaPosición = CrearInsigniaPosición(posición);

        var icono = new Border
        {
            CornerRadius = new CornerRadius(8),
            VerticalAlignment = VerticalAlignment.Center,
            Child = new CoverImage { Url = dato.IconUrl, Width = 44, Height = 44 },
        };

        var subtextoJuego = dato.UnlockedAtMs != Instants.UnknownUnlockTimeMs
            ? $"{dato.GameTitle} · {Format.FormatUnlockTime(dato.UnlockedAtMs, _zona)}"
            : dato.GameTitle;

        var descripción = new StackPanel
        {
            VerticalAlignment = VerticalAlignment.Center,
            Spacing = 3,
            Children = { TextoFuerte(dato.AchievementName), Marca(plataforma, 14, subtextoJuego) },
        };

        var porcentaje = TextoFuerte(porcentajeTexto);
        porcentaje.FontSize = 14;
        porcentaje.HorizontalAlignment = HorizontalAlignment.Center;
        PlatformTint.SetPlatform(porcentaje, plataforma);

        var nombreRareza = Secundario(rarezaTexto);
        nombreRareza.FontSize = 11;
        nombreRareza.HorizontalAlignment = HorizontalAlignment.Center;

        var píldoraRareza = new Border
        {
            Style = (Style)Resources["PíldoraSuave"],
            Padding = new Thickness(10, 5, 10, 5),
            CornerRadius = new CornerRadius(9),
            MinWidth = 86,
            VerticalAlignment = VerticalAlignment.Center,
            Child = new StackPanel
            {
                Spacing = 1,
                HorizontalAlignment = HorizontalAlignment.Center,
                Children = { porcentaje, nombreRareza },
            },
        };

        var flecha = new FontIcon
        {
            Glyph = "\uE76C",
            FontSize = 11,
            VerticalAlignment = VerticalAlignment.Center,
            Opacity = 0.6,
        };
        AutomationProperties.SetAccessibilityView(flecha, AccessibilityView.Raw);

        var fila = new Grid
        {
            ColumnSpacing = 12,
            ColumnDefinitions =
            {
                new ColumnDefinition { Width = GridLength.Auto },
                new ColumnDefinition { Width = GridLength.Auto },
                new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) },
                new ColumnDefinition { Width = GridLength.Auto },
                new ColumnDefinition { Width = GridLength.Auto },
            },
        };
        fila.Children.Add(insigniaPosición);
        Grid.SetColumn(icono, 1);
        fila.Children.Add(icono);
        Grid.SetColumn(descripción, 2);
        fila.Children.Add(descripción);
        Grid.SetColumn(píldoraRareza, 3);
        fila.Children.Add(píldoraRareza);
        Grid.SetColumn(flecha, 4);
        fila.Children.Add(flecha);

        var logro = new AchievementDetailSource(dato.Key, dato.AchievementName, dato.GameTitle, dato.IconUrl,
            FechaMs: dato.UnlockedAtMs, Rareza: dato.RarityPercent,
            Contexto: Invariant($"Puesto #{posición} entre tus logros más raros"));
        var botón = BotónDeEstadística(fila,
            $"Puesto {posición}: {dato.AchievementName} · {dato.GameTitle} · {StatsLogic.PlatformDisplayName(plataforma)} · {porcentajeTexto} · {rarezaTexto}");
        botón.Click += async (_, _) =>
        {
            if (_visita is { } visita)
                await visita.OpenAchievement(logro, botón);
        };
        return botón;
    }

    private Border CrearInsigniaPosición(int posición)
    {
        var texto = new TextBlock
        {
            Text = Invariant($"#{posición}"),
            HorizontalAlignment = HorizontalAlignment.Center,
            VerticalAlignment = VerticalAlignment.Center,
        };

        Border borde;
        if (posición == 1)
        {
            texto.Style = (Style)Resources["TextoPuestoPrimero"];
            borde = new Border
            {
                Style = (Style)Resources["InsigniaPuestoPrimero"],
                Child = texto,
            };
        }
        else
        {
            texto.Style = EstiloSecundario;
            texto.FontWeight = FontWeights.SemiBold;
            texto.FontSize = 12;
            borde = new Border
            {
                Style = (Style)Resources["InsigniaPuestoNormal"],
                Child = texto,
            };
        }
        AutomationProperties.SetAccessibilityView(borde, AccessibilityView.Raw);
        return borde;
    }

    // ─── Desglose nativo por plataforma (en Resumen) ───────────────────────

    private void ActualizarDesglose(StatsReport informe)
    {
        Desglose.Children.Clear();
        _franjasPlataforma.Clear();
        var datos = informe.PlatformBreakdown;

        if (datos.PsnTrophies.Length > 0)
        {
            var contenido = AgregarTarjetaPlataforma(Platform.Psn);

            if (informe.PsnLevelTimeline is { } psn)
            {
                var actual = psn.CurrentFromAll;
                var máximo = actual.Level >= 999;
                var avance = máximo ? 100 : actual.ProgressPercent;
                var resumenNivel = new Grid { ColumnSpacing = 8, ColumnDefinitions = { new ColumnDefinition(), new ColumnDefinition { Width = GridLength.Auto } } };
                var etiquetaNivel = TextoFuerte(Invariant($"Nivel {Cantidad(actual.Level)}"));
                PlatformTint.SetPlatform(etiquetaNivel, Platform.Psn);
                var avanceTexto = Secundario(máximo ? "Nivel máximo" : Invariant($"{Math.Round(avance, MidpointRounding.AwayFromZero)}% hacia Nv. {actual.Level + 1}"));
                avanceTexto.FontSize = 12;
                avanceTexto.VerticalAlignment = VerticalAlignment.Center;
                Grid.SetColumn(avanceTexto, 1);
                resumenNivel.Children.Add(etiquetaNivel);
                resumenNivel.Children.Add(avanceTexto);

                var barra = new ProgressBar { Maximum = 100, Value = avance };
                PlatformTint.SetPlatform(barra, Platform.Psn);
                AutomationProperties.SetAccessibilityView(barra, AccessibilityView.Raw);

                var verEvolución = new HyperlinkButton
                {
                    Content = "Ver evolución de nivel →",
                    Padding = new Thickness(0, 2, 0, 0),
                    FontSize = 12,
                };
                verEvolución.Click += (_, _) => NavegarAPestaña(StatsTab.Activity, EvoluciónPsn);

                contenido.Children.Add(new Border
                {
                    Style = (Style)Resources["PanelInset"],
                    Padding = new Thickness(12, 10, 12, 10),
                    Child = new StackPanel { Spacing = 6, Children = { resumenNivel, barra, verEvolución } },
                });
            }

            contenido.Children.Add(new MetricTile("\uE9D9", "Puntos de trofeos", $"{Cantidad(datos.PsnPoints)} pts", Platform.Psn));
            var trofeos = new Grid { ColumnSpacing = 10, RowSpacing = 10 };
            foreach (var tipo in new[] { Tier.Platinum, Tier.Gold, Tier.Silver, Tier.Bronze })
            {
                var cantidad = datos.PsnTrophies.FirstOrDefault(tramo => tramo.Tier == tipo)?.Count ?? 0;
                trofeos.Children.Add(new MetricTile("\uE735", ProfilePage.NombreTrofeo(tipo), Cantidad(cantidad),
                    imagen: PlatformAssets.Trophy(tipo)));
            }
            OrganizarCuadrícula(trofeos, 2);
            contenido.Children.Add(trofeos);
        }

        if (datos.RaHardcoreUnlocks > 0 || datos.RaSoftcoreOnlyUnlocks > 0 || datos.RaAwards.Length > 0 || informe.Highlights.RaBeatenGames > 0)
        {
            var contenido = AgregarTarjetaPlataforma(Platform.RetroAchievements);
            contenido.Children.Add(new MetricTile("\uE945", "Hardcore",
                $"{Cantidad(datos.RaHardcoreUnlocks)} logros · {Cantidad(datos.RaHardcorePoints)} pts", Platform.RetroAchievements));
            if (datos.RaSoftcoreOnlyUnlocks > 0)
                contenido.Children.Add(new MetricTile("\uE7FC", "Softcore",
                    $"{Cantidad(datos.RaSoftcoreOnlyUnlocks)} logros · {Cantidad(datos.RaSoftcorePoints)} pts", Platform.RetroAchievements));
            foreach (var premio in datos.RaAwards.Where(premio => premio.Kind is RaAwardKind.Mastered or RaAwardKind.Completed))
            {
                var etiqueta = premio.Kind == RaAwardKind.Mastered ? "Masterizados" : "Completados";
                contenido.Children.Add(new MetricTile("\uE73E", etiqueta, Cantidad(premio.Count), Platform.RetroAchievements));
            }
            if (informe.Highlights.RaBeatenGames > 0)
                contenido.Children.Add(new MetricTile("\uE7C1", "Terminados", Cantidad(informe.Highlights.RaBeatenGames), Platform.RetroAchievements));
        }

        if (datos.XboxGamerscoreEarned > 0)
        {
            var contenido = AgregarTarjetaPlataforma(Platform.Xbox);
            contenido.Children.Add(new MetricTile("\uE735", "Gamerscore acumulado",
                $"{Cantidad(datos.XboxGamerscoreEarned)} G", Platform.Xbox));
        }

        DesgloseNativo.Visibility = Mostrar(Desglose.Children.Count > 0);
    }

    private StackPanel AgregarTarjetaPlataforma(Platform plataforma)
    {
        var título = TextoFuerte(StatsLogic.PlatformDisplayName(plataforma), "Subsección");
        PlatformTint.SetPlatform(título, plataforma);

        var contenido = new StackPanel
        {
            Padding = new Thickness(14, 14, 14, 14),
            Spacing = 12,
            Children = { FilaConDetalle(Logo(plataforma, 22), título) },
        };

        var franja = new Border
        {
            Width = 3,
            CornerRadius = new CornerRadius(10, 0, 0, 10),
            Background = PlatformTint.BrushFor(plataforma, ActualTheme),
            VerticalAlignment = VerticalAlignment.Stretch,
        };
        _franjasPlataforma.Add((plataforma, franja));

        var rejilla = new Grid
        {
            ColumnDefinitions =
            {
                new ColumnDefinition { Width = GridLength.Auto },
                new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) },
            },
        };
        rejilla.Children.Add(franja);
        Grid.SetColumn(contenido, 1);
        rejilla.Children.Add(contenido);

        Desglose.Children.Add(new Border
        {
            Style = (Style)Resources["PanelInset"],
            Padding = new Thickness(0),
            Child = rejilla,
        });
        return contenido;
    }

    // ─── Auxiliares de UI y diseño responsivo ──────────────────────────────

    private Button Enlace(GameKey clave, FrameworkElement contenido, string nombre)
    {
        var botón = BotónDeEstadística(contenido, nombre);
        botón.Click += (_, _) => _visita?.Navigator.Push(new Dest.GameDetail(clave));
        return botón;
    }

    private Button BotónDeEstadística(FrameworkElement contenido, string nombre)
    {
        var botón = new Button
        {
            Content = contenido,
            Style = (Style)Resources["EnlaceDeEstadística"],
        };
        AutomationProperties.SetName(botón, nombre);
        return botón;
    }

    private Grid Marca(Platform plataforma, int tamaño, string? texto = null)
    {
        var rótulo = Secundario(texto ?? StatsLogic.PlatformDisplayName(plataforma));
        rótulo.FontSize = 12;
        if (texto is null)
            PlatformTint.SetPlatform(rótulo, plataforma);
        return FilaConDetalle(Logo(plataforma, tamaño), rótulo, separación: 6);
    }

    private static Image Logo(Platform plataforma, int tamaño)
    {
        var imagen = new Image
        {
            Source = ImagenDePlataforma(plataforma),
            Width = tamaño,
            Height = tamaño,
            VerticalAlignment = VerticalAlignment.Center,
        };
        AutomationProperties.SetAccessibilityView(imagen, AccessibilityView.Raw);
        return imagen;
    }

    private static Grid FilaConDetalle(FrameworkElement entrada, FrameworkElement detalle, double separación = 10)
    {
        var fila = new Grid
        {
            ColumnSpacing = separación,
            ColumnDefinitions =
            {
                new ColumnDefinition { Width = GridLength.Auto },
                new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) },
            },
            Children = { entrada, detalle },
        };
        Grid.SetColumn(detalle, 1);
        return fila;
    }

    private static Grid FilaConDetalleYFlecha(FrameworkElement entrada, FrameworkElement detalle, double separación = 10)
    {
        var flecha = new FontIcon
        {
            Glyph = "\uE76C",
            FontSize = 11,
            VerticalAlignment = VerticalAlignment.Center,
            Opacity = 0.6,
        };
        AutomationProperties.SetAccessibilityView(flecha, AccessibilityView.Raw);

        var fila = new Grid
        {
            ColumnSpacing = separación,
            ColumnDefinitions =
            {
                new ColumnDefinition { Width = GridLength.Auto },
                new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) },
                new ColumnDefinition { Width = GridLength.Auto },
            },
            Children = { entrada, detalle, flecha },
        };
        Grid.SetColumn(detalle, 1);
        Grid.SetColumn(flecha, 2);
        return fila;
    }

    private static ImageSource ImagenDePlataforma(Platform plataforma) => new BitmapImage(PlatformAssets.Logo(plataforma));

    private void AlCambiarAnchoCabecera(object sender, SizeChangedEventArgs args)
    {
        if (AccionesCabecera is null)
            return;

        var enFila = args.NewSize.Width >= 640;
        FilaCabecera.RowSpacing = enFila ? 0 : 10;
        Grid.SetColumn(AccionesCabecera, enFila ? 1 : 0);
        Grid.SetColumnSpan(AccionesCabecera, enFila ? 1 : 2);
        Grid.SetRow(AccionesCabecera, enFila ? 0 : 1);
        AccionesCabecera.HorizontalAlignment = enFila ? HorizontalAlignment.Right : HorizontalAlignment.Left;
    }

    private void AlCambiarAnchoNavegación(object sender, SizeChangedEventArgs args) =>
        ActualizarLayoutNavegación(args.NewSize.Width);

    private void ActualizarLayoutNavegación(double ancho)
    {
        if (PanelFiltroPlataformas is null || SelectorSección is null)
            return;

        var hayFiltro = PanelFiltroPlataformas.Visibility == Visibility.Visible;
        var enLínea = !hayFiltro || ancho >= 900;
        BarraNavegación.RowSpacing = hayFiltro && !enLínea ? 8 : 0;
        Grid.SetRow(PanelFiltroPlataformas, enLínea ? 1 : 0);
        Grid.SetColumn(PanelFiltroPlataformas, enLínea ? 1 : 0);
        Grid.SetColumnSpan(PanelFiltroPlataformas, enLínea ? 1 : 2);
        PanelFiltroPlataformas.HorizontalAlignment = enLínea ? HorizontalAlignment.Right : HorizontalAlignment.Left;
        PanelFiltroPlataformas.VerticalAlignment = VerticalAlignment.Center;
        PanelFiltroPlataformas.Margin = enLínea ? new Thickness(0, 0, 0, 6) : new Thickness(0, 0, 0, 2);
        Grid.SetColumnSpan(SelectorSección, enLínea && hayFiltro ? 1 : 2);
    }

    private void AlCambiarAnchoDelInforme(object sender, SizeChangedEventArgs args) => OrganizarSecciones(args.NewSize.Width);

    private void OrganizarSecciones(double ancho)
    {
        if (ancho <= 0 || RejillaResumenPlataformas is null || Desglose is null || Récords is null ||
            PíldorasPeriodo is null || PanelFranjas is null || PanelActividadHoraria is null ||
            PanelHitosPsn is null || PanelEvoluciónPsn is null)
            return;

        OrganizarCuadrícula(RejillaResumenPlataformas, ancho >= 820 ? 2 : 1);
        OrganizarCuadrícula(Desglose, ancho >= 1020 ? 3 : ancho >= 700 ? 2 : 1);
        OrganizarCuadrícula(Récords, ancho >= 740 ? 2 : 1);

        var cabeceraMensualEnFila = ancho >= 720;
        CabeceraMensual.RowSpacing = cabeceraMensualEnFila ? 0 : 10;
        Grid.SetRow(PíldorasPeriodo, cabeceraMensualEnFila ? 0 : 1);
        Grid.SetColumn(PíldorasPeriodo, cabeceraMensualEnFila ? 2 : 0);
        Grid.SetColumnSpan(PíldorasPeriodo, cabeceraMensualEnFila ? 1 : 3);
        PíldorasPeriodo.HorizontalAlignment = cabeceraMensualEnFila ? HorizontalAlignment.Right : HorizontalAlignment.Left;

        var horarioEnFila = ancho >= 840;
        Grid.SetRow(PanelFranjas, horarioEnFila ? 0 : 1);
        Grid.SetColumn(PanelFranjas, horarioEnFila ? 1 : 0);
        PanelActividadHoraria.ColumnDefinitions[0].Width = new GridLength(horarioEnFila ? 1.4 : 1, GridUnitType.Star);
        PanelActividadHoraria.ColumnDefinitions[1].Width = horarioEnFila ? new GridLength(1, GridUnitType.Star) : new GridLength(0);
        PanelActividadHoraria.ColumnSpacing = horarioEnFila ? 20 : 0;

        var psnEnFila = ancho >= 920 && PanelHitosPsn.Visibility == Visibility.Visible;
        Grid.SetRow(PanelHitosPsn, psnEnFila ? 0 : 1);
        Grid.SetColumn(PanelHitosPsn, psnEnFila ? 1 : 0);
        PanelEvoluciónPsn.ColumnDefinitions[0].Width = new GridLength(psnEnFila ? 1.4 : 1, GridUnitType.Star);
        PanelEvoluciónPsn.ColumnDefinitions[1].Width = psnEnFila ? new GridLength(1, GridUnitType.Star) : new GridLength(0);
        PanelEvoluciónPsn.ColumnSpacing = psnEnFila ? 20 : 0;
    }

    private void AlCambiarAnchoDeTarjetas(object sender, SizeChangedEventArgs args)
    {
        if (TarjetasBiblioteca is not null)
            DistribuirTarjetasBiblioteca(args.NewSize.Width >= 840 ? 2 : 1);
    }

    private void AlCambiarAnchoDeMeses(object sender, SizeChangedEventArgs args)
    {
        if (Meses is not null)
            Meses.MinWidth = args.NewSize.Width;
    }

    private void AlCambiarAnchoDeHoras(object sender, SizeChangedEventArgs args)
    {
        if (Horas is not null)
            Horas.MinWidth = args.NewSize.Width;
    }

    private void DistribuirTarjetasBiblioteca(int columnas)
    {
        if (_columnasTarjetas == columnas)
            return;

        _columnasTarjetas = columnas;
        OrganizarCuadrícula(TarjetasBiblioteca, columnas);
    }

    private static void OrganizarCuadrícula(Grid cuadrícula, int columnas)
    {
        columnas = Math.Min(columnas, Math.Max(1, cuadrícula.Children.Count));
        if (cuadrícula.ColumnDefinitions.Count != columnas)
        {
            cuadrícula.ColumnDefinitions.Clear();
            for (var i = 0; i < columnas; i++)
                cuadrícula.ColumnDefinitions.Add(new ColumnDefinition());
        }
        var filas = (cuadrícula.Children.Count + columnas - 1) / columnas;
        if (cuadrícula.RowDefinitions.Count != filas)
        {
            cuadrícula.RowDefinitions.Clear();
            for (var i = 0; i < filas; i++)
                cuadrícula.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        }
        for (var i = 0; i < cuadrícula.Children.Count; i++)
        {
            var tarjeta = (FrameworkElement)cuadrícula.Children[i];
            Grid.SetRow(tarjeta, i / columnas);
            Grid.SetColumn(tarjeta, i % columnas);
        }
    }

    private TextBlock Secundario(string texto) => new() { Text = texto, Style = EstiloSecundario };

    private TextBlock TextoFuerte(string texto, string estilo = "TextoFuerte") =>
        new() { Text = texto, Style = (Style)Resources[estilo] };

    private static string Cantidad(long valor) => FormatLongThousands(valor);

    private static SolidColorBrush Pincel(uint color) => new(ThemeApplier.ColorArgb(color));

    private static Visibility Mostrar(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;
}
