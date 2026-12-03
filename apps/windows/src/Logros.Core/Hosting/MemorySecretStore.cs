// Port de apps/android/core-bindings/src/commonMain/kotlin/dev/logros/data/secrets/SecretStore.kt.
using Logros.Core.Ffi;

namespace Logros.Core.Hosting;

public sealed class MemorySecretStore : SecretStore
{
    private readonly Lock _cerrojo = new();
    private readonly Dictionary<string, string> _secretos = [];

    public string? Get(string key)
    {
        lock (_cerrojo)
            return _secretos.GetValueOrDefault(key);
    }

    public void Put(string key, string value)
    {
        lock (_cerrojo)
            _secretos[key] = value;
    }

    public void Remove(string key)
    {
        lock (_cerrojo)
            _secretos.Remove(key);
    }
}
