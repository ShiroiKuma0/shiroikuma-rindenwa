package org.linphone.shiroikuma.file

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/** What is looked for: the text as typed, how it is read, and the filter chips that are on. */
data class SkSearchSpec(val query: String, val isRegex: Boolean, val chips: Set<String>)

/** The names of the filter chips. They are stored in pins: never rename one. */
object SkSearchChip {
    const val KIND = "k:"
    const val TAG = "t:"
    const val UNTAGGED = "u"
}

/**
 * What the filters show: what was found, counted. The kinds are counted before a kind is chosen (they
 * are the shares of the bar); codes, years and tags are those of what is left, the most used first.
 */
class SkSearchFacets(
    val found: Int,
    val total: Int,
    val isDone: Boolean,
    /** Why the expression cannot be read. */
    val error: String?,
    val kinds: Map<SkFindKind, Int>,
    val codes: List<Pair<String, Int>>,
    val years: List<Pair<String, Int>>,
    val tags: List<Pair<String, Int>>,
    val untagged: Int
)

/** The tags of all names under the directory, whatever is looked for: the most used first. */
class SkAllTags(
    val codes: List<Pair<String, Int>> = emptyList(),
    val years: List<Pair<String, Int>> = emptyList(),
    val words: List<Pair<String, Int>> = emptyList()
)

/**
 * shiroikuma-rindenwa fork — one search of a directory and everything below it, after 書類管理's
 * `SkSearchSession`: the tree is walked **once** and kept in memory; every further key and chip only
 * filters that list. Results come while the walk still runs. Both callbacks run on the filter thread.
 */
class SkFileSearch(
    root: File,
    private val hidden: Boolean,
    private val tagList: () -> List<SkTag>,
    private val onAllTags: (SkAllTags) -> Unit,
    private val onFound: (id: Int, facets: SkSearchFacets, found: List<SkFileEntry>) -> Unit
) : Closeable {
    private val filter = Executors.newSingleThreadExecutor()

    @Volatile
    private var closed = false

    @Volatile
    private var wanted = 0

    // Everything below belongs to the filter thread.
    private val all = ArrayList<SkFileEntry>()
    private var isWalkDone = false
    private var running = 0
    private var query: SkTagQuery? = null
    private var tagChips = emptyList<String>()
    private var kindChips = emptySet<String>()
    private var untagged = false
    private var scanned = 0
    private val found = ArrayList<SkFileEntry>()
    private var counts = SkTagCounts()
    private val kinds = IntArray(SkFindKind.entries.size)
    private val allCounts = SkTagCounts()

    init {
        Thread({ walk(root) }, "sk-file-walk").start()
    }

    /** Look for [spec] from now on; its results carry the number that is returned. */
    fun setSpec(spec: SkSearchSpec): Int {
        val id = ++wanted
        onFilter {
            running = id
            query = SkTagQuery.parse(
                // The blank at the end belongs to the “ -- ” that was just typed.
                if (spec.isRegex || SkTagQuery.divider(spec.query) != null) spec.query else spec.query.trim(),
                spec.isRegex,
                tagList()
            )
            tagChips = spec.chips.filter { it.startsWith(SkSearchChip.TAG) }.map { SkTags.fold(it.removePrefix(SkSearchChip.TAG)) }
            kindChips = spec.chips.filter { it.startsWith(SkSearchChip.KIND) }.toSet()
            untagged = SkSearchChip.UNTAGGED in spec.chips
            scanned = 0
            found.clear()
            counts = SkTagCounts()
            kinds.fill(0)
            advance()
        }
        return id
    }

    override fun close() {
        closed = true
        filter.shutdownNow()
    }

    private fun onFilter(work: () -> Unit) {
        try {
            filter.execute { if (!closed) work() }
        } catch (_: RejectedExecutionException) {
            // Closed in between.
        }
    }

    private fun walk(root: File) {
        var batch = ArrayList<SkFileEntry>()
        var sent = System.currentTimeMillis()

        fun send(done: Boolean) {
            val news = batch
            batch = ArrayList()
            sent = System.currentTimeMillis()
            onFilter { take(news, done) }
        }

        fun add(path: Path, attributes: BasicFileAttributes) {
            val isDirectory = attributes.isDirectory
            batch.add(
                SkFileEntry(
                    path.toString(),
                    path.fileName.toString(),
                    isDirectory,
                    attributes.lastModifiedTime().toMillis(),
                    if (isDirectory) 0 else attributes.size()
                )
            )
            if (System.currentTimeMillis() - sent > INTERVAL_MILLIS) send(false)
        }

        fun isLeftOut(path: Path): Boolean = !hidden && path.fileName?.toString()?.startsWith(".") == true
        val top = root.toPath()
        try {
            Files.walkFileTree(
                top,
                object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                        if (closed) return FileVisitResult.TERMINATE
                        if (dir == top) return FileVisitResult.CONTINUE
                        if (isLeftOut(dir)) return FileVisitResult.SKIP_SUBTREE
                        add(dir, attrs)
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                        if (closed) return FileVisitResult.TERMINATE
                        if (!isLeftOut(file)) add(file, attrs)
                        return FileVisitResult.CONTINUE
                    }

                    // A directory that may not be read is passed over, not the end of the walk.
                    override fun visitFileFailed(file: Path, exc: IOException) = FileVisitResult.CONTINUE

                    override fun postVisitDirectory(dir: Path, exc: IOException?) = FileVisitResult.CONTINUE
                }
            )
        } catch (_: Exception) {
            // What was found so far stands.
        }
        send(true)
    }

    private fun take(news: List<SkFileEntry>, done: Boolean) {
        all.addAll(news)
        isWalkDone = done
        for (entry in news) {
            if (entry.name.contains(SkTags.SEPARATOR)) allCounts.add(SkTagName.split(entry.name, entry.isDirectory), true)
        }
        onAllTags(
            SkAllTags(SkTagCounts.sorted(allCounts.codes), SkTagCounts.sorted(allCounts.years), SkTagCounts.sorted(allCounts.words))
        )
        advance()
    }

    /** Filter the names that came since the last time, and hand over what there is. */
    private fun advance() {
        val query = query ?: return
        while (scanned < all.size) {
            // A newer search is waiting: it starts over anyway.
            if (scanned and 0x3FF == 0 && (running != wanted || closed)) return
            val entry = all[scanned++]
            if (!query.matchesName(entry.name)) continue
            val facts = SkNameFacts(entry.name)
            if (untagged && facts.parts.tags.isNotEmpty()) continue
            if (!tagChips.all { facts.hasTag(it) }) continue
            val kind = SkFindKind.of(entry)
            // Counted before the kind narrows: the shares of the kinds.
            ++kinds[kind.ordinal]
            if (kindChips.isNotEmpty() && SkSearchChip.KIND + kind.name !in kindChips) continue
            found.add(entry)
            counts.add(facts.parts, true)
        }
        if (running != wanted || closed) return
        onFound(
            running,
            SkSearchFacets(
                found.size,
                all.size,
                isWalkDone,
                query.error,
                SkFindKind.entries.associateWith { kinds[it.ordinal] }.filterValues { it > 0 },
                SkTagCounts.sorted(counts.codes),
                SkTagCounts.sorted(counts.years),
                SkTagCounts.sorted(counts.words),
                counts.untagged
            ),
            found.toList()
        )
    }

    private companion object {
        const val INTERVAL_MILLIS = 400L
    }
}
