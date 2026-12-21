using Logros.Presentation.TierLists;
using Windows.Foundation;
using Xunit;

namespace Logros.Presentation.Tests;

public sealed class TierDropTests
{
    private static readonly Rect[] Portadas =
    [
        new(4, 4, 60, 90), new(72, 4, 60, 90),
        new(4, 102, 60, 90), new(72, 102, 60, 90),
    ];

    [Fact]
    public void IndexFor_EmptyRowIsZero() =>
        Assert.Equal(0, TierDrop.IndexFor([], new(150, 20), false, -1));

    [Fact]
    public void IndexFor_RightHalfOfItemInsertsAfter() =>
        Assert.Equal(1, TierDrop.IndexFor(Portadas, new(50, 20), false, -1));

    [Fact]
    public void IndexFor_SecondLineOfWrappedRow()
    {
        Assert.Equal(2, TierDrop.IndexFor(Portadas, new(14, 170), false, -1));
        Assert.Equal(3, TierDrop.IndexFor(Portadas, new(45, 110), false, -1));
        Assert.Equal(2, TierDrop.IndexFor(Portadas, new(200, 50), false, -1));
    }

    [Fact]
    public void IndexFor_SameRowAfterOwnPositionCompensates()
    {
        Assert.Equal(3, TierDrop.IndexFor(Portadas, new(130, 120), true, 0));
        Assert.Equal(1, TierDrop.IndexFor(Portadas, new(45, 30), true, 3));
        Assert.Equal(0, TierDrop.IndexFor(Portadas, new(45, 30), true, 0));
    }
}
