// Port de apps/android/core-bindings/src/commonMain/kotlin/dev/logros/core/rust/SecretStoreBridge.kt.
using Logros.Core.Ffi;

namespace Logros.Core.Hosting;

public sealed class SecretStoreBridge(SecretStore inner) : SecretStore
{
    public string? Get(string key)
    {
        try { return inner.Get(key); }
        catch (Exception) { throw new SecretStoreException.Failed(); }
    }

    public void Put(string key, string value)
    {
        try { inner.Put(key, value); }
        catch (Exception) { throw new SecretStoreException.Failed(); }
    }

    public void Remove(string key)
    {
        try { inner.Remove(key); }
        catch (Exception) { throw new SecretStoreException.Failed(); }
    }
}
