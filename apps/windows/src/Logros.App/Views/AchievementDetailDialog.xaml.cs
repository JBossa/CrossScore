using Logros.App.Controls;
using Logros.Core.Ffi;
using Logros.Presentation.Common;
using Logros.Presentation.Games;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Windows.System;

namespace Logros.App.Views;

public sealed partial class AchievementDetailDialog : ContentDialog
{
    private readonly Func<GameKey, Task<(GameDetailData? Datos, GameArt? Arte)>> _leer;

    internal AchievementDetailDialog(AchievementDetailSource origen,
        Func<GameKey, Task<(GameDetailData? Datos, GameArt? Arte)>> leer,
        AccentColor acento = AccentColor.Morado)
    {
        InitializeComponent();
        _leer = leer;
        VistaDetalle.Prepare(origen, acento);
    }

    private async void AlAbrir(ContentDialog sender, ContentDialogOpenedEventArgs args)
    {
        Desplazamiento.MaxHeight = DialogSize.ScrollHeight(XamlRoot, 560, 140);
        VistaDetalle.RefreshTheme();
        await VistaDetalle.LoadDetailsAsync(_leer);
    }

    private void AlCerrar(ContentDialog sender, ContentDialogClosingEventArgs args) => VistaDetalle.Cancel();

    private void AlPulsarTecla(object sender, KeyRoutedEventArgs args)
    {
        if (args.Key is not (VirtualKey.Escape or VirtualKey.GamepadB or VirtualKey.GoBack))
            return;

        args.Handled = true;
        Hide();
    }
}
