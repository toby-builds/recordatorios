plugins {
    alias(libs.plugins.kotlin.jvm)
}

// The CardDAV protocol layer: RFC 6764 discovery of address books (RFC 6352),
// and the sync primitives for them — listing, `sync-collection`,
// `addressbook-multiget`, conditional PUT and DELETE.
//
// Built on `:caldav`, not beside it: the HTTP clients, certificate trust, the
// Nextcloud Login Flow, app passwords, the discovery ladder and every sync rule
// that is not about calendars live there once, and this module adds only what
// is about address books. A CardDAV-only account still signs in through the
// same `CalDavHttp` and `NextcloudLoginFlow`.
//
// It moves `text/vcard` bodies as strings; `:vcard` says what they mean.

dependencies {
    api(project(":caldav"))

    compileOnly(libs.xpp3)
    testImplementation(libs.xpp3)
    testImplementation(libs.junit4)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.truth)
}
