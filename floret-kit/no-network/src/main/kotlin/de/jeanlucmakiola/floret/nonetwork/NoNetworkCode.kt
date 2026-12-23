package de.jeanlucmakiola.floret.nonetwork

import java.io.File

/** Imports and qualified names that open, or exist to open, a network connection. */
val NETWORK_APIS = Regex(
    """\b(""" +
        """java\.net\.(\*|http\.|(URL|URLConnection|HttpURLConnection|Socket|ServerSocket|DatagramSocket""" +
        """|InetAddress|InetSocketAddress)\b)""" +
        """|java\.nio\.channels\.(\*|(SocketChannel|ServerSocketChannel|DatagramChannel)\b)""" +
        """|javax\.net\.""" +
        """|android\.net\.http\.|org\.chromium\.net\.|org\.apache\.http\.""" +
        """|org\.xbill\.DNS\b""" +
        """|(okhttp3|io\.ktor|retrofit2|com\.android\.volley)\b""" +
        """)""",
)

/** The kit and floret-core modules that talk to the network. */
val FLORET_NETWORK_MODULES = setOf("accounts", "sync", "dav", "caldav", "carddav")

/**
 * [NETWORK_APIS] plus the packages of [FLORET_NETWORK_MODULES], for an app
 * that wants only its allowed paths to reach the kit's network code.
 */
val FLORET_NETWORK_APIS = Regex(
    NETWORK_APIS.pattern +
        """|\b(de\.jeanlucmakiola\.(caldav|floret\.(accounts|sync|carddav))|at\.bitfire\.dav4jvm)\b""",
)

/**
 * Kotlin and Java files under [sourceSets] that use a network API, as paths.
 *
 * Each [allowed] entry is a path relative to a source set root, such as
 * `java/com/example/sync`; it lets through that file or everything under that
 * directory. Entries apply to every source set passed, so check each edition
 * with its own sets and allowlist.
 */
fun findNetworkCode(
    sourceSets: Collection<File>,
    allowed: Collection<String> = emptyList(),
    apis: Regex = NETWORK_APIS,
): List<String> = scan(sourceSets, allowed.map(::normalize), apis).offenders

/**
 * Fails when a file under [sourceSets] uses a network API outside [allowed]
 * (see [findNetworkCode]); [apis] is the pattern to look for. Also fails when
 * a source set is not a directory, which is what a misspelt one looks like,
 * and when an allowed entry lets nothing through, so the allowlist can't
 * outlive the code it was for.
 */
fun assertNoNetworkCode(
    sourceSets: Collection<File>,
    allowed: Collection<String> = emptyList(),
    apis: Regex = NETWORK_APIS,
) {
    if (sourceSets.isEmpty()) throw AssertionError("No source sets to check.")
    val missing = sourceSets.filterNot { it.isDirectory }
    if (missing.isNotEmpty()) throw AssertionError("Not a directory: ${missing.joinToString()}")

    val entries = allowed.map(::normalize)
    if ("" in entries) throw AssertionError("A blank allowed entry names no path.")
    val result = scan(sourceSets, entries, apis)
    val problems = buildList {
        if (result.offenders.isNotEmpty()) {
            add("Network code outside the allowlist:\n" + result.offenders.joinToString("\n") { "  $it" })
        }
        val unused = entries - result.used
        if (unused.isNotEmpty()) {
            add("Allowed but no network code there:\n" + unused.joinToString("\n") { "  $it" })
        }
    }
    if (problems.isNotEmpty()) throw AssertionError(problems.joinToString("\n"))
}

/**
 * The `src/main` directories of floret [modules] in a checkout of the kit at
 * [kitDir], looking in the kit and in its nested floret-core. Pass these to
 * [assertNoNetworkCode] to cover the kit code an edition pulls in.
 */
fun floretKitSources(kitDir: File, modules: Collection<String>): List<File> = modules.flatMap { module ->
    val found = listOf(File(kitDir, module), File(kitDir, "floret-core/$module"))
        .map { File(it, "src/main") }
        .filter { it.isDirectory }
    if (found.isEmpty()) throw AssertionError("No floret module '$module' with sources under $kitDir")
    found
}

private class Scan(val offenders: List<String>, val used: Set<String>)

private fun scan(sourceSets: Collection<File>, allowed: List<String>, apis: Regex): Scan {
    val offenders = mutableListOf<String>()
    val used = mutableSetOf<String>()
    for (root in sourceSets) {
        root.walkTopDown()
            .filter { it.isFile && (it.extension == "kt" || it.extension == "java") }
            .filter { apis.containsMatchIn(it.readText()) }
            .forEach { file ->
                val path = file.relativeTo(root).invariantSeparatorsPath
                val match = allowed.filter { path == it || path.startsWith("$it/") }
                if (match.isEmpty()) offenders += file.path else used += match
            }
    }
    return Scan(offenders.sorted(), used)
}

private fun normalize(entry: String) = entry.replace('\\', '/').trim('/')
