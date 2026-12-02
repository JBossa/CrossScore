using Xunit;
using Logros.Core.Ffi;

namespace Logros.Core.Tests;

/// <summary>Llama de verdad a la biblioteca nativa: falla si la DLL no está o si los bindings no coinciden.</summary>
public class CoreVersionTests
{
    [Fact]
    public void CoreVersion_ComesFromRust()
    {
        Assert.Equal("0.1.0", LogrosFfiMethods.CoreVersion());
    }
}
