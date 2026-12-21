using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Logros.Presentation.Infrastructure;

namespace Logros.Presentation.TierLists;

public sealed record TierListCover(string Title, string? ArtUrl, string? CoverUrl, bool IsCompleted);

public sealed record TierListRow(long Id, string Name, TierListSource Source, string SourceText,
    string CountText, IReadOnlyList<TierListCover> PreviewCovers);

public sealed class TierListsViewModel : TierListViewModelBase, IDisposable
{
    private readonly LiveReload<TierListRow[]> _recarga;

    public TierListsViewModel(CoreHost host, IUiDispatcher ui) : base(host)
    {
        _recarga = new(host, ui, [DataTopic.TierLists, DataTopic.Games, DataTopic.Achievements, DataTopic.GameArt],
            Leer, filas =>
            {
                Items = filas;
                if (!Loaded)
                {
                    Loaded = true;
                    OnPropertyChanged(nameof(Loaded));
                }
                OnPropertyChanged(nameof(Items));
                OnPropertyChanged(nameof(IsEmpty));
            });
    }

    public IReadOnlyList<TierListRow> Items { get; private set; } = [];
    public bool Loaded { get; private set; }
    public bool IsEmpty => Loaded && Items.Count == 0;
    public void Dispose() => _recarga.Dispose();

    private static TierListRow[] Leer(LogrosCore core)
    {
        var listas = core.TierLists();
        var claves = listas.SelectMany(lista => lista.Preview).Select(juego => juego.Game.Key).ToHashSet();
        var arte = claves.Count == 0 ? [] : core.FoundArt().Where(a => claves.Contains(a.Key))
            .ToDictionary(a => a.Key, a => GameListLogic.PortraitArt(a.Art));
        TierListCover Portada(TierListGame juego) => new(juego.Game.Title, arte.GetValueOrDefault(juego.Game.Key),
            juego.Game.CoverUrl, juego.Completed);
        return listas.Select(lista => new TierListRow(lista.Id, lista.Name, lista.Source,
            TierListTexts.SourceLabel(lista.Source), TierListTexts.CountLabel(lista.Ranked, lista.Total),
            lista.Preview.Select(Portada).ToArray())).ToArray();
    }

    // Los identificadores del core son positivos. Un cero indica que no se creó la lista.
    public Task<long> CreateAsync(string name, TierListSource source) =>
        EjecutarAsync(core => core.CreateTierList(name, source), 0L);

    public Task<TierListImport> ImportAsync(string json) =>
        EjecutarAsync(core => core.ImportTierList(json), new TierListImport(0, 0));
}
