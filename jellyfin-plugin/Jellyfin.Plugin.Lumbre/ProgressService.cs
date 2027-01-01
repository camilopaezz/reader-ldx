using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using MediaBrowser.Model.Dto;
using MediaBrowser.Model.Entities;

namespace Jellyfin.Plugin.Lumbre;

/// <summary>Reads and writes reading positions, keeping the plugin's exact ones and Jellyfin's percentages in step.</summary>
public class ProgressService(IUserDataManager userData, ProgressStore store)
{
    /// <summary>Jellyfin's web reader stores the fraction read as this many ticks, whatever the book's length.</summary>
    private const long WholeBook = 10_000_000;

    private readonly Lock _lock = new();

    /// <summary>The latest position: the one a device reported, or Jellyfin's if its own reader has moved since.</summary>
    public Progression? Get(User user, Book book)
    {
        lock (_lock)
        {
            return Latest(user, book);
        }
    }

    /// <summary>Stores <paramref name="incoming"/> unless there is a newer position; returns what is stored, or null when it was too old.</summary>
    public Progression? Update(User user, Book book, Progression incoming)
    {
        // A device whose clock runs ahead must not lock the others out until its time comes.
        var now = DateTimeOffset.UtcNow;
        var document = incoming.Modified > now ? incoming with { Modified = now } : incoming;
        lock (_lock)
        {
            if (Latest(user, book) is { } latest && latest.Modified > document.Modified)
            {
                return null;
            }

            var finished = document.Value >= 1;
            // Jellyfin keeps no position for finished books, and lists any other in Continue Reading.
            var ticks = finished ? 0 : (long)Math.Round(document.Value * Total(book));
            store.Save(user.Id, book.Id, new StoredProgress(ticks, document));
            userData.SaveUserData(
                user,
                book,
                new UpdateUserItemDataDto { PlaybackPositionTicks = ticks, LastPlayedDate = document.Modified.UtcDateTime, Played = finished ? true : null },
                UserDataSaveReason.PlaybackProgress);
            return document;
        }
    }

    private Progression? Latest(User user, Book book)
    {
        var stored = store.Get(user.Id, book.Id);
        var native = userData.GetUserData(user, book);
        // No ticks is no position: Jellyfin clears them when a book is marked read or unread, or opened and closed again.
        if (native is not { PlaybackPositionTicks: > 0 } || native.PlaybackPositionTicks == stored?.Ticks)
        {
            return stored?.Document;
        }

        var played = native.LastPlayedDate is { } date
            ? new DateTimeOffset(date.Kind == DateTimeKind.Local ? date.ToUniversalTime() : DateTime.SpecifyKind(date, DateTimeKind.Utc))
            : DateTimeOffset.UnixEpoch;
        return stored is not null && stored.Document.Modified >= played ? stored.Document : new Progression
        {
            Modified = played,
            Device = new ProgressionDevice("urn:lumbre:jellyfin", "Jellyfin"),
            Value = Math.Clamp((double)native.PlaybackPositionTicks / Total(book), 0, 1),
        };
    }

    private static long Total(Book book) => book.RunTimeTicks is > 0 and var ticks ? ticks : WholeBook;
}
