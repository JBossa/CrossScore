// Ciclo de vida de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/*LinkScreen.kt
// y apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/OnLinked.kt.
using System.ComponentModel;
using Logros.App.Composition;
using Logros.App.Navigation;
using Logros.Presentation.Link;
using Logros.Presentation.Navigation;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Navigation;

namespace Logros.App.Views.Link;

public abstract class LinkPage : Page, IDisposable
{
    private PageVisit? _visita;
    private CancellationTokenSource? _intento;

    protected LinkViewModel? Modelo { get; private set; }

    internal abstract LinkViewModel CrearModelo(AppServices servicios);
    protected abstract void ActualizarFormulario();
    protected abstract void LimpiarFormulario();

    protected override void OnNavigatedTo(NavigationEventArgs e)
    {
        var visita = (PageVisit)e.Parameter;
        _visita = visita;
        var modelo = CrearModelo(visita.Services);
        Modelo = modelo;
        modelo.PropertyChanged += CambióElModelo;
        ActualizarFormulario();
    }

    protected override void OnNavigatedFrom(NavigationEventArgs e) => Dispose();

    public void Dispose()
    {
        if (Modelo is not { } modelo)
            return;

        _visita = null;
        Modelo = null;
        modelo.PropertyChanged -= CambióElModelo;
        CancelarIntento();
        LimpiarFormulario();
    }

    protected async Task EjecutarAsync(Func<CancellationToken, Task> operación)
    {
        if (_visita is null || _intento is not null)
            return;

        using var intento = new CancellationTokenSource();
        _intento = intento;
        try { await operación(intento.Token); }
        catch (OperationCanceledException) { }
        finally { _intento = null; }
    }

    protected void CancelarIntento() => _intento?.Cancel();

    protected void AlVolver(object sender, RoutedEventArgs args) => _visita?.Navigator.Back();

    protected Task AlVincularAsync()
    {
        if (_visita is { } visita && _intento is { IsCancellationRequested: false })
        {
            _ = visita.Services.SyncAfterLinkAsync();
            visita.Navigator.SwitchTo(new Dest.Settings());
        }

        return Task.CompletedTask;
    }

    protected static void MostrarError(InfoBar aviso, string? mensaje)
    {
        aviso.Message = mensaje ?? "";
        aviso.IsOpen = mensaje is not null;
    }

    protected static Visibility Mostrar(bool visible) => visible ? Visibility.Visible : Visibility.Collapsed;

    private void CambióElModelo(object? sender, PropertyChangedEventArgs args) => ActualizarFormulario();
}
