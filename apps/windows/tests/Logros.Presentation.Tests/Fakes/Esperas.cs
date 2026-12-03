using System.Diagnostics;
using Xunit;

namespace Logros.Presentation.Tests.Fakes;

internal static class Esperas
{
    public static Task ConLímite(this Task tarea) =>
        tarea.WaitAsync(TimeSpan.FromSeconds(5), TestContext.Current.CancellationToken);

    public static Task<T> ConLímite<T>(this Task<T> tarea) =>
        tarea.WaitAsync(TimeSpan.FromSeconds(5), TestContext.Current.CancellationToken);

    public static async Task Hasta(Func<bool> condición)
    {
        var tiempo = Stopwatch.StartNew();
        while (!condición())
        {
            Assert.True(tiempo.Elapsed < TimeSpan.FromSeconds(5), "La condición no se cumplió a tiempo.");
            await Task.Delay(10, TestContext.Current.CancellationToken);
        }
    }

    public static async Task HastaAsync(Func<Task<bool>> condición)
    {
        var tiempo = Stopwatch.StartNew();
        while (!await condición())
        {
            Assert.True(tiempo.Elapsed < TimeSpan.FromSeconds(5), "La condición no se cumplió a tiempo.");
            await Task.Delay(10, TestContext.Current.CancellationToken);
        }
    }
}
