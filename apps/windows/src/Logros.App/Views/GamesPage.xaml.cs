// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/games/GameListScreen.kt.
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

namespace Logros.App.Views;

public sealed partial class GamesPage : Page, IDisposable
{
    private PageVisit? _visita;
    private GameListViewModel? _modelo;
    private GameKey? _porRestaurar;
    private bool _actualizandoControles;

    public GamesPage()
    {
        InitializeComponent();
        Filtros.ItemsSource = new[] { "Todos", "En progreso", "Completados", "Sin empezar" };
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
        if (visita.GameQuery is { } consulta)
        {
            if (consulta.Platform is { } plataforma && visita.Services.Shell.Linked.Contains(plataforma))
                modelo.SetPlatform(plataforma);
            modelo.SetFilter(consulta.Filter);
            while (modelo.Query.Sort != consulta.Sort)
                modelo.CycleSort();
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
                Plataformas.Items.Add(new SelectorBarItem
                {
                    Text = plataforma switch
                    {
                        null => "Todas",
                        Platform.Psn => "PS",
                        { } valor => Labels.PlatformLabel(valor),
                    },
                    Tag = plataforma,
                });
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
            Plataformas.SelectedItem = Plataformas.Items.FirstOrDefault(item => (Platform?)item.Tag == consulta.Platform);
            Filtros.SelectedIndex = (int)consulta.Filter;
            Orden.Content = consulta.Sort switch
            {
                GameSort.Recent => "Orden: Reciente",
                GameSort.Percent => "Orden: % completado",
                _ => "Orden: Alfabético",
            };
        }
        finally
        {
            _actualizandoControles = false;
        }
    }

    private void ActualizarFilas()
    {
        var modelo = _modelo!;
        var filas = modelo.Rows;
        var clave = Selección;
        // Cada recarga publica filas nuevas aunque nada cambie; reasignar ItemsSource devolvería el scroll arriba.
        if (Lista.ItemsSource is IReadOnlyList<GameRowUi> mostradas && GameListLogic.SameRows(mostradas, filas))
            filas = mostradas;
        else
            Lista.ItemsSource = filas;
        Cantidad.Text = filas.Count == 1 ? "1 juego" : $"{Format.FormatThousands(filas.Count)} juegos";
        Vacío.Visibility = filas.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
        Vacío.Text = modelo.Query is { Platform: null, Filter: GameFilter.All }
            ? "Aún no hay juegos. Vincula una cuenta en Ajustes."
            : "Ningún juego coincide con este filtro.";

        if (clave is not null && filas.FirstOrDefault(fila => fila.Key == clave) is { } seleccionada)
        {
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

    private void AlCambiarPlataforma(SelectorBar sender, SelectorBarSelectionChangedEventArgs args)
    {
        if (!_actualizandoControles && sender.SelectedItem is { } item)
        {
            _porRestaurar = null;
            _modelo?.SetPlatform((Platform?)item.Tag);
        }
    }

    private void AlCambiarFiltro(object sender, SelectionChangedEventArgs args)
    {
        if (!_actualizandoControles && Filtros.SelectedIndex >= 0)
        {
            _porRestaurar = null;
            _modelo?.SetFilter((GameFilter)Filtros.SelectedIndex);
        }
    }

    private void AlCambiarOrden(object sender, RoutedEventArgs args) => _modelo?.CycleSort();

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
