plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Vendored dav4jvm 2.2.1, MPL-2.0 per file (see LICENSE and PROVENANCE.md here).
// A plain JVM library: the tree has no Android imports and must not gain any.

dependencies {
    api(libs.okhttp)

    // Android supplies org.xmlpull.v1 in the framework, so xpp3 is a
    // compile-time stand-in only. A desktop consumer adds it at runtime; the
    // tests run on a plain JVM and get the real thing.
    compileOnly(libs.xpp3)
    testImplementation(libs.xpp3)

    // Upstream's own suite, vendored with the code. JUnit 4, kept as is: it is
    // the regression coverage that makes vendoring safe.
    testImplementation(libs.junit4)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
}
