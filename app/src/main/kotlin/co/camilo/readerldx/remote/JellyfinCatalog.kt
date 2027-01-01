package co.camilo.readerldx.remote

import java.net.URLDecoder
import java.net.URLEncoder
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

/**
 * Browses a Jellyfin's books through its own API, as the same [Feed]s an OPDS catalog gives, so one screen shows both.
 * The addresses in them are [Place]s, not URLs.
 */
class JellyfinCatalog(private val http: RemoteHttp, private val client: JellyfinClient, private val labels: Labels) {
    data class Labels(val continueReading: String, val recentlyAdded: String, val browse: String, val allBooks: String, val authors: String)

    internal enum class Kind { Home, Library, Author, Authors, Started, Recent, Search }

    /** One list in the catalog: what [id] names depends on the [kind]; [start] is where its page begins. */
    internal data class Place(val kind: Kind, val id: String = "", val title: String = "", val start: Int = 0) {
        val address get() = listOf(kind.name, start.toString(), id, title).joinToString("/") { URLEncoder.encode(it, "UTF-8") }

        companion object {
            /** Anything else, such as the server's own address, is the front page. */
            fun of(address: String): Place = runCatching {
                val (kind, start, id, title) = address.split('/').map { URLDecoder.decode(it, "UTF-8") }
                Place(Kind.valueOf(kind), id, title, start.toInt())
            }.getOrDefault(Place(Kind.Home))
        }
    }

    suspend fun feed(server: Server, address: String): Feed = client.signedIn(server) { base, credentials ->
        val place = Place.of(address)
        with(Api(base, credentials)) {
            when (place.kind) {
                Kind.Home -> home(address)
                Kind.Authors -> authors(place)
                Kind.Search -> search(place)
                Kind.Library -> books(place, if (place.id.isEmpty()) ByName else "$ByName&parentId=${place.id}")
                Kind.Author -> books(place, "$ByName&personIds=${place.id}")
                Kind.Started -> books(place, Started)
                Kind.Recent -> books(place, Recent)
            }
        }
    }

    private class Page(val items: List<JSONObject>, val total: Int)

    private inner class Api(val base: String, val credentials: Credentials) {
        suspend fun page(path: String): Page {
            val text = http.get(base + path, credentials, "application/json").text
            return runCatching {
                val root = JSONObject(text)
                val items = root.getJSONArray("Items")
                Page((0 until items.length()).map(items::getJSONObject), root.optInt("TotalRecordCount"))
            }.getOrElse { throw RemoteError.NotACatalog(it) }
        }

        suspend fun items(query: String, start: Int, limit: Int) =
            page("/Items?recursive=true&includeItemTypes=Book&fields=Overview,Path,People&enableUserData=false&startIndex=$start&limit=$limit&$query")

        suspend fun people(query: String, start: Int, limit: Int) = page("/Persons?personTypes=Author&enableUserData=false&startIndex=$start&limit=$limit$query")

        suspend fun home(address: String): Feed = coroutineScope {
            val views = async { page("/UserViews") }
            val started = async { items(Started, 0, StartedShown) }
            val recent = items(Recent, 0, RecentShown)
            fun group(title: String, page: Page, kind: Kind) =
                FeedSection(title, emptyList(), page.items.map(::publication), Place(kind, title = title).address.takeIf { page.total > page.items.size })
            // Libraries of mixed content have no type; their books are among all books.
            val libraries = views.await().items.filter { it.optString("CollectionType") == "books" }
                .map { NavigationEntry(it.getString("Name"), Place(Kind.Library, it.getString("Id"), it.getString("Name")).address) }
            val everything = NavigationEntry(labels.allBooks, Place(Kind.Library, title = labels.allBooks).address, count = recent.total)
            val authors = NavigationEntry(labels.authors, Place(Kind.Authors, title = labels.authors).address)
            val sections = listOf(
                group(labels.continueReading, started.await(), Kind.Started),
                FeedSection(labels.browse, listOf(everything) + (if (libraries.size > 1) libraries else emptyList()) + authors, emptyList()),
                group(labels.recentlyAdded, recent, Kind.Recent),
            )
            Feed("", address, if (recent.total == 0) emptyList() else sections.filter { it.navigation.isNotEmpty() || it.publications.isNotEmpty() }, search = Search)
        }

        suspend fun books(place: Place, query: String): Feed {
            val page = items(query, place.start, PageSize)
            return feed(place, page, publications = page.items.map(::publication))
        }

        suspend fun authors(place: Place): Feed {
            val page = people("", place.start, PageSize)
            return feed(place, page, page.items.map(::author))
        }

        /** Jellyfin searches titles; authors are looked up beside them and open their books. */
        suspend fun search(place: Place): Feed = coroutineScope {
            val term = "searchTerm=" + URLEncoder.encode(place.id, "UTF-8")
            val authors = async { if (place.start == 0) people("&$term", 0, AuthorsShown).items.map(::author) else emptyList() }
            val page = items(term, place.start, PageSize)
            feed(place, page, authors.await(), page.items.map(::publication))
        }

        private fun feed(place: Place, page: Page, navigation: List<NavigationEntry> = emptyList(), publications: List<Publication> = emptyList()): Feed {
            val end = place.start + page.items.size
            val next = place.copy(start = end).address.takeIf { page.items.isNotEmpty() && end < page.total }
            return Feed(place.title, place.address, listOf(FeedSection(null, navigation, publications)), next, Search)
        }

        private fun author(item: JSONObject) = NavigationEntry(item.getString("Name"), Place(Kind.Author, item.getString("Id"), item.getString("Name")).address)

        private fun publication(item: JSONObject): Publication {
            val id = item.getString("Id")
            val name = item.optString("Name")
            val file = item.optString("Path").substringAfterLast('/').substringAfterLast('\\')
            val people = item.optJSONArray("People")
            val cover = item.optJSONObject("ImageTags")?.optString("Primary")?.ifEmpty { null }?.let { "$base/Items/$id/Images/Primary?tag=$it&quality=90" }
            return Publication(
                id = dashed(id), title = name,
                authors = (0 until (people?.length() ?: 0)).map(people!!::getJSONObject).filter { it.optString("Type") == "Author" }.map { it.getString("Name") },
                summary = item.optString("Overview").ifBlank { null },
                cover = cover?.let { "$it&maxHeight=600" }, thumbnail = cover?.let { "$it&maxHeight=300" },
                acquisitions = if ('.' !in file) emptyList() else listOf(
                    // The file's name tells two editions with one title apart.
                    Acquisition("$base/Items/$id/Download", typeOf(file.substringAfterLast('.').lowercase()), file.substringBeforeLast('.').takeIf { it != name }),
                ),
            )
        }
    }

    internal companion object {
        const val PageSize = 50
        private const val StartedShown = 3
        private const val RecentShown = 8
        private const val AuthorsShown = 5
        private const val ByName = "sortBy=SortName"
        private const val Started = "filters=IsResumable&sortBy=DatePlayed&sortOrder=Descending"
        private const val Recent = "sortBy=DateCreated,SortName&sortOrder=Descending,Ascending"
        private val Search = SearchLink("${Kind.Search}/0/{searchTerms}/", null)

        private fun typeOf(extension: String) = when (extension) {
            "epub" -> Acquisition.EpubType
            "mobi" -> "application/x-mobipocket-ebook"
            "cbz", "cbr" -> "application/x-$extension"
            else -> "application/$extension"
        }

        /** The form the OPDS plugin gives ids in, so a library switched from it still knows its downloads. */
        fun dashed(id: String) = if (id.length != 32) id else listOf(0..7, 8..11, 12..15, 16..19, 20..31).joinToString("-") { id.substring(it) }
    }
}
