// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameListScreen.kt.
using System.Collections.ObjectModel;
using System.ComponentModel;
using System.Numerics;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Logros.Presentation.Navigation;
using Logros.Presentation.Shell;
using Microsoft.UI.Composition;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Hosting;
using Microsoft.UI.Xaml.Navigation;
using Windows.UI.ViewManagement;

namespace Logros.App.Views;

public sealed partial class GamesPage : Page, IDisposable
{
    private readonly ObservableCollection<GameRowUi> _filas = [];
    private PageVisit? _visita;
    private GameListViewModel? _modelo;
    private GameKey? _porRestaurar;
    private bool _actualizandoControles;
    private bool _vitrinaMostrada;
    private long _balancearHasta;
    private int _columnasVitrina = 1;
    private Platform? PlataformaDelPerfil => (_visita?.Destination as Dest.PlatformGames)?.Platform;
    private bool EsHallOfFame => _visita?.Destination is Dest.HallOfFame;
    private ListViewBase ListaActiva => EsHallOfFame ? Vitrina : Lista;

    public GamesPage()
    {
        InitializeComponent();
        Filtros.ItemsSource = new[] { "Todos", "En progreso", "Completados", "Sin empezar" };
    }

    internal GameListQuery? Consulta => _modelo?.Query;
    internal GameKey? Selección => (ListaActiva.SelectedItem as GameRowUi)?.Key ?? _porRestaurar;

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        var visita = (PageVisit)e.Parameter;
        _visita = visita;
        _porRestaurar = visita.SelectedGame;
        ListaActiva.ItemsSource = _filas;
        var modelo = visita.Services.CreateGameList(EsHallOfFame);
        _modelo = modelo;
        foreach (var orden in Enum.GetValues<GameSort>())
        {
            if (EsHallOfFame && orden is GameSort.Percent or GameSort.GlobalPending)
                continue;
            Orden.Items.Add(new ComboBoxItem { Content = EtiquetaOrden(orden), Tag = orden });
        }
        if (PlataformaDelPerfil is { } perfil)
        {
            Título.Text = $"Juegos de {Labels.PlatformLabel(perfil)}";
            PlatformTint.SetPlatform(Título, perfil);
            modelo.SetPlatform(perfil);
            GrupoPlataformas.Visibility = Visibility.Collapsed;
            ControlesDeLista.ColumnDefinitions.RemoveAt(2);
            Grid.SetColumn(GrupoFiltros, 0);
            Grid.SetColumn(GrupoOrden, 1);
        }
        else if (EsHallOfFame)
        {
            Título.Text = Labels.SectionLabel(Section.HallOfFame);
            Lista.Visibility = Visibility.Collapsed;
            Vitrina.Visibility = Visibility.Visible;
            GrupoFiltros.Visibility = Visibility.Collapsed;
            ControlesDeLista.ColumnDefinitions.RemoveAt(2);
            Grid.SetColumn(GrupoOrden, 1);
        }
        if (visita.GameQuery is { } consulta)
        {
            if (PlataformaDelPerfil is null && consulta.Platform is { } plataforma && visita.Services.Shell.Linked.Contains(plataforma))
                modelo.SetPlatform(plataforma);
            modelo.SetFilter(consulta.Filter);
            modelo.SetSort(consulta.Sort);
        }

        modelo.PropertyChanged += CambióElModelo;
        ActualizarPlataformas();
        if (modelo.IsLoaded)
            ActualizarFilas();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => Dispose();

    public void Dispose()
    {
        if (_modelo is not { } modelo)
            return;

        _visita = null;
        _modelo = null;
        modelo.PropertyChanged -= CambióElModelo;
        modelo.Dispose();
    }

    private void CambióElModelo(object? sender, PropertyChangedEventArgs args)
    {
        switch (args.PropertyName)
        {
            case nameof(GameListViewModel.PlatformChips):
                if (PlataformaDelPerfil.HasValue)
                    break;
                if (!_modelo!.PlatformChips.Contains(_modelo.Query.Platform))
                    _modelo.SetPlatform(null);
                ActualizarPlataformas();
                break;
            case nameof(GameListViewModel.Query):
                ActualizarConsulta();
                break;
            case nameof(GameListViewModel.Rows):
                ActualizarFilas();
                break;
        }
    }

    private void ActualizarPlataformas()
    {
        _actualizandoControles = true;
        try
        {
            Plataformas.Items.Clear();
            foreach (var plataforma in _modelo!.PlatformChips)
            {
                    var opción = new ComboBoxItem
                {
                    Content = plataforma is { } valor ? Labels.PlatformLabel(valor) : "Todas",
                    Tag = plataforma,
                    };
                    if (plataforma.HasValue)
                        PlatformTint.SetPlatform(opción, plataforma.Value);
                    Plataformas.Items.Add(opción);
            }
        }
        finally
        {
            _actualizandoControles = false;
        }

        ActualizarConsulta();
    }

    private void ActualizarConsulta()
    {
        var consulta = _modelo!.Query;
        _actualizandoControles = true;
        try
        {
            Plataformas.SelectedItem = Plataformas.Items.OfType<ComboBoxItem>()
                .FirstOrDefault(item => (Platform?)item.Tag == consulta.Platform);
            Filtros.SelectedIndex = (int)consulta.Filter;
            Orden.SelectedItem = Orden.Items.OfType<ComboBoxItem>()
                .FirstOrDefault(item => item.Tag is GameSort orden && orden == consulta.Sort);
        }
        finally
        {
            _actualizandoControles = false;
        }
    }

    private void ActualizarFilas()
    {
        var modelo = _modelo!;
        var clave = Selección;
        var lista = ListaActiva;
        GameListLogic.ReconcileRows(_filas, modelo.Rows);
        Cargando.IsActive = false;
        Cargando.Visibility = Visibility.Collapsed;
        Cantidad.Text = _filas.Count == 1 ? "1 juego" : $"{Format.FormatThousands(_filas.Count)} juegos";
        Vacío.Visibility = _filas.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        Vacío.Text = (PlataformaDelPerfil, modelo.Query) switch
        {
            (_, { HallOfFame: true, Platform: null }) => "Aún no hay juegos con todos sus logros desbloqueados.",
            (_, { HallOfFame: true }) => "Aún no hay juegos al 100% en esta plataforma.",
            (_, { Sort: GameSort.GlobalPending }) => "No hay juegos pendientes con estos filtros.",
            (not null, { Filter: GameFilter.All }) => "Aún no hay juegos sincronizados en esta plataforma.",
            (null, { Platform: null, Filter: GameFilter.All }) => "Aún no hay juegos. Vincula una cuenta en Ajustes.",
            _ => "Ningún juego coincide con este filtro.",
        };

        if (EsHallOfFame && !_vitrinaMostrada && _filas.Count > 0)
        {
            _vitrinaMostrada = true;
            AjustarVitrina();
            // Las obras que se preparen en este rato se cuelgan con su balanceo (AlPrepararFila).
            if (new UISettings().AnimationsEnabled)
                _balancearHasta = Environment.TickCount64 + 1500;
        }

        if (clave is not null && _filas.FirstOrDefault(fila => fila.Key == clave) is { } seleccionada)
        {
            if (!ReferenceEquals(lista.SelectedItem, seleccionada))
                lista.SelectedItem = seleccionada;
            if (_porRestaurar is not null)
            {
                _porRestaurar = null;
                DispatcherQueue.TryEnqueue(() =>
                {
                    if (_modelo == modelo && lista.SelectedItem is GameRowUi actual && actual.Key == seleccionada.Key)
                        lista.ScrollIntoView(actual);
                });
            }
        }
    }

    private void AlCambiarPlataforma(object sender, SelectionChangedEventArgs args)
    {
        if (!_actualizandoControles && Plataformas.SelectedItem is ComboBoxItem item)
        {
            _porRestaurar = null;
            _modelo?.SetPlatform((Platform?)item.Tag);
            IrAlInicio();
        }
    }

    private void AlCambiarFiltro(object sender, SelectionChangedEventArgs args)
    {
        if (!_actualizandoControles && Filtros.SelectedIndex >= 0)
        {
            _porRestaurar = null;
            _modelo?.SetFilter((GameFilter)Filtros.SelectedIndex);
            IrAlInicio();
        }
    }

    private void AlCambiarOrden(object sender, SelectionChangedEventArgs args)
    {
        if (!_actualizandoControles && Orden.SelectedItem is ComboBoxItem { Tag: GameSort orden })
        {
            _porRestaurar = null;
            _modelo?.SetSort(orden);
            IrAlInicio();
        }
    }

    private static string EtiquetaOrden(GameSort orden) => orden switch
    {
        GameSort.Recent => "Reciente",
        GameSort.Percent => "% completado",
        GameSort.Alpha => "Alfabético",
        GameSort.GlobalPending => "% global pendiente",
        _ => throw new ArgumentOutOfRangeException(nameof(orden)),
    };

    // La lista conserva el desplazamiento en las recargas (KeepScrollOffset); al cambiar la consulta
    // el orden es otro, así que se vuelve arriba, como antes. Prioridad baja: tras aplicar las filas nuevas.
    private void IrAlInicio() =>
        DispatcherQueue.TryEnqueue(Microsoft.UI.Dispatching.DispatcherQueuePriority.Low, () =>
        {
            if (_modelo is not null && _filas.Count > 0)
                ListaActiva.ScrollIntoView(_filas[0]);
        });

    private void AlCargarVitrina(object sender, RoutedEventArgs args) => AjustarVitrina();

    private void AlCambiarTamañoVitrina(object sender, SizeChangedEventArgs args) => AjustarVitrina();

    // Cada obra: el relleno del contenedor (6 por lado), el voladizo de las volutas (8), la moldura con su filete (14)
    // y la portada 2:3; encima la crestería (14) y debajo la separación (18) y la placa (54).
    private void AjustarVitrina()
    {
        const double espacioBarraVertical = 14;
        const double rellenoDelContenedor = 12;
        const double voladizo = 16;
        const double moldura = 28;
        const double encimaYDebajo = 14 + 18 + 54;
        var anchoDisponible = Vitrina.ActualWidth - Vitrina.Padding.Left - Vitrina.Padding.Right - espacioBarraVertical;
        if (anchoDisponible <= rellenoDelContenedor + voladizo + moldura || Vitrina.ItemsPanelRoot is not ItemsWrapGrid panel)
            return;

        _columnasVitrina = Math.Clamp((int)(anchoDisponible / 184), 1, 7);
        var ancho = Math.Floor(anchoDisponible / _columnasVitrina);
        var portada = ancho - rellenoDelContenedor - voladizo - moldura;
        panel.ItemWidth = ancho;
        panel.ItemHeight = Math.Ceiling(portada * 1.5 + moldura + encimaYDebajo + rellenoDelContenedor);
    }

    /// <summary>
    /// Cuelga una obra de la Vitrina: aparece y se balancea sobre su clavo (arriba al centro) hasta quedarse quieta,
    /// una tras otra por columnas y filas. En el compositor, sin cargar la interfaz.
    /// </summary>
    private void Balancear(SelectorItem contenedor, int índice)
    {
        var visual = ElementCompositionPreview.GetElementVisual(contenedor);
        var compositor = visual.Compositor;
        var ancho = Vitrina.ItemsPanelRoot is ItemsWrapGrid panel ? panel.ItemWidth : contenedor.ActualWidth;
        visual.CenterPoint = new Vector3((float)ancho / 2, 0, 0);
        var retraso = TimeSpan.FromMilliseconds(índice % _columnasVitrina * 80 + índice / _columnasVitrina * 170);
        var suave = compositor.CreateCubicBezierEasingFunction(new Vector2(0.45f, 0f), new Vector2(0.55f, 1f));

        var giro = compositor.CreateScalarKeyFrameAnimation();
        foreach (var (momento, grados) in new[] { (0f, -7f), (0.2f, 0f), (0.4f, 4.2f), (0.6f, 0f), (0.8f, -1.4f), (1f, 0f) })
            giro.InsertKeyFrame(momento, grados, suave);
        giro.Duration = TimeSpan.FromMilliseconds(1300);
        giro.DelayTime = retraso;
        giro.DelayBehavior = AnimationDelayBehavior.SetInitialValueBeforeDelay;
        visual.StartAnimation("RotationAngleInDegrees", giro);

        var aparición = compositor.CreateScalarKeyFrameAnimation();
        aparición.InsertKeyFrame(0f, 0f);
        aparición.InsertKeyFrame(1f, 1f);
        aparición.Duration = TimeSpan.FromMilliseconds(400);
        aparición.DelayTime = retraso;
        aparición.DelayBehavior = AnimationDelayBehavior.SetInitialValueBeforeDelay;
        visual.StartAnimation("Opacity", aparición);
    }

    public static string LeyendaDePlaca(Platform plataforma, string logros) => $"{Labels.PlatformLabel(plataforma)} · {logros}";

    private void AlAbrirJuego(object sender, ItemClickEventArgs args)
    {
        if (sender is ListViewBase lista && args.ClickedItem is GameRowUi juego)
        {
            lista.SelectedItem = juego;
            _visita?.Navigator.Push(new Dest.GameDetail(juego.Key));
        }
    }

    private void AlPrepararFila(ListViewBase sender, ContainerContentChangingEventArgs args)
    {
        if (args.InRecycleQueue || args.Item is not GameRowUi juego)
            return;
        AutomationProperties.SetName(args.ItemContainer, juego.IsCompleted ? $"{juego.Title} · Completado" : juego.Title);
        if (sender == Vitrina && args.ItemIndex < 14 && Environment.TickCount64 < _balancearHasta)
            Balancear(args.ItemContainer, args.ItemIndex);
    }

    public static string EtiquetasAdicionales(string? puntos, string? completado, string? horas, string? dlc) =>
        string.Join(" · ", new[] { puntos, completado, horas, dlc }.OfType<string>());

    public static Visibility MostrarEtiquetas(string? puntos, string? completado, string? horas, string? dlc) =>
        puntos is null && completado is null && horas is null && dlc is null ? Visibility.Collapsed : Visibility.Visible;
}
