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

public sealed record ProfileConsoleBadgeUi(string Label, string? IconKey);

public sealed record ProfileSubsetProgressUi(
    string Title,
    bool IsBase,
    int Earned,
    int Total,
    double? Percent,
    RaGameAward? RaAward = null)
{
    // Un premio de RA (masterizado/completado) cuenta aunque el subset se haya revisado después.
    public bool IsCompleted =>
        RaAward?.Kind is RaAwardKind.Mastered or RaAwardKind.Completed || (Total > 0 && Earned >= Total);
    public string PercentText => SyncTexts.PercentLabel(Percent);
}

public sealed record ProfileActivityRowUi(
    GameKey Key, string Title, string? CoverUrl, string Detail, string Progress, string? Extra,
    string? CoverArtUrl = null, double? Percent = null,
    IReadOnlyList<ProfileSubsetProgressUi>? Subsets = null,
    bool BaseCompleted = false,
    IReadOnlyList<ProfileConsoleBadgeUi>? Consoles = null)
{
    public IReadOnlyList<ProfileSubsetProgressUi> Subsets { get; init; } = Subsets ?? [];
    public IReadOnlyList<ProfileConsoleBadgeUi> Consoles { get; init; } = Consoles ?? [];
    public bool HasSubsets => Subsets.Count > 1;
    public bool HasBreakdown => Subsets.Count > 0;
}

public abstract record ProfileUi(
    string Username,
    string? AvatarUrl,
    IReadOnlyList<StatUi> Stats,
    IReadOnlyList<ProfileActivityRowUi> Recent,
    IReadOnlyList<ProfileActivityRowUi>? AllGames,
    StatsReport? Metrics,
    IReadOnlyList<ProfileActivityRowUi>? RecentAll = null)
{
    public IReadOnlyList<ProfileActivityRowUi> AllGames { get; init; } = AllGames ?? [];
    public IReadOnlyList<ProfileActivityRowUi> RecentAll { get; init; } = RecentAll ?? Recent;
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
        StatsReport? Metrics = null,
        IReadOnlyList<ProfileActivityRowUi>? RecentAll = null) : ProfileUi(Username, AvatarUrl, Stats, Recent, AllGames, Metrics, RecentAll)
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
        StatsReport? Metrics = null,
        IReadOnlyList<ProfileActivityRowUi>? RecentAll = null) : ProfileUi(Username, AvatarUrl, Stats, Recent, AllGames, Metrics, RecentAll)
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
        StatsReport? Metrics = null,
        IReadOnlyList<ProfileActivityRowUi>? RecentAll = null) : ProfileUi(Username, AvatarUrl, Stats, Recent, AllGames, Metrics, RecentAll)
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
        StatsReport? Metrics = null,
        IReadOnlyList<ProfileActivityRowUi>? RecentAll = null) : ProfileUi(Username, AvatarUrl, Stats, Recent, AllGames, Metrics, RecentAll)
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
        StatsReport? metrics = null,
        IReadOnlyDictionary<GameKey, IReadOnlyList<GameGroupProgress>>? groupsByGame = null)
    {
        var arte = artByGame ?? FrozenDictionary<GameKey, GameArt>.Empty;
        var grupos = groupsByGame ?? FrozenDictionary<GameKey, IReadOnlyList<GameGroupProgress>>.Empty;
        ProfileActivityRowUi Fila(GameListEntry juego)
        {
            var baseFila = account.Platform == Platform.Steam
                ? ActividadSteam(juego, zone, arte.GetValueOrDefault(juego.Game.Key))
                : ActividadGenérica(juego, arte.GetValueOrDefault(juego.Game.Key));
            var subsets = SubsetsDeActividad(juego, grupos.GetValueOrDefault(juego.Game.Key));
            return baseFila with
            {
                Subsets = subsets,
                BaseCompleted = BaseCompletada(juego, subsets),
                Consoles = ConsoleBadges(juego.Game.Key.Platform, juego.Game.SubPlatform),
            };
        }

        var recientesTodos = games.Where(juego => juego.LastActivityAtMs.HasValue)
            .OrderByDescending(juego => juego.LastActivityAtMs)
            .Select(Fila).ToArray();
        var recientes = recientesTodos.Take(LímiteRecientes).ToArray();
        var todos = games.OrderByDescending(juego => juego.LastActivityAtMs)
            .ThenBy(juego => juego.Game.Title.ToLowerInvariant(), StringComparer.Ordinal)
            .Select(Fila).ToArray();

        return account.Platform switch
        {
            Platform.Steam => PerfilSteam(account, games, recientes, todos, arte, preferredShowcaseIds ?? [], metrics, recientesTodos),
            Platform.Psn => PerfilPsn(account, games, recientes, todos, metrics, recientesTodos),
            Platform.RetroAchievements => PerfilRa(account, games, recientes, todos, metrics, recientesTodos),
            Platform.Xbox => new ProfileUi.Xbox(account.Username, account.AvatarUrl,
            [
                new(Puntos(account, "gamerscore"), "Gamerscore"),
                new(Format.FormatThousands(games.Count(GameListLogic.Completado)), "Juegos completados"),
                new(Format.FormatThousands(games.Count), "Juegos"),
                MediaDeObtención(games),
            ], recientes, todos, metrics, recientesTodos),
            _ => throw new ArgumentOutOfRangeException(nameof(account)),
        };
    }

    private static ProfileUi.Steam PerfilSteam(Account cuenta, IReadOnlyList<GameListEntry> juegos,
        IReadOnlyList<ProfileActivityRowUi> recientes, IReadOnlyList<ProfileActivityRowUi> todos,
        IReadOnlyDictionary<GameKey, GameArt> arte, IReadOnlyList<string> preferidos, StatsReport? métricas,
        IReadOnlyList<ProfileActivityRowUi> recientesTodos)
    {
        var nivel = Format.IntStat(cuenta, "level");
        var xp = Format.IntStat(cuenta, "xpNeeded");
        var minutos = Format.IntStat(cuenta, "playtime2WeeksMinutes");
        var insignias = Format.IntStat(cuenta, "badgeCount");
        return new ProfileUi.Steam(cuenta.Username, cuenta.AvatarUrl,
        [
            new(Format.FormatThousands(juegos.Count), "Juegos"),
            new(Format.FormatThousands(juegos.Count(GameListLogic.Completado)), "Al 100%"),
            MediaDeObtención(juegos),
            new(minutos is int duración ? Horas(duración) : Guion, "Últimas 2 semanas"),
        ], recientes, nivel,
            nivel.HasValue && xp.HasValue ? Invariant($"{xp} XP para el {nivel + 1}") : null,
            insignias.HasValue ? Invariant($"Insignias · {insignias}") : null,
            cuenta.NativeStats.GetValueOrDefault("backgroundMp4"), cuenta.NativeStats.GetValueOrDefault("backgroundImage"),
            Expositor(juegos, arte, preferidos), todos, métricas, recientesTodos);
    }

    private static ProfileUi.Psn PerfilPsn(Account cuenta, IReadOnlyList<GameListEntry> juegos,
        IReadOnlyList<ProfileActivityRowUi> recientes, IReadOnlyList<ProfileActivityRowUi> todos, StatsReport? métricas,
        IReadOnlyList<ProfileActivityRowUi> recientesTodos)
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
            nivel.HasValue && progreso.HasValue ? Invariant($"{progreso}% para el {nivel + 1}") : null, trofeos, todos, métricas, recientesTodos);
    }

    private static ProfileUi.Ra PerfilRa(Account cuenta, IReadOnlyList<GameListEntry> juegos,
        IReadOnlyList<ProfileActivityRowUi> recientes, IReadOnlyList<ProfileActivityRowUi> todos, StatsReport? métricas,
        IReadOnlyList<ProfileActivityRowUi> recientesTodos)
    {
        // Igual que la web de RA (GetUserProgressionStatusCountsAction): masterizados y completados suman
        // los premios del juego base y los de sus subsets; los terminados (beaten) solo cuentan el base.
        var terminados = juegos.Count(juego => juego.RaAward?.Kind is RaAwardKind.BeatenSoftcore or RaAwardKind.BeatenHardcore);
        var masterizados = juegos.Sum(juego => GameListLogic.PremiosRa(juego, RaAwardKind.Mastered));
        var completados = juegos.Sum(juego => GameListLogic.PremiosRa(juego, RaAwardKind.Completed));
        return new ProfileUi.Ra(cuenta.Username, cuenta.AvatarUrl,
        [
            new(Puntos(cuenta, "TotalPoints"), "Puntos (hardcore)"),
            new(Puntos(cuenta, "TotalSoftcorePoints"), "Puntos (softcore)"),
            new(Format.FormatThousands(masterizados), "Masterizados"),
            new(Format.FormatThousands(completados), "Completados"),
        ], recientes, Invariant($"Terminados (beaten): {terminados}"), todos, métricas, recientesTodos);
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

    public static bool SameActivityRow(ProfileActivityRowUi a, ProfileActivityRowUi b) =>
        a.Subsets.SequenceEqual(b.Subsets) &&
        a.Consoles.SequenceEqual(b.Consoles) &&
        a with { Subsets = b.Subsets, Consoles = b.Consoles } == b;

    public static IReadOnlyList<ProfileActivityRowUi> TakeRecent(IReadOnlyList<ProfileActivityRowUi> items, int? limit) =>
        limit is int máximo && máximo > 0 && máximo < items.Count
            ? items.Take(máximo).ToArray()
            : items;

    public static IReadOnlyList<ProfileConsoleBadgeUi> ConsoleBadges(Platform platform, string? subPlatform)
    {
        if (string.IsNullOrWhiteSpace(subPlatform))
            return platform == Platform.Steam ? [new("PC", "pc")] : [];

        var vistos = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var badges = new List<ProfileConsoleBadgeUi>();
        foreach (var parte in subPlatform.Split(',', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries))
        {
            var etiqueta = NormalizarEtiquetaConsola(parte);
            if (!string.IsNullOrWhiteSpace(etiqueta) && vistos.Add(etiqueta))
                badges.Add(new(etiqueta, IconoDeConsola(etiqueta)));
        }
        return badges;
    }

    private static string NormalizarEtiquetaConsola(string valor) => valor.Trim().ToUpperInvariant() switch
    {
        "PSPC" or "PC (MICROSOFT WINDOWS)" or "WINDOWS" => "PC",
        "PSVITA" => "PS Vita",
        "XBOXSERIES" => "Xbox Series X|S",
        "XBOXONE" => "Xbox One",
        "XBOX360" => "Xbox 360",
        "MOBILE" or "IOS" or "ANDROID" => "Móvil",
        _ => valor.Trim(),
    };

    private static readonly FrozenDictionary<string, string> IconosConsola = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase)
    {
        // Modern PlayStation, Xbox, PC, Mobile
        ["PS5"] = "ps5",
        ["PlayStation 5"] = "ps5",
        ["PS4"] = "ps4",
        ["PlayStation 4"] = "ps4",
        ["PS3"] = "ps3",
        ["PlayStation 3"] = "ps3",
        ["PS Vita"] = "psvita",
        ["PSVITA"] = "psvita",
        ["PlayStation Vita"] = "psvita",
        ["PSP"] = "psp",
        ["PlayStation Portable"] = "psp",
        ["PS2"] = "ps2",
        ["PlayStation 2"] = "ps2",
        ["PS1"] = "ps1",
        ["PSX"] = "ps1",
        ["PlayStation"] = "ps1",
        ["Xbox Series X|S"] = "xboxseries",
        ["Xbox One"] = "xboxone",
        ["Xbox 360"] = "xbox360",
        ["Xbox"] = "xbox",
        ["PC"] = "pc",
        ["Móvil"] = "mobile",
        ["Steam"] = "steam",
        // Nintendo (catálogo)
        ["Nintendo Switch"] = "switch",
        ["Switch"] = "switch",
        ["Nintendo Switch 2"] = "switch2",
        ["Switch 2"] = "switch2",
        // Nintendo (RetroAchievements)
        ["NES/Famicom"] = "nes",
        ["NES"] = "nes",
        ["Famicom Disk System"] = "fds",
        ["SNES/Super Famicom"] = "snes",
        ["SNES"] = "snes",
        ["Nintendo 64"] = "n64",
        ["GameCube"] = "gc",
        ["Wii"] = "wii",
        ["Wii U"] = "wiiu",
        ["Game Boy"] = "gb",
        ["Game Boy Color"] = "gbc",
        ["Game Boy Advance"] = "gba",
        ["Nintendo DS"] = "ds",
        ["Nintendo DSi"] = "dsi",
        ["Nintendo 3DS"] = "3ds",
        ["Pokemon Mini"] = "mini",
        ["Pokémon Mini"] = "mini",
        ["Virtual Boy"] = "vb",
        ["Game & Watch"] = "g_and_w",
        // Sega
        ["SG-1000"] = "sg1k",
        ["Master System"] = "sms",
        ["Genesis/Mega Drive"] = "md",
        ["Mega Drive"] = "md",
        ["Sega CD"] = "scd",
        ["32X"] = "32x",
        ["Saturn"] = "sat",
        ["Dreamcast"] = "dc",
        ["Game Gear"] = "gg",
        // NEC & SNK & Atari
        ["PC-8000/8800"] = "8088",
        ["PC-9800"] = "9800",
        ["PC Engine/TurboGrafx-16"] = "pce",
        ["PC Engine CD/TurboGrafx-CD"] = "pccd",
        ["PC-FX"] = "pc-fx",
        ["Neo Geo CD"] = "ngcd",
        ["Neo Geo Pocket"] = "ngp",
        ["Atari 2600"] = "2600",
        ["Atari 5200"] = "5200",
        ["Atari 7800"] = "7800",
        ["Atari Jaguar"] = "jag",
        ["Atari Jaguar CD"] = "jcd",
        ["Atari Lynx"] = "lynx",
        ["Atari ST"] = "ast",
        // Others
        ["3DO Interactive Multiplayer"] = "3do",
        ["Amiga"] = "amiga",
        ["Amstrad CPC"] = "cpc",
        ["Apple II"] = "a2",
        ["Arcade"] = "arc",
        ["Arcadia 2001"] = "a2001",
        ["Arduboy"] = "ard",
        ["CD-i"] = "cd-i",
        ["ColecoVision"] = "cv",
        ["Commodore 64"] = "c64",
        ["DOS"] = "dos",
        ["Elektor TV Games Computer"] = "elek",
        ["Fairchild Channel F"] = "chf",
        ["Intellivision"] = "intv",
        ["Interton VC 4000"] = "vc4000",
        ["Magnavox Odyssey 2"] = "mo2",
        ["Mega Duck"] = "duck",
        ["MSX"] = "msx",
        ["PICO-8"] = "pico-8",
        ["Standalone"] = "exe",
        ["Uzebox"] = "uze",
        ["Vectrex"] = "vect",
        ["WASM-4"] = "wasm4",
        ["Watara Supervision"] = "wsv",
        ["WonderSwan"] = "ws",
    }.ToFrozenDictionary(StringComparer.OrdinalIgnoreCase);

    private static string? IconoDeConsola(string etiqueta) =>
        IconosConsola.GetValueOrDefault(etiqueta);

    private static IReadOnlyList<ProfileSubsetProgressUi> SubsetsDeActividad(
        GameListEntry entrada, IReadOnlyList<GameGroupProgress>? grupos)
    {
        if (grupos is { Count: > 0 })
        {
            var segmentos = grupos
                .Where(grupo => grupo.Progress.Total > 0)
                .OrderByDescending(grupo => grupo.IsBase)
                .Select(grupo => new ProfileSubsetProgressUi(
                    grupo.IsBase ? "Juego base" : grupo.Name,
                    grupo.IsBase,
                    grupo.Progress.Earned,
                    grupo.Progress.Total,
                    Format.ProgressPercent(grupo.Progress),
                    grupo.RaAward))
                .ToArray();
            if (segmentos.Length > 0)
                return segmentos;
        }

        var respaldo = new List<ProfileSubsetProgressUi>(2);
        if (entrada.Base.Total > 0)
            respaldo.Add(new("Juego base", true, entrada.Base.Earned, entrada.Base.Total, Format.ProgressPercent(entrada.Base)));
        if (entrada.Dlc.Total > 0)
        {
            var etiquetaDlc = entrada.DlcGroups switch
            {
                1 => "1 subset",
                > 1 => Invariant($"{entrada.DlcGroups} subsets"),
                _ => "Subsets",
            };
            respaldo.Add(new(etiquetaDlc, false, entrada.Dlc.Earned, entrada.Dlc.Total, Format.ProgressPercent(entrada.Dlc)));
        }

        return respaldo;
    }

    private static bool BaseCompletada(GameListEntry entrada, IReadOnlyList<ProfileSubsetProgressUi> subsets)
    {
        if (subsets.FirstOrDefault(subset => subset.IsBase) is { IsCompleted: true })
            return true;
        if (entrada.Game.Key.Platform == Platform.Psn &&
            (entrada.PlatinumAtMs.HasValue || entrada.EarnedByTier.Any(tipo => tipo.Tier == Tier.Platinum && tipo.Count > 0)))
            return true;
        if (entrada.Game.Key.Platform == Platform.RetroAchievements &&
            entrada.RaAward?.Kind is RaAwardKind.Mastered or RaAwardKind.Completed)
            return true;
        return GameListLogic.BaseCompleta(entrada);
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
