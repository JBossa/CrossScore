// Puerto de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/profile/ProfileLogic.kt.
using System.Collections.Frozen;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Logros.Presentation.Sync;
using static System.FormattableString;

namespace Logros.Presentation.Profile;

public sealed record StatUi(string Value, string Label);

public sealed record ShowcaseUi(
    GameKey Key, string Title, string? CoverUrl, string Caption, string? CoverArtUrl = null, double? Percent = 100.0);

public sealed record ProfileActivityRowUi(
    GameKey Key, string Title, string? CoverUrl, string Detail, string Progress, string? Extra,
    string? CoverArtUrl = null, double? Percent = null);

public abstract record ProfileUi(
    string Username,
    string? AvatarUrl,
    IReadOnlyList<StatUi> Stats,
    IReadOnlyList<ProfileActivityRowUi> Recent,
    IReadOnlyList<ProfileActivityRowUi>? AllGames,
    StatsReport? Metrics)
{
    public IReadOnlyList<ProfileActivityRowUi> AllGames { get; init; } = AllGames ?? [];
    public abstract Platform Platform { get; }
    public abstract StatUi? PrimaryStat { get; }

    public sealed record Steam(
        string Username,
        string? AvatarUrl,
        IReadOnlyList<StatUi> Stats,
        IReadOnlyList<ProfileActivityRowUi> Recent,
        int? Level,
        string? XpText,
        string? BadgesText,
        string? VideoUrl,
        string? ImageUrl,
        IReadOnlyList<ShowcaseUi> Showcase,
        IReadOnlyList<ProfileActivityRowUi>? AllGames = null,
        StatsReport? Metrics = null) : ProfileUi(Username, AvatarUrl, Stats, Recent, AllGames, Metrics)
    {
        public override Platform Platform => Platform.Steam;
        public override StatUi? PrimaryStat => Level is int nivel ? new(Invariant($"{nivel}"), "Nivel de Steam") : null;
    }

    public sealed record Psn(
        string Username,
        string? AvatarUrl,
        IReadOnlyList<StatUi> Stats,
        IReadOnlyList<ProfileActivityRowUi> Recent,
        int? Level,
        int? LevelProgress,
        string? ProgressText,
        IReadOnlyDictionary<Tier, int> Trophies,
        IReadOnlyList<ProfileActivityRowUi>? AllGames = null,
        StatsReport? Metrics = null) : ProfileUi(Username, AvatarUrl, Stats, Recent, AllGames, Metrics)
    {
        public override Platform Platform => Platform.Psn;
        public override StatUi? PrimaryStat => Level is int nivel ? new(Invariant($"{nivel}"), "Nivel de trofeos") : null;
    }

    public sealed record Ra(
        string Username,
        string? AvatarUrl,
        IReadOnlyList<StatUi> Stats,
        IReadOnlyList<ProfileActivityRowUi> Recent,
        string BeatenText,
        IReadOnlyList<ProfileActivityRowUi>? AllGames = null,
        StatsReport? Metrics = null) : ProfileUi(Username, AvatarUrl, Stats, Recent, AllGames, Metrics)
    {
        public override Platform Platform => Platform.RetroAchievements;
        public override StatUi? PrimaryStat => Stats.FirstOrDefault();
    }

    public sealed record Xbox(
        string Username,
        string? AvatarUrl,
        IReadOnlyList<StatUi> Stats,
        IReadOnlyList<ProfileActivityRowUi> Recent,
        IReadOnlyList<ProfileActivityRowUi>? AllGames = null,
        StatsReport? Metrics = null) : ProfileUi(Username, AvatarUrl, Stats, Recent, AllGames, Metrics)
    {
        public override Platform Platform => Platform.Xbox;
        public override StatUi? PrimaryStat => Stats.FirstOrDefault();
    }
}

public static class ProfileLogic
{
    private const string Guion = "—";
    private const int LímiteRecientes = 8;
    private const int LímiteExpositor = 4;
    private static readonly (Tier Tipo, string Clave)[] ClavesDeTrofeos =
        [(Tier.Platinum, "platinum"), (Tier.Gold, "gold"), (Tier.Silver, "silver"), (Tier.Bronze, "bronze")];

    public static IReadOnlyList<GameListEntry> EligibleSteamShowcaseGames(IReadOnlyList<GameListEntry> games) =>
        games.Where(juego => juego.Game.Key.Platform == Platform.Steam && GameListLogic.BaseCompleta(juego))
            .OrderBy(juego => juego.MeanRarity is null)
            .ThenBy(juego => juego.MeanRarity)
            .ThenBy(juego => juego.Game.Title, StringComparer.Ordinal)
            .ThenBy(juego => juego.Game.Key.ExternalId, StringComparer.Ordinal)
            .ToArray();

    public static ProfileUi BuildProfileUi(
        Account account,
        IReadOnlyList<GameListEntry> games,
        TimeZoneInfo zone,
        IReadOnlyDictionary<GameKey, GameArt>? artByGame = null,
        IReadOnlyList<string>? preferredShowcaseIds = null,
        StatsReport? metrics = null)
    {
        var arte = artByGame ?? FrozenDictionary<GameKey, GameArt>.Empty;
        ProfileActivityRowUi Fila(GameListEntry juego) => account.Platform == Platform.Steam
            ? ActividadSteam(juego, zone, arte.GetValueOrDefault(juego.Game.Key))
            : ActividadGenérica(juego, arte.GetValueOrDefault(juego.Game.Key));

        var recientes = games.Where(juego => juego.LastActivityAtMs.HasValue)
            .OrderByDescending(juego => juego.LastActivityAtMs)
            .Take(LímiteRecientes).Select(Fila).ToArray();
        var todos = games.OrderByDescending(juego => juego.LastActivityAtMs)
            .ThenBy(juego => juego.Game.Title.ToLowerInvariant(), StringComparer.Ordinal)
            .Select(Fila).ToArray();

        return account.Platform switch
        {
            Platform.Steam => PerfilSteam(account, games, recientes, todos, arte, preferredShowcaseIds ?? [], metrics),
            Platform.Psn => PerfilPsn(account, games, recientes, todos, metrics),
            Platform.RetroAchievements => PerfilRa(account, games, recientes, todos, metrics),
            Platform.Xbox => new ProfileUi.Xbox(account.Username, account.AvatarUrl,
            [
                new(Puntos(account, "gamerscore"), "Gamerscore"),
                new(Format.FormatThousands(games.Count(GameListLogic.Completado)), "Juegos completados"),
                new(Format.FormatThousands(games.Count), "Juegos"),
                MediaDeObtención(games),
            ], recientes, todos, metrics),
            _ => throw new ArgumentOutOfRangeException(nameof(account)),
        };
    }

    private static ProfileUi.Steam PerfilSteam(Account cuenta, IReadOnlyList<GameListEntry> juegos,
        IReadOnlyList<ProfileActivityRowUi> recientes, IReadOnlyList<ProfileActivityRowUi> todos,
        IReadOnlyDictionary<GameKey, GameArt> arte, IReadOnlyList<string> preferidos, StatsReport? métricas)
    {
        var nivel = Format.IntStat(cuenta, "level");
        var xp = Format.IntStat(cuenta, "xpNeeded");
        var minutos = Format.IntStat(cuenta, "playtime2WeeksMinutes");
        var insignias = Format.IntStat(cuenta, "badgeCount");
        return new ProfileUi.Steam(cuenta.Username, cuenta.AvatarUrl,
        [
            new(Format.FormatThousands(juegos.Count), "Juegos"),
            new(Format.FormatThousands(juegos.Count(GameListLogic.BaseCompleta)), "Al 100%"),
            MediaDeObtención(juegos),
            new(minutos is int duración ? Horas(duración) : Guion, "Últimas 2 semanas"),
        ], recientes, nivel,
            nivel.HasValue && xp.HasValue ? Invariant($"{xp} XP para el {nivel + 1}") : null,
            insignias.HasValue ? Invariant($"Insignias · {insignias}") : null,
            cuenta.NativeStats.GetValueOrDefault("backgroundMp4"), cuenta.NativeStats.GetValueOrDefault("backgroundImage"),
            Expositor(juegos, arte, preferidos), todos, métricas);
    }

    private static ProfileUi.Psn PerfilPsn(Account cuenta, IReadOnlyList<GameListEntry> juegos,
        IReadOnlyList<ProfileActivityRowUi> recientes, IReadOnlyList<ProfileActivityRowUi> todos, StatsReport? métricas)
    {
        var nivel = Format.IntStat(cuenta, "level");
        var progreso = Format.IntStat(cuenta, "levelProgress");
        var trofeos = new Dictionary<Tier, int>();
        foreach (var (tipo, clave) in ClavesDeTrofeos)
        {
            if (Format.IntStat(cuenta, clave) is int cantidad)
                trofeos.Add(tipo, cantidad);
        }

        var platinos = trofeos.TryGetValue(Tier.Platinum, out var n) ? n : juegos.Count(juego => juego.PlatinumAtMs.HasValue);
        var total = trofeos.Count > 0 ? trofeos.Values.Sum(cantidad => (long)cantidad)
            : juegos.Sum(juego => (long)juego.Base.Earned + juego.Dlc.Earned);
        return new ProfileUi.Psn(cuenta.Username, cuenta.AvatarUrl,
        [
            new(Format.FormatThousands(juegos.Count), "Juegos"),
            new(Format.FormatThousands(platinos), "Platinos"),
            new(Format.FormatThousands(total), "Trofeos totales"),
            MediaDeObtención(juegos),
        ], recientes, nivel, progreso,
            nivel.HasValue && progreso.HasValue ? Invariant($"{progreso}% para el {nivel + 1}") : null, trofeos, todos, métricas);
    }

    private static ProfileUi.Ra PerfilRa(Account cuenta, IReadOnlyList<GameListEntry> juegos,
        IReadOnlyList<ProfileActivityRowUi> recientes, IReadOnlyList<ProfileActivityRowUi> todos, StatsReport? métricas)
    {
        var terminados = juegos.Count(juego => juego.RaAward?.Kind is RaAwardKind.BeatenSoftcore or RaAwardKind.BeatenHardcore);
        return new ProfileUi.Ra(cuenta.Username, cuenta.AvatarUrl,
        [
            new(Puntos(cuenta, "TotalPoints"), "Puntos (hardcore)"),
            new(Puntos(cuenta, "TotalSoftcorePoints"), "Puntos (softcore)"),
            new(Format.FormatThousands(juegos.Count(juego => juego.RaAward?.Kind == RaAwardKind.Mastered)), "Masterizados"),
            new(Format.FormatThousands(juegos.Count(juego => juego.RaAward?.Kind == RaAwardKind.Completed)), "Completados"),
        ], recientes, Invariant($"Terminados (beaten): {terminados}"), todos, métricas);
    }

    private static IReadOnlyList<ShowcaseUi> Expositor(IReadOnlyList<GameListEntry> juegos,
        IReadOnlyDictionary<GameKey, GameArt> arte, IReadOnlyList<string> preferidos)
    {
        var elegibles = EligibleSteamShowcaseGames(juegos);
        GameListEntry[] seleccionados = [];
        if (preferidos.Count > 0)
        {
            var porId = new Dictionary<string, GameListEntry>(StringComparer.Ordinal);
            foreach (var juego in elegibles)
                porId[juego.Game.Key.ExternalId] = juego;

            seleccionados = preferidos.Distinct(StringComparer.Ordinal).Select(id => porId.GetValueOrDefault(id))
                .OfType<GameListEntry>().Take(LímiteExpositor).ToArray();
        }

        var expositor = seleccionados.Length > 0 ? seleccionados : elegibles.Take(LímiteExpositor);
        return expositor.Select(juego =>
        {
            var ganados = ProgresoTotal(juego).Earned;
            var título = Invariant($"{ganados} logros");
            var texto = juego.RareEarned > 0 ? $"{título} · {Raros(juego.RareEarned)}" : título;
            return new ShowcaseUi(juego.Game.Key, juego.Game.Title, juego.Game.CoverUrl, texto,
                GameListLogic.PortraitArt(arte.GetValueOrDefault(juego.Game.Key)));
        }).ToArray();
    }

    private static ProfileActivityRowUi ActividadSteam(GameListEntry entrada, TimeZoneInfo zona, GameArt? arte)
    {
        var juego = entrada.Game;
        var detalles = new List<string>(2);
        if (juego.PlaytimeMinutes is int minutos)
            detalles.Add(Horas(minutos));
        if (juego.LastPlayedAtMs is long fecha)
            detalles.Add($"última sesión {Format.FormatDate(fecha, zona)}");

        var progreso = ProgresoTotal(entrada);
        return new ProfileActivityRowUi(juego.Key, juego.Title, juego.CoverUrl, string.Join(" · ", detalles),
            Invariant($"{progreso.Earned}/{progreso.Total} logros"), entrada.RareEarned > 0 ? Raros(entrada.RareEarned) : null,
            GameListLogic.PortraitArt(arte), progreso.Total > 0 ? Format.ProgressPercent(progreso) : null);
    }

    private static ProfileActivityRowUi ActividadGenérica(GameListEntry entrada, GameArt? arte)
    {
        var fila = GameListLogic.ToRowUi(entrada, arte);
        return new ProfileActivityRowUi(fila.Key, fila.Title, fila.CoverUrl, fila.SubPlatform ?? Labels.PlatformLabel(fila.Platform),
            fila.ProgressText, fila.CompletionText, fila.CoverArtUrl, fila.Percent);
    }

    private static Progress ProgresoTotal(GameListEntry juego) => juego.Dlc.Total > 0
        ? new Progress(juego.Base.Earned + juego.Dlc.Earned, juego.Base.Total + juego.Dlc.Total)
        : juego.Base;

    private static string Horas(int minutos)
    {
        // Redondeo de horas a décimas, con la mitad hacia arriba.
        var décimas = (Math.Max(minutos, 0) * 10L + 30) / 60;
        return Invariant($"{décimas / 10},{décimas % 10} h");
    }

    private static string Raros(int cantidad) => cantidad == 1 ? "1 raro" : Invariant($"{cantidad} raros");

    private static string Puntos(Account cuenta, string clave) =>
        Format.IntStat(cuenta, clave) is int cantidad ? Format.FormatThousands(cantidad) : Guion;

    private static StatUi MediaDeObtención(IReadOnlyList<GameListEntry> juegos) =>
        new(SyncTexts.PercentLabel(GameListLogic.MediaDeObtención(juegos)), "Media de obtención");
}
