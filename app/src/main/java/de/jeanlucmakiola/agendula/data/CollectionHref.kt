package de.jeanlucmakiola.agendula.data

import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/** Compares collection URLs the way a server means them, not the way it spells them. */
object CollectionHref {

    /** Whether [a] and [b] name the same collection: case, default port, escaping and a trailing slash aside. */
    fun same(a: String?, b: String?): Boolean {
        if (a == null || b == null) return false
        return key(a) == key(b)
    }

    /** Memoised: the lists flow maps every row on every sync, and hrefs rarely change. */
    private fun key(href: String): String {
        keys[href]?.let { return it }
        if (keys.size > MAX_CACHED) keys.clear()
        return parse(href).also { keys[href] = it }
    }

    private fun parse(href: String): String = runCatching {
        val uri = URI(URI(escapePath(href)).toASCIIString())
        val scheme = uri.scheme.lowercase()
        val authority = uri.rawAuthority.substringAfterLast('@')
        val host = (uri.host ?: authority.substringBeforeLast(':')).lowercase()
        val explicitPort = if (uri.host != null) uri.port else authority.substringAfterLast(':', "").toIntOrNull() ?: -1
        val port = when {
            explicitPort != -1 -> explicitPort
            scheme == "https" -> HTTPS_PORT
            scheme == "http" -> HTTP_PORT
            else -> -1
        }
        "$scheme://$host:$port${normalizeEscapes(uri.rawPath.orEmpty()).trimEnd('/')}"
    }.getOrElse { href.lowercase().trimEnd('/') }

    /** Escapes what servers leave raw in paths but [URI] refuses, such as `[` and a space. */
    private fun escapePath(href: String): String {
        val pathStart = href.indexOf('/', href.indexOf("://").let { if (it < 0) 0 else it + SCHEME_SEPARATOR })
        if (pathStart < 0) return href
        val path = href.substring(pathStart).map { c ->
            if (c in UNSAFE) "%" + c.code.toString(HEX).uppercase().padStart(2, '0') else c.toString()
        }
        return href.substring(0, pathStart) + path.joinToString("")
    }

    /** Decodes escaped ASCII but `%2F`, which is part of a segment, not a separator. */
    private fun normalizeEscapes(path: String): String = ESCAPE.replace(path) { match ->
        val code = match.groupValues[1].toInt(HEX)
        if (code == '/'.code || code >= ASCII_END) match.value.uppercase() else code.toChar().toString()
    }

    private val keys = ConcurrentHashMap<String, String>()
    private val ESCAPE = Regex("%([0-9A-Fa-f]{2})")
    private const val UNSAFE = " \"<>[]\\^`{|}"
    private const val SCHEME_SEPARATOR = 3
    private const val MAX_CACHED = 512
    private const val HEX = 16
    private const val ASCII_END = 0x80
    private const val HTTPS_PORT = 443
    private const val HTTP_PORT = 80
}
