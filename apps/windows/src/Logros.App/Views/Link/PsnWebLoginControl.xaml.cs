// Puerto de apps/android/shared/ui/src/androidMain/kotlin/dev/logros/ui/link/PsnWebLogin.android.kt.
using System.Diagnostics;
using Logros.Core.Ffi;
using Logros.Core.Hosting;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.Web.WebView2.Core;

namespace Logros.App.Views.Link;

public sealed partial class PsnWebLoginControl : UserControl, IDisposable
{
    private const string PrefijoPerfil = "crossscore-psn-";
    private const string PrefijoPerfilLegado = "logros-psn-";
    private readonly string _perfilTemporal = Path.Combine(Path.GetTempPath(), $"{PrefijoPerfil}{Guid.NewGuid():N}");
    private readonly string _redirección = LogrosFfiMethods.PsnRedirectUri();
    private bool _inicializando;
    private bool _cerrado;
    private bool _entregado;

    public PsnWebLoginControl() => InitializeComponent();

    internal event Action? Cancelado;
    internal event Action<string?>? RedirecciónRecibida;

    internal static bool EstáDisponible()
    {
        try { return !string.IsNullOrEmpty(CoreWebView2Environment.GetAvailableBrowserVersionString()); }
        catch (Exception) { return false; }
    }

    internal static void LimpiarPerfilesHuérfanos()
    {
        try
        {
            var temporal = Path.GetFullPath(Path.GetTempPath());
            var carpetas = Directory.GetDirectories(temporal, $"{PrefijoPerfil}*")
                .Concat(Directory.GetDirectories(temporal, $"{PrefijoPerfilLegado}*"))
                .ToArray();
            if (carpetas.Length == 0)
                return;

            // Otra instancia puede estar usando uno de los perfiles encontrados.
            using var actual = Process.GetCurrentProcess();
            var instancias = Process.GetProcessesByName(actual.ProcessName);
            try
            {
                if (instancias.Any(proceso => proceso.Id != actual.Id))
                    return;
            }
            finally
            {
                foreach (var proceso in instancias)
                    proceso.Dispose();
            }

            foreach (var carpeta in carpetas)
            {
                try { Directory.Delete(carpeta, recursive: true); }
                catch (Exception error) when (error is IOException or UnauthorizedAccessException) { }
            }
        }
        catch (Exception error) when (error is IOException or UnauthorizedAccessException or System.ComponentModel.Win32Exception)
        {
            Log.Warn("psn", $"No se pudieron limpiar los perfiles temporales de PlayStation ({error.GetType().Name}).");
        }
    }

    internal async Task<bool> IniciarAsync()
    {
        _inicializando = true;
        try
        {
            var opciones = new CoreWebView2EnvironmentOptions { ExclusiveUserDataFolderAccess = true };
            var entorno = await CoreWebView2Environment.CreateWithOptionsAsync(null, _perfilTemporal, opciones);
            if (_cerrado)
                return false;

            await Navegador.EnsureCoreWebView2Async(entorno);
            if (_cerrado)
                return false;

            Navegador.NavigationStarting += AlNavegar;
            Navegador.CoreWebView2.Navigate(LogrosFfiMethods.PsnAuthorizeUrl());
            return true;
        }
        catch (Exception error)
        {
            Log.Error("psn", "No se pudo iniciar WebView2 para PlayStation.", error);
            return false;
        }
        finally
        {
            _inicializando = false;
            if (_cerrado)
                BorrarPerfilTemporal();
        }
    }

    public void Dispose()
    {
        if (_cerrado)
            return;

        _cerrado = true;
        Navegador.NavigationStarting -= AlNavegar;
        Navegador.Close();
        if (!_inicializando)
            BorrarPerfilTemporal();
    }

    private void AlNavegar(WebView2 sender, CoreWebView2NavigationStartingEventArgs args)
    {
        if (!args.Uri.StartsWith(_redirección, StringComparison.Ordinal))
            return;

        args.Cancel = true;
        if (_entregado || _cerrado)
            return;

        _entregado = true;
        var código = LogrosFfiMethods.PsnCodeFromRedirect(args.Uri);
        // El destinatario cierra el visor después de que WebView2 procese la cancelación.
        DispatcherQueue.TryEnqueue(() =>
        {
            if (!_cerrado)
                RedirecciónRecibida?.Invoke(código);
        });
    }

    private void AlCancelar(object sender, RoutedEventArgs args) => Cancelado?.Invoke();

    private void BorrarPerfilTemporal() => _ = Task.Run(async () =>
    {
        // El proceso del navegador puede tardar un momento en soltar sus archivos al cerrar el visor.
        for (var intento = 0; intento < 20; intento++)
        {
            try
            {
                Directory.Delete(_perfilTemporal, recursive: true);
                return;
            }
            catch (DirectoryNotFoundException) { return; }
            catch (Exception error) when (error is IOException or UnauthorizedAccessException)
            {
                await Task.Delay(TimeSpan.FromMilliseconds(250)).ConfigureAwait(false);
            }
        }
    });
}
