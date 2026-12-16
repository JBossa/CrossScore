// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/home/HomeLogic.kt.
using System.Collections.Frozen;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Logros.Presentation.Shell;
using Logros.Presentation.Sync;
using static System.FormattableString;

namespace Logros.Presentation.Home;

public sealed record HomeKpis(
    string MeanCompletion, string PlatinumOrFull, string Completed, string TotalUnlocks, double? MeanPercent);

public sealed record RecentTileUi(
    GameKey Key, string Title, string? CoverUrl, Platform Platform, string Caption, double? Percent, string? PortraitUrl = null,
    bool IsCompleted = false)
{
    public string AccessibleName => IsCompleted ? $"{Title} · Completado" : Title;
    public double ProgressValue => Percent.GetValueOrDefault();
}

public sealed record FeaturedUi(
    GameKey Key, string Title, Platform Platform, string? HeroUrl, string? LogoUrl, double? Percent, string ProgressText,
    bool IsCompleted = false);

public sealed record ActivityRowUi(
    string Id, GameKey Key, string Name, string? IconUrl, string GameAndPlatform, string? PointsText, string AgoText,
    AchievementDetailSource Logro);

public sealed record PlatformSummaryUi(Platform Platform, string Username, string? AvatarUrl, string Line, float Completion);

public sealed record NextGoalUi(GameKey Key, string Title, string? PortraitUrl, string Text, float Fraction);

public sealed record SyncAlertUi(Platform Platform, string Message);

public sealed record HomeUi(
    string StatusText,
    string? BackgroundVideoUrl,
    string? BackgroundImageUrl,
    HomeKpis Kpis,
    IReadOnlyList<RecentTileUi> Recent,
    IReadOnlyList<SyncAlertUi> Alerts,
    IReadOnlyList<FeaturedUi>? Featured = null,
    IReadOnlyList<int>? WeeklyActivity = null,
    IReadOnlyList<ActivityRowUi>? Activity = null,
    IReadOnlyList<PlatformSummaryUi>? Platforms = null,
    NextGoalUi? NextGoal = null,
    string? Greeting = null,
    int FeaturedIndex = 0)
{
    private static readonly IReadOnlyList<int> SemanasVacías = Array.AsReadOnly(new int[HomeLogic.Weeks]);

    public IReadOnlyList<FeaturedUi> Featured { get; init; } = Featured ?? [];
    public IReadOnlyList<int> WeeklyActivity { get; init; } = WeeklyActivity ?? SemanasVacías;
    public IReadOnlyList<ActivityRowUi> Activity { get; init; } = Activity ?? [];
    public IReadOnlyList<PlatformSummaryUi> Platforms { get; init; } = Platforms ?? [];

    // La clave sigue a la selección al copiar el estado con otro índice o lista.
    public GameKey? FeaturedKey => FeaturedIndex >= 0 && FeaturedIndex < Featured.Count ? Featured[FeaturedIndex].Key : null;
}

public static class HomeLogic
{
    public const int Weeks = 12;
    public const int ActivityLimit = 6;
    private const int LímiteRecientes = 12;
    private const int LímiteDestacados = 5;
    private static readonly Platform[] OrdenDePlataformas = [Platform.Psn, Platform.Steam, Platform.RetroAchievements, Platform.Xbox];

    public static IReadOnlyList<int> WeeklyCounts(IReadOnlyList<long> times, long now, TimeZoneInfo zone, int weeks = Weeks)
    {
        ArgumentOutOfRangeException.ThrowIfNegative(weeks);
        var inicio = InicioSemanal(now, zone, weeks);
        var conteos = new int[weeks];
        foreach (var instante in times)
        {
            var día = Instants.ToLocalDate(instante, zone).DayNumber - inicio.DayNumber;
            if (día >= 0 && día / 7 < weeks)
                conteos[día / 7]++;
        }
        return conteos;
    }

    public static long WeeklySince(long now, TimeZoneInfo zone, int weeks = Weeks) =>
        Instants.AtStartOfDay(InicioSemanal(now, zone, weeks), zone);

    public static string? PointsText(Platform platform, Tier? tier, int? points)
    {
        if (platform == Platform.Psn)
            return tier switch
            {
                Tier.Platinum => "Platino",
                Tier.Gold => "Oro",
                Tier.Silver => "Plata",
                Tier.Bronze => "Bronce",
                _ => null,
            };

        return points is int valor && Format.PointsUnit(platform) is string unidad ? Invariant($"+{valor} {unidad}") : null;
    }

    public static NextGoalUi? NextGoal(IReadOnlyList<GameListEntry> games, IReadOnlyDictionary<GameKey, GameArt> art)
    {
        // MinBy conserva el primer juego en caso de empate, según el orden de actividad del repositorio.
        var próximo = games.Select(juego => new { Juego = juego, Progreso = GameListLogic.TotalProgress(juego) })
            .Where(fila => fila.Progreso.Earned > 0 && fila.Progreso.Earned < fila.Progreso.Total)
            .Where(fila => !GameListLogic.Completado(fila.Juego))
            .MinBy(fila => fila.Progreso.Total - fila.Progreso.Earned);
        if (próximo is null)
            return null;

        var juego = próximo.Juego.Game;
        var progreso = próximo.Progreso;
        var faltan = progreso.Total - progreso.Earned;
        var texto = faltan == 1 ? $"Te falta 1 logro para completar {juego.Title}"
            : Invariant($"Te faltan {faltan} logros para completar {juego.Title}");
        return new NextGoalUi(juego.Key, juego.Title, GameListLogic.PortraitArt(art.GetValueOrDefault(juego.Key)),
            texto, (float)progreso.Earned / progreso.Total);
    }

    public static Account? MainIdentity(IReadOnlyList<Account> accounts, Platform? preferred = null) =>
        accounts.FirstOrDefault(cuenta => cuenta.Platform == preferred) ?? CuentasOrdenadas(accounts).FirstOrDefault();

    public static HomeUi BuildHomeUi(
        IReadOnlyList<Account> accounts,
        IReadOnlyList<GameListEntry> games,
        IReadOnlyDictionary<Platform, long> syncStates,
        IReadOnlyDictionary<Platform, SyncError> errors,
        long now,
        IReadOnlyDictionary<GameKey, GameArt>? art = null,
        IReadOnlyList<RecentUnlock>? unlocks = null,
        IReadOnlyList<int>? weekly = null,
        Platform? preferredPrimary = null,
        IReadOnlyDictionary<GameKey, BannerSources>? banners = null)
    {
        var ordenadas = CuentasOrdenadas(accounts).ToArray();
        var identidad = MainIdentity(accounts, preferredPrimary);
        var steam = ordenadas.FirstOrDefault(cuenta => cuenta.Platform == Platform.Steam);
        var arte = art ?? FrozenDictionary<GameKey, GameArt>.Empty;
        var otrosBanners = banners ?? FrozenDictionary<GameKey, BannerSources>.Empty;
        var recientes = Recientes(games).Take(LímiteRecientes).ToArray();
        return new HomeUi(
            StatusText: Estado(ordenadas.Length, syncStates.Values.Select(fecha => (long?)fecha).Max(), now),
            BackgroundVideoUrl: steam?.NativeStats.GetValueOrDefault("backgroundMp4"),
            BackgroundImageUrl: steam?.NativeStats.GetValueOrDefault("backgroundImage"),
            Kpis: Indicadores(games),
            Recent: recientes.Select(juego => TarjetaReciente(juego, arte.GetValueOrDefault(juego.Game.Key))).ToArray(),
            Alerts: OrdenDePlataformas.Where(errors.ContainsKey)
                .Select(plataforma => new SyncAlertUi(plataforma, MensajeDeAlerta(plataforma, errors[plataforma]))).ToArray(),
            Featured: FeaturedCandidates(recientes)
                .Select(juego => Destacado(juego, arte.GetValueOrDefault(juego.Game.Key),
                    otrosBanners.GetValueOrDefault(juego.Game.Key))).ToArray(),
            WeeklyActivity: weekly,
            Activity: FilasDeActividad(unlocks ?? [], now),
            Platforms: ordenadas.Select(cuenta => ResumenDePlataforma(cuenta, games)).ToArray(),
            NextGoal: NextGoal(games, arte),
            Greeting: identidad is null ? null : $"Hola, {identidad.Username}");
    }

    private static DateOnly InicioSemanal(long ahora, TimeZoneInfo zona, int semanas)
    {
        var hoy = Instants.ToLocalDate(ahora, zona);
        var díasDesdeElLunes = ((int)hoy.DayOfWeek + 6) % 7;
        return hoy.AddDays(-díasDesdeElLunes - (semanas - 1) * 7);
    }

    internal static IEnumerable<Account> CuentasOrdenadas(IReadOnlyList<Account> cuentas) =>
        OrdenDePlataformas.Select(plataforma => cuentas.FirstOrDefault(cuenta => cuenta.Platform == plataforma)).OfType<Account>();

    private static string Estado(int cantidad, long? última, long ahora)
    {
        var plataformas = cantidad == 1 ? "1 plataforma" : Invariant($"{cantidad} plataformas");
        return última is null ? $"{plataformas} · sin sincronizar" : $"{plataformas} · sincronizado hace {ShellLogic.SyncAgo(última, ahora)}";
    }

    private static HomeKpis Indicadores(IReadOnlyList<GameListEntry> juegos)
    {
        var media = GameListLogic.MediaDeObtención(juegos);
        var platinos = juegos.Count(juego =>
            juego.PlatinumAtMs.HasValue || LogrosFfiMethods.IsCompleted(juego.Base, false, juego.RaAward?.Kind));
        var completos = juegos.Count(GameListLogic.TotalmenteCompletado);
        var desbloqueos = juegos.Sum(juego => (long)juego.Base.Earned + juego.Dlc.Earned);
        return new HomeKpis(SyncTexts.PercentLabel(media), Format.FormatThousands(platinos), Format.FormatThousands(completos),
            Format.FormatThousands(desbloqueos), media);
    }

    private static RecentTileUi TarjetaReciente(GameListEntry entrada, GameArt? arte)
    {
        var juego = entrada.Game;
        var porcentaje = Format.ProgressPercent(GameListLogic.TotalProgress(entrada));
        var plataforma = juego.SubPlatform ?? Labels.PlatformLabel(juego.Key.Platform);
        return new RecentTileUi(juego.Key, juego.Title, juego.CoverUrl, juego.Key.Platform,
            $"{plataforma} · {SyncTexts.PercentLabel(porcentaje)}", porcentaje, GameListLogic.PortraitArt(arte),
            GameListLogic.Completado(entrada));
    }

    /// <summary>Juegos del carrusel destacado: los <c>LímiteDestacados</c> con actividad más reciente.</summary>
    public static IEnumerable<GameListEntry> FeaturedCandidates(IEnumerable<GameListEntry> games) =>
        Recientes(games).Take(LímiteDestacados);

    private static IEnumerable<GameListEntry> Recientes(IEnumerable<GameListEntry> games) =>
        games.Where(juego => juego.LastActivityAtMs.HasValue);

    private static FeaturedUi Destacado(GameListEntry entrada, GameArt? arte, BannerSources? banners)
    {
        var juego = entrada.Game;
        var total = GameListLogic.TotalProgress(entrada);
        var porcentaje = Format.ProgressPercent(total);
        var progreso = total.Total > 0
            ? Invariant($"{SyncTexts.PercentLabel(porcentaje)} · {total.Earned}/{total.Total}")
            : Invariant($"{total.Earned} logros");
        // El mismo banner que la ficha del juego, no solo el de SteamGridDB.
        var banner = banners?.Resolve(arte?.HeroUrl) ?? arte?.HeroUrl;
        return new FeaturedUi(juego.Key, juego.Title, juego.Key.Platform, banner, arte?.LogoUrl, porcentaje, progreso,
            GameListLogic.Completado(entrada));
    }

    private static IReadOnlyList<ActivityRowUi> FilasDeActividad(IReadOnlyList<RecentUnlock> logros, long ahora)
    {
        var vistas = new Dictionary<string, int>(StringComparer.Ordinal);
        return logros.Take(ActivityLimit).Select(logro =>
        {
            var plataforma = logro.Game.Platform;
            var clave = Invariant($"{plataforma.ToString().ToUpperInvariant()}:{logro.Game.ExternalId}:{logro.Key.ExternalId}:{logro.AtMs}");
            var veces = vistas[clave] = vistas.GetValueOrDefault(clave) + 1;
            return new ActivityRowUi(
                veces == 1 ? clave : Invariant($"{clave}#{veces}"), logro.Game, logro.Name, logro.IconUrl,
                $"{logro.GameTitle} · {Labels.PlatformLabel(plataforma)}",
                PointsText(plataforma, logro.Tier, logro.Points), $"hace {ShellLogic.SyncAgo(logro.AtMs, ahora)}",
                new AchievementDetailSource(logro.Key, logro.Name, logro.GameTitle, logro.IconUrl, logro.Tier, logro.Points, logro.AtMs));
        }).ToArray();
    }

    private static PlatformSummaryUi ResumenDePlataforma(Account cuenta, IReadOnlyList<GameListEntry> juegos)
    {
        var propios = juegos.Where(juego => juego.Game.Key.Platform == cuenta.Platform).ToArray();
        string? Dato(string clave, string prefijo = "", string sufijo = "") =>
            Format.IntStat(cuenta, clave) is int valor ? $"{prefijo}{Format.FormatThousands(valor)}{sufijo}" : null;

        string?[] partes = cuenta.Platform switch
        {
            Platform.Psn => [Dato("level", "Nivel "), Dato("platinum", "◆ ")],
            Platform.Steam => [Dato("level", "Nivel "), $"{Format.FormatThousands(propios.Count(GameListLogic.Completado))} al 100%"],
            Platform.RetroAchievements => [Dato("TotalPoints", sufijo: " pts"),
                $"{Format.FormatThousands(propios.Sum(juego => GameListLogic.PremiosRa(juego, RaAwardKind.Mastered)))} masterizados"],
            Platform.Xbox => [Dato("gamerscore", sufijo: " G"), $"{Format.FormatThousands(propios.Count(GameListLogic.Completado))} completos"],
            _ => throw new ArgumentOutOfRangeException(nameof(cuenta)),
        };
        var media = GameListLogic.MediaDeObtención(propios) ?? 0;
        return new PlatformSummaryUi(cuenta.Platform, cuenta.Username, cuenta.AvatarUrl, string.Join(" · ", partes.OfType<string>()),
            Math.Clamp((float)(media / 100), 0f, 1f));
    }

    private static string MensajeDeAlerta(Platform plataforma, SyncError error) => error.Kind == SyncErrorKind.Unauthorized
        ? error.Message ?? $"Vuelve a vincular {Labels.PlatformLabel(plataforma)}."
        : $"No se pudo sincronizar {Labels.PlatformLabel(plataforma)}.";
}
