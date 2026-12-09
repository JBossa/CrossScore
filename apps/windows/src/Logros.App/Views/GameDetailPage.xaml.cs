// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameDetailScreen.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/parts/.
using System.Collections.ObjectModel;
using System.ComponentModel;
using Logros.App.Controls;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Navigation;
using Logros.Presentation.Profile;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Microsoft.UI.Xaml.Navigation;
using static System.FormattableString;

namespace Logros.App.Views;

public sealed partial class GameDetailPage : Page, IDisposable
{
    private GameDetailViewModel? _modelo;
    private IReadOnlyList<DetailTab> _pestañas = [];
    private Platform? _plataformaSubsets;
    private readonly ObservableCollection<AchievementRowUi> _filas = [];
    private readonly ObservableCollection<AchievementRowUi> _recientes = [];
    private readonly ObservableCollection<AchievementRowUi> _pendientes = [];
    private bool _actualizandoPestañas;
    private double _ancho;
    private (string Icono, string Etiqueta, string Valor, bool EsPlatino)[] _tiempos = [];
    private (string Icono, string Etiqueta, string? Valor)[] _hitos = [];

    public GameDetailPage()
    {
        InitializeComponent();
        Logros.ItemsSource = _filas;
        DesbloqueosRecientes.ItemsSource = _recientes;
        AvancePendientes.ItemsSource = _pendientes;
        Distribuir(0);
    }

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        var visita = (PageVisit)e.Parameter;
        _visita = visita;
        _modelo = visita.Services.CreateGameDetail(((Dest.GameDetail)visita.Destination).Key);
        _modelo.PropertyChanged += CambióElModelo;
        Actualizar();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => Dispose();

    public void Dispose()
    {
        if (_modelo is not { } modelo)
            return;

        _modelo = null;
        _visita = null;
        _vidaCatálogo.Cancel();
        _vidaCatálogo.Dispose();
        CancelarConsultaGuías();
        modelo.PropertyChanged -= CambióElModelo;
        modelo.Dispose();
    }

    private void CambióElModelo(object? sender, PropertyChangedEventArgs args)
    {
        if (args.PropertyName == nameof(GameDetailViewModel.BannerOverride))
        {
            ActualizarBanner();
            return;
        }
        if (args.PropertyName == nameof(GameDetailViewModel.CustomPsnProfilesGuideUrl))
        {
            AplicarEnlacePsnProfilesPersonalizado();
            return;
        }
        if (args.PropertyName == nameof(GameDetailViewModel.State) ||
            (args.PropertyName == nameof(GameDetailViewModel.IsLoading) && _modelo?.State is null))
            Actualizar();
    }

    private void Actualizar()
    {
        var estado = _modelo?.State;
        var cargando = _modelo?.IsLoading == true;
        Cargando.IsActive = cargando;
        Cargando.Visibility = Mostrar(cargando);
        Logros.Visibility = Mostrar(estado is not null);
        NoDisponible.Visibility = Mostrar(!cargando && estado is null);
        if (estado is null)
            return;

        var cabecera = estado.Header;
        if (PlatformTint.GetPlatform(Plataforma) is not Platform anterior || anterior != cabecera.Platform)
        {
            LogoDePlataforma.Source = new BitmapImage(PlatformAssets.Logo(cabecera.Platform));
            PlatformTint.SetPlatform(Plataforma, cabecera.Platform);
            PlatformTint.SetPlatform(Porcentaje, cabecera.Platform);
            PlatformTint.SetPlatform(Gráfico, cabecera.Platform);
            var indicador = PlatformTint.BrushFor(cabecera.Platform, ActualTheme);
            Pestañas.Resources["SelectorBarItemPillFill"] = indicador;
            Pestañas.ActualThemeChanged += (_, _) =>
                indicador.Color = PlatformTint.BrushFor(cabecera.Platform, ActualTheme).Color;
        }
        Título.Text = cabecera.Title;
        var tieneConsolas = ProfileLogic.ConsoleBadges(cabecera.Platform, cabecera.SubPlatform).Count > 0;
        Plataforma.Text = tieneConsolas
            ? Unir(Labels.PlatformLabel(cabecera.Platform), cabecera.AccountName)
            : Unir(Labels.PlatformLabel(cabecera.Platform), cabecera.Subtitle);
        var sonTrofeos = cabecera.Platform == Platform.Psn;
        TítuloDeLogros.Text = sonTrofeos ? "Trofeos" : "Logros";
        TítuloPendientes.Text = sonTrofeos ? "Trofeos pendientes" : "Logros pendientes";
        VerTodos.Content = sonTrofeos ? "Ver trofeos" : "Ver logros";
        VerTodos.Visibility = Mostrar(estado.Tabs.Count > 0);
        MostrarTexto(Progreso, Unir(cabecera.Total.Total > 0 ? Invariant($"{cabecera.Total.Earned}/{cabecera.TotalText} en total") : null,
            cabecera.PointsText,
            Unir(cabecera.EarnedByTier.Select(tipo => Invariant($"{NombreTipo(tipo.Tier)}: {tipo.Count}")).ToArray()),
            cabecera.Rank?.ToString()));
        Porcentaje.Percent = cabecera.Percent ?? double.NaN;
        Porcentaje.Visibility = Mostrar(cabecera.Percent.HasValue);
        MostrarTexto(Completado, cabecera.CompletionText);
        MostrarTexto(CompletadoSecundario, cabecera.SecondaryCompletionText);
        MostrarTexto(DatosDePartida, Unir(
            cabecera.PlaytimeText is { } tiempo ? $"{tiempo} de juego" : null,
            cabecera.LastPlayedText is { } fecha ? $"Última partida {fecha}" : null));
        var nativo = _modelo?.NativeMetadata;
        var igdb = _modelo?.IgdbMetadata;
        Portada.Visibility = Mostrar(Portada.SetSources(cabecera.CoverArtUrl, cabecera.CoverUrl,
            nativo?.CoverUrl, igdb?.CoverUrl));
        ActualizarBanner();
        ActualizarCatálogo(cabecera, nativo, igdb);
        ActualizarGuías(cabecera, igdb?.IgdbId);
        ActualizarTiempos(estado);

        ActualizarPestañas(estado);
        BarraDeFiltros.Visibility = Mostrar(estado.Tabs.Count > 0);
        Orden.SelectedIndex = (int)estado.Sort;
        OcultarGanados.Visibility = Mostrar(estado.CanFilterPending);
        OcultarGanados.IsChecked = estado.HideEarned;
        var mostrarOcultos = estado.HasDetail && estado.UnearnedHiddenKeys.Count > 0;
        Ocultos.Visibility = Mostrar(mostrarOcultos);
        Ocultos.IsChecked = estado.AllHiddenRevealed;
        IconoOcultos.Glyph = estado.AllHiddenRevealed ? "\uED1A" : "\uE7B3";
        TextoOcultos.Text = estado.AllHiddenRevealed ? "Ocultar spoilers" : "Revelar ocultos";
        GrupoFiltros.Visibility = Mostrar(estado.CanFilterPending || mostrarOcultos);
        ObservableRows.Reconcile(_filas, estado.Rows, fila => fila.Key);
        Vacío.Visibility = Mostrar(estado.Rows.Count == 0);
        Vacío.Text = !estado.HasDetail ? "Aún no hay logros sincronizados para este juego."
            : estado.HideEarned ? "No quedan logros pendientes en esta pestaña." : "Esta pestaña no tiene logros.";

        ActualizarMétricas(estado);
        Distribuir(_ancho);
    }

    private void AlCambiarAncho(object sender, SizeChangedEventArgs args) => Distribuir(args.NewSize.Width);

    private void Distribuir(double ancho)
    {
        _ancho = ancho;
        var conPendientes = _pendientes.Count > 0;
        var ancha = ancho >= 780 && conPendientes && _modelo?.State is { Chart.Count: > 0 };
        ColumnaDeLogros.Visibility = Mostrar(conPendientes);
        var filtrosEnUnaFila = ancho >= 560;
        Grid.SetColumn(GrupoFiltros, filtrosEnUnaFila ? 1 : 0);
        Grid.SetRow(GrupoFiltros, filtrosEnUnaFila ? 0 : 1);
        GrupoFiltros.HorizontalAlignment = filtrosEnUnaFila ? HorizontalAlignment.Right : HorizontalAlignment.Left;
        GridFiltros.RowSpacing = !filtrosEnUnaFila && GrupoFiltros.Visibility == Visibility.Visible ? 8 : 0;
        Grid.SetColumn(ColumnaDeLogros, ancha ? 1 : 0);
        Grid.SetRow(ColumnaDeLogros, ancha ? 0 : 1);
        TarjetasDeMétricas.ColumnDefinitions[0].Width = new GridLength(ancha ? 2 : 1, GridUnitType.Star);
        TarjetasDeMétricas.ColumnDefinitions[1].Width = ancha ? new GridLength(1, GridUnitType.Star) : new GridLength(0);
        TarjetasDeMétricas.ColumnSpacing = ancha ? 16 : 0;
        TarjetasDeMétricas.RowSpacing = !ancha && conPendientes ? 12 : 0;

        FondoDelJuego.Width = Math.Min(1020, Math.Floor(ancho * (ancho >= 780 ? 0.80 : 1)));
        Arte.Opacity = ancho >= 780 ? 0.67 : 0.40;
        Portada.Width = ancho >= 600 ? 96 : 64;
        Portada.Height = Portada.Width * 1.5;
        Porcentaje.Width = Porcentaje.Height = ancho >= 600 ? 56 : 42;
        ActualizarVisibilidadDelArte();
        DistribuirSubsets(ancho);
        DistribuirCuadrículaMétricas(DatosTiempos, ancho);
        DistribuirCuadrículaMétricas(DatosMétricas, ancho);
        DistribuirVistaGeneral();
        ActualizarEspacioPestañas();
    }

    private void AlMedirCabecera(object sender, SizeChangedEventArgs args) =>
        FondoDelJuego.Height = args.NewSize.Height;

    private void DistribuirSubsets(double ancho)
    {
        var cantidad = GridSubsets.Children.Count;
        if (cantidad == 0)
            return;

        var columnas = Math.Clamp((int)((ancho - 48) / 235), 1, Math.Min(4, cantidad));
        if (GridSubsets.ColumnDefinitions.Count != columnas)
        {
            GridSubsets.ColumnDefinitions.Clear();
            for (var i = 0; i < columnas; i++)
                GridSubsets.ColumnDefinitions.Add(new ColumnDefinition());
        }

        var filas = (cantidad + columnas - 1) / columnas;
        if (GridSubsets.RowDefinitions.Count != filas)
        {
            GridSubsets.RowDefinitions.Clear();
            for (var i = 0; i < filas; i++)
                GridSubsets.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        }

        for (var i = 0; i < cantidad; i++)
        {
            var tarjeta = (FrameworkElement)GridSubsets.Children[i];
            Grid.SetColumn(tarjeta, i % columnas);
            Grid.SetRow(tarjeta, i / columnas);
        }
    }

    private static void DistribuirCuadrículaMétricas(Grid cuadrícula, double ancho)
    {
        var columnas = Math.Clamp((int)((ancho - 32) / 215), 1, Math.Max(1, cuadrícula.Children.Count));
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
            var elemento = (FrameworkElement)cuadrícula.Children[i];
            Grid.SetColumn(elemento, i % columnas);
            Grid.SetRow(elemento, i / columnas);
        }
    }

    private void AlMedirPestañas(object sender, SizeChangedEventArgs args) => ActualizarEspacioPestañas();

    private void ActualizarEspacioPestañas()
    {
        var espacio = DesplazamientoPestañas.ScrollableWidth > 1 ? 18 : 2;
        if (Pestañas.Margin.Bottom != espacio)
            Pestañas.Margin = new Thickness(0, 0, 0, espacio);
    }
    private void ActualizarVisibilidadDelArte()
    {
        FondoDelJuego.Visibility = Mostrar(_ancho > 0 && !string.IsNullOrWhiteSpace(Arte.Url));
    }

    private void ActualizarPestañas(DetailUi estado)
    {
        _actualizandoPestañas = true;
        try
        {
            var plataforma = estado.Header.Platform;
            if (!_pestañas.SequenceEqual(estado.Tabs) || _plataformaSubsets != plataforma)
            {
                _pestañas = estado.Tabs;
                _plataformaSubsets = plataforma;
                Pestañas.Items.Clear();
                var variosSubsets = estado.HasMultipleSubsets;
                foreach (var pestaña in estado.Tabs)
                {
                    var texto = variosSubsets && pestaña.Percent.HasValue
                        ? Invariant($"{pestaña.Title} {pestaña.Progress.Earned}/{pestaña.Progress.Total} · {pestaña.PercentText}")
                        : Invariant($"{pestaña.Title} {pestaña.Progress.Earned}/{pestaña.Progress.Total}");
                    Pestañas.Items.Add(new SelectorBarItem { Text = texto });
                }
                ActualizarTarjetaSubsets(estado);
            }

            DesplazamientoPestañas.Visibility = Mostrar(estado.Tabs.Count > 0);
            Pestañas.SelectedItem = estado.Tabs.Count > 0 ? Pestañas.Items[estado.SelectedTab] : null;
            ActualizarProgresoSubsetActivo(estado);
            DispatcherQueue.TryEnqueue(ActualizarEspacioPestañas);
        }
        finally
        {
            _actualizandoPestañas = false;
        }
    }

    private void ActualizarTarjetaSubsets(DetailUi estado)
    {
        GridSubsets.Children.Clear();
        TarjetaSubsets.Visibility = Mostrar(estado.HasMultipleSubsets);
        if (!estado.HasMultipleSubsets)
            return;

        var plataforma = estado.Header.Platform;
        var completos = estado.CompletedSubsetsCount;
        var todosCompletos = completos == estado.Tabs.Count;
        ResumenSubsets.Text = todosCompletos
            ? "Todos al 100%"
            : Invariant($"{completos} de {estado.Tabs.Count} al 100%");
        ResumenSubsets.Style = (Style)Resources[todosCompletos ? "EstadoCompletado" : "EstadoPendiente"];

        for (var i = 0; i < estado.Tabs.Count; i++)
        {
            var pestaña = estado.Tabs[i];
            var índice = i;
            var anillo = new Controls.ProgressRing
            {
                Width = 44,
                Height = 44,
                VerticalAlignment = VerticalAlignment.Center,
                Percent = pestaña.Percent ?? double.NaN,
            };
            if (pestaña.IsCompleted)
                anillo.Style = (Style)Resources["AnilloCompletado"];
            else
                PlatformTint.SetPlatform(anillo, plataforma);

            var estadoTexto = TextoEstadoSubset(pestaña);
            var detalle = new StackPanel
            {
                Spacing = 2,
                VerticalAlignment = VerticalAlignment.Center,
                Children =
                {
                    new TextBlock { Text = pestaña.Title, Style = (Style)Resources["TítuloSubset"] },
                    new TextBlock
                    {
                        Text = estadoTexto,
                        Style = (Style)Resources[pestaña.IsCompleted ? "EstadoCompletado" : "EstadoPendiente"],
                    },
                },
            };

            var contenido = new Grid { ColumnSpacing = 12 };
            contenido.ColumnDefinitions.Add(new ColumnDefinition { Width = GridLength.Auto });
            contenido.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            contenido.Children.Add(anillo);
            Grid.SetColumn(detalle, 1);
            contenido.Children.Add(detalle);

            var botón = new Button
            {
                Style = (Style)Resources["BotónSubset"],
                Content = contenido,
            };
            var resumen = pestaña.Percent.HasValue
                ? Invariant($"{pestaña.Title} · {pestaña.PercentText} · {estadoTexto}")
                : Invariant($"{pestaña.Title} · {estadoTexto}");
            ToolTipService.SetToolTip(botón, resumen);
            AutomationProperties.SetName(botón, resumen);
            botón.Click += (_, _) =>
            {
                _modelo?.SelectTab(índice);
                SecciónLogros.StartBringIntoView(new BringIntoViewOptions { VerticalAlignmentRatio = 0 });
            };
            GridSubsets.Children.Add(botón);
        }
    }

    private void ActualizarProgresoSubsetActivo(DetailUi estado)
    {
        var mostrar = estado.HasMultipleSubsets && estado.SelectedTabInfo is not null;
        ProgresoSubsetActivo.Visibility = Mostrar(mostrar);
        if (!mostrar || estado.SelectedTabInfo is not { } pestaña)
            return;

        var unidad = estado.Header.Platform == Platform.Psn
            ? (pestaña.Progress.Total == 1 ? "trofeo" : "trofeos")
            : (pestaña.Progress.Total == 1 ? "logro" : "logros");
        var faltante = pestaña.IsCompleted
            ? "Completado"
            : pestaña.Remaining switch
            {
                0 => null,
                1 => "Falta 1 para el 100%",
                var n => Invariant($"Faltan {n} para el 100%"),
            };
        DetalleSubsetActivo.Text = Unir(
            pestaña.Title,
            Invariant($"{pestaña.Progress.Earned}/{pestaña.Progress.Total} {unidad}"),
            faltante);
        PorcentajeSubsetActivo.Text = pestaña.PercentText;
        PorcentajeSubsetActivo.Style = (Style)Resources[pestaña.IsCompleted ? "PorcentajeCompletado" : "PorcentajePendiente"];

        BarraSubsetActivo.Value = pestaña.Percent ?? 0;
        if (pestaña.IsCompleted)
        {
            PlatformTint.SetPlatform(BarraSubsetActivo, null);
            BarraSubsetActivo.ClearValue(Control.ForegroundProperty);
            BarraSubsetActivo.Style = (Style)Resources["BarraCompletada"];
        }
        else
        {
            BarraSubsetActivo.Style = null;
            PlatformTint.SetPlatform(BarraSubsetActivo, estado.Header.Platform);
        }
    }

    private static string TextoEstadoSubset(DetailTab pestaña)
    {
        var conteo = Invariant($"{pestaña.Progress.Earned}/{pestaña.Progress.Total}");
        if (pestaña.IsCompleted)
            return $"{conteo} · Completado";
        return pestaña.Remaining switch
        {
            0 => conteo,
            1 => $"{conteo} · Falta 1",
            var n => Invariant($"{conteo} · Faltan {n}"),
        };
    }

    private void ActualizarTiempos(DetailUi estado)
    {
        var cabecera = estado.Header;
        var métricas = estado.Metrics;
        var lista = new List<(string Icono, string Etiqueta, string Valor, bool EsPlatino)>();
        if (cabecera.PlaytimeText is { } tiempo)
            lista.Add(("\uE823", "Tiempo jugado", tiempo, false));
        if (cabecera.CompletionDuration is { } completado)
            lista.Add(("\uE73E", completado.Label, completado.DurationText, completado.Kind == CompletionKind.Platinum));
        if (cabecera.SecondaryCompletionDuration is { } secundario)
            lista.Add(("\uE73E", secundario.Label, secundario.DurationText, secundario.Kind == CompletionKind.Platinum));
        if (métricas.ActiveSpanText is { } periodo &&
            cabecera.CompletionDuration?.Kind != CompletionKind.All &&
            cabecera.CompletionDuration?.DurationText != periodo)
            lista.Add(("\uE787", "Periodo activo", periodo, false));
        if (métricas.PaceText is { } ritmo)
            lista.Add(("\uE916", "Ritmo medio", ritmo, false));
        if (cabecera.LastPlayedText is { } últimaPartida)
            lista.Add(("\uE7FC", "Última partida", últimaPartida, false));

        var tiempos = lista.ToArray();
        if (!_tiempos.SequenceEqual(tiempos))
        {
            _tiempos = tiempos;
            DatosTiempos.Children.Clear();
            foreach (var (icono, etiqueta, valor, esPlatino) in tiempos)
            {
                DatosTiempos.Children.Add(new MetricTile(icono, etiqueta, valor, cabecera.Platform,
                    esPlatino && cabecera.Platform == Platform.Psn ? PlatformAssets.Trophy(Tier.Platinum) : null));
            }
        }
        TarjetaTiempos.Visibility = Mostrar(DatosTiempos.Children.Count > 0);
    }

    private void ActualizarMétricas(DetailUi estado)
    {
        var datos = estado.Metrics;
        Métricas.Visibility = Mostrar(datos.TotalAchievements > 0);
        if (datos.TotalAchievements == 0)
            return;

        var cabecera = estado.Header;
        ObservableRows.Reconcile(_recientes, estado.RecentUnlocks, fila => fila.Key);
        ObservableRows.Reconcile(_pendientes, estado.PendingPreview, fila => fila.Key);
        ÚltimaActividad.Visibility = Mostrar(_recientes.Count > 0);
        var faltan = datos.TotalAchievements - datos.TotalEarned;
        ResumenPendientes.Text = faltan == 0 ? "Todos desbloqueados"
            : $"{Format.FormatThousands(faltan)} de {Format.FormatThousands(datos.TotalAchievements)} por desbloquear";

        var últimoDesbloqueo = datos.LastUnlockText is { } fechaÚltimo &&
            fechaÚltimo != cabecera.FirstUnlockText &&
            fechaÚltimo != cabecera.Milestone?.DateText
            ? fechaÚltimo
            : null;
        (string Icono, string Etiqueta, string? Valor)[] hitos =
        [
            ("\uE768", cabecera.Platform == Platform.Psn ? "Primer trofeo" : "Primer logro", cabecera.FirstUnlockText),
            ("\uE73E", cabecera.Milestone?.Label ?? "", cabecera.Milestone?.DateText),
            ("\uE787", "Último desbloqueo", últimoDesbloqueo),
            ("\uE735", "Logro más raro obtenido",
                estado.RarestEarned is { } raro ? Unir(raro.Name, raro.RarityText) : null),
        ];
        if (!_hitos.SequenceEqual(hitos))
        {
            _hitos = hitos;
            DatosMétricas.Children.Clear();
            foreach (var (icono, etiqueta, valor) in hitos)
            {
                if (valor is not null)
                    DatosMétricas.Children.Add(new MetricTile(icono, etiqueta, valor, cabecera.Platform,
                        etiqueta == "Platino" && cabecera.Platform == Platform.Psn ? PlatformAssets.Trophy(Tier.Platinum) : null));
            }
        }
        TarjetaDeHitos.Visibility = Mostrar(DatosMétricas.Children.Count > 0);

        var conFechas = estado.Chart.Count > 0;
        ResumenAvance.Text = Unir($"{Format.FormatThousands(datos.TotalEarned)} de {Format.FormatThousands(datos.TotalAchievements)} desbloqueados",
            datos.UndatedUnlocks > 0 ? $"{Format.FormatThousands(datos.UndatedUnlocks)} sin fecha" : null);
        Gráfico.SetPoints(estado.Chart, datos.ChartMaxY > 1 ? datos.ChartMaxY : datos.TotalAchievements);
        Gráfico.Visibility = EjeFechas.Visibility = Mostrar(conFechas);
        SinFechas.Visibility = Mostrar(!conFechas);
        var fechaÚnica = estado.Chart.Count == 1;
        FechaInicial.Text = fechaÚnica ? "" : datos.ChartStartLabel ?? "";
        FechaCentral.Text = (fechaÚnica ? datos.ChartStartLabel : datos.ChartMidLabel) ?? "";
        FechaFinal.Text = fechaÚnica ? "" : datos.ChartEndLabel ?? "";

        FilasRareza.Children.Clear();
        foreach (var rareza in datos.RarityBreakdown)
            AgregarDesglose(FilasRareza, Format.RarityName(rareza.Rarity), rareza.Earned, rareza.Total, cabecera.Platform);
        if (datos.UnknownRarityTotal > 0)
        {
            FilasRareza.Children.Add(new TextBlock
            {
                Text = Invariant($"Sin dato de rareza: {datos.UnknownRarityEarned}/{datos.UnknownRarityTotal}"),
                TextWrapping = TextWrapping.Wrap,
            });
        }
        Rarezas.Visibility = Mostrar(FilasRareza.Children.Count > 0);

        FilasCategoría.Children.Clear();
        foreach (var tipo in datos.TierBreakdown)
            AgregarDesglose(FilasCategoría, NombreTipo(tipo.Tier), tipo.Earned, tipo.Total, cabecera.Platform);
        Categorías.Visibility = Mostrar(FilasCategoría.Children.Count > 0);
        Desglose.Visibility = Mostrar(FilasRareza.Children.Count > 0 || FilasCategoría.Children.Count > 0);
    }

    private void AlVerTodos(object sender, RoutedEventArgs args) =>
        SecciónLogros.StartBringIntoView(new BringIntoViewOptions { VerticalAlignmentRatio = 0 });

    private static void AgregarDesglose(StackPanel panel, string etiqueta, int ganados, int total, Platform plataforma)
    {
        panel.Children.Add(new TextBlock { Text = Invariant($"{etiqueta} · {ganados}/{total}") });
        var barra = new ProgressBar { Value = ganados, Maximum = Math.Max(1, total) };
        PlatformTint.SetPlatform(barra, plataforma);
        panel.Children.Add(barra);
    }

    private void AlCambiarPestaña(SelectorBar sender, SelectorBarSelectionChangedEventArgs args)
    {
        if (!_actualizandoPestañas && sender.SelectedItem is { } item)
            _modelo?.SelectTab(sender.Items.IndexOf(item));
    }

    private void AlCambiarOrden(object sender, SelectionChangedEventArgs args)
    {
        if (_modelo is { } modelo && Orden.SelectedIndex >= 0 && (AchievementSort)Orden.SelectedIndex != modelo.Options.Sort)
            modelo.SetSort((AchievementSort)Orden.SelectedIndex);
    }
    private void AlOcultarGanados(object sender, RoutedEventArgs args) => _modelo?.ToggleHideEarned();

    private void AlRevelarOcultos(object sender, RoutedEventArgs args)
    {
        if (_modelo?.State is { } estado)
            _modelo.ToggleRevealAll(estado.UnearnedHiddenKeys);
    }

    private void AlRevelarLogro(object sender, RoutedEventArgs args)
    {
        if (sender is FrameworkElement { Tag: AchievementRowUi { Hidden: true, Earned: false } fila })
            _modelo?.ToggleReveal(fila.Key);
    }

    private void AlPrepararFila(ListViewBase sender, ContainerContentChangingEventArgs args)
    {
        if (!args.InRecycleQueue && args.Item is AchievementRowUi fila)
            AutomationProperties.SetName(args.ItemContainer, fila.Name);
    }

    private static string NombreTipo(Tier tipo) => tipo switch
    {
        Tier.Platinum => "Platino",
        Tier.Gold => "Oro",
        Tier.Silver => "Plata",
        Tier.Bronze => "Bronce",
        _ => throw new ArgumentOutOfRangeException(nameof(tipo)),
    };

    private static string Unir(params string?[] datos) =>
        string.Join(" · ", datos.Where(dato => !string.IsNullOrWhiteSpace(dato)));

    private static Visibility Mostrar(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;

    private static void MostrarTexto(TextBlock bloque, string? texto)
    {
        bloque.Text = texto ?? "";
        bloque.Visibility = Mostrar(!string.IsNullOrWhiteSpace(texto));
    }

    public static string? Icono(string? url, bool oculto) => oculto ? null : url;

    public static Visibility MostrarIcono(bool oculto) => Mostrar(!oculto);
    public static Visibility MostrarCandado(bool oculto) => Mostrar(oculto);

    public static string TextoVisible(string texto, bool oculto) =>
        oculto ? "Contenido oculto para evitar spoilers." : texto;

    public static string EtiquetasLogro(Tier? tipo, string? puntos, bool hardcore, string rareza, bool oculto) =>
        oculto ? "" : Unir(tipo is { } nivel ? NombreTipo(nivel) : null, puntos, hardcore ? "Hardcore" : null,
            rareza == "—" ? null : rareza);

    public static Visibility MostrarEtiquetas(Tier? tipo, string? puntos, bool hardcore, string rareza, bool oculto) =>
        Mostrar(EtiquetasLogro(tipo, puntos, hardcore, rareza, oculto).Length > 0);

    public static Visibility MostrarTrofeo(Tier? tipo, bool oculto) => Mostrar(!oculto && tipo.HasValue);
    public static ImageSource? IconoTrofeo(Tier? tipo, bool oculto) =>
        !oculto && tipo is { } trofeo ? PlatformAssets.Trophy(trofeo) : null;

    public static double OpacidadIcono(bool ganado) => ganado ? 1 : 0.32;
    public static Visibility MostrarCandadoPendiente(bool ganado, bool oculto) => Mostrar(!ganado && !oculto);
    public static Visibility MostrarGanado(bool ganado) => Mostrar(ganado);
    public static Visibility MostrarPendiente(bool ganado) => Mostrar(!ganado);
    public static string EstadoLogro(bool ganado, string? fecha) => ganado ? Unir("Desbloqueado", fecha) : "";
    public static Visibility MostrarRevelar(bool oculto, bool ganado) => Mostrar(oculto && !ganado);
    public static string TextoRevelar(bool oculto) => oculto ? "Revelar logro" : "Ocultar logro";

    public static string PreviewMetadata(Tier? tipo, string? puntos, string rareza, string? fecha, bool oculto) =>
        Unir(EtiquetasLogro(tipo, puntos, false, rareza, oculto), fecha);

    public static Visibility ShowPreviewMetadata(Tier? tipo, string? puntos, string rareza, string? fecha, bool oculto) =>
        Mostrar(PreviewMetadata(tipo, puntos, rareza, fecha, oculto).Length > 0);
}
