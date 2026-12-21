using Logros.Presentation.TierLists;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class TierListImageLayoutTests
{
    [Fact]
    public void CoversPerRow_At1200WithLabelColumn()
    {
        Assert.Equal(1200, TierListImageLayout.Width);
        Assert.Equal(10, TierListImageLayout.CoversPerRow(1200));
        Assert.Equal(9, TierListImageLayout.CoversPerRow(1199));
        Assert.Equal(1, TierListImageLayout.CoversPerRow(180));
    }

    [Theory]
    [InlineData(0, 156)]
    [InlineData(10, 156)]
    [InlineData(11, 296)]
    [InlineData(30, 436)]
    public void TierHeight_PreservesEmptyAndWrappedRows(int games, int height) =>
        Assert.Equal(height, TierListImageLayout.TierHeight(games));
}
