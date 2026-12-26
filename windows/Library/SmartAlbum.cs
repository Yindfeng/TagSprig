using System;
using System.Collections.Generic;
using System.Linq;
using System.Text.Json.Serialization;

namespace TagSprig;

[JsonConverter(typeof(JsonStringEnumConverter<AlbumField>))]
internal enum AlbumField { Name, Folder, Text, Taken, Format, Size, Shape, Subject, Source }

// One row may contain alternatives. An exclusion always vetoes the whole album.
internal sealed record AlbumRule(AlbumField Field, string Value, bool Exclude = false, string Until = "");

internal sealed record AlbumResult(long Modified, long Bytes, string Source, bool Match);

// Snapshots are replaced, never mutated while the photo wall is evaluating a query.
// Keep only match decisions. OCR output, faces and image data are not saved here.
internal sealed record SmartAlbum
{
    public Guid Id { get; init; } = Guid.NewGuid();
    public string Name { get; init; } = "";
    public bool Any { get; init; }
    public AlbumRule[] Rules { get; init; } = [];
    public string[] Excluded { get; init; } = [];
    public Dictionary<string, AlbumResult> Results { get; init; } = [];

    internal SmartAlbum Edit(string name, bool any, AlbumRule[] rules) => this with {
        Name = name, Any = any, Rules = rules,
        Results = any == Any && Rules.SequenceEqual(rules) ? Results : []
    };
}
