using Logros.Presentation.TierLists;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Windows.Storage;
using Windows.Storage.Pickers;

namespace Logros.App.Views;

internal static class TierListActions
{
    // WinRT solo acepta un punto en cada extensión del filtro. El sufijo completo va en el nombre.
    internal const string Extensión = ".json";
    private const string Sufijo = ".tierlist" + Extensión;

    internal static async Task<bool> ConfirmarEliminaciónAsync(Page página, string nombre)
    {
        var diálogo = new ContentDialog
        {
            XamlRoot = página.XamlRoot,
            RequestedTheme = página.ActualTheme,
            Title = "Eliminar",
            Content = TierListTexts.DeleteConfirm(nombre),
            PrimaryButtonText = "Eliminar",
            CloseButtonText = "Cancelar",
            DefaultButton = ContentDialogButton.Close,
        };
        return await diálogo.ShowAsync() == ContentDialogResult.Primary;
    }

    internal static void AsociarVentana(XamlRoot raíz, object selector)
    {
        var hwnd = Microsoft.UI.Win32Interop.GetWindowFromWindowId(raíz.ContentIslandEnvironment.AppWindowId);
        WinRT.Interop.InitializeWithWindow.Initialize(selector, hwnd);
    }

    internal static async Task<StorageFile?> ElegirArchivoAsync(XamlRoot raíz, string título,
        string tipo, string extensión, string sufijo)
    {
        var nombre = string.Join("_", título.Split(Path.GetInvalidFileNameChars())).TrimEnd(' ', '.');
        var selector = new FileSavePicker();
        AsociarVentana(raíz, selector);
        selector.FileTypeChoices.Add($"{tipo} (*{sufijo})", new[] { extensión });
        selector.DefaultFileExtension = extensión;
        selector.SuggestedFileName = (nombre.Length == 0 ? "Tier list" : nombre) + sufijo;
        return await selector.PickSaveFileAsync();
    }

    internal static async Task ExportarAsync(XamlRoot raíz, string título, string json)
    {
        if (await ElegirArchivoAsync(raíz, título, "Tier list", Extensión, Sufijo) is { } archivo)
            await FileIO.WriteTextAsync(archivo, json);
    }
}
