// Puerto de apps/android/shared/ui/src/desktopTest/kotlin/dev/logros/ui/sync/SyncMessagesTest.kt
using Logros.Core.Ffi;
using Xunit;
using static Logros.Presentation.Sync.SyncTexts;

namespace Logros.Presentation.Tests;

public class SyncTextsTests
{
    [Fact]
    public void ReportsErrorsAndSkippedGames()
    {
        PlatformSyncOutcome[] resultados =
        [
            new(Platform.Psn, new PlatformSyncResult.Failed(new ConnectorFailure.Unauthorized("Clave inválida"))),
            new(Platform.RetroAchievements, new PlatformSyncResult.Ok(4, 3)),
        ];
        Assert.Equal(["Clave inválida", "3 juegos omitidos"], SyncMessages(resultados));
    }

    [Fact]
    public void SingularAndNothingToReport()
    {
        Assert.Equal(["1 juego omitido"], SyncMessages([Exito(0, 1)]));
        Assert.Empty(SyncMessages([Exito(2)]));
    }

    [Fact]
    public void StatusAfterSuccessfulSync()
    {
        PlatformSyncOutcome[] resultados = [Exito(0)];
        Assert.Equal("Sincronizado. Aún no hay juegos en tu cuenta.", SyncStatus(resultados, 0));
        Assert.Equal("Sincronizado: 2 juegos", SyncStatus(resultados, 2));
        Assert.Equal("Sincronizado: 1 juego", SyncStatus(resultados, 1));
    }

    [Fact]
    public void StatusWhenNothingSyncedOrFailed()
    {
        Assert.Equal("No hay cuentas vinculadas para sincronizar.", SyncStatus([], 0));
        Assert.Null(SyncStatus([new(Platform.RetroAchievements,
            new PlatformSyncResult.Failed(new ConnectorFailure.Unauthorized("x")))], 0));
    }

    [Fact]
    public void StoppedSyncIsNotAnErrorAndHasItsOwnStatus()
    {
        PlatformSyncOutcome[] resultados = [Exito(1), new(Platform.Steam, new PlatformSyncResult.Stopped())];
        Assert.Empty(SyncMessages(resultados));
        Assert.Equal(SyncStoppedMessage, SyncStatus(resultados, 3));
    }

    [Fact]
    public void ProgressTextShowsCountWhenKnown()
    {
        Assert.Equal("Sincronizando…", SyncProgressText(new SyncProgress(null, 0, 0)));
        Assert.Equal("Sincronizando 3/10", SyncProgressText(new SyncProgress(Platform.Steam, 3, 10)));
    }

    [Fact]
    public void PlatformAndArtRunProgressTexts()
    {
        Assert.Equal("En espera", PlatformRunProgressText(Progreso(SyncPhase.Pending)));
        Assert.Equal("Perfil…", PlatformRunProgressText(Progreso(SyncPhase.Profile)));
        Assert.Equal("Lista de juegos…", PlatformRunProgressText(Progreso(SyncPhase.Games)));
        Assert.Equal("Detalles 2/5", PlatformRunProgressText(Progreso(SyncPhase.Details) with { Done = 2, Total = 5 }));
        Assert.Equal("Al día", PlatformRunProgressText(Progreso(SyncPhase.Done)));
        Assert.Equal("1 juego actualizado", PlatformRunProgressText(Progreso(SyncPhase.Done) with { GamesUpdated = 1 }));
        Assert.Equal("3 juegos actualizados", PlatformRunProgressText(Progreso(SyncPhase.Done) with { GamesUpdated = 3 }));
        Assert.Equal("Completado (2 omitidos)", PlatformRunProgressText(Progreso(SyncPhase.Done) with { Skipped = 2 }));
        Assert.Equal("Clave inválida", PlatformRunProgressText(Progreso(SyncPhase.Failed) with
        {
            Error = new ConnectorFailure.Unauthorized("Clave inválida"),
        }));
        Assert.Equal("Sin conexión. Revisa tu internet e inténtalo de nuevo.",
            PlatformRunProgressText(Progreso(SyncPhase.Failed) with { Error = new ConnectorFailure.Network() }));
        Assert.Equal("Error al sincronizar",
            PlatformRunProgressText(Progreso(SyncPhase.Failed) with { Error = new ConnectorFailure.Unexpected() }));
        Assert.Equal("Detenida", PlatformRunProgressText(Progreso(SyncPhase.Stopped)));

        Assert.Null(ArtRunProgressText(new ArtRunProgress(false, 2, 2)));
        Assert.Equal("Buscando arte…", ArtRunProgressText(new ArtRunProgress(true, 0, 0)));
        Assert.Equal("Arte 3/10", ArtRunProgressText(new ArtRunProgress(true, 3, 10)));
    }

    private static PlatformSyncOutcome Exito(int actualizados, int omitidos = 0) =>
        new(Platform.RetroAchievements, new PlatformSyncResult.Ok(actualizados, omitidos));

    private static PlatformRunProgress Progreso(SyncPhase fase) => new(Platform.Psn, fase, 0, 0, 0, 0, null);
}
