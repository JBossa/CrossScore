// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/StatsViewModel.kt.
using CommunityToolkit.Mvvm.ComponentModel;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;

namespace Logros.Presentation.Stats;

public sealed class StatsViewModel : ObservableObject, IDisposable
{
    private static readonly Platform[] Orden = [Platform.Psn, Platform.Steam, Platform.RetroAchievements, Platform.Xbox];
    private readonly TimeProvider _reloj;
    private readonly string _zonaCore;
    private readonly LiveReload<Resultado> _informe;
    private readonly LiveReload<Platform[]> _cuentas;
    private readonly Lock _actualización = new();
    private Selección _selección = new(null);
    private bool _cerrado;

    public StatsViewModel(CoreHost host, IUiDispatcher ui, TimeProvider time, TimeZoneInfo? zone = null)
    {
        _reloj = time;
        _zonaCore = ZoneIds.ToCoreZoneId(zone ?? TimeZoneInfo.Local);
        _informe = new(host, ui, [DataTopic.Games, DataTopic.Achievements, DataTopic.GameArt],
            LeerInforme, AplicarInforme);
        _cuentas = new(host, ui, [DataTopic.Accounts],
            core =>
            {
                var vinculadas = core.Accounts().Select(cuenta => cuenta.Platform).ToHashSet();
                return Orden.Where(vinculadas.Contains).ToArray();
            }, AplicarPlataformas);
    }

    public Platform? SelectedPlatform => Volatile.Read(ref _selección).Plataforma;
    public IReadOnlyList<Platform> AvailablePlatforms { get; private set; } = [];
    public StatsReport? Report { get; private set; }

    public void SetPlatform(Platform? platform)
    {
        lock (_actualización)
        {
            if (!_cerrado)
                Seleccionar(platform);
        }
    }

    public void Dispose()
    {
        lock (_actualización)
            _cerrado = true;
        _cuentas.Dispose();
        _informe.Dispose();
    }

    private void Seleccionar(Platform? plataforma)
    {
        if (SelectedPlatform == plataforma)
            return;

        Volatile.Write(ref _selección, new(plataforma));
        _ = _informe.RefreshAsync();
        OnPropertyChanged(nameof(SelectedPlatform));
    }

    // LiveReload ejecuta la consulta y el cálculo en el Task.Run de CoreHost.ReadAsync.
    private Resultado LeerInforme(LogrosCore core)
    {
        var selección = Volatile.Read(ref _selección);
        var arte = core.FoundArt().ToDictionary(entrada => entrada.Key, entrada => entrada.Art);
        var juegos = core.GameList()
            .Select(juego => StatsInputs.ToStatGameInput(juego, arte.GetValueOrDefault(juego.Game.Key))).ToArray();
        var desbloqueos = core.UnlockStats(selección.Plataforma).Select(StatsInputs.ToStatUnlockInput).ToArray();
        var informe = LogrosFfiMethods.BuildStatsReport(selección.Plataforma, juegos, desbloqueos,
            _reloj.GetUtcNow().ToUnixTimeMilliseconds(), _zonaCore);
        return new(selección, informe);
    }

    private void AplicarInforme(Resultado resultado)
    {
        lock (_actualización)
        {
            if (_cerrado || !ReferenceEquals(resultado.Selección, _selección))
                return;

            Report = resultado.Informe;
            OnPropertyChanged(nameof(Report));
        }
    }

    private void AplicarPlataformas(Platform[] plataformas)
    {
        lock (_actualización)
        {
            if (_cerrado)
                return;

            var cambiaron = !AvailablePlatforms.SequenceEqual(plataformas);
            if (cambiaron)
                AvailablePlatforms = plataformas;
            if (SelectedPlatform is { } plataforma && !plataformas.Contains(plataforma))
                Seleccionar(null);
            if (cambiaron)
                OnPropertyChanged(nameof(AvailablePlatforms));
        }
    }

    private sealed record Selección(Platform? Plataforma);
    private sealed record Resultado(Selección Selección, StatsReport Informe);
}
