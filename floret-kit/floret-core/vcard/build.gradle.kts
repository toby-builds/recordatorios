plugins {
    alias(libs.plugins.kotlin.jvm)
}

// vCard parsing and writing for contacts: a plain model of the fields the apps
// show and edit, read from and written back into the raw card so everything
// else the card carries survives an edit. Built on ez-vcard, which handles
// vCard 2.1, 3.0 and 4.0 and the quirks of real servers' output.
//
// No HTTP and no CardDAV here: `:carddav` moves bodies, this module says what
// they mean.

dependencies {
    implementation(libs.ez.vcard) {
        // hCard parsing and jCard only; text vCards never touch them. Freemarker
        // stays: `VCard` names its exception type, and the JVM's verifier loads
        // it the moment a card is created, used or not.
        exclude(group = "org.jsoup")
        exclude(group = "com.fasterxml.jackson.core")
    }

    testImplementation(libs.junit.jupiter.api)
    testRuntimeOnly(libs.junit.jupiter.engine)
    testRuntimeOnly(libs.junit.platform.launcher)
    testImplementation(libs.truth)
}

tasks.test {
    useJUnitPlatform()
}
