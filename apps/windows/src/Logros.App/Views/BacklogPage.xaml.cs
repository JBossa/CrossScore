using System.Collections.ObjectModel;
using System.Collections.Specialized;
using System.Text.Json;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Logros.Presentation.Navigation;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Microsoft.UI.Xaml.Navigation;
using Windows.System;

namespace Logros.App.Views;

public sealed partial class BacklogPage : Page, IDisposable
{
    private static readonly TimeSpan DemoraBúsqueda = TimeSpan.FromMilliseconds(400);
    private static readonly Dictionary<Platform, BitmapImage> IconosDePlataforma = [];

    private readonly CancellationTokenSource _vida = new();
    private readonly SearchDebouncer _debouncer = new(DemoraBúsqueda);
    private readonly ObservableCollection<BacklogEntry> _guardados = [];
    private CancellationTokenSource? _búsqueda;
    private PageVisit? _visita;
    private ContentDialog? _diálogo;
    private bool _sincronizandoLista;
    private bool _ignorandoCambioTexto;
    private string? _últimaConsulta;

    public BacklogPage()
    {
        InitializeComponent();
        Guardados.ItemsSource = _guardados;
        _guardados.CollectionChanged += AlReordenarGuardados;
    }

    public static ImageSource? IconoPlataforma(Platform? plataforma)
    {
        if (plataforma is not { } elegida)
            return null;
        if (!IconosDePlataforma.TryGetValue(elegida, out var imagen))
        {
            imagen = new BitmapImage(PlatformAssets.Logo(elegida));
            IconosDePlataforma[elegida] = imagen;
        }
        return imagen;
    }

    public static Visibility MostrarPlataforma(Platform? plataforma) => Mostrar(plataforma is not null);

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        var visita = (PageVisit)e.Parameter;
        _visita = visita;
        if (!visita.Services.Igdb.IsConfigured)
        {
            ConectarIgdb.Visibility = Visibility.Visible;
            EstadoCatálogo.Text = "Conecta IGDB en Ajustes para buscar fuera de tu biblioteca.";
        }
        _ = CargarListaAsync(visita);
        if (visita.Destination is Dest.Backlog { InitialQuery: { } consulta })
        {
            Pestañas.SelectedIndex = 1;
            _ignorandoCambioTexto = true;
            Consulta.Text = consulta;
            _ignorandoCambioTexto = false;
            if (!string.IsNullOrWhiteSpace(consulta))
                _ = BuscarAsync(forzar: true);
        }
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => Dispose();

    public void Dispose()
    {
        if (_visita is null)
            return;

        _visita = null;
        _guardados.CollectionChanged -= AlReordenarGuardados;
        _debouncer.Dispose();
        _búsqueda?.Cancel();
        _vida.Cancel();
        _vida.Dispose();
        _diálogo?.Hide();
    }

    private async Task CargarListaAsync(PageVisit visita)
    {
        try
        {
            var lista = await visita.Services.Backlog.LoadAsync();
            if (_visita != visita)
                return;

            _sincronizandoLista = true;
            try
            {
                _guardados.Clear();
                foreach (var entry in lista)
                    _guardados.Add(entry);
            }
            finally
            {
                _sincronizandoLista = false;
            }
            ListaVacía.Visibility = Mostrar(_guardados.Count == 0);
            EstadoLista.Visibility = Visibility.Collapsed;
        }
        catch (Exception error) when (error is CoreException or JsonException)
        {
            if (_visita != visita)
                return;

            Log.Error("backlog", "No se pudo leer la lista.", error);
            EstadoLista.Text = "No se pudo abrir la lista de juegos.";
            EstadoLista.Visibility = Visibility.Visible;
        }
    }

    private void AlReordenarGuardados(object? sender, NotifyCollectionChangedEventArgs args)
    {
        if (_sincronizandoLista || _visita is not { } visita)
            return;

        if (args.Action is NotifyCollectionChangedAction.Add or NotifyCollectionChangedAction.Move
            or NotifyCollectionChangedAction.Replace)
        {
            var orden = _guardados.Select(entry => entry.Game.Id).ToArray();
            _ = GuardarOrdenAsync(visita, orden);
        }
    }

    private async Task GuardarOrdenAsync(PageVisit visita, long[] orden)
    {
        try
        {
            await visita.Services.Backlog.ReorderAsync(orden);
            if (_visita == visita)
                EstadoLista.Visibility = Visibility.Collapsed;
        }
        catch (Exception error) when (error is CoreException or JsonException)
        {
            if (_visita != visita)
                return;

            Log.Error("backlog", "No se pudo guardar el orden del backlog.", error);
            EstadoLista.Text = "No se pudo guardar el nuevo orden de la lista.";
            EstadoLista.Visibility = Visibility.Visible;
        }
    }

    private void AlIrABúsqueda(object sender, RoutedEventArgs args)
    {
        Pestañas.SelectedIndex = 1;
        Consulta.Focus(FocusState.Programmatic);
    }

    private void AlConfigurarIgdb(object sender, RoutedEventArgs args) =>
        _visita?.Navigator.Push(new Dest.Settings());

    private async void AlCambiarConsulta(object sender, TextChangedEventArgs args)
    {
        if (_ignorandoCambioTexto || _visita is not { } visita)
            return;

        if (!visita.Services.Igdb.IsConfigured)
            return;

        var título = Consulta.Text.Trim();
        if (título.Length == 0)
        {
            _debouncer.Cancel();
            _búsqueda?.Cancel();
            _últimaConsulta = null;
            Resultados.ItemsSource = null;
            EstadoCatálogo.Text = "Escribe el título de un juego.";
            return;
        }

        if (string.Equals(título, _últimaConsulta, StringComparison.Ordinal))
        {
            _debouncer.Cancel();
            return;
        }

        if (!await _debouncer.WaitAsync(_vida.Token))
            return;

        if (_visita == visita)
            await BuscarAsync(forzar: false);
    }

    private async void AlBuscar(object sender, RoutedEventArgs args) => await BuscarAsync(forzar: true);

    private async void AlPulsarEnter(object sender, KeyRoutedEventArgs args)
    {
        if (args.Key != VirtualKey.Enter)
            return;
        args.Handled = true;
        await BuscarAsync(forzar: true);
    }

    private async Task BuscarAsync(bool forzar)
    {
        if (_visita is not { } visita)
            return;

        _debouncer.Cancel();
        var título = Consulta.Text.Trim();
        if (!visita.Services.Igdb.IsConfigured || título.Length == 0)
        {
            _búsqueda?.Cancel();
            _últimaConsulta = null;
            Resultados.ItemsSource = null;
            EstadoCatálogo.Text = visita.Services.Igdb.IsConfigured
                ? "Escribe el título de un juego." : "Conecta IGDB en Ajustes para buscar fuera de tu biblioteca.";
            return;
        }

        if (!forzar && string.Equals(título, _últimaConsulta, StringComparison.Ordinal))
            return;

        _búsqueda?.Cancel();
        _últimaConsulta = título;
        EstadoCatálogo.Text = "Buscando…";
        using var búsqueda = CancellationTokenSource.CreateLinkedTokenSource(_vida.Token);
        _búsqueda = búsqueda;
        try
        {
            var resultados = await visita.Services.Igdb.SearchBacklogAsync(título, búsqueda.Token);
            if (búsqueda.IsCancellationRequested || _visita != visita)
                return;

            Resultados.ItemsSource = resultados;
            EstadoCatálogo.Text = resultados.Count == 0
                ? $"No se encontraron resultados para «{título}»." : $"Resultados para «{título}»";
        }
        catch (Exception error) when (error is HttpRequestException or JsonException or IOException
            or OperationCanceledException or InvalidOperationException)
        {
            if (!búsqueda.IsCancellationRequested && _visita == visita)
            {
                _últimaConsulta = null;
                Log.Error("backlog", "Falló la búsqueda en IGDB.", error);
                EstadoCatálogo.Text = "No se pudo completar la búsqueda. Puedes intentarlo de nuevo.";
            }
        }
        finally
        {
            if (_búsqueda == búsqueda)
                _búsqueda = null;
        }
    }

    private async void AlAbrirGuardado(object sender, ItemClickEventArgs args)
    {
        if (args.ClickedItem is BacklogEntry entry)
            await AbrirFlujoAsync(entry.Game, abrirInfoPrimero: false);
    }

    private async void AlAbrirResultado(object sender, ItemClickEventArgs args)
    {
        if (args.ClickedItem is BacklogTitle title)
            await AbrirFlujoAsync(title, abrirInfoPrimero: false);
    }

    private async void AlVerInfo(object sender, RoutedEventArgs args)
    {
        if (sender is Button { Tag: BacklogTitle title })
            await AbrirFlujoAsync(title, abrirInfoPrimero: true);
    }

    private async void AlQuitarGuardado(object sender, RoutedEventArgs args)
    {
        if (sender is not Button { Tag: BacklogTitle title } || _visita is not { } visita)
            return;

        try
        {
            await visita.Services.Backlog.RemoveAsync(title.Id);
            if (_visita != visita)
                return;

            var índice = -1;
            for (var i = 0; i < _guardados.Count; i++)
            {
                if (_guardados[i].Game.Id == title.Id)
                {
                    índice = i;
                    break;
                }
            }
            if (índice >= 0)
            {
                _sincronizandoLista = true;
                try { _guardados.RemoveAt(índice); }
                finally { _sincronizandoLista = false; }
            }
            ListaVacía.Visibility = Mostrar(_guardados.Count == 0);
            EstadoLista.Visibility = Visibility.Collapsed;
        }
        catch (Exception error) when (error is CoreException or JsonException)
        {
            if (_visita != visita)
                return;

            Log.Error("backlog", "No se pudo quitar el juego del backlog.", error);
            EstadoLista.Text = "No se pudo quitar el juego de la lista.";
            EstadoLista.Visibility = Visibility.Visible;
        }
    }

    private async Task AbrirFlujoAsync(BacklogTitle title, bool abrirInfoPrimero)
    {
        if (_visita is not { } visita || _diálogo is not null)
            return;

        var mostrarInfo = abrirInfoPrimero;
        while (_visita == visita)
        {
            var existente = _guardados.FirstOrDefault(entry => entry.Game.Id == title.Id);
            if (mostrarInfo)
            {
                var info = new BacklogGameInfoDialog(visita.Services.Igdb, visita.Services.Catalog.Descriptions,
                    visita.Services.Guides, title, existente is not null)
                {
                    XamlRoot = XamlRoot,
                    RequestedTheme = ActualTheme,
                };
                _diálogo = info;
                try { await info.ShowAsync(); }
                finally { _diálogo = null; }

                if (info.OpenEditor && _visita == visita)
                {
                    mostrarInfo = false;
                    continue;
                }
                break;
            }
            else
            {
                var editor = new BacklogEditorDialog(visita.Services.Backlog, visita.Services.SteamCatalog,
                    visita.Services.Guides, title, existente)
                {
                    XamlRoot = XamlRoot,
                    RequestedTheme = ActualTheme,
                };
                _diálogo = editor;
                try { await editor.ShowAsync(); }
                finally { _diálogo = null; }

                if (editor.OpenInfo && _visita == visita)
                {
                    mostrarInfo = true;
                    continue;
                }
                if (editor.Changed && _visita == visita)
                {
                    await CargarListaAsync(visita);
                    if (_visita == visita)
                        Pestañas.SelectedIndex = 0;
                }
                break;
            }
        }
    }

    private static Visibility Mostrar(bool value) => value ? Visibility.Visible : Visibility.Collapsed;
}
