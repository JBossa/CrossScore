using Logros.Core.Ffi;
using Microsoft.UI.Xaml.Media.Imaging;

namespace Logros.App.Theming;

internal static class PlatformAssets
{
    private static readonly string Carpeta = Path.Combine(AppContext.BaseDirectory, "Assets", "Plataformas");
    private static readonly string CarpetaConsolas = Path.Combine(AppContext.BaseDirectory, "Assets", "Consolas");
    private static readonly Dictionary<Platform, BitmapImage> Logos = [];
    private static readonly Dictionary<Tier, BitmapImage> Trofeos = [];
    private static readonly Dictionary<Platform, BitmapImage> InsigniasCompletado = [];
    private static readonly Dictionary<string, BitmapImage?> IconosConsola = new(StringComparer.OrdinalIgnoreCase);
    private static BitmapImage? _subsetSteam;

    internal static Uri Logo(Platform plataforma) => Ruta(plataforma switch
    {
        Platform.Psn => "playstation",
        Platform.Steam => "steam",
        Platform.RetroAchievements => "retroachievements",
        Platform.Xbox => "xbox",
        _ => throw new ArgumentOutOfRangeException(nameof(plataforma)),
    });

    internal static BitmapImage LogoImage(Platform plataforma)
    {
        if (Logos.TryGetValue(plataforma, out var imagen))
            return imagen;

        imagen = new BitmapImage(Logo(plataforma));
        Logos.Add(plataforma, imagen);
        return imagen;
    }

    internal static Uri PowerPyxLogo() => Ruta("powerpyx");

    internal static Uri LogoVitrina(Platform plataforma) =>
        plataforma == Platform.Psn ? Ruta("playstation_vitrina") : Logo(plataforma);

    internal static BitmapImage CompletionBadge(Platform plataforma)
    {
        if (plataforma == Platform.Psn)
            return Trophy(Tier.Platinum);
        if (InsigniasCompletado.TryGetValue(plataforma, out var imagen))
            return imagen;

        imagen = new BitmapImage(Ruta(plataforma switch
        {
            Platform.Steam => "steam_completo",
            Platform.RetroAchievements => "ra_masterizado",
            Platform.Xbox => "xbox_mitico",
            _ => throw new ArgumentOutOfRangeException(nameof(plataforma)),
        }));
        InsigniasCompletado.Add(plataforma, imagen);
        return imagen;
    }

    internal static BitmapImage? SubsetCompletionBadge(Platform plataforma) => plataforma switch
    {
        Platform.Steam => _subsetSteam ??= new BitmapImage(Ruta("steam_subset")),
        // Los subsets de RA masterizados/completados llevan la misma insignia que el juego base.
        Platform.RetroAchievements => CompletionBadge(Platform.RetroAchievements),
        _ => null,
    };

    internal static BitmapImage? ConsoleIcon(string? clave)
    {
        if (string.IsNullOrWhiteSpace(clave))
            return null;
        if (IconosConsola.TryGetValue(clave, out var imagen))
            return imagen;

        var ruta = Path.Combine(CarpetaConsolas, $"{clave}.png");
        imagen = File.Exists(ruta) ? new BitmapImage(new Uri(ruta)) : null;
        IconosConsola.Add(clave, imagen);
        return imagen;
    }

    internal static BitmapImage Trophy(Tier tipo)
    {
        if (Trofeos.TryGetValue(tipo, out var imagen))
            return imagen;

        imagen = new BitmapImage(Ruta(tipo switch
        {
            Tier.Platinum => "platino",
            Tier.Gold => "oro",
            Tier.Silver => "plata",
            Tier.Bronze => "bronce",
            _ => throw new ArgumentOutOfRangeException(nameof(tipo)),
        }));
        Trofeos.Add(tipo, imagen);
        return imagen;
    }

    private static Uri Ruta(string archivo) => new(Path.Combine(Carpeta, $"{archivo}.png"));
}
