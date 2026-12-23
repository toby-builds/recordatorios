plugins {
    alias(libs.plugins.kotlin.jvm)
}

// The CalDAV protocol layer: discovery, auth, certificate trust, the Nextcloud
// Login Flow v2, collection admin and sync primitives for VEVENT and VTODO
// collections alike. GPL-3.0-or-later, and deliberately a separate module
// from the MPL-2.0 vendored `:dav`.
//
// A plain JVM module, so "no Android types" is enforced by the compiler and the
// whole layer is tested against MockWebServer on the JVM. Anything that needs a
// platform (key store, account manager, browser tabs, DNS resolver) belongs to
// the consuming app.

dependencies {
    api(project(":dav"))
    implementation(libs.dnsjava)
    // Runtime API only (Json.parseToJsonElement): no @Serializable, so no
    // serialization compiler plugin.
    implementation(libs.kotlinx.serialization.json)

    compileOnly(libs.xpp3)
    testImplementation(libs.xpp3)
    testImplementation(libs.junit4)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
    testImplementation(libs.truth)
}

// JSSE's TLS algorithm constraints are read once per JVM, so the test that
// tightens them runs in a JVM of its own. The class skips itself elsewhere.
val algorithmConstraintsTest by tasks.registering(Test::class) {
    description = "Runs AlgorithmConstraintsTest under a tightened jdk.tls.disabledAlgorithms."
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    filter { includeTestsMatching("de.jeanlucmakiola.caldav.AlgorithmConstraintsTest") }
    val securityFile = layout.projectDirectory.file("src/test/resources/algorithm-constraints.security")
    inputs.file(securityFile)
    systemProperty("floret.algorithmConstraints", "true")
    jvmArgs("-Djava.security.properties=${securityFile.asFile.absolutePath}")
}

tasks.check { dependsOn(algorithmConstraintsTest) }
