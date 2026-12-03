// Port de apps/android/core-bindings/src/commonMain/kotlin/dev/logros/core/rust/CoreCalls.kt
// y apps/android/core-bindings/src/commonMain/kotlin/dev/logros/core/rust/RustCore.kt.
using Logros.Core.Ffi;

namespace Logros.Core.Hosting;

public sealed partial class CoreHost
{
    private const string MensajeErrorVinculacion = "No se pudo validar la cuenta. Inténtalo de nuevo.";
    private const string MensajeErrorDesvinculacion = "No se pudo desvincular la cuenta. Inténtalo de nuevo.";

    public async Task<T> RunCancellableAsync<T>(Func<LogrosCore, CancelToken, T> op, CancellationToken ct = default)
    {
        ct.ThrowIfCancellationRequested();
        return await EjecutarAsync(core =>
        {
            using var token = new CancelToken();
            using var registro = ct.Register(token.Cancel);
            using var registroCierre = _cierre.Token.Register(token.Cancel);
            try
            {
                return op(core, token);
            }
            catch (CoreException.Cancelled)
            {
                throw new OperationCanceledException(ct);
            }
        }, ct).ConfigureAwait(false);
    }

    public Task<IReadOnlyList<PlatformSyncOutcome>> SyncAllAsync(CancellationToken ct = default) =>
        RunCancellableAsync<IReadOnlyList<PlatformSyncOutcome>>((core, token) => core.SyncAll(token), ct);

    public Task SyncArtOnlyAsync(uint? limit = null, CancellationToken ct = default) =>
        RunCancellableAsync((core, token) =>
        {
            core.SyncArtOnly(limit, token);
            return true;
        }, ct);

    public Task<LinkResult> LinkRetroAchievementsAsync(string username, string apiKey, CancellationToken ct = default) =>
        VincularAsync((core, token) => core.LinkRetroachievements(username, apiKey, token), ct);

    public Task<LinkResult> LinkSteamAsync(string profileInput, string apiKey, CancellationToken ct = default) =>
        VincularAsync((core, token) => core.LinkSteam(profileInput, apiKey, token), ct);

    public Task<LinkResult> LinkPsnWithNpssoAsync(string input, CancellationToken ct = default) =>
        VincularAsync((core, token) => core.LinkPsnWithNpsso(input, token), ct);

    public Task<LinkResult> LinkPsnWithCodeAsync(string code, CancellationToken ct = default) =>
        VincularAsync((core, token) => core.LinkPsnWithCode(code, token), ct);

    public Task<XboxLinkStep> StartXboxLinkAsync(CancellationToken ct = default) =>
        ResultadoSeguroAsync(RunCancellableAsync((core, token) => core.StartXboxLink(token), ct),
            new XboxLinkStep.Error(MensajeErrorVinculacion));

    public Task<LinkResult> FinishXboxLinkAsync(CancellationToken ct = default) =>
        VincularAsync((core, token) => core.FinishXboxLink(token), ct);

    public Task<LinkResult> UnlinkAsync(Platform platform) =>
        ResultadoSeguroAsync(ReadAsync(core => core.Unlink(platform)), new LinkResult.Error(MensajeErrorDesvinculacion));

    private Task<LinkResult> VincularAsync(Func<LogrosCore, CancelToken, LinkResult> operacion, CancellationToken ct) =>
        ResultadoSeguroAsync(RunCancellableAsync(operacion, ct), new LinkResult.Error(MensajeErrorVinculacion));

    private static async Task<T> ResultadoSeguroAsync<T>(Task<T> operacion, T resultadoDeError)
    {
        try
        {
            return await operacion.ConfigureAwait(false);
        }
        catch (Exception error) when (error is not OperationCanceledException)
        {
            return resultadoDeError;
        }
    }
}
