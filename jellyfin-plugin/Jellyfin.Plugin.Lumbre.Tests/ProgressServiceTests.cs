using System.Text.Json;
using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Dto;
using MediaBrowser.Model.Entities;
using NSubstitute;
using Xunit;

namespace Jellyfin.Plugin.Lumbre.Tests;

public sealed class ProgressServiceTests : IDisposable
{
    private static readonly DateTimeOffset Noon = new(2026, 1, 2, 12, 0, 0, TimeSpan.Zero);

    private readonly string _root = Directory.CreateTempSubdirectory("lumbre").FullName;
    private readonly User _user = new("reader", "auth", "reset");
    private readonly Book _book = new() { Id = Guid.NewGuid(), RunTimeTicks = 10_000_000 };
    private readonly IUserDataManager _userData = Substitute.For<IUserDataManager>();
    private readonly UserItemData _native = new() { Key = "k" };
    private readonly ProgressService _service;

    public ProgressServiceTests()
    {
        // Stands in for Jellyfin: what is saved is what is read back.
        _userData.GetUserData(_user, _book).Returns(_native);
        _userData.When(m => m.SaveUserData(_user, _book, Arg.Any<UpdateUserItemDataDto>(), Arg.Any<UserDataSaveReason>())).Do(call =>
        {
            var dto = call.Arg<UpdateUserItemDataDto>();
            _native.PlaybackPositionTicks = dto.PlaybackPositionTicks ?? _native.PlaybackPositionTicks;
            _native.LastPlayedDate = dto.LastPlayedDate ?? _native.LastPlayedDate;
            _native.Played = dto.Played ?? _native.Played;
        });
        _service = new ProgressService(_userData, new ProgressStore(_root));
    }

    public void Dispose() => Directory.Delete(_root, true);

    private static Progression At(double value, DateTimeOffset modified) => new()
    {
        Modified = modified, Device = new ProgressionDevice("urn:uuid:1", "Phone"), Value = value,
        References = ["c1.xhtml#:~:text=It%20was"], Lumbre = new LumbreAnchor(3, 14, 15),
    };

    [Fact]
    public void NothingReadIsNoPosition() => Assert.Null(_service.Get(_user, _book));

    [Fact]
    public void APositionComesBackWholeAndShowsInJellyfin()
    {
        _service.Update(_user, _book, At(.42, Noon));
        var read = new ProgressService(_userData, new ProgressStore(_root)).Get(_user, _book)!;
        Assert.Equal(new LumbreAnchor(3, 14, 15), read.Lumbre);
        Assert.Equal(["c1.xhtml#:~:text=It%20was"], read.References!);
        Assert.Equal(Noon, read.Modified);
        Assert.Equal(4_200_000, _native.PlaybackPositionTicks);
        Assert.False(_native.Played);
    }

    [Fact]
    public void AnOlderPositionIsRefused()
    {
        _service.Update(_user, _book, At(.42, Noon));
        Assert.Null(_service.Update(_user, _book, At(.1, Noon.AddMinutes(-1))));
        Assert.Equal(.42, _service.Get(_user, _book)!.Value);
        // Sent again after a lost answer, the same one is fine.
        Assert.NotNull(_service.Update(_user, _book, At(.42, Noon)));
    }

    [Fact]
    public void AClockAheadDoesNotLockOthersOut()
    {
        var stored = _service.Update(_user, _book, At(.42, DateTimeOffset.UtcNow.AddDays(1)))!;
        Assert.True(stored.Modified <= DateTimeOffset.UtcNow);
        Thread.Sleep(5);
        Assert.NotNull(_service.Update(_user, _book, At(.5, DateTimeOffset.UtcNow)));
    }

    [Theory]
    [InlineData(DateTimeKind.Utc)]
    [InlineData(DateTimeKind.Unspecified)]
    public void ReadingOnInJellyfinWins(DateTimeKind kind)
    {
        _service.Update(_user, _book, At(.42, Noon));
        _native.PlaybackPositionTicks = 6_000_000;
        _native.LastPlayedDate = DateTime.SpecifyKind(Noon.UtcDateTime.AddMinutes(5), kind);
        var latest = _service.Get(_user, _book)!;
        Assert.Equal(.6, latest.Value);
        Assert.Equal(Noon.AddMinutes(5), latest.Modified);
        Assert.Null(latest.Lumbre);
        Assert.Null(_service.Update(_user, _book, At(.5, Noon.AddMinutes(1))));
        Assert.NotNull(_service.Update(_user, _book, At(.7, Noon.AddMinutes(6))));
        Assert.Equal(.7, _service.Get(_user, _book)!.Value);
    }

    [Fact]
    public void AClearedPositionInJellyfinKeepsOurs()
    {
        _service.Update(_user, _book, At(.42, Noon));
        _native.PlaybackPositionTicks = 0;
        _native.LastPlayedDate = Noon.UtcDateTime.AddMinutes(5);
        Assert.Equal(.42, _service.Get(_user, _book)!.Value);
    }

    [Fact]
    public void TheLastPageMarksTheBookRead()
    {
        _service.Update(_user, _book, At(1, Noon));
        Assert.True(_native.Played);
        Assert.Equal(0, _native.PlaybackPositionTicks);
        Assert.Equal(1, _service.Get(_user, _book)!.Value);
    }

    [Fact]
    public void ABookWithoutALengthStillHasAPosition()
    {
        _book.RunTimeTicks = null;
        _native.PlaybackPositionTicks = 2_500_000;
        Assert.Equal(.25, _service.Get(_user, _book)!.Value);
    }

    [Fact]
    public void BadPositionsAreInvalid()
    {
        Assert.True(At(0, Noon).IsValid);
        Assert.False(At(1.1, Noon).IsValid);
        Assert.False((At(.5, Noon) with { Device = new ProgressionDevice("", "Phone") }).IsValid);
        Assert.False((At(.5, Noon) with { Device = null! }).IsValid);
        Assert.False((At(.5, Noon) with { References = [new string('a', 5000)] }).IsValid);
    }

    [Fact]
    public void TheDocumentIsSpelledAsTheDraftSays()
    {
        var json = JsonSerializer.SerializeToElement(At(.42, Noon));
        Assert.Equal(["modified", "device", "progression", "references", "lumbre"], json.EnumerateObject().Select(p => p.Name));
        Assert.Equal(["id", "name"], json.GetProperty("device").EnumerateObject().Select(p => p.Name));
    }
}
