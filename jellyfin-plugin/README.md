# Lumbre Sync for Jellyfin

A Jellyfin plugin that keeps your place in a book the same on every device running Lumbre. Jellyfin alone stores only a percentage for a book; this keeps the exact paragraph, and keeps Jellyfin's own progress (Continue Reading, the web reader) in step with it.

Needs Jellyfin 12. Browsing and downloading work without any plugin; this one only adds sync.

## Install

1. Build it with the .NET 10 SDK, or in a container:

   ```sh
   cd jellyfin-plugin
   dotnet build Jellyfin.Plugin.Lumbre -c Release -o out
   # or: podman run --rm -v "$PWD":/src -w /src mcr.microsoft.com/dotnet/sdk:10.0 dotnet build Jellyfin.Plugin.Lumbre -c Release -o out
   ```

2. Copy `out/Jellyfin.Plugin.Lumbre.dll` into a new folder `plugins/Lumbre` in Jellyfin's config directory, and restart Jellyfin.
3. In Lumbre, add the server as a library (`http://your-server:8096`) with your Jellyfin username and password.

There is nothing to switch on. Books downloaded from that library sync when they are opened, left and returned to, and as soon as there is a network after reading offline. Files added to Lumbre any other way don't sync.

## How it decides

- The newest position wins. Opening a book without turning a page doesn't count as moving.
- Progress made in Jellyfin's web reader counts too, but has only a percentage, so Lumbre lands near the spot rather than on it.
- Reaching the last page marks the book as read in Jellyfin.
- Clearing a position in Jellyfin (marking a book read or unread) doesn't move Lumbre.

## API

Every path but `Info` needs a Jellyfin access token, and answers only for books that user may open.

| | |
| --- | --- |
| `GET /Lumbre/Info` | `{"name":"lumbre-sync","progress":1}`: the plugin is here |
| `GET /Lumbre/Progress/{itemId}` | the last position, or an empty body |
| `PUT /Lumbre/Progress/{itemId}` | stores a position; `409` if there is a newer one |

Positions are [OPDS Progression 1.0](https://drafts.opds.io/opds-progression-1.0.html) documents (a draft), with one key of our own: `lumbre`, the place as chapter, block and character. They are stored as one JSON file per user and book in `data/lumbre/progress`.

## Test

```sh
dotnet test Jellyfin.Plugin.Lumbre.Tests
```
