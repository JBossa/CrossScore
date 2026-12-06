using Logros.Core.Hosting;
using Logros.Presentation.Shell;
using Velopack;
using Velopack.Sources;

namespace Logros.App.Updates;

internal sealed class VelopackUpdateService : IUpdateService
{
    private const string RepoUrl = "https://github.com/JBossa/CrossScore";

    private readonly UpdateManager _gestor;
    private VelopackAsset? _pendiente;

    private VelopackUpdateService()
    {
        _gestor = CrearGestor();
    }

    public static IUpdateService? CreateOrFallback()
    {
        try
        {
            return new VelopackUpdateService();
        }
        catch (Exception error)
        {
            Log.Warn("update", $"No se pudo inicializar el servicio de actualizaciones ({error.GetType().Name}).");
            return null;
        }
    }

    public static void ApplyPendingOnStartup(string[] args)
    {
        var gestor = CrearGestor();
        if (!gestor.IsInstalled || gestor.UpdatePendingRestart is not { } pendiente)
            return;

        Log.Info("update", $"aplicando al iniciar la actualización {pendiente.Version}");
        Log.Flush();
        gestor.ApplyUpdatesAndRestart(pendiente, args);
        Log.Warn("update", "La aplicación de la actualización al iniciar volvió sin reiniciar.");
    }

    private static UpdateManager CrearGestor() =>
        new(new GithubSource(RepoUrl, null, false));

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
            throw new InvalidOperationException("No hay ninguna actualización pendiente de aplicar.");

        _gestor.ApplyUpdatesAndRestart(pendiente);
    }
}
