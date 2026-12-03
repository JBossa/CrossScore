using System.ComponentModel;

namespace Logros.Presentation.Tests.Fakes;

internal static class EsperaDePropiedad
{
    public static async Task<T> LeerCuando<T>(this INotifyPropertyChanged vm, string propiedad,
        Func<T> leer, Func<T, bool> condición)
    {
        var resultado = new TaskCompletionSource<T>(TaskCreationOptions.RunContinuationsAsynchronously);
        void Comprobar()
        {
            var valor = leer();
            if (condición(valor))
                resultado.TrySetResult(valor);
        }

        void Cambio(object? _, PropertyChangedEventArgs args)
        {
            if (args.PropertyName == propiedad)
                Comprobar();
        }

        vm.PropertyChanged += Cambio;
        try
        {
            Comprobar();
            return await resultado.Task.ConLímite();
        }
        finally
        {
            vm.PropertyChanged -= Cambio;
        }
    }
}
