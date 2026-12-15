using Logros.App.Controls;
using Logros.App.Theming;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Logros.Presentation.Games;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.System;

namespace Logros.App.Views;

public sealed partial class AchievementDetailDialog : ContentDialog
{
    private readonly AchievementDetailSource _origen;
    private readonly Func<GameKey, Task<(GameDetailData? Datos, GameArt? Arte)>> _leer;
    private bool _cerrado;

    internal AchievementDetailDialog(AchievementDetailSource origen,
        Func<GameKey, Task<(GameDetailData? Datos, GameArt? Arte)>> leer)
    {
        InitializeComponent();
        _origen = origen;
        _leer = leer;
        var plataforma = origen.Clave.Game.Platform;
        Logo.Source = new BitmapImage(PlatformAssets.Logo(plataforma));
        PlatformTint.SetPlatform(Plataforma, plataforma);
        PlatformTint.SetPlatform(Rareza, plataforma);
        Mostrar(AchievementDetailLogic.Crear(origen, null, TimeZoneInfo.Local));
        Descripción.Text = "Cargando descripción…";
    }

    private async void AlAbrir(ContentDialog sender, ContentDialogOpenedEventArgs args)
    {
        Desplazamiento.MaxHeight = DialogSize.ScrollHeight(XamlRoot, 480, 100);
        (GameDetailData? Datos, GameArt? Arte) leído = default;
        try
        {
            leído = await _leer(_origen.Clave.Game);
        }
        catch (Exception error)
        {
            Log.Error("logros", "No se pudo cargar el detalle del logro.", error);
        }

        if (!_cerrado)
            Mostrar(AchievementDetailLogic.Crear(_origen, leído.Datos, TimeZoneInfo.Local, leído.Arte));
    }

    private void Mostrar(AchievementDetailUi dato)
    {
        Nombre.Text = dato.Nombre;
        Icono.Url = dato.Icono;
        Descripción.Text = dato.Descripción;
        Juego.Text = dato.Juego;
        Portada.Url = dato.Portada;
        Portada.FallbackUrl = dato.PortadaAlternativa;
        Plataforma.Text = dato.Plataforma;
        MostrarTexto(Rareza, dato.Rareza);
        Tipo.Visibility = dato.Trofeo.HasValue ? Visibility.Visible : Visibility.Collapsed;
        if (dato.Trofeo is { } trofeo)
        {
            Trofeo.Source = PlatformAssets.Trophy(trofeo);
            NombreTrofeo.Text = ProfilePage.NombreTrofeo(trofeo);
        }
        MostrarTexto(Puntos, dato.Puntos);
        MostrarTexto(Grupo, dato.Grupo);
        MostrarTexto(Fecha, dato.Fecha is { } fecha ? $"Desbloqueo · {fecha}" : null);
        Metadatos.Visibility = Metadatos.Children.OfType<FrameworkElement>().Any(hijo => hijo.Visibility == Visibility.Visible)
            ? Visibility.Visible : Visibility.Collapsed;
    }

    private static void MostrarTexto(TextBlock bloque, string? texto)
    {
        bloque.Text = texto ?? "";
        bloque.Visibility = texto is null ? Visibility.Collapsed : Visibility.Visible;
    }

    private void AlCerrar(ContentDialog sender, ContentDialogClosingEventArgs args) => _cerrado = true;

    private void AlPulsarTecla(object sender, KeyRoutedEventArgs args)
    {
        if (args.Key is not (VirtualKey.Escape or VirtualKey.GamepadB or VirtualKey.GoBack))
            return;

        args.Handled = true;
        Hide();
    }
}
