package de.jeanlucmakiola.agendula.data.prefs

import de.jeanlucmakiola.agendula.domain.Block
import de.jeanlucmakiola.agendula.domain.BlockOptions
import de.jeanlucmakiola.agendula.domain.BlockSource
import de.jeanlucmakiola.agendula.domain.BlockType
import de.jeanlucmakiola.agendula.domain.BlockWidth
import de.jeanlucmakiola.agendula.domain.Rule
import de.jeanlucmakiola.agendula.domain.SmartList
import de.jeanlucmakiola.agendula.domain.TileColor
import de.jeanlucmakiola.agendula.domain.View
import de.jeanlucmakiola.agendula.domain.ViewIcon
import de.jeanlucmakiola.agendula.domain.normalized
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Stored form of the views, in order. A `v1` line comes first, then each view
 * as a `view|id|name|icon|quickAdd|scope` line followed by its blocks as
 * `block|id|type|width|ignoreScope|source|options` lines.
 *
 * Rules (a scope, a `rules:` source) are written by [RuleCodec], so list
 * ids are qualified by their store (`OWN:3`) here too. Sources read `smart:TODAY`,
 * `list:OWN%3A3`, `tag:…`, `filter:4` or `rules:…`; options are `key=value`
 * pairs joined by `;`. Text is URL-encoded and booleans are `1` / `0`.
 *
 * A later version that adds an option key or an enum value bumps [VERSION], so an
 * older one reads none of its layout rather than a part of it. A writer has to
 * keep the lines [decode] skips rather than encode only what it read, or a view
 * from a newer version, or with a scope that doesn't parse, is lost.
 *
 * `v2` (1.6) added start-date rules and a block sort's direction (`sort=TITLE:R`).
 * A `v1` layout reads as it is and is written back as `v2`.
 *
 * Fixed once released — don't change without a data migration.
 */
internal object ViewCodec {

    const val VERSION = "v2"

    /** The versions [decode] reads: this one and those it only added to. */
    private val READABLE = setOf("v1", VERSION)

    /**
     * The views in [raw], with only the list ids of [mode]'s store. Lines that
     * don't read are skipped, and a stored layout of another version reads as none.
     */
    fun decode(raw: String?, mode: String): List<View> {
        val lines = raw.orEmpty().split('\n').filter { it.isNotBlank() }
        if (lines.firstOrNull() !in READABLE) return emptyList()
        val views = mutableListOf<View>()
        // A block line belongs to the view above it; those under an unreadable view go with it.
        var current: View? = null
        fun close() {
            current?.let { views += it.copy(blocks = it.blocks.normalized()) }
            current = null
        }
        lines.drop(1).forEach { line ->
            val f = line.split('|')
            when (f.firstOrNull()) {
                "view" -> {
                    close()
                    current = runCatching { decodeView(f, mode) }.getOrNull()
                }
                "block" -> current?.let { view ->
                    runCatching { decodeBlock(f, mode) }.getOrNull()?.let { current = view.copy(blocks = view.blocks + it) }
                }
            }
        }
        close()
        return views.distinctBy { it.id }
    }

    fun encode(views: List<View>, mode: String): String = buildList {
        add(VERSION)
        views.forEach { view ->
            add(
                listOf(
                    "view",
                    view.id.toString(),
                    encode(view.name),
                    view.icon.name,
                    flag(view.quickAdd),
                    view.scope?.let { RuleCodec.encode(it, mode) }.orEmpty(),
                ).joinToString("|"),
            )
            view.blocks.forEach { add(encodeBlock(it, mode)) }
        }
    }.joinToString("\n")

    /**
     * [raw] with [view] written in place of the stored view with its id, or added
     * at the end. Lines that don't read stay, those of [view] after its blocks. A
     * layout of another version is returned as it is: writing over it would lose it.
     */
    fun upsert(raw: String?, view: View, mode: String): String {
        val layout = Layout.of(raw) ?: return raw.orEmpty()
        val chunk = layout.chunks.firstOrNull { it.id == view.id }
        val encoded = encode(listOf(view), mode).lines().drop(1)
        val written = if (chunk == null) {
            layout.chunks + Chunk(encoded)
        } else {
            val unread = chunk.lines.drop(1).filter { runCatching { decodeBlock(it.split('|'), mode) }.getOrNull() == null }
            layout.chunks.map { if (it === chunk) Chunk(encoded + unread) else it }
        }
        return layout.copy(chunks = written).text()
    }

    /** Whether a layout stored as [raw] can be written: nothing stored, or this version's. */
    fun writable(raw: String?): Boolean = Layout.of(raw) != null

    /** The view ids in [raw], read from every view line, also one that doesn't read otherwise. */
    fun ids(raw: String?): Set<Long> = Layout.of(raw)?.chunks?.mapNotNullTo(HashSet()) { it.id }.orEmpty()

    /** The highest of [ids]. */
    fun maxId(raw: String?): Long? = ids(raw).maxOrNull()

    /** [raw] without the view [id]; another version's layout is returned as it is. */
    fun remove(raw: String?, id: Long): String {
        val layout = Layout.of(raw) ?: return raw.orEmpty()
        return layout.copy(chunks = layout.chunks.filterNot { it.id == id }).text()
    }

    /**
     * [raw] with its views in the order of [ids]. A view [ids] leaves out, and one
     * that doesn't read, keeps its slot.
     */
    fun reorder(raw: String?, ids: List<Long>): String {
        val layout = Layout.of(raw) ?: return raw.orEmpty()
        val named = layout.chunks.filter { it.id in ids }
        val ordered = named.sortedBy { ids.indexOf(it.id) }.iterator()
        return layout.copy(chunks = layout.chunks.map { if (it.id in ids) ordered.next() else it }).text()
    }

    /** One view's lines: its `view` line and the block lines under it. */
    private class Chunk(val lines: List<String>) {
        val id: Long? = lines.first().split('|').getOrNull(1)?.toLongOrNull()
    }

    /** A stored layout of this version: lines before the first view, then each view's. */
    private data class Layout(val head: List<String>, val chunks: List<Chunk>) {
        fun text(): String = (listOf(VERSION) + head + chunks.flatMap { it.lines }).joinToString("\n")

        companion object {
            /** [raw] in chunks; nothing stored reads as an empty layout, another version as `null`. */
            fun of(raw: String?): Layout? {
                val lines = raw.orEmpty().split('\n').filter { it.isNotBlank() }
                if (lines.isEmpty()) return Layout(emptyList(), emptyList())
                if (lines.first() !in READABLE) return null
                val head = lines.drop(1).takeWhile { !it.startsWith("view|") }
                val chunks = mutableListOf<MutableList<String>>()
                lines.drop(1 + head.size).forEach { line ->
                    if (line.startsWith("view|")) chunks += mutableListOf(line) else chunks.last() += line
                }
                return Layout(head, chunks.map { Chunk(it) })
            }
        }
    }

    private fun decodeView(f: List<String>, mode: String): View? {
        if (f.size != 6) return null
        return View(
            id = f[1].toLongOrNull() ?: return null,
            name = decode(f[2]),
            icon = enumOr(f[3], ViewIcon.HOME),
            quickAdd = f[4] != "0",
            scope = f[5].takeIf { it.isNotEmpty() }?.let { RuleCodec.decode(it, mode) },
            blocks = emptyList(),
        )
    }

    private fun encodeBlock(block: Block, mode: String): String = listOf(
        "block",
        block.id.toString(),
        block.type.name,
        block.width.name,
        flag(block.ignoreScope),
        block.source?.let { encodeSource(it, mode) }.orEmpty(),
        encodeOptions(block.options),
    ).joinToString("|")

    private fun decodeBlock(f: List<String>, mode: String): Block? {
        if (f.size != 7) return null
        val type = BlockType.valueOf(f[2])
        return Block(
            id = f[1].toLongOrNull() ?: return null,
            type = type,
            width = enumOr(f[3], type.widths.first()),
            ignoreScope = f[4] == "1",
            source = f[5].takeIf { it.isNotEmpty() }?.let { decodeSource(it, mode) },
            options = decodeOptions(type, pairs(f[6])),
        )
    }

    private fun encodeSource(source: BlockSource, mode: String): String = when (source) {
        is BlockSource.Smart -> "smart:${source.smart.name}"
        is BlockSource.List -> "list:${encode("$mode:${source.listId}")}"
        is BlockSource.ListElsewhere -> "list:${encode(source.ref)}"
        is BlockSource.Tag -> "tag:${encode(source.tag)}"
        is BlockSource.Filter -> "filter:${source.filterId}"
        is BlockSource.Rules -> "rules:${RuleCodec.encode(source.rule, mode)}"
    }

    /** The source [text] names; a list of another store stays as its stored ref. */
    private fun decodeSource(text: String, mode: String): BlockSource {
        val kind = text.substringBefore(':')
        val value = text.substringAfter(':')
        return when (kind) {
            "smart" -> BlockSource.Smart(SmartList.valueOf(value))
            "list" -> decode(value).let { ref ->
                ref.removePrefix("$mode:").takeIf { it != ref }?.toLongOrNull()?.let(BlockSource::List)
                    ?: BlockSource.ListElsewhere(ref)
            }
            "tag" -> BlockSource.Tag(decode(value))
            "filter" -> BlockSource.Filter(value.toLong())
            "rules" -> BlockSource.Rules(RuleCodec.decode(value, mode))
            else -> throw IllegalArgumentException("Unknown source $kind")
        }
    }

    private fun encodeOptions(options: BlockOptions): String = when (options) {
        is BlockOptions.Progress -> listOf("wave" to flag(options.wave), "title" to options.title?.let(::encode))
        is BlockOptions.CountTile -> listOf(
            "title" to options.title?.let(::encode),
            "color" to options.color?.name,
            "icon" to options.icon?.name,
        )
        is BlockOptions.Preview -> listOf(
            "count" to options.count.toString(),
            "showAll" to flag(options.showAll),
            "inlineDone" to flag(options.inlineDone),
            "title" to options.title?.let(::encode),
        )
        is BlockOptions.TaskList -> listOf(
            "sort" to options.sort?.let(::encodeSort),
            "completed" to flag(options.showCompleted),
            "inlineDone" to flag(options.inlineDone),
        )
        is BlockOptions.Lists -> listOf(
            "accounts" to options.accounts?.sorted()?.joinToString(",") { encode(it) },
            "counts" to flag(options.counts),
        )
        is BlockOptions.SectionHeading -> listOf("text" to encode(options.text))
        is BlockOptions.RecentlyCompleted -> listOf("count" to options.count.toString(), "title" to options.title?.let(::encode))
        is BlockOptions.WeekStrip -> listOf("title" to options.title?.let(::encode))
        BlockOptions.Tags, BlockOptions.Filters -> emptyList()
    }.mapNotNull { (key, value) -> value?.let { "$key=$it" } }.joinToString(";")

    /** [type]'s options from [p]; a key missing or not reading keeps its default. */
    private fun decodeOptions(type: BlockType, p: Map<String, String>): BlockOptions = when (type) {
        BlockType.PROGRESS -> BlockOptions.Progress(
            wave = p["wave"] != "0",
            title = text(p["title"]),
        )
        BlockType.COUNT_TILE -> BlockOptions.CountTile(
            title = text(p["title"]),
            color = p["color"]?.let { enumOrNull<TileColor>(it) },
            icon = p["icon"]?.let { enumOrNull<ViewIcon>(it) },
        )
        BlockType.PREVIEW -> BlockOptions.Preview(
            count = previewCount(p["count"]),
            showAll = p["showAll"] != "0",
            inlineDone = p["inlineDone"] == "1",
            title = text(p["title"]),
        )
        BlockType.TASK_LIST -> BlockOptions.TaskList(
            sort = p["sort"]?.let(::decodeSort),
            showCompleted = p["completed"] != "0",
            inlineDone = p["inlineDone"] != "0",
        )
        BlockType.LISTS -> BlockOptions.Lists(
            accounts = p["accounts"]?.split(',')?.mapTo(HashSet(), ::decode),
            counts = p["counts"] != "0",
        )
        BlockType.TAGS -> BlockOptions.Tags
        BlockType.FILTERS -> BlockOptions.Filters
        BlockType.SECTION_HEADING -> BlockOptions.SectionHeading(p["text"]?.let(::decode).orEmpty())
        BlockType.WEEK_STRIP -> BlockOptions.WeekStrip(text(p["title"]))
        BlockType.RECENTLY_COMPLETED -> BlockOptions.RecentlyCompleted(previewCount(p["count"]), text(p["title"]))
    }

    /** A stored title; empty reads as none, so the source's own name shows. */
    private fun text(value: String?): String? = value?.let(::decode)?.takeIf { it.isNotBlank() }

    private fun previewCount(value: String?): Int =
        value?.toIntOrNull()?.takeIf { it in BlockOptions.PREVIEW_COUNTS } ?: BlockOptions.PREVIEW_COUNTS.first()

    private fun pairs(text: String): Map<String, String> = text.split(';').filter { '=' in it }
        .associate { it.substringBefore('=') to it.substringAfter('=') }

    private fun flag(value: Boolean): String = if (value) "1" else "0"

    private inline fun <reified E : Enum<E>> enumOrNull(name: String): E? =
        enumValues<E>().firstOrNull { it.name == name }

    private inline fun <reified E : Enum<E>> enumOr(name: String, default: E): E = enumOrNull<E>(name) ?: default

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())

    private fun decode(value: String): String = URLDecoder.decode(value, Charsets.UTF_8.name())
}
