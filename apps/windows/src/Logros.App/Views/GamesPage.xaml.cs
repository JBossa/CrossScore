// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameListScreen.kt.
using System.Collections.ObjectModel;
using System.ComponentModel;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Logros.Presentation.Navigation;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;

namespace Logros.App.Views;

public sealed partial class GamesPage : Page, IDisposable
{
    private readonly ObservableCollection<GameRowUi> _filas = [];
    private PageVisit? _visita;
    private GameListViewModel? _modelo;
    private GameKey? _porRestaurar;
    private bool _actualizandoControles;
    private Platform? PlataformaDelPerfil => (_visita?.Destination as Dest.PlatformGames)?.Platform;

    public GamesPage()
    {
        InitializeComponent();
        Filtros.ItemsSource = new[] { "Todos", "En progreso", "Completados", "Sin empezar" };
        Orden.ItemsSource = new[] { "Reciente", "% completado", "Alfabético" };
        Lista.ItemsSource = _filas;
    }

    internal GameListQuery? Consulta => _modelo?.Query;
    internal GameKey? Selección => (Lista.SelectedItem as GameRowUi)?.Key ?? _porRestaurar;

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        var visita = (PageVisit)e.Parameter;
        _visita = visita;
        _porRestaurar = visita.SelectedGame;
        var modelo = visita.Services.CreateGameList();
        _modelo = modelo;
        if (PlataformaDelPerfil is { } perfil)
        {
            Título.Text = $"Juegos de {Labels.PlatformLabel(perfil)}";
            PlatformTint.SetPlatform(Título, perfil);
            modelo.SetPlatform(perfil);
            Plataformas.Visibility = Visibility.Collapsed;
            ControlesDeLista.ColumnDefinitions.RemoveAt(2);
            Grid.SetColumn(Filtros, 0);
            Grid.SetColumn(Orden, 1);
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
            Orden.SelectedIndex = (int)consulta.Sort;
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
        GameListLogic.ReconcileRows(_filas, modelo.Rows);
        Cargando.IsActive = false;
        Cargando.Visibility = Visibility.Collapsed;
        Cantidad.Text = _filas.Count == 1 ? "1 juego" : $"{Format.FormatThousands(_filas.Count)} juegos";
        Vacío.Visibility = _filas.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        Vacío.Text = (PlataformaDelPerfil, modelo.Query) switch
        {
            (not null, { Filter: GameFilter.All }) => "Aún no hay juegos sincronizados en esta plataforma.",
            (null, { Platform: null, Filter: GameFilter.All }) => "Aún no hay juegos. Vincula una cuenta en Ajustes.",
            _ => "Ningún juego coincide con este filtro.",
        };

        if (clave is not null && _filas.FirstOrDefault(fila => fila.Key == clave) is { } seleccionada)
        {
            if (!ReferenceEquals(Lista.SelectedItem, seleccionada))
                Lista.SelectedItem = seleccionada;
            if (_porRestaurar is not null)
            {
                _porRestaurar = null;
                DispatcherQueue.TryEnqueue(() =>
                {
                    if (_modelo == modelo && Lista.SelectedItem is GameRowUi actual && actual.Key == seleccionada.Key)
                        Lista.ScrollIntoView(actual);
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
        if (!_actualizandoControles && Orden.SelectedIndex >= 0)
        {
            _porRestaurar = null;
            _modelo?.SetSort((GameSort)Orden.SelectedIndex);
            IrAlInicio();
        }
    }

    // La lista conserva el desplazamiento en las recargas (KeepScrollOffset); al cambiar la consulta
    // el orden es otro, así que se vuelve arriba, como antes. Prioridad baja: tras aplicar las filas nuevas.
    private void IrAlInicio() =>
        DispatcherQueue.TryEnqueue(Microsoft.UI.Dispatching.DispatcherQueuePriority.Low, () =>
        {
            if (_filas.Count > 0)
                Lista.ScrollIntoView(_filas[0]);
        });

    private void AlAbrirJuego(object sender, ItemClickEventArgs args)
    {
        if (args.ClickedItem is GameRowUi juego)
        {
            Lista.SelectedItem = juego;
            _visita?.Navigator.Push(new Dest.GameDetail(juego.Key));
        }
    }

    private void AlPrepararFila(ListViewBase sender, ContainerContentChangingEventArgs args)
    {
        if (!args.InRecycleQueue && args.Item is GameRowUi juego)
            AutomationProperties.SetName(args.ItemContainer, juego.Title);
    }

    public static string EtiquetasAdicionales(string? puntos, string? completado, string? dlc) =>
        string.Join(" · ", new[] { puntos, completado, dlc }.OfType<string>());

    public static Visibility MostrarEtiquetas(string? puntos, string? completado, string? dlc) =>
        puntos is null && completado is null && dlc is null ? Visibility.Collapsed : Visibility.Visible;

    public static double ValorProgreso(double? porcentaje) => porcentaje ?? 0;

    public static Visibility MostrarProgreso(double? porcentaje) =>
        porcentaje.HasValue ? Visibility.Visible : Visibility.Collapsed;
}
