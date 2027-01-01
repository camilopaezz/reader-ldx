using System.Text.Json.Serialization;

namespace Jellyfin.Plugin.Lumbre;

// Names are spelled out because Jellyfin's own JSON settings would write them in PascalCase.

/// <summary>An OPDS Progression 1.0 document (https://drafts.opds.io/opds-progression-1.0.html).</summary>
public record Progression
{
    [JsonPropertyName("modified")]
    public required DateTimeOffset Modified { get; init; }

    [JsonPropertyName("device")]
    public required ProgressionDevice Device { get; init; }

    /// <summary>How far into the book, from 0 to 1.</summary>
    [JsonPropertyName("progression")]
    public required double Value { get; init; }

    [JsonPropertyName("title"), JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public string? Title { get; init; }

    /// <summary>Places in the book as chapter paths, each with a text fragment where there is text.</summary>
    [JsonPropertyName("references"), JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public IReadOnlyList<string>? References { get; init; }

    /// <summary>Not in the draft: Lumbre's own exact place, which other readers ignore.</summary>
    [JsonPropertyName("lumbre"), JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public LumbreAnchor? Lumbre { get; init; }

    [JsonIgnore]
    public bool IsValid => Value is >= 0 and <= 1
        && Device is { Id.Length: > 0 and <= 200, Name.Length: > 0 and <= 200 }
        && (Title is null || Title.Length <= 500)
        && (References is null || (References.Count <= 16 && References.All(r => r is { Length: <= 4096 })));
}

public record ProgressionDevice([property: JsonPropertyName("id")] string Id, [property: JsonPropertyName("name")] string Name);

public record LumbreAnchor(
    [property: JsonPropertyName("chapter")] int Chapter,
    [property: JsonPropertyName("block")] int Block,
    [property: JsonPropertyName("char")] int Char);
