using System.Text.Json;
using Jellyfin.Database.Implementations.Entities;
using MediaBrowser.Controller.Entities;
using MediaBrowser.Controller.Library;
using Microsoft.AspNetCore.Authorization;
using Microsoft.AspNetCore.Http;
using Microsoft.AspNetCore.Mvc;

namespace Jellyfin.Plugin.Lumbre;

[ApiController]
[Authorize]
[Route("Lumbre")]
public class LumbreController(IUserManager users, ILibraryManager library, ProgressService progress) : ControllerBase
{
    private const string ProgressionType = "application/opds-progression+json";

    /// <summary>Says the plugin is here, so the app never signs in to a server without it.</summary>
    [HttpGet("Info")]
    [AllowAnonymous]
    public ActionResult Info() => Json(new Dictionary<string, object> { ["name"] = "lumbre-sync", ["progress"] = 1 }, "application/json");

    /// <summary>The user's position in a book; an empty body when there is none yet.</summary>
    [HttpGet("Progress/{itemId:guid}")]
    public ActionResult GetProgress(Guid itemId)
    {
        if (Find(itemId) is not var (user, book))
        {
            return NotFound();
        }

        Response.Headers.CacheControl = "no-store";
        return progress.Get(user, book) is { } document ? Json(document, ProgressionType) : Ok();
    }

    [HttpPut("Progress/{itemId:guid}")]
    [RequestSizeLimit(128 * 1024)]
    public ActionResult PutProgress(Guid itemId, [FromBody] Progression document)
    {
        if (Find(itemId) is not var (user, book))
        {
            return NotFound();
        }

        if (!document.IsValid)
        {
            return Refused(StatusCodes.Status400BadRequest, "progression-invalid-payload", "Progression could not be updated due to an invalid payload.");
        }

        return progress.Update(user, book, document) is { } stored
            ? Json(stored, ProgressionType)
            : Refused(StatusCodes.Status409Conflict, "progression-date", "A more recent progression point is already available.");
    }

    /// <summary>The signed-in user and the book, if it is one they may open.</summary>
    private (User User, Book Book)? Find(Guid itemId) =>
        Guid.TryParse(User.FindFirst("Jellyfin-UserId")?.Value, out var id)
        && users.GetUserById(id) is { } user
        && library.GetItemById<Book>(itemId, user) is { } book ? (user, book) : null;

    private ContentResult Refused(int status, string type, string title)
    {
        var result = Json(new Dictionary<string, object> { ["type"] = "https://registry.opds.io/error#" + type, ["title"] = title }, "application/problem+json");
        result.StatusCode = status;
        return result;
    }

    private ContentResult Json<T>(T value, string type) => Content(JsonSerializer.Serialize(value), type);
}
