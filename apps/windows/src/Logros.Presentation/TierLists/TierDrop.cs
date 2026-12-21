using Windows.Foundation;

namespace Logros.Presentation.TierLists;

public static class TierDrop
{
    public static int IndexFor(IReadOnlyList<Rect> itemBounds, Point pointer, bool sameRow, int draggedIndex)
    {
        // La mitad del espacio vertical entre líneas separa sus zonas de caída.
        var índice = 0;
        while (índice < itemBounds.Count)
        {
            var inicio = índice;
            var línea = itemBounds[índice++];
            while (índice < itemBounds.Count && itemBounds[índice].Top < línea.Bottom)
                índice++;

            if (índice < itemBounds.Count && pointer.Y >= (línea.Bottom + itemBounds[índice].Top) / 2)
                continue;

            for (var i = inicio; i < índice; i++)
            {
                var rect = itemBounds[i];
                if (pointer.X < rect.Left + rect.Width / 2)
                {
                    índice = i;
                    break;
                }
            }
            break;
        }

        return sameRow && draggedIndex >= 0 && draggedIndex < índice ? índice - 1 : índice;
    }
}
