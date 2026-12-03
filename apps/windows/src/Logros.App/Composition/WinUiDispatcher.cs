using Logros.Presentation.Infrastructure;
using Microsoft.UI.Dispatching;

namespace Logros.App.Composition;

internal sealed class WinUiDispatcher(DispatcherQueue dispatcher) : IUiDispatcher
{
    public void Post(Action action) => dispatcher.TryEnqueue(() => action());
}
