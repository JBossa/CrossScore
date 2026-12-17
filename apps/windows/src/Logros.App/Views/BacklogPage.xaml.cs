using System.Collections.ObjectModel;
using System.Collections.Specialized;
using System.ComponentModel;
using System.Text.Json;
using Logros.App.Navigation;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Logros.Presentation.Navigation;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Microsoft.UI.Xaml.Navigation;
using Microsoft.UI.Xaml.Shapes;
using Windows.System;
using Windows.UI;
using Windows.UI.ViewManagement;

namespace Logros.App.Views;

public sealed record BacklogFilterComboItem(
    BacklogFilter Filter,
    string Label,
    int Count,
    ImageSource? Icon)
{
    public string CountText => $"({Count})";
    public Visibility ShowIcon => Icon is not null ? Visibility.Visible : Visibility.Collapsed;
    public Visibility ShowUndecidedIcon => Filter is BacklogFilter.Undecided ? Visibility.Visible : Visibility.Collapsed;
}

public sealed class BacklogRowVm : INotifyPropertyChanged
{
    private int _priorityRank;
    private bool _isNextToPlay;
    private bool _canReorder;
    private bool _canMoveUp;
    private bool _canMoveDown;
    private BacklogTrackedGame? _tracked;

    public BacklogRowVm(BacklogRowItem item, bool canReorder)
    {
        Entry = item.Entry;
        _priorityRank = item.PriorityRank;
        _isNextToPlay = item.IsNextToPlay;
        _canReorder = canReorder;
        _canMoveUp = item.CanMoveUp;
        _canMoveDown = item.CanMoveDown;
        _tracked = item.Tracked;
    }

    public event PropertyChangedEventHandler? PropertyChanged;

    public BacklogEntry Entry { get; }
    public BacklogTitle Game => Entry.Game;
    public long Id => Entry.Game.Id;
    public string Name => Entry.Game.Name;
    public string? CoverUrl => Entry.Game.CoverUrl;
    public string YearText => Entry.Game.Year ?? "";
    public Visibility ShowYear => !string.IsNullOrWhiteSpace(Entry.Game.Year) ? Visibility.Visible : Visibility.Collapsed;
    public Platform? AppPlatform => Entry.AppPlatform;
    public ImageSource? PlatformIcon => BacklogPage.IconoPlataforma(Entry.AppPlatform);
    public string PlanText => Entry.PlanText;
    public Visibility ShowAssignedPlatform => Entry.AppPlatform is not null ? Visibility.Visible : Visibility.Collapsed;
    public Visibility ShowUndecidedPlatform => Entry.AppPlatform is null ? Visibility.Visible : Visibility.Collapsed;

    public int PriorityRank => _priorityRank;
    public string RankText => $"#{_priorityRank}";
    public string RankTooltip => _isNextToPlay
        ? "Prioridad #1 · Próximo juego en jugar"
        : $"Prioridad #{_priorityRank} en tu backlog";

    public bool IsNextToPlay => _isNextToPlay;
    public Visibility ShowNextBadge => _isNextToPlay ? Visibility.Visible : Visibility.Collapsed;
    public Visibility ShowNormalRank => !_isNextToPlay ? Visibility.Visible : Visibility.Collapsed;

    public bool CanReorder => _canReorder;
    public Visibility ShowDragHandle => _canReorder ? Visibility.Visible : Visibility.Collapsed;
    public Visibility ShowReorderButtons => _canReorder ? Visibility.Visible : Visibility.Collapsed;
    public bool CanMoveUp => _canMoveUp;
    public bool CanMoveDown => _canMoveDown;
    public Visibility ShowMoveToTop => _canReorder && _priorityRank > 1 ? Visibility.Visible : Visibility.Collapsed;

    public BacklogTrackedGame? Tracked => _tracked;
    public Visibility ShowTracked => _tracked is not null ? Visibility.Visible : Visibility.Collapsed;
    public string TrackedCaption => _tracked?.Caption ?? "";
    public string TrackedGlyph => _tracked?.IsCompleted == true ? "\uE73E" : "\uE7FC";
    public string TrackedAccessibleName => _tracked is { } t
        ? $"Abrir {Name} en tu biblioteca ({t.Caption})"
        : "";

    internal void Actualizar(int priorityRank, bool isNextToPlay, bool canReorder, bool canMoveUp, bool canMoveDown,
        BacklogTrackedGame? tracked)
    {
        if (_priorityRank != priorityRank)
        {
            _priorityRank = priorityRank;
            Notificar(nameof(PriorityRank));
            Notificar(nameof(RankText));
            Notificar(nameof(RankTooltip));
            Notificar(nameof(ShowMoveToTop));
        }

        if (_isNextToPlay != isNextToPlay)
        {
            _isNextToPlay = isNextToPlay;
            Notificar(nameof(IsNextToPlay));
            Notificar(nameof(ShowNextBadge));
            Notificar(nameof(ShowNormalRank));
            Notificar(nameof(RankTooltip));
        }

        if (_canReorder != canReorder)
        {
            _canReorder = canReorder;
            Notificar(nameof(CanReorder));
            Notificar(nameof(ShowDragHandle));
            Notificar(nameof(ShowReorderButtons));
            Notificar(nameof(ShowMoveToTop));
        }

        if (_canMoveUp != canMoveUp)
        {
            _canMoveUp = canMoveUp;
            Notificar(nameof(CanMoveUp));
        }

        if (_canMoveDown != canMoveDown)
        {
            _canMoveDown = canMoveDown;
            Notificar(nameof(CanMoveDown));
        }

        if (!Equals(_tracked, tracked))
        {
            _tracked = tracked;
            Notificar(nameof(Tracked));
            Notificar(nameof(ShowTracked));
            Notificar(nameof(TrackedCaption));
            Notificar(nameof(TrackedGlyph));
            Notificar(nameof(TrackedAccessibleName));
        }
    }

    private void Notificar(string propiedad) => PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(propiedad));
}

public sealed class BacklogSearchRowVm : INotifyPropertyChanged
{
    private bool _inBacklog;
    private BacklogTrackedGame? _tracked;

    public BacklogSearchRowVm(BacklogTitle title, bool inBacklog, BacklogTrackedGame? tracked)
    {
        Title = title;
        _inBacklog = inBacklog;
        _tracked = tracked;
    }

    public event PropertyChangedEventHandler? PropertyChanged;

    public BacklogTitle Title { get; }
    public string Name => Title.Name;
    public string? CoverUrl => Title.CoverUrl;
    public string PlatformsText => Title.PlatformsText;
    public string YearText => Title.Year ?? "";
    public Visibility ShowYear => !string.IsNullOrWhiteSpace(Title.Year) ? Visibility.Visible : Visibility.Collapsed;

    public bool InBacklog
    {
        get => _inBacklog;
        internal set
        {
            if (_inBacklog == value)
                return;
            _inBacklog = value;
            Notificar(nameof(InBacklog));
            Notificar(nameof(ShowInBacklog));
            Notificar(nameof(ShowAddButton));
            Notificar(nameof(ShowEditButton));
        }
    }

    public Visibility ShowInBacklog => _inBacklog ? Visibility.Visible : Visibility.Collapsed;
    public Visibility ShowAddButton => !_inBacklog ? Visibility.Visible : Visibility.Collapsed;
    public Visibility ShowEditButton => _inBacklog ? Visibility.Visible : Visibility.Collapsed;

    public BacklogTrackedGame? Tracked
    {
        get => _tracked;
        internal set
        {
            if (Equals(_tracked, value))
                return;
            _tracked = value;
            Notificar(nameof(Tracked));
            Notificar(nameof(ShowTracked));
            Notificar(nameof(TrackedCaption));
        }
    }

    public Visibility ShowTracked => _tracked is not null ? Visibility.Visible : Visibility.Collapsed;
    public string TrackedCaption => _tracked?.Caption ?? "";

    private void Notificar(string propiedad) => PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(propiedad));
}

public sealed partial class BacklogPage : Page, IDisposable
{
    private static readonly TimeSpan DemoraBúsqueda = TimeSpan.FromMilliseconds(400);
    private static readonly Dictionary<Platform, BitmapImage> IconosDePlataforma = [];

    private readonly CancellationTokenSource _vida = new();
    private readonly SearchDebouncer _debouncer = new(DemoraBúsqueda);
    private readonly ObservableCollection<BacklogRowVm> _filas = [];
    private readonly ObservableCollection<BacklogSearchRowVm> _resultados = [];
    private readonly AccessibilitySettings _accesibilidad = new();

    private List<BacklogEntry> _entradas = [];
    private Dictionary<long, BacklogTrackedGame> _enBiblioteca = [];
    private Dictionary<long, BacklogTrackedGame> _enBibliotecaResultados = [];
    private BacklogFilter _filtro = BacklogFilter.AllFilter;
    private BacklogSort _orden = BacklogSort.Priority;
    private string _filtroTexto = "";
    private bool _cargado;
    private bool _puedeReordenar;
    private bool _sincronizandoLista;
    private bool _sincronizandoFiltros;
    private bool _ignorandoCambioTexto;
    private bool _restaurandoEliminado;
    private string? _últimaConsulta;
    private (BacklogEntry Entry, int Index)? _últimoEliminado;
    private CancellationTokenSource? _búsqueda;
    private PageVisit? _visita;
    private ContentDialog? _diálogo;

    public BacklogPage()
    {
        InitializeComponent();
        Guardados.ItemsSource = _filas;
        Resultados.ItemsSource = _resultados;
        _filas.CollectionChanged += AlReordenarGuardados;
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

    private bool EsBuscadorActivo => SelectorSección.SelectedItem == PestañaBuscador;

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        var visita = (PageVisit)e.Parameter;
        _visita = visita;
        ActualThemeChanged += AlCambiarTemaReal;
        visita.Services.Appearance.Changed += AlCambiarApariencia;

        ActualizarEstadoIgdb(visita.Services.Igdb.IsConfigured);
        ActualizarCabecera();
        _ = CargarListaAsync(visita);

        if (visita.Destination is Dest.Backlog { InitialQuery: { } consulta })
        {
            SeleccionarSección(buscador: true);
            _ignorandoCambioTexto = true;
            Consulta.Text = consulta;
            _ignorandoCambioTexto = false;
            if (!string.IsNullOrWhiteSpace(consulta))
                _ = BuscarAsync(forzar: true);
        }
        else
        {
            SeleccionarSección(buscador: false);
        }
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => Dispose();

    public void Dispose()
    {
        if (_visita is not { } visita)
            return;

        _visita = null;
        ActualThemeChanged -= AlCambiarTemaReal;
        visita.Services.Appearance.Changed -= AlCambiarApariencia;
        _filas.CollectionChanged -= AlReordenarGuardados;
        _debouncer.Dispose();
        _búsqueda?.Cancel();
        _vida.Cancel();
        _vida.Dispose();
        _diálogo?.Hide();
    }

    // ─── Carga y sincronización de la lista ────────────────────────────────

    private async Task CargarListaAsync(PageVisit visita)
    {
        try
        {
            var lista = await visita.Services.Backlog.LoadAsync();
            if (_visita != visita)
                return;

            _entradas = [.. lista];
            _cargado = true;
            CargandoLista.IsActive = false;
            CargandoLista.Visibility = Visibility.Collapsed;
            MostrarAviso(ErrorLista, null);

            RefrescarLista();
            SincronizarResultadosConLista();
            _ = CargarCoincidenciasBibliotecaAsync(visita, _entradas.ToArray());
        }
        catch (Exception error) when (error is CoreException or JsonException)
        {
            if (_visita != visita)
                return;

            _cargado = true;
            CargandoLista.IsActive = false;
            CargandoLista.Visibility = Visibility.Collapsed;
            Log.Error("backlog", "No se pudo leer la lista.", error);
            MostrarAviso(ErrorLista, "No se pudo abrir la lista de juegos.");
        }
    }

    private async Task CargarCoincidenciasBibliotecaAsync(PageVisit visita, IReadOnlyList<BacklogEntry> entradas)
    {
        try
        {
            var coincidencias = await visita.Services.Backlog.FindTrackedGamesAsync(entradas);
            if (_visita != visita)
                return;

            _enBiblioteca = coincidencias;
            foreach (var fila in _filas)
            {
                _enBiblioteca.TryGetValue(fila.Id, out var tracked);
                fila.Actualizar(fila.PriorityRank, fila.IsNextToPlay, fila.CanReorder, fila.CanMoveUp, fila.CanMoveDown, tracked);
            }
            ActualizarCabecera();
        }
        catch (CoreException error)
        {
            Log.Info("backlog", $"No se pudieron cruzar juegos con la biblioteca ({error.GetType().Name}).");
        }
    }

    private void RefrescarLista()
    {
        var filtrosDisponibles = BacklogLogic.AvailableFilters(_entradas);
        if (!filtrosDisponibles.Any(opción => Equals(opción.Filter, _filtro)))
            _filtro = BacklogFilter.AllFilter;

        ReconstruirFiltros(filtrosDisponibles);

        var consulta = BacklogLogic.ApplyQuery(_entradas, _filtro, _orden, _filtroTexto, _enBiblioteca);
        _puedeReordenar = consulta.CanReorder;

        _sincronizandoLista = true;
        try
        {
            _filas.Clear();
            foreach (var item in consulta.Rows)
                _filas.Add(new BacklogRowVm(item, consulta.CanReorder));
        }
        finally
        {
            _sincronizandoLista = false;
        }

        Guardados.CanDragItems = _puedeReordenar;
        Guardados.CanReorderItems = _puedeReordenar;
        Guardados.AllowDrop = _puedeReordenar;

        var hayJuegos = _entradas.Count > 0;
        var hayVisibles = _filas.Count > 0;
        TarjetaControlesLista.Visibility = Mostrar(hayJuegos);
        ListaVacía.Visibility = Mostrar(_cargado && !hayJuegos);
        SinCoincidencias.Visibility = Mostrar(_cargado && hayJuegos && !hayVisibles);
        Guardados.Visibility = Mostrar(hayVisibles);

        ActualizarGuíaLista(hayVisibles);
        ActualizarCabecera();
    }

    private void ReconstruirFiltros(IReadOnlyList<BacklogFilterOption> opciones)
    {
        var items = opciones
            .Select(opción =>
            {
                var etiqueta = opción.Platform is { } plataforma
                    ? BacklogPlatforms.Label(plataforma)
                    : opción.Label;
                return new BacklogFilterComboItem(opción.Filter, etiqueta, opción.Count, IconoPlataforma(opción.Platform));
            })
            .ToArray();

        _sincronizandoFiltros = true;
        try
        {
            if (SelectorPlataforma.ItemsSource is not BacklogFilterComboItem[] actuales || !actuales.SequenceEqual(items))
                SelectorPlataforma.ItemsSource = items;
            var índice = Array.FindIndex(items, item => Equals(item.Filter, _filtro));
            SelectorPlataforma.SelectedIndex = índice >= 0 ? índice : 0;
        }
        finally
        {
            _sincronizandoFiltros = false;
        }
    }

    private void ActualizarGuíaLista(bool hayVisibles)
    {
        var hayFiltrosActivos = _filtro is not BacklogFilter.All
            || _orden != BacklogSort.Priority
            || !string.IsNullOrWhiteSpace(_filtroTexto);

        RestablecerFiltros.Visibility = Mostrar(hayFiltrosActivos);

        if (_entradas.Count == 0)
        {
            TextoGuíaLista.Text = "";
            return;
        }

        if (_puedeReordenar)
        {
            IconoGuíaLista.Glyph = "\uE8CB";
            TextoGuíaLista.Text = "El #1 es tu próximo juego y aparece primero en el widget. Arrastra una tarjeta o usa ↑↓ para cambiar la prioridad.";
        }
        else if (!hayFiltrosActivos && _entradas.Count == 1)
        {
            IconoGuíaLista.Glyph = "\uE946";
            TextoGuíaLista.Text = "El #1 es tu próximo juego. Haz clic en una tarjeta para cambiar su plataforma o ver sus logros y guías.";
        }
        else
        {
            IconoGuíaLista.Glyph = "\uE71C";
            var conteo = hayVisibles
                ? $"Mostrando {_filas.Count} de {_entradas.Count} juegos"
                : "Sin coincidencias con el filtro actual";
            TextoGuíaLista.Text = $"{conteo} · Cambia a «Todas» y orden «Prioridad» para reordenar tu cola.";
        }
    }

    private void ActualizarCabecera()
    {
        var resumen = BacklogLogic.Summarize(_entradas, _enBiblioteca);
        var tono = _entradas.Count == 0 ? TonoPíldora.Neutro : TonoPíldora.Acento;
        AplicarPíldora(PíldoraResumen, PuntoResumen, TextoResumen, tono, resumen.BadgeText);
        ToolTipService.SetToolTip(PíldoraResumen, resumen.BadgeText);

        PestañaLista.Text = _entradas.Count > 0 ? $"Mi lista ({_entradas.Count})" : "Mi lista";

        if (EsBuscadorActivo)
        {
            BotónPrincipalCabecera.Style = null;
            IconoPrincipalCabecera.Glyph = "\uE72B";
            TextoPrincipalCabecera.Text = "Volver a mi lista";
            AutomationProperties.SetName(BotónPrincipalCabecera, "Volver a mi lista");
        }
        else
        {
            BotónPrincipalCabecera.Style = (Style)Application.Current.Resources["AccentButtonStyle"];
            IconoPrincipalCabecera.Glyph = "\uE710";
            TextoPrincipalCabecera.Text = "Añadir juego";
            AutomationProperties.SetName(BotónPrincipalCabecera, "Añadir juego al backlog");
        }
    }

    private void ActualizarEstadoIgdb(bool conectado)
    {
        TarjetaBúsqueda.Visibility = Mostrar(conectado);
        TarjetaConfigurarIgdb.Visibility = Mostrar(!conectado);
        BotónIgdbDesdeVacío.Visibility = Mostrar(!conectado);
        if (!conectado)
            EstadoInicialBúsqueda.Visibility = Visibility.Collapsed;
        else
            ActualizarEstadoInicialBúsqueda();
    }

    private void ActualizarEstadoInicialBúsqueda()
    {
        if (_visita?.Services.Igdb.IsConfigured != true)
        {
            EstadoInicialBúsqueda.Visibility = Visibility.Collapsed;
            return;
        }

        var sinResultados = _resultados.Count == 0 && !AnilloBúsqueda.IsActive;
        EstadoInicialBúsqueda.Visibility = Mostrar(sinResultados);
        Resultados.Visibility = Mostrar(_resultados.Count > 0);
    }

    private void SeleccionarSección(bool buscador)
    {
        SelectorSección.SelectedItem = buscador ? PestañaBuscador : PestañaLista;
        VistaLista.Visibility = Mostrar(!buscador);
        VistaBuscador.Visibility = Mostrar(buscador);
        ActualizarCabecera();
    }

    // ─── Reordenación (arrastre, flechas y subir a #1) ────────────────────

    private void AlReordenarGuardados(object? sender, NotifyCollectionChangedEventArgs args)
    {
        if (_sincronizandoLista || !_puedeReordenar || _visita is not { } visita)
            return;

        if (args.Action is NotifyCollectionChangedAction.Add or NotifyCollectionChangedAction.Move
            or NotifyCollectionChangedAction.Replace)
        {
            var orden = _filas.Select(fila => fila.Id).ToArray();
            ReordenarEnMemoria(orden);
            ActualizarRangosEnSitio();
            _ = GuardarOrdenAsync(visita, orden);
        }
    }

    private void AlSubirPrioridad(object sender, RoutedEventArgs args)
    {
        if (sender is Button { Tag: BacklogRowVm fila })
            AplicarMovimiento(fila.Id, delta: -1);
    }

    private void AlBajarPrioridad(object sender, RoutedEventArgs args)
    {
        if (sender is Button { Tag: BacklogRowVm fila })
            AplicarMovimiento(fila.Id, delta: +1);
    }

    private void AlPonerComoSiguiente(object sender, RoutedEventArgs args)
    {
        if (sender is MenuFlyoutItem { Tag: BacklogRowVm fila })
            AplicarMoverAlPrincipio(fila.Id);
    }

    private void AplicarMovimiento(long id, int delta)
    {
        if (!_puedeReordenar || _visita is not { } visita)
            return;

        var ordenActual = _filas.Select(f => f.Id).ToArray();
        var nuevoOrden = BacklogLogic.MoveItem(ordenActual, id, delta);
        if (ordenActual.SequenceEqual(nuevoOrden))
            return;

        var desde = Array.IndexOf(ordenActual, id);
        var hasta = Array.IndexOf(nuevoOrden, id);
        if (desde >= 0 && hasta >= 0 && desde != hasta)
        {
            _sincronizandoLista = true;
            try { _filas.Move(desde, hasta); }
            finally { _sincronizandoLista = false; }
        }

        ReordenarEnMemoria(nuevoOrden);
        ActualizarRangosEnSitio();
        _ = GuardarOrdenAsync(visita, nuevoOrden);
    }

    private void AplicarMoverAlPrincipio(long id)
    {
        if (!_puedeReordenar || _visita is not { } visita)
            return;

        var ordenActual = _filas.Select(f => f.Id).ToArray();
        var nuevoOrden = BacklogLogic.MoveToTop(ordenActual, id);
        if (ordenActual.SequenceEqual(nuevoOrden))
            return;

        var desde = Array.IndexOf(ordenActual, id);
        if (desde > 0)
        {
            _sincronizandoLista = true;
            try { _filas.Move(desde, 0); }
            finally { _sincronizandoLista = false; }
        }

        ReordenarEnMemoria(nuevoOrden);
        ActualizarRangosEnSitio();
        _ = GuardarOrdenAsync(visita, nuevoOrden);
    }

    private void ReordenarEnMemoria(long[] orden)
    {
        var porId = _entradas.ToDictionary(entry => entry.Game.Id);
        var nuevas = new List<BacklogEntry>(_entradas.Count);
        var vistos = new HashSet<long>();
        foreach (var id in orden)
        {
            if (vistos.Add(id) && porId.TryGetValue(id, out var entry))
                nuevas.Add(entry);
        }
        foreach (var entry in _entradas)
        {
            if (vistos.Add(entry.Game.Id))
                nuevas.Add(entry);
        }
        _entradas = nuevas;
    }

    private void ActualizarRangosEnSitio()
    {
        for (var i = 0; i < _filas.Count; i++)
        {
            var fila = _filas[i];
            var rank = i + 1;
            _enBiblioteca.TryGetValue(fila.Id, out var tracked);
            fila.Actualizar(
                priorityRank: rank,
                isNextToPlay: rank == 1,
                canReorder: _puedeReordenar,
                canMoveUp: _puedeReordenar && i > 0,
                canMoveDown: _puedeReordenar && i < _filas.Count - 1,
                tracked: tracked);
        }
    }

    private async Task GuardarOrdenAsync(PageVisit visita, long[] orden)
    {
        try
        {
            await visita.Services.Backlog.ReorderAsync(orden);
            if (_visita == visita)
                MostrarAviso(ErrorLista, null);
        }
        catch (Exception error) when (error is CoreException or JsonException)
        {
            if (_visita != visita)
                return;

            Log.Error("backlog", "No se pudo guardar el orden del backlog.", error);
            MostrarAviso(ErrorLista, "No se pudo guardar el nuevo orden de la lista.");
        }
    }

    // ─── Navegación, filtros y eventos de controles ────────────────────────

    private void AlCambiarSección(SelectorBar sender, SelectorBarSelectionChangedEventArgs args)
    {
        if (VistaLista is null || VistaBuscador is null)
            return;

        var buscador = sender.SelectedItem == PestañaBuscador;
        VistaLista.Visibility = Mostrar(!buscador);
        VistaBuscador.Visibility = Mostrar(buscador);
        ActualizarCabecera();
        if (buscador && _visita?.Services.Igdb.IsConfigured == true)
            Consulta.Focus(FocusState.Programmatic);
    }

    private void AlAlternarDesdeCabecera(object sender, RoutedEventArgs args)
    {
        if (EsBuscadorActivo)
            SeleccionarSección(buscador: false);
        else
            AlIrABúsqueda(sender, args);
    }

    private void AlIrABúsqueda(object sender, RoutedEventArgs args)
    {
        SeleccionarSección(buscador: true);
        if (_visita?.Services.Igdb.IsConfigured == true)
            Consulta.Focus(FocusState.Programmatic);
    }

    private void AlVolverALista(object sender, RoutedEventArgs args)
    {
        AvisoAñadido.IsOpen = false;
        ContenedorAvisoAñadido.Visibility = Visibility.Collapsed;
        SeleccionarSección(buscador: false);
    }

    private void AlConfigurarIgdb(object sender, RoutedEventArgs args) =>
        _visita?.Navigator.Push(new Dest.Settings());

    private void AlCambiarPlataformaFiltro(object sender, SelectionChangedEventArgs args)
    {
        if (_sincronizandoFiltros || _visita is null)
            return;

        if (SelectorPlataforma.SelectedItem is BacklogFilterComboItem elegido && !Equals(_filtro, elegido.Filter))
        {
            _filtro = elegido.Filter;
            RefrescarLista();
        }
    }

    private void AlCambiarFiltroTextoLista(object sender, TextChangedEventArgs args)
    {
        if (_sincronizandoFiltros)
            return;

        _filtroTexto = FiltroTextoLista.Text;
        RefrescarLista();
    }

    private void AlCambiarOrden(object sender, SelectionChangedEventArgs args)
    {
        if (_sincronizandoFiltros || SelectorOrden is null || _visita is null)
            return;

        _orden = SelectorOrden.SelectedIndex switch
        {
            1 => BacklogSort.Alpha,
            2 => BacklogSort.Platform,
            _ => BacklogSort.Priority,
        };
        RefrescarLista();
    }

    private void AlRestablecerFiltros(object sender, RoutedEventArgs args)
    {
        _filtro = BacklogFilter.AllFilter;
        _orden = BacklogSort.Priority;
        _filtroTexto = "";
        _sincronizandoFiltros = true;
        try
        {
            FiltroTextoLista.Text = "";
            SelectorOrden.SelectedIndex = 0;
        }
        finally
        {
            _sincronizandoFiltros = false;
        }
        RefrescarLista();
    }

    // ─── Buscador de catálogo IGDB ─────────────────────────────────────────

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
            _resultados.Clear();
            _enBibliotecaResultados.Clear();
            EstablecerBuscando(false);
            EstadoCatálogo.Text = "Escribe el título de un juego para buscarlo en el catálogo de IGDB.";
            TítuloEstadoBúsqueda.Text = "Explora el catálogo completo";
            DetalleEstadoBúsqueda.Text = "Escribe el nombre de un juego arriba. Podrás ver su información, comprobar si tiene logros, abrir guías y añadirlo a tu cola con tu plataforma preferida.";
            ActualizarEstadoInicialBúsqueda();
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
            _resultados.Clear();
            EstablecerBuscando(false);
            EstadoCatálogo.Text = visita.Services.Igdb.IsConfigured
                ? "Escribe el título de un juego para buscarlo en el catálogo de IGDB."
                : "Conecta IGDB en Ajustes para buscar fuera de tu biblioteca.";
            ActualizarEstadoInicialBúsqueda();
            return;
        }

        if (!forzar && string.Equals(título, _últimaConsulta, StringComparison.Ordinal))
            return;

        _búsqueda?.Cancel();
        _últimaConsulta = título;
        EstablecerBuscando(true);
        EstadoCatálogo.Text = $"Buscando «{título}»…";
        EstadoInicialBúsqueda.Visibility = Visibility.Collapsed;

        using var búsqueda = CancellationTokenSource.CreateLinkedTokenSource(_vida.Token);
        _búsqueda = búsqueda;
        try
        {
            var resultados = await visita.Services.Igdb.SearchBacklogAsync(título, búsqueda.Token);
            if (búsqueda.IsCancellationRequested || _visita != visita)
                return;

            var idsGuardados = _entradas.Select(e => e.Game.Id).ToHashSet();
            _resultados.Clear();
            foreach (var title in resultados)
            {
                _enBiblioteca.TryGetValue(title.Id, out var tracked);
                _resultados.Add(new BacklogSearchRowVm(title, idsGuardados.Contains(title.Id), tracked));
            }

            EstablecerBuscando(false);
            if (resultados.Count == 0)
            {
                EstadoCatálogo.Text = $"No se encontraron resultados para «{título}».";
                TítuloEstadoBúsqueda.Text = $"Sin resultados para «{título}»";
                DetalleEstadoBúsqueda.Text = "Prueba con otro título o menos palabras.";
            }
            else
            {
                var cantidad = BacklogLogic.CountLabel(resultados.Count);
                EstadoCatálogo.Text = $"{cantidad} encontrados para «{título}» · Haz clic en un juego para añadirlo o planear tu partida.";
                _ = CargarCoincidenciasResultadosAsync(visita, resultados, búsqueda.Token);
            }

            ActualizarEstadoInicialBúsqueda();
        }
        catch (Exception error) when (error is HttpRequestException or JsonException or IOException
            or OperationCanceledException or InvalidOperationException)
        {
            if (!búsqueda.IsCancellationRequested && _visita == visita)
            {
                _últimaConsulta = null;
                EstablecerBuscando(false);
                Log.Error("backlog", "Falló la búsqueda en IGDB.", error);
                EstadoCatálogo.Text = "No se pudo completar la búsqueda. Puedes intentarlo de nuevo.";
                TítuloEstadoBúsqueda.Text = "No se pudo completar la búsqueda";
                DetalleEstadoBúsqueda.Text = "Comprueba tu conexión o las credenciales de IGDB en Ajustes e inténtalo de nuevo.";
                ActualizarEstadoInicialBúsqueda();
            }
        }
        finally
        {
            if (_búsqueda == búsqueda)
                _búsqueda = null;
        }
    }

    private async Task CargarCoincidenciasResultadosAsync(PageVisit visita, IReadOnlyList<BacklogTitle> resultados,
        CancellationToken ct)
    {
        try
        {
            var coincidencias = await visita.Services.Backlog.FindTrackedGamesAsync(resultados);
            if (ct.IsCancellationRequested || _visita != visita)
                return;

            _enBibliotecaResultados = coincidencias;
            foreach (var fila in _resultados)
            {
                if (coincidencias.TryGetValue(fila.Title.Id, out var tracked))
                    fila.Tracked = tracked;
            }
        }
        catch (CoreException error)
        {
            Log.Info("backlog", $"No se pudieron cruzar resultados con la biblioteca ({error.GetType().Name}).");
        }
    }

    private void SincronizarResultadosConLista()
    {
        if (_resultados.Count == 0)
            return;

        var idsGuardados = _entradas.Select(entry => entry.Game.Id).ToHashSet();
        foreach (var fila in _resultados)
            fila.InBacklog = idsGuardados.Contains(fila.Title.Id);
    }

    private void EstablecerBuscando(bool buscando)
    {
        AnilloBúsqueda.IsActive = buscando;
        AnilloBúsqueda.Visibility = Mostrar(buscando);
    }

    // ─── Acciones de tarjetas y flujo de diálogos ──────────────────────────

    private async void AlAbrirGuardado(object sender, ItemClickEventArgs args)
    {
        if (args.ClickedItem is BacklogRowVm fila)
            await AbrirFlujoAsync(fila.Game, abrirInfoPrimero: false);
    }

    private async void AlAbrirResultado(object sender, ItemClickEventArgs args)
    {
        if (args.ClickedItem is BacklogSearchRowVm fila)
            await AbrirFlujoAsync(fila.Title, abrirInfoPrimero: false);
    }

    private async void AlPlanearDesdeResultado(object sender, RoutedEventArgs args)
    {
        if (sender is Button { Tag: BacklogTitle title })
            await AbrirFlujoAsync(title, abrirInfoPrimero: false);
    }

    private async void AlPlanearDesdeMenú(object sender, RoutedEventArgs args)
    {
        if (sender is MenuFlyoutItem { Tag: BacklogTitle title })
            await AbrirFlujoAsync(title, abrirInfoPrimero: false);
    }

    private async void AlVerInfo(object sender, RoutedEventArgs args)
    {
        if (sender is Button { Tag: BacklogTitle title })
            await AbrirFlujoAsync(title, abrirInfoPrimero: true);
    }

    private async void AlVerInfoDesdeMenú(object sender, RoutedEventArgs args)
    {
        if (sender is MenuFlyoutItem { Tag: BacklogTitle title })
            await AbrirFlujoAsync(title, abrirInfoPrimero: true);
    }

    private void AlAbrirEnBiblioteca(object sender, RoutedEventArgs args)
    {
        if (sender is Button { Tag: BacklogRowVm { Tracked.Key: { } clave } })
            _visita?.Navigator.Push(new Dest.GameDetail(clave));
    }

    private void AlAbrirEnBibliotecaDesdeMenú(object sender, RoutedEventArgs args)
    {
        if (sender is MenuFlyoutItem { Tag: BacklogRowVm { Tracked.Key: { } clave } })
            _visita?.Navigator.Push(new Dest.GameDetail(clave));
    }

    private async void AlQuitarGuardado(object sender, RoutedEventArgs args)
    {
        if (sender is Button { Tag: BacklogRowVm fila })
            await QuitarConDeshacerAsync(fila.Entry);
    }

    private async void AlQuitarDesdeMenú(object sender, RoutedEventArgs args)
    {
        if (sender is MenuFlyoutItem { Tag: BacklogRowVm fila })
            await QuitarConDeshacerAsync(fila.Entry);
    }

    private async Task QuitarConDeshacerAsync(BacklogEntry entry)
    {
        if (_visita is not { } visita)
            return;

        var índiceOriginal = _entradas.FindIndex(item => item.Game.Id == entry.Game.Id);
        try
        {
            await visita.Services.Backlog.RemoveAsync(entry.Game.Id);
            if (_visita != visita)
                return;

            if (índiceOriginal >= 0)
                _entradas.RemoveAt(índiceOriginal);

            RefrescarLista();
            SincronizarResultadosConLista();
            MostrarAviso(ErrorLista, null);

            _últimoEliminado = (entry, Math.Max(0, índiceOriginal));
            AvisoDeshacer.Title = $"Se quitó «{entry.Game.Name}»";
            AvisoDeshacer.Message = "Puedes devolverlo a su posición original si fue un error.";
            AvisoDeshacer.IsOpen = true;
            ActualizarVisibilidadAvisosLista();
        }
        catch (Exception error) when (error is CoreException or JsonException)
        {
            if (_visita != visita)
                return;

            Log.Error("backlog", "No se pudo quitar el juego del backlog.", error);
            MostrarAviso(ErrorLista, "No se pudo quitar el juego de la lista.");
        }
    }

    private async void AlDeshacerEliminación(object sender, RoutedEventArgs args)
    {
        if (_visita is not { } visita || _últimoEliminado is not { } eliminado || _restaurandoEliminado)
            return;

        _restaurandoEliminado = true;
        try
        {
            await visita.Services.Backlog.RestoreAsync(eliminado.Entry, eliminado.Index);
            if (_visita != visita)
                return;

            _últimoEliminado = null;
            AvisoDeshacer.IsOpen = false;
            ActualizarVisibilidadAvisosLista();
            await CargarListaAsync(visita);
        }
        catch (Exception error) when (error is CoreException or JsonException)
        {
            if (_visita != visita)
                return;

            Log.Error("backlog", "No se pudo restaurar el juego en el backlog.", error);
            MostrarAviso(ErrorLista, "No se pudo restaurar el juego en la lista.");
        }
        finally
        {
            _restaurandoEliminado = false;
        }
    }

    private void AlCerrarAvisoLista(InfoBar sender, InfoBarClosedEventArgs args) => ActualizarVisibilidadAvisosLista();

    private void AlCerrarDeshacer(InfoBar sender, InfoBarClosedEventArgs args)
    {
        _últimoEliminado = null;
        ActualizarVisibilidadAvisosLista();
    }

    private void AlCerrarAvisoAñadido(InfoBar sender, InfoBarClosedEventArgs args) =>
        ContenedorAvisoAñadido.Visibility = Visibility.Collapsed;

    private void ActualizarVisibilidadAvisosLista() =>
        AvisosLista.Visibility = Mostrar(ErrorLista.IsOpen || AvisoDeshacer.IsOpen);

    private async Task AbrirFlujoAsync(BacklogTitle title, bool abrirInfoPrimero)
    {
        if (_visita is not { } visita || _diálogo is not null)
            return;

        var mostrarInfo = abrirInfoPrimero;
        while (_visita == visita)
        {
            var índiceExistente = _entradas.FindIndex(entry => entry.Game.Id == title.Id);
            var existente = índiceExistente >= 0 ? _entradas[índiceExistente] : null;
            var tracked = _enBiblioteca.GetValueOrDefault(title.Id)
                ?? _enBibliotecaResultados.GetValueOrDefault(title.Id);

            if (mostrarInfo)
            {
                var info = new BacklogGameInfoDialog(visita.Services.Igdb, visita.Services.Catalog.Descriptions,
                    visita.Services.Guides, title, existente is not null, tracked)
                {
                    XamlRoot = XamlRoot,
                    RequestedTheme = ActualTheme,
                };
                _diálogo = info;
                try { await info.ShowAsync(); }
                finally { _diálogo = null; }

                if (info.OpenGameKey is { } claveJuego && _visita == visita)
                {
                    visita.Navigator.Push(new Dest.GameDetail(claveJuego));
                    break;
                }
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
                    visita.Services.Guides, title, existente, tracked)
                {
                    XamlRoot = XamlRoot,
                    RequestedTheme = ActualTheme,
                };
                _diálogo = editor;
                try { await editor.ShowAsync(); }
                finally { _diálogo = null; }

                if (editor.OpenGameKey is { } claveJuego && _visita == visita)
                {
                    visita.Navigator.Push(new Dest.GameDetail(claveJuego));
                    break;
                }
                if (editor.OpenInfo && _visita == visita)
                {
                    mostrarInfo = true;
                    continue;
                }
                if (editor.Changed && _visita == visita)
                {
                    await CargarListaAsync(visita);
                    if (_visita != visita)
                        break;

                    if (editor.WasRemoved && existente is not null)
                    {
                        _últimoEliminado = (existente, Math.Max(0, índiceExistente));
                        AvisoDeshacer.Title = $"Se quitó «{title.Name}»";
                        AvisoDeshacer.Message = "Puedes devolverlo a su posición original si fue un error.";
                        AvisoDeshacer.IsOpen = true;
                        ActualizarVisibilidadAvisosLista();
                    }
                    else if (!editor.WasRemoved && EsBuscadorActivo)
                    {
                        AvisoAñadido.Title = existente is null
                            ? $"«{title.Name}» añadido a tu backlog"
                            : $"Cambios guardados en «{title.Name}»";
                        AvisoAñadido.Message = "Puedes seguir buscando más juegos o volver a tu lista para priorizarlo.";
                        AvisoAñadido.IsOpen = true;
                        ContenedorAvisoAñadido.Visibility = Visibility.Visible;
                    }
                }
                break;
            }
        }
    }

    // ─── Eventos visuales y responsivos ────────────────────────────────────

    private void AlCambiarTemaReal(FrameworkElement sender, object args) => ActualizarCabecera();

    private void AlCambiarApariencia() => DispatcherQueue.TryEnqueue(ActualizarCabecera);

    private void AlEntrarTarjeta(object sender, PointerRoutedEventArgs args)
    {
        if (VeloHoverDe(sender) is { } velo)
            velo.Opacity = 1;
    }

    private void AlSalirTarjeta(object sender, PointerRoutedEventArgs args)
    {
        if (VeloHoverDe(sender) is { } velo)
            velo.Opacity = 0;
    }

    private static Border? VeloHoverDe(object sender)
    {
        if (sender is Border { Child: Grid raíz })
        {
            foreach (var hijo in raíz.Children)
            {
                if (hijo is Border { Tag: "VeloHover" } velo)
                    return velo;
            }
        }
        return null;
    }

    private void AlCambiarAnchoCabecera(object sender, SizeChangedEventArgs args)
    {
        var enFila = args.NewSize.Width >= 680;
        Grid.SetColumn(AccionesCabecera, enFila ? 1 : 0);
        Grid.SetColumnSpan(AccionesCabecera, enFila ? 1 : 2);
        Grid.SetRow(AccionesCabecera, enFila ? 0 : 1);
        AccionesCabecera.HorizontalAlignment = enFila ? HorizontalAlignment.Right : HorizontalAlignment.Left;
    }

    private void AlCambiarAnchoControlesLista(object sender, SizeChangedEventArgs args)
    {
        var tresColumnas = args.NewSize.Width >= 620;
        if (tresColumnas)
        {
            FilaControlesLista.ColumnDefinitions[0].Width = new GridLength(1, GridUnitType.Star);
            FilaControlesLista.ColumnDefinitions[1].Width = new GridLength(1, GridUnitType.Star);
            FilaControlesLista.ColumnDefinitions[2].Width = new GridLength(1.25, GridUnitType.Star);
            Grid.SetColumn(GrupoPlataforma, 0);
            Grid.SetColumnSpan(GrupoPlataforma, 1);
            Grid.SetRow(GrupoPlataforma, 0);
            Grid.SetColumn(GrupoOrden, 1);
            Grid.SetColumnSpan(GrupoOrden, 1);
            Grid.SetRow(GrupoOrden, 0);
            Grid.SetColumn(GrupoBuscarLista, 2);
            Grid.SetColumnSpan(GrupoBuscarLista, 1);
            Grid.SetRow(GrupoBuscarLista, 0);
        }
        else
        {
            FilaControlesLista.ColumnDefinitions[0].Width = new GridLength(1, GridUnitType.Star);
            FilaControlesLista.ColumnDefinitions[1].Width = new GridLength(1, GridUnitType.Star);
            FilaControlesLista.ColumnDefinitions[2].Width = new GridLength(0);
            Grid.SetColumn(GrupoPlataforma, 0);
            Grid.SetColumnSpan(GrupoPlataforma, 1);
            Grid.SetRow(GrupoPlataforma, 0);
            Grid.SetColumn(GrupoOrden, 1);
            Grid.SetColumnSpan(GrupoOrden, 2);
            Grid.SetRow(GrupoOrden, 0);
            Grid.SetColumn(GrupoBuscarLista, 0);
            Grid.SetColumnSpan(GrupoBuscarLista, 3);
            Grid.SetRow(GrupoBuscarLista, 1);
        }
    }

    private void AlCambiarAnchoTarjetaIgdb(object sender, SizeChangedEventArgs args)
    {
        var enFila = args.NewSize.Width >= 640;
        Grid.SetColumn(ConectarIgdb, enFila ? 2 : 0);
        Grid.SetColumnSpan(ConectarIgdb, enFila ? 1 : 3);
        Grid.SetRow(ConectarIgdb, enFila ? 0 : 1);
        ConectarIgdb.HorizontalAlignment = enFila ? HorizontalAlignment.Right : HorizontalAlignment.Left;
    }

    // ─── Utilidades de estilo Fluent 2 ─────────────────────────────────────

    private Color ColorAcentoActual()
    {
        var acento = _visita?.Services.Appearance.Accent ?? AccentColor.Morado;
        var (_, relleno, brillante) = Labels.Accent(acento);
        return ThemeApplier.ColorArgb(ActualTheme == ElementTheme.Dark ? brillante : relleno);
    }

    private void AplicarPíldora(Border píldora, Ellipse punto, TextBlock texto, TonoPíldora tono, string etiqueta)
    {
        texto.Text = etiqueta;
        if (_accesibilidad.HighContrast)
        {
            píldora.Background = (Brush)Application.Current.Resources["CardBackgroundFillColorDefaultBrush"];
            píldora.BorderBrush = (Brush)Application.Current.Resources["TextFillColorPrimaryBrush"];
            píldora.BorderThickness = new Thickness(1);
            var primerPlano = (Brush)Application.Current.Resources["TextFillColorPrimaryBrush"];
            texto.Foreground = primerPlano;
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
            punto.Fill = pincelAcento;
            return;
        }

        var oscuro = ActualTheme == ElementTheme.Dark;
        var fondo = oscuro ? Color.FromArgb(22, 255, 255, 255) : Color.FromArgb(16, 0, 0, 0);
        var tinta = oscuro ? Color.FromArgb(204, 255, 255, 255) : Color.FromArgb(176, 0, 0, 0);
        var puntoColor = oscuro ? Color.FromArgb(148, 255, 255, 255) : Color.FromArgb(128, 0, 0, 0);
        píldora.Background = new SolidColorBrush(fondo);
        texto.Foreground = new SolidColorBrush(tinta);
        punto.Fill = new SolidColorBrush(puntoColor);
    }

    private void MostrarAviso(InfoBar aviso, string? mensaje)
    {
        aviso.Message = mensaje ?? "";
        aviso.IsOpen = !string.IsNullOrEmpty(mensaje);
        if (ReferenceEquals(aviso, ErrorLista))
            ActualizarVisibilidadAvisosLista();
    }

    private static Visibility Mostrar(bool value) => value ? Visibility.Visible : Visibility.Collapsed;

    private enum TonoPíldora { Neutro, Acento }
}
