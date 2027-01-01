using System.Text.Json;

namespace Jellyfin.Plugin.Lumbre;

/// <summary>What a device reported, with the ticks written to Jellyfin for it: other ticks there mean another client moved on.</summary>
public record StoredProgress(long Ticks, Progression Document);

/// <summary>One small JSON file per user and book.</summary>
public class ProgressStore(string root)
{
    private string PathOf(Guid user, Guid book) => Path.Combine(root, user.ToString("N"), book.ToString("N") + ".json");

    public StoredProgress? Get(Guid user, Guid book)
    {
        try
        {
            return JsonSerializer.Deserialize<StoredProgress>(File.ReadAllText(PathOf(user, book)));
        }
        catch (Exception e) when (e is FileNotFoundException or DirectoryNotFoundException or JsonException)
        {
            return null;
        }
    }

    public void Save(Guid user, Guid book, StoredProgress progress)
    {
        var path = PathOf(user, book);
        Directory.CreateDirectory(Path.GetDirectoryName(path)!);
        // Renamed into place, so a crash never leaves half a file.
        var tmp = path + ".tmp";
        File.WriteAllText(tmp, JsonSerializer.Serialize(progress));
        File.Move(tmp, path, overwrite: true);
    }
}
