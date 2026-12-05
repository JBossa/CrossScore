using Logros.Core.Ffi;
using Microsoft.UI.Xaml.Media.Imaging;

namespace Logros.App.Theming;

internal static class PlatformAssets
{
    private static readonly string Carpeta = Path.Combine(AppContext.BaseDirectory, "Assets", "Plataformas");
    private static readonly Dictionary<Tier, BitmapImage> Trofeos = [];

    internal static Uri Logo(Platform plataforma) => Ruta(plataforma switch
    {
        Platform.Psn => "playstation",
        Platform.Steam => "steam",
        Platform.RetroAchievements => "retroachievements",
        Platform.Xbox => "xbox",
        _ => throw new ArgumentOutOfRangeException(nameof(plataforma)),
    });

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
