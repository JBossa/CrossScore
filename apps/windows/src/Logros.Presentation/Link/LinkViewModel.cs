// Estado de formulario de apps/android/shared/ui/src/commonMain/kotlin/dev/logros/ui/link/*LinkScreen.kt.
using CommunityToolkit.Mvvm.ComponentModel;
using Logros.Core.Ffi;

namespace Logros.Presentation.Link;

public abstract class LinkViewModel : ObservableObject
{
    private readonly Lock _formulario = new();
    private long _últimoIntento;
    private int _enCurso;
    private string? _error;

    public bool IsBusy => _enCurso != 0;
    public string? Error => _error;

    protected Task<LinkResult> VincularAsync(Func<Task<LinkResult>> operación, Func<Task> alVincular) =>
        EjecutarAsync(async () =>
        {
            var resultado = await operación();
            if (resultado is LinkResult.Ok)
                await alVincular();
            return resultado;
        }, resultado => (resultado as LinkResult.Error)?.Message);

    protected async Task<T> EjecutarAsync<T>(Func<Task<T>> operación, Func<T, string?> textoDeError)
    {
        long intento;
        lock (_formulario)
        {
            intento = ++_últimoIntento;
            if (++_enCurso == 1)
                OnPropertyChanged(nameof(IsBusy));
            SetProperty(ref _error, null, nameof(Error));
        }

        try
        {
            var resultado = await operación();
            lock (_formulario)
            {
                if (intento == _últimoIntento)
                    SetProperty(ref _error, textoDeError(resultado), nameof(Error));
            }
            return resultado;
        }
        finally
        {
            lock (_formulario)
            {
                if (--_enCurso == 0)
                    OnPropertyChanged(nameof(IsBusy));
            }
        }
    }
}
