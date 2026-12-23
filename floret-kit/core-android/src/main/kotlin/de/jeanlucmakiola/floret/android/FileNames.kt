package de.jeanlucmakiola.floret.android

private val FORBIDDEN_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
private val WHITESPACE = Regex("\\s+")

/**
 * [name] made safe as a file name on every storage provider (SAF, FAT, ext4):
 * path separators, reserved and control characters become `_`, whitespace
 * collapses, and leading dots go so the file can't turn hidden. Cut by whole
 * code points to at most [maxBytes] UTF-8 bytes, leaving room for whatever the
 * caller appends. Falls back to [fallback] when nothing is left.
 */
fun safeFileName(name: String, maxBytes: Int = 120, fallback: String = "file"): String {
    val cleaned = name
        .replace(FORBIDDEN_CHARS, "_")
        .replace(WHITESPACE, " ")
        .trim()
        .trimStart('.')
    var end = 0
    var bytes = 0
    while (end < cleaned.length) {
        val codePoint = cleaned.codePointAt(end)
        val size = String(Character.toChars(codePoint)).toByteArray(Charsets.UTF_8).size
        if (bytes + size > maxBytes) break
        bytes += size
        end += Character.charCount(codePoint)
    }
    return cleaned.substring(0, end).trim().ifEmpty { fallback }
}
