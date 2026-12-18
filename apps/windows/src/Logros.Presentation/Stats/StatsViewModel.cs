// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/stats/StatsViewModel.kt.
using CommunityToolkit.Mvvm.ComponentModel;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Infrastructure;

namespace Logros.Presentation.Stats;

public sealed record StatsSnapshot(Platform? Filter, StatGameInput[] Games, StatUnlockInput[] Unlocks);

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
    public StatsSnapshot? Snapshot { get; private set; }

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
        var juegosFiltrados = selección.Plataforma is { } filtro
            ? juegos.Where(j => j.Key.Platform == filtro).ToArray()
            : juegos;
        return new(selección, informe, new StatsSnapshot(selección.Plataforma, juegosFiltrados, desbloqueos));
    }

    private void AplicarInforme(Resultado resultado)
    {
        lock (_actualización)
        {
            if (_cerrado || !ReferenceEquals(resultado.Selección, _selección))
                return;

            Snapshot = resultado.Instantánea;

            // La sincronización avisa por cada juego que guarda. Publicar un informe idéntico haría
            // que la página recreara todos sus gráficos y parpadeara.
            if (Report is { } actual && MismoInforme(actual, resultado.Informe))
                return;

            Report = resultado.Informe;
            OnPropertyChanged(nameof(Report));
        }
    }

    // Los records comparan sus arrays por referencia: primero se comparan por contenido y después
    // se igualan para que `==` cubra el resto de los campos.
    private static bool MismoInforme(StatsReport a, StatsReport b) =>
        a.GamesByCategory.SequenceEqual(b.GamesByCategory) &&
        a.UnlocksByPlatform.SequenceEqual(b.UnlocksByPlatform) &&
        a.CompletionBuckets.SequenceEqual(b.CompletionBuckets) &&
        a.Ranks.SequenceEqual(b.Ranks) &&
        a.MonthlyActivity.SequenceEqual(b.MonthlyActivity) &&
        a.CumulativeProgression.SequenceEqual(b.CumulativeProgression) &&
        a.CumulativeTimeline.SequenceEqual(b.CumulativeTimeline) &&
        MismaActividadHoraria(a.TimeOfDay, b.TimeOfDay) &&
        a.Highlights.RarestUnlocks.SequenceEqual(b.Highlights.RarestUnlocks) &&
        a.Rarity.Slices.SequenceEqual(b.Rarity.Slices) &&
        a.PlatformBreakdown.PsnTrophies.SequenceEqual(b.PlatformBreakdown.PsnTrophies) &&
        a.PlatformBreakdown.RaAwards.SequenceEqual(b.PlatformBreakdown.RaAwards) &&
        MismaEvolución(a.PsnLevelTimeline, b.PsnLevelTimeline) &&
        a with
        {
            GamesByCategory = b.GamesByCategory,
            UnlocksByPlatform = b.UnlocksByPlatform,
            CompletionBuckets = b.CompletionBuckets,
            Ranks = b.Ranks,
            MonthlyActivity = b.MonthlyActivity,
            CumulativeProgression = b.CumulativeProgression,
            CumulativeTimeline = b.CumulativeTimeline,
            TimeOfDay = b.TimeOfDay,
            Highlights = a.Highlights with { RarestUnlocks = b.Highlights.RarestUnlocks },
            Rarity = a.Rarity with { Slices = b.Rarity.Slices },
            PlatformBreakdown = a.PlatformBreakdown with
            {
                PsnTrophies = b.PlatformBreakdown.PsnTrophies,
                RaAwards = b.PlatformBreakdown.RaAwards,
            },
            PsnLevelTimeline = b.PsnLevelTimeline,
        } == b;

    private static bool MismaActividadHoraria(TimeOfDayActivity a, TimeOfDayActivity b) =>
        a.Hours.SequenceEqual(b.Hours) &&
        a.Periods.SequenceEqual(b.Periods) &&
        a with { Hours = b.Hours, Periods = b.Periods } == b;

    private static bool MismaEvolución(PsnLevelTimeline? a, PsnLevelTimeline? b) =>
        a is null || b is null
            ? a is null && b is null
            : a.Milestones.SequenceEqual(b.Milestones) && a with { Milestones = b.Milestones } == b;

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
    private sealed record Resultado(Selección Selección, StatsReport Informe, StatsSnapshot Instantánea);
}
