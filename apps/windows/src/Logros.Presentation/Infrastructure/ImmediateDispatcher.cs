namespace Logros.Presentation.Infrastructure;

public sealed class ImmediateDispatcher : IUiDispatcher
{
    public void Post(Action action) => action();
}
