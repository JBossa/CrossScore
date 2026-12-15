using Logros.Core.Ffi;

namespace Logros.Presentation.Games;

/// <summary>
/// Banners de un juego que no vienen de SteamGridDB: el elegido a mano, el de la plataforma y el de IGDB.
/// </summary>
public sealed record BannerSources(string? Custom, string? NativeHero, string? IgdbHero)
{
    public static BannerSources Read(LogrosCore core, GameKey key) => new(
        core.Setting(GameDetailViewModel.BannerSetting(key)),
        core.GameCatalogMetadata(key, false)?.HeroUrl,
        core.GameCatalogMetadata(key, true)?.HeroUrl);

    /// <summary>Banner automático: SteamGridDB, después la plataforma y por último IGDB.</summary>
    public string? Automatic(string? steamGridDbHero) => steamGridDbHero ?? NativeHero ?? IgdbHero;

    /// <summary>Banner que se muestra en toda la app: el elegido a mano o, si no hay, el automático.</summary>
    public string? Resolve(string? steamGridDbHero) => Custom ?? Automatic(steamGridDbHero);
}
