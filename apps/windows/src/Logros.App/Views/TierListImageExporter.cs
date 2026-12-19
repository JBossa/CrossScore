using System.Runtime.InteropServices.WindowsRuntime;
using Logros.App.Controls;
using Logros.Core.Ffi;
using Logros.Presentation.TierLists;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media.Imaging;
using Windows.ApplicationModel.DataTransfer;
using Windows.Graphics.Imaging;
using Windows.Storage.Streams;

namespace Logros.App.Views;

internal static class TierListImageExporter
{
    private const int Ancho = TierListImageLayout.Width;

    internal static Task<byte[]> RenderPngAsync(TierListView view, XamlRoot root) =>
        RenderPngAsync(view, root, new Dictionary<GameKey, string?>());

    internal static async Task<byte[]> RenderPngAsync(TierListView view, XamlRoot root,
        IReadOnlyDictionary<GameKey, string?> art)
    {
        var raíz = (Panel)root.Content;
        var imagen = new TierListImage(view, art);
        // El Canvas mide sin las restricciones de la ventana y mantiene el control en el árbol de WinUI.
        var montaje = new Canvas { IsHitTestVisible = false, UseLayoutRounding = false };
        Canvas.SetLeft(imagen, -Ancho - 1);
        montaje.Children.Add(imagen);
        raíz.Children.Add(montaje);
        try
        {
            montaje.UpdateLayout();
            await imagen.EsperarPortadasAsync();
            imagen.UpdateLayout();
            var alto = (int)Math.Ceiling(imagen.ActualHeight);
            var mapa = new RenderTargetBitmap();
            await mapa.RenderAsync(imagen, Ancho, alto);
            return await CodificarAsync(mapa, alto);
        }
        finally { raíz.Children.Remove(montaje); }
    }

    private static async Task<byte[]> CodificarAsync(RenderTargetBitmap mapa, int alto)
    {
        using var memoria = new MemoryStream();
        using var flujo = memoria.AsRandomAccessStream();
        var png = await BitmapEncoder.CreateAsync(BitmapEncoder.PngEncoderId, flujo);
        // WinUI ajusta la captura a la escala de pantalla y al límite de textura de la GPU.
        // El archivo siempre usa las dimensiones lógicas del diseño, incluso en listas muy altas.
        var píxeles = await mapa.GetPixelsAsync();
        png.SetPixelData(BitmapPixelFormat.Bgra8, BitmapAlphaMode.Premultiplied,
            (uint)mapa.PixelWidth, (uint)mapa.PixelHeight, 96, 96, píxeles.ToArray());
        png.BitmapTransform.ScaledWidth = Ancho;
        png.BitmapTransform.ScaledHeight = (uint)alto;
        await png.FlushAsync();
        return memoria.ToArray();
    }

    internal static void Copiar(byte[] png)
    {
        using var memoria = new MemoryStream(png, writable: false);
        using var flujo = memoria.AsRandomAccessStream();
        var contenido = new DataPackage();
        contenido.SetBitmap(RandomAccessStreamReference.CreateFromStream(flujo));
        Clipboard.SetContent(contenido);
        Clipboard.Flush();
    }
}
