// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameDetailScreen.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/parts/.
using System.Collections.ObjectModel;
using System.ComponentModel;
using Logros.App.Navigation;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Logros.Presentation.Navigation;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;
using static System.FormattableString;

namespace Logros.App.Views;

public sealed partial class GameDetailPage : Page, IDisposable
{
    private GameDetailViewModel? _modelo;
    private IReadOnlyList<DetailTab> _pestañas = [];
    private ObservableCollection<AchievementRowUi> _filas = [];
    private bool _actualizandoPestañas;
    private bool _métricasAbiertas;

    public GameDetailPage() => InitializeComponent();

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        var visita = (PageVisit)e.Parameter;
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
        modelo.PropertyChanged -= CambióElModelo;
        modelo.Dispose();
        if (_métricasAbiertas)
            Métricas.Hide();
    }

    private void CambióElModelo(object? sender, PropertyChangedEventArgs args)
    {
        if (args.PropertyName == nameof(GameDetailViewModel.State))
            Actualizar();
    }

    private void Actualizar()
    {
        var estado = _modelo?.State;
        Ficha.Visibility = Mostrar(estado is not null);
        if (estado is null)
            return;

        var cabecera = estado.Header;
        Título.Text = cabecera.Title;
        Plataforma.Text = Unir(Labels.PlatformLabel(cabecera.Platform), cabecera.Subtitle);
        MostrarTexto(Progreso, Unir(cabecera.Base.Total > 0 ? Invariant($"{cabecera.Base.Earned}/{cabecera.TotalText}") : null,
            cabecera.PointsText,
            Unir(cabecera.EarnedByTier.Select(tipo => Invariant($"{NombreTipo(tipo.Tier)}: {tipo.Count}")).ToArray()),
            cabecera.Rank?.ToString()));
        Porcentaje.Percent = cabecera.Percent ?? double.NaN;
        Porcentaje.Visibility = Mostrar(cabecera.Percent.HasValue);
        MostrarTexto(Completado, cabecera.CompletionText);
        MostrarTexto(Fechas, cabecera.DatesText);
        Portada.Url = cabecera.CoverUrl;
        Arte.Url = cabecera.HeroUrl;
        Arte.Visibility = Mostrar(!string.IsNullOrEmpty(cabecera.HeroUrl));

        ActualizarPestañas(estado);
        Orden.Visibility = OcultarGanados.Visibility = Mostrar(estado.HasDetail);
        Orden.Content = estado.Sort switch
        {
            AchievementSort.Date => "Orden: Fecha",
            AchievementSort.Rarity => "Orden: Rareza",
            _ => "Orden: Tipo",
        };
        OcultarGanados.IsChecked = estado.HideEarned;
        Ocultos.Visibility = Mostrar(estado.HasDetail && estado.UnearnedHiddenKeys.Count > 0);
        Ocultos.Content = estado.AllHiddenRevealed ? "Ocultar spoilers" : "Revelar ocultos";
        ActualizarFilas(estado.Rows);
        Logros.Visibility = Mostrar(estado.Rows.Count > 0);
        Vacío.Visibility = Mostrar(estado.Rows.Count == 0);
        Vacío.Text = estado.HasDetail ? "No quedan logros por ganar." : "Aún no hay logros sincronizados para este juego.";

        if (_métricasAbiertas)
            ActualizarMétricas(estado);
    }

    private void ActualizarPestañas(DetailUi estado)
    {
        _actualizandoPestañas = true;
        try
        {
            if (!_pestañas.SequenceEqual(estado.Tabs))
            {
                _pestañas = estado.Tabs;
                Pestañas.Items.Clear();
                foreach (var pestaña in estado.Tabs)
                {
                    Pestañas.Items.Add(new SelectorBarItem
                    {
                        Text = Invariant($"{pestaña.Title} {pestaña.Progress.Earned}/{pestaña.Progress.Total}"),
                    });
                }
            }

            DesplazamientoPestañas.Visibility = Mostrar(estado.Tabs.Count > 0);
            Pestañas.SelectedItem = estado.Tabs.Count > 0 ? Pestañas.Items[estado.SelectedTab] : null;
        }
        finally
        {
            _actualizandoPestañas = false;
        }
    }

    private void ActualizarFilas(IReadOnlyList<AchievementRowUi> filas)
    {
        if (!_filas.Select(fila => fila.Key).SequenceEqual(filas.Select(fila => fila.Key)) || Logros.ItemsSource is null)
        {
            _filas = new ObservableCollection<AchievementRowUi>(filas);
            Logros.ItemsSource = _filas;
            return;
        }

        for (var i = 0; i < filas.Count; i++)
        {
            if (_filas[i] != filas[i])
                _filas[i] = filas[i];
        }
    }

    private void ActualizarMétricas(DetailUi estado)
    {
        var datos = estado.Metrics;
        var cabecera = estado.Header;
        DatosMétricas.ItemsSource = new[]
        {
            Dato("Primer logro", cabecera.FirstUnlockText),
            Dato(cabecera.Milestone?.Label ?? "", cabecera.Milestone?.DateText),
            Dato("Ritmo medio", datos.PaceText),
            Dato("Periodo activo", datos.ActiveSpanText),
        }.OfType<string>().ToArray();

        var conFechas = estado.Chart.Count > 0;
        Ejes.Text = datos.UndatedUnlocks > 0
            ? Invariant($"Eje Y: logros · Eje X: fecha ({datos.UndatedUnlocks} sin fecha)")
            : "Eje Y: logros · Eje X: fecha";
        Gráfico.SetPoints(estado.Chart, datos.ChartMaxY > 1 ? datos.ChartMaxY : datos.TotalAchievements);
        Ejes.Visibility = Gráfico.Visibility = EjeFechas.Visibility = Mostrar(conFechas);
        SinFechas.Visibility = Mostrar(!conFechas);
        FechaInicial.Text = datos.ChartStartLabel ?? "";
        FechaCentral.Text = datos.ChartMidLabel ?? "";
        FechaFinal.Text = datos.ChartEndLabel ?? "";
        Raro.Visibility = Mostrar(estado.RarestEarned is not null);
        LogroRaro.Text = estado.RarestEarned is { } raro ? Unir(raro.Name, raro.RarityText) : "";

        FilasRareza.Children.Clear();
        foreach (var rareza in datos.RarityBreakdown)
            AgregarDesglose(FilasRareza, Format.RarityName(rareza.Rarity), rareza.Earned, rareza.Total);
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
            AgregarDesglose(FilasCategoría, NombreTipo(tipo.Tier), tipo.Earned, tipo.Total);
        Categorías.Visibility = Mostrar(FilasCategoría.Children.Count > 0);
    }

    private static void AgregarDesglose(StackPanel panel, string etiqueta, int ganados, int total)
    {
        panel.Children.Add(new TextBlock { Text = Invariant($"{etiqueta} · {ganados}/{total}") });
        panel.Children.Add(new ProgressBar { Value = ganados, Maximum = Math.Max(1, total) });
    }

    private async void AlAbrirMétricas(object sender, RoutedEventArgs args)
    {
        if (_métricasAbiertas || _modelo?.State is not { } estado)
            return;

        ActualizarMétricas(estado);
        _métricasAbiertas = true;
        try
        {
            Métricas.XamlRoot = XamlRoot;
            await Métricas.ShowAsync();
        }
        finally
        {
            _métricasAbiertas = false;
        }
    }

    private void AlCambiarPestaña(SelectorBar sender, SelectorBarSelectionChangedEventArgs args)
    {
        if (!_actualizandoPestañas && sender.SelectedItem is { } item)
            _modelo?.SelectTab(sender.Items.IndexOf(item));
    }

    private void AlCambiarOrden(object sender, RoutedEventArgs args) => _modelo?.CycleSort();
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

    private static string? Dato(string etiqueta, string? valor) => valor is null ? null : $"{etiqueta} · {valor}";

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

    public static Visibility MostrarRevelar(bool oculto, bool ganado) => Mostrar(oculto && !ganado);
    public static string TextoRevelar(bool oculto) => oculto ? "Revelar logro" : "Ocultar logro";
}
