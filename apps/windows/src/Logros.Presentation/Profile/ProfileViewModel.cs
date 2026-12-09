// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileViewModel.kt
// y de las preferencias de vitrina de apps/android/core-bindings/src/commonMain/kotlin/dev/logros/core/rust/RustCore.kt.
using CommunityToolkit.Mvvm.ComponentModel;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;
using Logros.Presentation.Stats;

namespace Logros.Presentation.Profile;

public sealed class ProfileViewModel : ObservableObject, IDisposable
{
    private readonly CoreHost _host;
    private readonly Platform _plataforma;
    private readonly TimeProvider _reloj;
    private readonly TimeZoneInfo _zona;
    private readonly string _zonaCore;
    private readonly LiveReload<DatosDePerfil> _recarga;
    private int _cerrado;

    public ProfileViewModel(CoreHost host, IUiDispatcher ui, TimeProvider time, Platform platform,
        TimeZoneInfo? zone = null)
    {
        _host = host;
        _plataforma = platform;
        _reloj = time;
        _zona = zone ?? TimeZoneInfo.Local;
        _zonaCore = ZoneIds.ToCoreZoneId(_zona);
        DataTopic[] temas = [DataTopic.Accounts, DataTopic.Games, DataTopic.Achievements, DataTopic.GameArt];
        _recarga = new(host, ui, platform == Platform.Steam ? [.. temas, DataTopic.Settings] : temas, Leer, Aplicar);
    }

    public ProfileUi? State { get; private set; }
    public IReadOnlyList<GameListEntry> ShowcaseCandidates { get; private set; } = [];

    public Task SetShowcaseAsync(IReadOnlyList<string> gameIds)
    {
        if (_plataforma != Platform.Steam || Volatile.Read(ref _cerrado) != 0)
            return Task.CompletedTask;

        var ids = gameIds.ToArray();
        return _host.WriteAsync(core => core.SetSteamShowcase(ids));
    }

    public void Dispose()
    {
        Interlocked.Exchange(ref _cerrado, 1);
        _recarga.Dispose();
    }

    private DatosDePerfil Leer(LogrosCore core)
    {
        var cuenta = core.Accounts().FirstOrDefault(cuenta => cuenta.Platform == _plataforma);
        if (cuenta is null)
            return new(null, []);

        var juegos = core.GameList().Where(entrada => entrada.Game.Key.Platform == _plataforma).ToArray();
        var grupos = core.GameGroupProgress()
            .Where(grupo => grupo.Game.Platform == _plataforma)
            .GroupBy(grupo => grupo.Game)
            .ToDictionary(grupo => grupo.Key, grupo => (IReadOnlyList<GameGroupProgress>)grupo.ToArray());
        var arte = core.FoundArt().ToDictionary(entrada => entrada.Key, entrada => entrada.Art);
        var métricas = LogrosFfiMethods.BuildStatsReport(_plataforma,
            juegos.Select(juego => StatsInputs.ToStatGameInput(juego, arte.GetValueOrDefault(juego.Game.Key))).ToArray(),
            core.UnlockStats(_plataforma).Select(StatsInputs.ToStatUnlockInput).ToArray(),
            _reloj.GetUtcNow().ToUnixTimeMilliseconds(), _zonaCore);
        var esSteam = _plataforma == Platform.Steam;
        var ids = esSteam ? core.UserPreferences().SteamShowcaseGameIds : [];
        var candidatos = esSteam ? ProfileLogic.EligibleSteamShowcaseGames(juegos) : [];
        return new(ProfileLogic.BuildProfileUi(cuenta, juegos, _zona, arte, ids, métricas, grupos), candidatos);
    }

    private void Aplicar(DatosDePerfil datos)
    {
        if (Volatile.Read(ref _cerrado) != 0)
            return;

        var publicarEstado = State is not null || datos.Estado is not null;
        var publicarCandidatos = ShowcaseCandidates.Count > 0 || datos.Candidatos.Count > 0;
        State = datos.Estado;
        ShowcaseCandidates = datos.Candidatos;
        if (publicarEstado)
            OnPropertyChanged(nameof(State));
        if (publicarCandidatos)
            OnPropertyChanged(nameof(ShowcaseCandidates));
    }

    private sealed record DatosDePerfil(ProfileUi? Estado, IReadOnlyList<GameListEntry> Candidatos);
}
