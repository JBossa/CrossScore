// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/sync/SyncTexts.kt.
// Aviso de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/sync/SyncController.kt
// y texto de red de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/RaLinkViewModel.kt.
using Logros.Core.Ffi;
using static System.FormattableString;

namespace Logros.Presentation.Sync;

public sealed record SyncNotice(string Text, bool IsError = false);

public static class SyncTexts
{
    public const string SyncStoppedMessage = "Sincronización detenida por un cambio de cuenta; se completará en la próxima.";
    public const string NetworkErrorMessage = "Sin conexión. Revisa tu internet e inténtalo de nuevo.";
    private const string ErrorDeSincronización = "Error al sincronizar";

    public static string PercentLabel(double? percent)
    {
        if (percent is not double valor)
            return "—";
        if (double.IsNaN(valor))
            throw new ArgumentOutOfRangeException(nameof(percent));

        // roundToInt de Kotlin redondea los empates hacia el entero mayor.
        var entero = Math.Floor(valor);
        var redondeado = valor - entero >= 0.5 ? entero + 1 : entero;
        if (valor < 100)
            redondeado = Math.Min(redondeado, 99);
        return Invariant($"{int.CreateSaturating(redondeado)}%");
    }

    public static string SyncErrorMessage(ConnectorFailure error) => error switch
    {
        ConnectorFailure.Unauthorized { Message: string mensaje } => mensaje,
        ConnectorFailure.Network => NetworkErrorMessage,
        _ => ErrorDeSincronización,
    };

    public static IReadOnlyList<string> SyncMessages(IReadOnlyList<PlatformSyncOutcome> results)
    {
        var mensajes = new List<string>();
        foreach (var resultado in results)
        {
            switch (resultado.Result)
            {
                case PlatformSyncResult.Failed fallo:
                    mensajes.Add(SyncErrorMessage(fallo.Error));
                    break;
                case PlatformSyncResult.Ok { Skipped: 1 }:
                    mensajes.Add("1 juego omitido");
                    break;
                case PlatformSyncResult.Ok { Skipped: > 1 } éxito:
                    mensajes.Add(Invariant($"{éxito.Skipped} juegos omitidos"));
                    break;
            }
        }
        return mensajes;
    }

    public static string? SyncStatus(IReadOnlyList<PlatformSyncOutcome> results, int gameCount)
    {
        if (results.Count == 0)
            return "No hay cuentas vinculadas para sincronizar.";
        if (results.Any(resultado => resultado.Result is PlatformSyncResult.Failed))
            return null;
        if (results.Any(resultado => resultado.Result is PlatformSyncResult.Stopped))
            return SyncStoppedMessage;

        return gameCount switch
        {
            0 => "Sincronizado. Aún no hay juegos en tu cuenta.",
            1 => "Sincronizado: 1 juego",
            _ => Invariant($"Sincronizado: {gameCount} juegos"),
        };
    }

    public static string SyncProgressText(SyncProgress progress) =>
        progress.Total > 0 ? Invariant($"Sincronizando {progress.Done}/{progress.Total}") : "Sincronizando…";

    public static string PlatformRunProgressText(PlatformRunProgress progress) => progress.Phase switch
    {
        SyncPhase.Pending => "En espera",
        SyncPhase.Profile => "Perfil…",
        SyncPhase.Games => "Lista de juegos…",
        SyncPhase.Details => progress.Total > 0 ? Invariant($"Detalles {progress.Done}/{progress.Total}") : "Detalles…",
        SyncPhase.Done when progress.Skipped > 0 => Invariant($"Completado ({progress.Skipped} omitidos)"),
        SyncPhase.Done when progress.GamesUpdated == 1 => "1 juego actualizado",
        SyncPhase.Done when progress.GamesUpdated > 1 => Invariant($"{progress.GamesUpdated} juegos actualizados"),
        SyncPhase.Done => "Al día",
        SyncPhase.Failed => progress.Error is { } fallo ? SyncErrorMessage(fallo) : ErrorDeSincronización,
        SyncPhase.Stopped => "Detenida",
        _ => throw new ArgumentOutOfRangeException(nameof(progress)),
    };

    public static string? ArtRunProgressText(ArtRunProgress art) => art switch
    {
        { Active: false } => null,
        { Total: > 0 } => Invariant($"Arte {art.Done}/{art.Total}"),
        _ => "Buscando arte…",
    };
}
