// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeViewModel.kt.
using CommunityToolkit.Mvvm.ComponentModel;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Logros.Presentation.Infrastructure;

namespace Logros.Presentation.Home;

public sealed class HomeViewModel : ObservableObject, IDisposable
{
    private readonly TimeProvider _reloj;
    private readonly TimeZoneInfo _zona;
    private readonly LiveReload<DatosDeInicio> _recarga;
    private readonly ITimer _minuto;
    private readonly Lock _actualización = new();
    private DatosDeInicio? _datos;
    private GameKey? _destacadoElegido;
    private bool _cerrado;

    public HomeViewModel(CoreHost host, IUiDispatcher ui, TimeProvider time, TimeZoneInfo? zone = null)
    {
        _reloj = time;
        _zona = zone ?? TimeZoneInfo.Local;
        _recarga = new(host, ui,
            [DataTopic.Accounts, DataTopic.Games, DataTopic.Achievements, DataTopic.SyncState, DataTopic.SyncErrors,
                DataTopic.GameArt, DataTopic.Settings],
            Leer, Aplicar);
        var minuto = TimeSpan.FromMinutes(1);
        _minuto = time.CreateTimer(_ => ui.Post(ActualizarPorTiempo), null, minuto, minuto);
    }

    public HomeUi? State { get; private set; }
    public int FeaturedIndex => State?.FeaturedIndex ?? 0;

    public void StepFeatured(int by)
    {
        lock (_actualización)
        {
            if (_cerrado || State is not { Featured.Count: > 0 } estado)
                return;

            var actual = ÍndiceDe(estado.Featured, _destacadoElegido) ?? estado.FeaturedIndex;
            var siguiente = (int)Math.Clamp((long)actual + by, 0, estado.Featured.Count - 1);
            _destacadoElegido = estado.Featured[siguiente].Key;
            if (siguiente != actual)
                Publicar(estado with { FeaturedIndex = siguiente });
        }
    }

    public void ResetFeatured()
    {
        lock (_actualización)
        {
            if (_cerrado)
                return;

            _destacadoElegido = null;
            if (State is { FeaturedIndex: > 0 } estado)
                Publicar(estado with { FeaturedIndex = 0 });
        }
    }

    public void Dispose()
    {
        lock (_actualización)
            _cerrado = true;
        _minuto.Dispose();
        _recarga.Dispose();
    }

    private DatosDeInicio Leer(LogrosCore core)
    {
        var desde = HomeLogic.WeeklySince(Ahora(), _zona);
        var juegos = core.GameList();
        // Solo los destacados muestran banner: se leen sus otras fuentes para no depender solo de SteamGridDB.
        var banners = HomeLogic.FeaturedCandidates(juegos)
            .ToDictionary(juego => juego.Game.Key, juego => BannerSources.Read(core, juego.Game.Key));
        return new(core.Accounts(), juegos, core.SyncStates().ToDictionary(estado => estado.Platform, estado => estado.AtMs),
            core.SyncErrors().ToDictionary(error => error.Platform, error => error.Error),
            core.FoundArt().ToDictionary(entrada => entrada.Key, entrada => entrada.Art),
            core.RecentUnlocks(HomeLogic.ActivityLimit), core.UnlockTimesSince(desde), desde,
            core.UserPreferences().PrimaryPlatform, banners);
    }

    private void Aplicar(DatosDeInicio datos)
    {
        lock (_actualización)
        {
            if (_cerrado)
                return;

            var estado = ConstruirEstado(datos, Ahora());
            _datos = datos;
            Publicar(estado);
        }
    }

    private void ActualizarPorTiempo()
    {
        lock (_actualización)
        {
            if (_cerrado || _datos is not { } datos)
                return;

            var ahora = Ahora();
            // Entre semanas, el reloj actualiza los textos con los datos que ya están en memoria.
            if (HomeLogic.WeeklySince(ahora, _zona) == datos.Desde)
                Publicar(ConstruirEstado(datos, ahora));
            else
                _ = _recarga.RefreshAsync();
        }
    }

    private HomeUi ConstruirEstado(DatosDeInicio datos, long ahora)
    {
        var semanas = HomeLogic.WeeklyCounts(datos.Fechas, ahora, _zona);
        var estado = HomeLogic.BuildHomeUi(datos.Cuentas, datos.Juegos, datos.Sincronizaciones,
            datos.Errores, ahora, datos.Arte, datos.Recientes, semanas, datos.Principal, datos.Banners);
        var índice = _destacadoElegido is null ? 0
            : ÍndiceDe(estado.Featured, _destacadoElegido) ?? Math.Min(FeaturedIndex, Math.Max(0, estado.Featured.Count - 1));
        return estado with { FeaturedIndex = índice };
    }

    private void Publicar(HomeUi estado)
    {
        var anterior = State;
        if (anterior is not null)
        {
            estado = estado with
            {
                Recent = ConservarSiIgual(anterior.Recent, estado.Recent),
                Alerts = ConservarSiIgual(anterior.Alerts, estado.Alerts),
                Featured = ConservarSiIgual(anterior.Featured, estado.Featured),
                WeeklyActivity = ConservarSiIgual(anterior.WeeklyActivity, estado.WeeklyActivity),
                Activity = ConservarSiIgual(anterior.Activity, estado.Activity),
                Platforms = ConservarSiIgual(anterior.Platforms, estado.Platforms),
            };
            if (anterior == estado)
                return;
        }

        State = estado;
        OnPropertyChanged(nameof(State));
        if ((anterior?.FeaturedIndex ?? 0) != estado.FeaturedIndex)
            OnPropertyChanged(nameof(FeaturedIndex));
    }

    private static IReadOnlyList<T> ConservarSiIgual<T>(IReadOnlyList<T> anterior, IReadOnlyList<T> nueva) =>
        anterior.SequenceEqual(nueva) ? anterior : nueva;

    private long Ahora() => _reloj.GetUtcNow().ToUnixTimeMilliseconds();

    private static int? ÍndiceDe(IReadOnlyList<FeaturedUi> destacados, GameKey? clave)
    {
        if (clave is null)
            return null;

        for (var i = 0; i < destacados.Count; i++)
        {
            if (destacados[i].Key == clave)
                return i;
        }

        return null;
    }

    private sealed record DatosDeInicio(
        Account[] Cuentas, GameListEntry[] Juegos, Dictionary<Platform, long> Sincronizaciones,
        Dictionary<Platform, SyncError> Errores, Dictionary<GameKey, GameArt> Arte,
        RecentUnlock[] Recientes, long[] Fechas, long Desde, Platform? Principal,
        Dictionary<GameKey, BannerSources> Banners);
}
