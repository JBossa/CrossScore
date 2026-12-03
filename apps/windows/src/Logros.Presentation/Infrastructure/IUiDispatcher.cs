namespace Logros.Presentation.Infrastructure;

public interface IUiDispatcher
{
    /// <summary>Publica una acción de interfaz. Se puede llamar desde un hilo de trabajo.</summary>
    void Post(Action action);
}
