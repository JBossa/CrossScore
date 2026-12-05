using System.Collections.ObjectModel;

namespace Logros.Presentation.Infrastructure;

public static class ObservableRows
{
    public static void Reconcile<T, TKey>(ObservableCollection<T> current, IReadOnlyList<T> updated,
        Func<T, TKey> key, Func<T, T, bool>? sameContent = null)
    {
        var comparador = EqualityComparer<TKey>.Default;
        sameContent ??= EqualityComparer<T>.Default.Equals;
        var claves = updated.Select(key).ToHashSet(comparador);
        for (var i = current.Count - 1; i >= 0; i--)
        {
            if (!claves.Contains(key(current[i])))
                current.RemoveAt(i);
        }

        for (var i = 0; i < updated.Count; i++)
        {
            var fila = updated[i];
            var clave = key(fila);
            var origen = i;
            while (origen < current.Count && !comparador.Equals(key(current[origen]), clave))
                origen++;

            if (origen == current.Count)
            {
                current.Insert(i, fila);
                continue;
            }

            if (origen != i)
                current.Move(origen, i);
            if (!sameContent(current[i], fila))
                current[i] = fila;
        }
    }
}
