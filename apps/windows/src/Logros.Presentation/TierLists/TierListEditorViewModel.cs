using System.Globalization;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Logros.Presentation.Infrastructure;

namespace Logros.Presentation.TierLists;

public sealed record TierGameRow(GameKey Key, string Title, string? ArtUrl, string? CoverUrl, bool IsCompleted);

public sealed record TierRow(long Id, string Name, string Color, IReadOnlyList<TierGameRow> Games)
{
    public bool UsesDarkText => TierListTexts.UsesDarkText(Color);
}

public sealed class TierListEditorViewModel : TierListViewModelBase, IDisposable
{
    private sealed record Datos(TierListView? Vista, TierRow[] Niveles, TierGameRow[] Bandeja, string? Error = null);

    private readonly long _id;
    private readonly LiveReload<Datos> _recarga;
    private IReadOnlyList<TierGameRow> _bandeja = [];
    private string _filtro = "";

    public TierListEditorViewModel(long id, CoreHost host, IUiDispatcher ui) : base(host)
    {
        _id = id;
        _recarga = new(host, ui, [DataTopic.TierLists, DataTopic.Games, DataTopic.Achievements, DataTopic.GameArt],
            Leer, Aplicar);
    }

    public TierListView? CurrentView { get; private set; }
    public string Title { get; private set; } = "";
    public IReadOnlyList<TierRow> Tiers { get; private set; } = [];
    public IReadOnlyList<TierGameRow> Unranked { get; private set; } = [];
    public int UnrankedCount => _bandeja.Count;
    public string UnrankedFilter
    {
        get => _filtro;
        set
        {
            if (SetProperty(ref _filtro, value))
                Filtrar();
        }
    }

    public void Dispose() => _recarga.Dispose();

    private Datos Leer(LogrosCore core)
    {
        try
        {
            var vista = core.TierList(_id);
            if (vista is null)
                return new(null, [], []);

            var arte = core.FoundArt().ToDictionary(a => a.Key, a => GameListLogic.PortraitArt(a.Art));
            TierGameRow Portada(TierListGame j) => new(j.Game.Key, j.Game.Title, arte.GetValueOrDefault(j.Game.Key),
                j.Game.CoverUrl, j.Completed);
            return new(vista, vista.Tiers.Select(n => new TierRow(n.Id, n.Name, n.Color,
                n.Games.Select(Portada).ToArray())).ToArray(), vista.Unranked.Select(Portada).ToArray());
        }
        catch (CoreException.NotFound) { return new(null, [], []); }
        catch (CoreException.InvalidInput error) { return new(null, [], [], error.message); }
        catch (Exception error) when (error is not CoreException.Closed)
        {
            Log.Error("ui", "No se pudo abrir la tier list.", error);
            return new(null, [], [], "No se pudo abrir la tier list.");
        }
    }

    private void Aplicar(Datos datos)
    {
        Title = datos.Vista?.Name ?? datos.Error ?? TierListTexts.Missing;
        Tiers = datos.Niveles;
        _bandeja = datos.Bandeja;
        Filtrar();
        CurrentView = datos.Vista;
        OnPropertyChanged(nameof(CurrentView));
        OnPropertyChanged(nameof(Title));
        OnPropertyChanged(nameof(Tiers));
    }

    private void Filtrar()
    {
        var búsqueda = UnrankedFilter.Trim();
        Unranked = búsqueda.Length == 0 ? _bandeja : _bandeja.Where(j =>
            CultureInfo.InvariantCulture.CompareInfo.IndexOf(j.Title, búsqueda,
                CompareOptions.IgnoreCase | CompareOptions.IgnoreNonSpace) >= 0).ToArray();
        OnPropertyChanged(nameof(Unranked));
        OnPropertyChanged(nameof(UnrankedCount));
    }

    public async Task MoveAsync(GameKey key, long? tierId, int index)
    {
        // CurrentView conserva la última lectura del core, incluso durante el movimiento optimista.
        var juego = Tiers.SelectMany(n => n.Games).Concat(_bandeja).FirstOrDefault(j => j.Key == key);
        // Al devolver un juego a la bandeja esperamos su posición por actividad, que solo conoce el core.
        if (tierId is not null && juego is not null && Tiers.Any(n => n.Id == tierId))
        {
            IReadOnlyList<TierGameRow> Mover(IReadOnlyList<TierGameRow> juegos, long? destino)
            {
                if (destino != tierId && !juegos.Contains(juego))
                    return juegos;
                var copia = juegos.Where(j => j.Key != key).ToList();
                if (destino == tierId)
                    copia.Insert(Math.Clamp(index, 0, copia.Count), juego);
                return copia;
            }

            Tiers = Tiers.Select(n => n with { Games = Mover(n.Games, n.Id) }).ToArray();
            _bandeja = Mover(_bandeja, null);
            Filtrar();
            OnPropertyChanged(nameof(Tiers));
        }

        var guardado = false;
        try
        {
            guardado = await EjecutarAsync(core => core.PlaceTierListGame(_id, key, tierId, (uint)Math.Max(index, 0)));
        }
        finally
        {
            if (!guardado)
                await _recarga.RefreshAsync();
        }
    }

    public Task RemoveAsync(GameKey key) =>
        EjecutarAsync(core => core.RemoveTierListGame(_id, key));

    public Task AddAsync(GameKey key) =>
        EjecutarAsync(core => core.AddTierListGame(_id, key));

    public Task SaveTiersAsync(IReadOnlyList<TierDraft> tiers) =>
        EjecutarAsync(core => core.SetTierListTiers(_id, [.. tiers]));

    public Task<GameListEntry[]> LibraryAsync()
    {
        var incluidos = Tiers.SelectMany(n => n.Games).Concat(_bandeja).Select(j => j.Key).ToHashSet();
        return EjecutarAsync(core => core.GameList().Where(j => !incluidos.Contains(j.Game.Key)).ToArray(), []);
    }
}
