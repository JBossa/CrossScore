using CommunityToolkit.Mvvm.ComponentModel;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Logros.Presentation.Infrastructure;

namespace Logros.Presentation.TierLists;

public sealed record TierListCover(string Title, string? ArtUrl, string? CoverUrl, bool IsCompleted);

public sealed record TierListRow(long Id, string Name, TierListSource Source, string SourceText,
    string CountText, IReadOnlyList<TierListCover> PreviewCovers);

public sealed class TierListsViewModel : ObservableObject, IDisposable
{
    private readonly CoreHost _host;
    private readonly LiveReload<TierListRow[]> _recarga;
    private string? _error;

    public TierListsViewModel(CoreHost host, IUiDispatcher ui)
    {
        _host = host;
        _recarga = new(host, ui, [DataTopic.TierLists, DataTopic.Games, DataTopic.Achievements, DataTopic.GameArt],
            Leer, filas =>
            {
                Items = filas;
                OnPropertyChanged(nameof(Items));
                OnPropertyChanged(nameof(IsEmpty));
            });
    }

    public IReadOnlyList<TierListRow> Items { get; private set; } = [];
    public bool IsEmpty => Items.Count == 0;
    public string? ErrorMessage
    {
        get => _error;
        private set => SetProperty(ref _error, value);
    }

    public void Dispose() => _recarga.Dispose();

    private static TierListRow[] Leer(LogrosCore core)
    {
        var listas = core.TierLists();
        var claves = listas.SelectMany(lista => lista.Preview).Select(juego => juego.Key).ToHashSet();
        var arte = claves.Count == 0 ? [] : core.FoundArt().Where(a => claves.Contains(a.Key))
            .ToDictionary(a => a.Key, a => GameListLogic.PortraitArt(a.Art));
        var completados = claves.Count == 0 ? [] : core.GameList()
            .Where(e => claves.Contains(e.Game.Key) && GameListLogic.Completado(e))
            .Select(e => e.Game.Key).ToHashSet();
        TierListCover Portada(Game juego) => new(juego.Title, arte.GetValueOrDefault(juego.Key),
            juego.CoverUrl, completados.Contains(juego.Key));
        return listas.Select(lista => new TierListRow(lista.Id, lista.Name, lista.Source,
            TierListTexts.SourceLabel(lista.Source), TierListTexts.CountLabel(lista.Ranked, lista.Total),
            lista.Preview.Select(Portada).ToArray())).ToArray();
    }

    // Los identificadores del core son positivos. Un cero indica que no se creó la lista.
    public Task<long> CreateAsync(string name, TierListSource source) =>
        EjecutarAsync(core => core.CreateTierList(name, source), 0L);

    public Task UpdateAsync(long id, string name, TierListSource source) =>
        EjecutarAsync(core => { core.UpdateTierList(id, name, source); return true; }, false);

    public Task DeleteAsync(long id) =>
        EjecutarAsync(core => { core.DeleteTierList(id); return true; }, false);

    public Task<string> ExportAsync(long id) => EjecutarAsync(core => core.ExportTierList(id), "");

    public Task<TierListImport> ImportAsync(string json) =>
        EjecutarAsync(core => core.ImportTierList(json), new TierListImport(0, 0));

    private async Task<T> EjecutarAsync<T>(Func<LogrosCore, T> operación, T alFallar)
    {
        ErrorMessage = null;
        try { return await _host.ReadAsync(operación); }
        catch (CoreException.InvalidInput error) { ErrorMessage = error.message; }
        catch (CoreException.NotFound) { ErrorMessage = "La tier list ya no existe."; }
        return alFallar;
    }
}
