using Logros.Core.Hosting;
using Logros.Presentation.Shell;
using Velopack;
using Velopack.Sources;

namespace Logros.App.Updates;

internal sealed class VelopackUpdateService : IUpdateService
{
    private const string RepoUrl = "https://github.com/JBossa/tracker-achievements";

    private readonly UpdateManager _gestor;
    private VelopackAsset? _pendiente;

    public VelopackUpdateService()
    {
        _gestor = new UpdateManager(new GithubSource(RepoUrl, null, false));
    }

    public bool IsInstalled => _gestor.IsInstalled;

    public async Task<string?> CheckAndDownloadAsync(CancellationToken ct)
    {
        if (!IsInstalled)
            return null;

        try
        {
            var tareaComprobación = _gestor.CheckForUpdatesAsync();
            _ = tareaComprobación.ContinueWith(
                static t => _ = t.Exception,
                CancellationToken.None,
                TaskContinuationOptions.OnlyOnFaulted | TaskContinuationOptions.ExecuteSynchronously,
                TaskScheduler.Default);

            var actualización = await tareaComprobación.WaitAsync(ct).ConfigureAwait(false);
            if (actualización is null)
                return null;

            await _gestor.DownloadUpdatesAsync(actualización, cancelToken: ct).ConfigureAwait(false);
            var objetivo = actualización.TargetFullRelease;
            Volatile.Write(ref _pendiente, objetivo);
            var versión = objetivo.Version.ToString();
            Log.Info("update", $"actualización descargada {versión}");
            return versión;
        }
        catch (OperationCanceledException) when (ct.IsCancellationRequested)
        {
            return null;
        }
        catch (Exception error)
        {
            Log.Info("update", $"comprobación fallida {error.GetType().Name}");
            return null;
        }
    }

    public void ApplyAndRestart()
    {
        var pendiente = Volatile.Read(ref _pendiente) ?? _gestor.UpdatePendingRestart;
        if (pendiente is null)
            return;

        _gestor.ApplyUpdatesAndRestart(pendiente);
    }
}
