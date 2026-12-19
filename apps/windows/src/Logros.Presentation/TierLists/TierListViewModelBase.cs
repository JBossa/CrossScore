using CommunityToolkit.Mvvm.ComponentModel;
using Logros.Core.Ffi;
using Logros.Core.Hosting;

namespace Logros.Presentation.TierLists;

public abstract class TierListViewModelBase(CoreHost host) : ObservableObject
{
    private string? _error;

    public string? ErrorMessage
    {
        get => _error;
        private set => SetProperty(ref _error, value);
    }

    public Task UpdateAsync(long id, string name, TierListSource source) =>
        EjecutarAsync(core => core.UpdateTierList(id, name, source));

    public Task DeleteAsync(long id) =>
        EjecutarAsync(core => core.DeleteTierList(id));

    public Task<string> ExportAsync(long id) => EjecutarAsync(core => core.ExportTierList(id), "");

    protected Task<bool> EjecutarAsync(Action<LogrosCore> operación) =>
        EjecutarAsync(core => { operación(core); return true; }, false);

    protected async Task<T> EjecutarAsync<T>(Func<LogrosCore, T> operación, T alFallar)
    {
        ErrorMessage = null;
        try { return await host.ReadAsync(operación); }
        catch (CoreException.InvalidInput error) { ErrorMessage = error.message; }
        catch (CoreException.NotFound) { ErrorMessage = TierListTexts.Missing; }
        return alFallar;
    }
}
