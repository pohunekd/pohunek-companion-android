package dev.pohunek.companion.protocol

import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer

/** Daemon error code (class `runtime`) of a `session.list` page that does not fit one control line. */
const val SESSION_LIST_TOO_LARGE: String = "session_list_too_large"

/** Daemon error code (class `runtime`) of a `project.list` page that does not fit one control line. */
const val PROJECT_LIST_TOO_LARGE: String = "project_list_too_large"

/** Client-raised code of a `session.list` page that does not follow its cursor. */
private const val SESSION_LIST_CURSOR_REPEATED: String = "session_list_cursor_repeated"

/** Client-raised code of a `session.list` walk past the item or byte bound. */
private const val SESSION_LIST_WALK_LIMIT: String = "session_list_walk_limit"

/** Client-raised code of a `project.list` page that does not follow its cursor. */
private const val PROJECT_LIST_CURSOR_REPEATED: String = "project_list_cursor_repeated"

/** Client-raised code of a `project.list` walk past the item or byte bound. */
private const val PROJECT_LIST_WALK_LIMIT: String = "project_list_walk_limit"

/** The records and the bytes one walk collects before it gives up; both are positive. */
class WalkBounds(val maxItems: Long, val maxBytes: Long) {
    init {
        require(maxItems >= 1) { "maxItems must be at least 1" }
        require(maxBytes >= 1) { "maxBytes must be at least 1" }
    }
}

/**
 * What distinguishes one paged list method from another: the codes of the method, the [cursor] that continues the listing after a
 * record, and the [serializer] with which the walk measures what it collected.
 */
class PageWalk<T>(
    /** Records one page asks for. */
    val pageSize: Int,
    /** The daemon's "page does not fit one control line" code. */
    val tooLargeCode: String,
    /** The client-raised code for a page that does not follow its cursor. */
    val cursorRepeatedCode: String,
    /** The client-raised code for a walk past the item or byte bound. */
    val walkLimitCode: String,
    /** The method name, for messages. */
    val method: String,
    /** Encodes one page, so the walk can measure the bytes it collected. */
    val serializer: KSerializer<T>,
    /** The cursor that continues the listing after [record], in the order the daemon sorts records. */
    val cursor: (T) -> String,
) {
    init {
        require(pageSize >= 1) { "pageSize must be at least 1" }
    }
}

/** The `session.list` walk: pages of [pageSize] records, cursored by session id. */
fun sessionListWalk(pageSize: Int): PageWalk<SessionInfo> = PageWalk(
    pageSize = pageSize,
    tooLargeCode = SESSION_LIST_TOO_LARGE,
    cursorRepeatedCode = SESSION_LIST_CURSOR_REPEATED,
    walkLimitCode = SESSION_LIST_WALK_LIMIT,
    method = "session.list",
    serializer = SessionInfo.serializer(),
    cursor = { it.id },
)

/** The `project.list` walk: pages of [pageSize] records, cursored by project id. */
fun projectListWalk(pageSize: Int): PageWalk<ProjectInfo> = PageWalk(
    pageSize = pageSize,
    tooLargeCode = PROJECT_LIST_TOO_LARGE,
    cursorRepeatedCode = PROJECT_LIST_CURSOR_REPEATED,
    walkLimitCode = PROJECT_LIST_WALK_LIMIT,
    method = "project.list",
    serializer = ProjectInfo.serializer(),
    cursor = { it.id },
)

/** One page the daemon answered, with the limit that got it: a too-large page halves the limit for the pages that follow. */
private data class Fetched<T>(val limit: Int, val records: List<T>)

/**
 * Collects every record of [walk] by following cursors, asking [fetchPage] for one page at a time. A page the daemon reports too large is
 * asked again at half the size, down to one record, which fails with that error. A daemon that predates paging ignores `limit` and
 * `cursor` and answers the whole current set to every request; such an answer is returned as it is, under the same bounds.
 *
 * Throws the failure of [fetchPage], or a daemon-class error when a page does not follow its cursor or the walk passes [bounds].
 */
suspend fun <T> listAllPages(
    walk: PageWalk<T>,
    bounds: WalkBounds,
    fetchPage: suspend (limit: Int, cursor: String?) -> List<T>,
): List<T> {
    var pageSize = walk.pageSize
    var cursor: String? = null
    val records = ArrayList<T>()
    var bytes = 0L
    while (true) {
        val fetched = fetchHalved(walk, pageSize, cursor, fetchPage)
        pageSize = fetched.limit
        val page = fetched.records
        val whole = wholeSet(walk, records, cursor, pageSize, page)
        if (whole != null) {
            checkBounds(walk, bounds, whole.size.toLong(), pageBytes(walk.serializer, whole))
            return whole
        }
        if (page.isNotEmpty()) {
            val last = walk.cursor(page.last())
            if (cursor != null && compareCursors(last, cursor) <= 0) {
                throw clientError(
                    walk.cursorRepeatedCode,
                    "the daemon answered a ${walk.method} page that does not follow its cursor",
                    "upgrade the daemon and client together",
                )
            }
            bytes += pageBytes(walk.serializer, page)
            records += page
            checkBounds(walk, bounds, records.size.toLong(), bytes)
            cursor = last
        }
        // An empty page, and one shorter than the limit that asked for it, prove the set ended.
        if (page.isEmpty() || page.size < pageSize) break
    }
    return records
}

/** One page at [pageSize], asked again at half the size while the daemon reports it too large. */
private suspend fun <T> fetchHalved(
    walk: PageWalk<T>,
    pageSize: Int,
    cursor: String?,
    fetchPage: suspend (limit: Int, cursor: String?) -> List<T>,
): Fetched<T> {
    var limit = pageSize
    while (true) {
        try {
            return Fetched(limit, fetchPage(limit, cursor))
        } catch (e: ProtocolClientException.Daemon) {
            if (limit <= 1 || !e.error.isTooLarge(walk)) throw e
            limit /= 2
        }
    }
}

/** Fails with [PageWalk.walkLimitCode] when one walk collected more than [bounds] allow. */
private fun <T> checkBounds(walk: PageWalk<T>, bounds: WalkBounds, items: Long, bytes: Long) {
    if (items > bounds.maxItems || bytes > bounds.maxBytes) {
        throw clientError(
            walk.walkLimitCode,
            "the ${walk.method} walk exceeded the records or bytes a client collects",
            "narrow the listing with filters",
        )
    }
}

/**
 * The whole current set when [page] cannot be a page of a paging daemon, else null: an answer longer than the limit unless the daemon
 * predates paging, a first page that is not in ascending cursor order, or one that starts at or before [cursor].
 */
private fun <T> wholeSet(walk: PageWalk<T>, records: List<T>, cursor: String?, pageSize: Int, page: List<T>): List<T>? = when {
    records.isEmpty() && page.size > pageSize -> page
    cursor == null && page.zipWithNext().any { (a, b) -> compareCursors(walk.cursor(a), walk.cursor(b)) >= 0 } -> page
    cursor != null && page.isNotEmpty() && compareCursors(walk.cursor(page.first()), cursor) <= 0 -> page
    else -> null
}

/**
 * Rust `str::cmp` order, which is UTF-8 byte order and so code-point order. `String.compareTo` compares UTF-16 code units instead and
 * orders a supplementary character before U+E000..U+FFFF, which would read a descending first page as an ascending one.
 */
private fun compareCursors(a: String, b: String): Int {
    var left = 0
    var right = 0
    while (left < a.length && right < b.length) {
        val leftPoint = a.codePointAt(left)
        val rightPoint = b.codePointAt(right)
        if (leftPoint != rightPoint) return leftPoint.compareTo(rightPoint)
        left += Character.charCount(leftPoint)
        right += Character.charCount(rightPoint)
    }
    return when {
        left < a.length -> 1
        right < b.length -> -1
        else -> 0
    }
}

/** The bytes of one page on the wire, the measure of the walk's byte bound. */
private fun <T> pageBytes(serializer: KSerializer<T>, page: List<T>): Long =
    Wire.json.encodeToString(ListSerializer(serializer), page).toByteArray(Charsets.UTF_8).size.toLong()

private fun ProtocolError.isTooLarge(walk: PageWalk<*>): Boolean = errorClass == ErrorClass.Runtime && code == walk.tooLargeCode

private fun clientError(code: String, message: String, recovery: String): ProtocolClientException =
    ProtocolClientException.Daemon(ProtocolError(ErrorClass.Daemon, code, message, recovery))
