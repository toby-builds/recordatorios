package de.jeanlucmakiola.floret.carddav

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.caldav.ChangeSet
import de.jeanlucmakiola.caldav.DeleteOutcome
import de.jeanlucmakiola.caldav.ETag
import de.jeanlucmakiola.caldav.FetchFailure
import de.jeanlucmakiola.caldav.PutOutcome
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test

class AddressBookCollectionTest {

    private val server = MockWebServer()
    private val httpClient = OkHttpClient.Builder().followRedirects(false).build()
    private lateinit var book: AddressBookCollection

    @Before fun start() {
        server.start()
        book = AddressBookCollection(httpClient, server.url("/dav/contacts/"))
    }

    @After fun stop() = server.shutdown()

    private fun multistatus(responses: String) = MockResponse()
        .setResponseCode(207)
        .setHeader("Content-Type", "application/xml; charset=utf-8")
        .setBody("<multistatus xmlns=\"DAV:\" xmlns:C=\"urn:ietf:params:xml:ns:carddav\">$responses</multistatus>")

    private val card = "BEGIN:VCARD\r\nVERSION:3.0\r\nUID:a\r\nFN:Ada\r\nEND:VCARD\r\n"

    @Test fun `state reads the address book and its tokens`() {
        server.enqueue(
            multistatus(
                """
                <response><href>/dav/contacts/</href><propstat><prop>
                  <resourcetype><collection/><C:addressbook/></resourcetype>
                  <displayname>Contacts</displayname>
                  <getctag xmlns="http://calendarserver.org/ns/">c1</getctag>
                  <sync-token>tok-1</sync-token>
                </prop><status>HTTP/1.1 200 OK</status></propstat></response>
                """,
            ),
        )
        val state = book.state().getOrThrow()
        assertThat(state.addressBook.displayName).isEqualTo("Contacts")
        assertThat(state.ctag).isEqualTo("c1")
        assertThat(state.syncToken).isEqualTo("tok-1")
    }

    @Test fun `state fails when it is no longer an address book`() {
        server.enqueue(
            multistatus(
                """
                <response><href>/dav/contacts/</href><propstat><prop>
                  <resourcetype><collection/></resourcetype>
                </prop><status>HTTP/1.1 200 OK</status></propstat></response>
                """,
            ),
        )
        assertThat(book.state().isFailure).isTrue()
    }

    @Test fun `list reads cards and skips the collection and sub-collections`() {
        server.enqueue(
            multistatus(
                """
                <response><href>/dav/contacts/</href><propstat><prop>
                  <resourcetype><collection/><C:addressbook/></resourcetype>
                </prop><status>HTTP/1.1 200 OK</status></propstat></response>
                <response><href>/dav/contacts/a.vcf</href><propstat><prop>
                  <getetag>"e1"</getetag><resourcetype/>
                </prop><status>HTTP/1.1 200 OK</status></propstat></response>
                <response><href>/dav/contacts/nested/</href><propstat><prop>
                  <resourcetype><collection/></resourcetype>
                </prop><status>HTTP/1.1 200 OK</status></propstat></response>
                """,
            ),
        )
        val refs = book.list().getOrThrow()
        assertThat(refs.map { it.href.encodedPath }).containsExactly("/dav/contacts/a.vcf")
        assertThat(refs.single().eTag).isEqualTo(ETag("e1", weak = false))

        val request = server.takeRequest()
        assertThat(request.method).isEqualTo("PROPFIND")
        assertThat(request.getHeader("Depth")).isEqualTo("1")
    }

    @Test fun `fetch matches cards to the request and reads address-data`() {
        server.enqueue(
            multistatus(
                """
                <response><href>/dav/contacts/a.vcf</href><propstat><prop>
                  <getetag>"e1"</getetag><C:address-data>$card</C:address-data>
                </prop><status>HTTP/1.1 200 OK</status></propstat></response>
                <response><href>/dav/contacts/b.vcf</href><propstat><prop>
                  <C:address-data/>
                </prop><status>HTTP/1.1 403 Forbidden</status></propstat></response>
                <response><href>/dav/contacts/stray.vcf</href><propstat><prop>
                  <getetag>"x"</getetag><C:address-data>$card</C:address-data>
                </prop><status>HTTP/1.1 200 OK</status></propstat></response>
                """,
            ),
        )
        val a = server.url("/dav/contacts/a.vcf")
        val b = server.url("/dav/contacts/b.vcf")
        val c = server.url("/dav/contacts/c.vcf")

        val result = book.fetch(listOf(a, b, c)).getOrThrow()

        assertThat(result.cards).containsExactly(RemoteCard(a, ETag("e1", false), card.replace("\r\n", "\n")))
            .inOrder()
        assertThat(result.failed).containsExactly(FetchFailure(b, 403))
        assertThat(result.missing).containsExactly(c)
        assertThat(result.unsolicited.map { it.encodedPath }).containsExactly("/dav/contacts/stray.vcf")

        val body = server.takeRequest().body.readUtf8()
        assertThat(body).contains("addressbook-multiget")
        // The card as stored: no conversion asked for.
        assertThat(body).contains("<CARD:address-data />")
    }

    @Test fun `create is conditional and sends a vcard`() {
        server.enqueue(MockResponse().setResponseCode(201).setHeader("ETag", "\"n1\""))

        val outcome = book.create("a.vcf", card)

        assertThat(outcome).isEqualTo(PutOutcome.Stored(server.url("/dav/contacts/a.vcf"), ETag("n1", false)))
        val request = server.takeRequest()
        assertThat(request.method).isEqualTo("PUT")
        assertThat(request.getHeader("If-None-Match")).isEqualTo("*")
        assertThat(request.getHeader("Content-Type")).startsWith("text/vcard")
    }

    @Test fun `a taken name on create is NameTaken`() {
        server.enqueue(MockResponse().setResponseCode(412))
        assertThat(book.create("a.vcf", card)).isEqualTo(PutOutcome.NameTaken(server.url("/dav/contacts/a.vcf")))
    }

    @Test fun `update sends If-Match and tells newer from vanished`() {
        val href = server.url("/dav/contacts/a.vcf")
        server.enqueue(MockResponse().setResponseCode(412))
        server.enqueue(MockResponse().setResponseCode(200)) // HEAD: still there
        assertThat(book.update(href, "e1", card)).isEqualTo(PutOutcome.ServerNewer)
        assertThat(server.takeRequest().getHeader("If-Match")).isEqualTo("\"e1\"")

        server.enqueue(MockResponse().setResponseCode(412))
        server.enqueue(MockResponse().setResponseCode(404)) // HEAD: gone
        assertThat(book.update(href, "e1", card)).isEqualTo(PutOutcome.Vanished)
    }

    @Test fun `a refusal keeps the server's reason`() {
        // sabre's answer to a card it will not store (Nextcloud, Baïkal).
        server.enqueue(
            MockResponse().setResponseCode(415).setHeader("Content-Type", "application/xml; charset=utf-8").setBody(
                """<?xml version="1.0" encoding="utf-8"?>
                <d:error xmlns:d="DAV:" xmlns:s="http://sabredav.org/ns">
                  <s:exception>Sabre\DAV\Exception\UnsupportedMediaType</s:exception>
                  <s:message>Validation error in vCard: KIND MUST NOT appear more than once &amp; more</s:message>
                </d:error>""",
            ),
        )
        val outcome = book.update(server.url("/dav/contacts/a.vcf"), "e1", card) as PutOutcome.Rejected
        assertThat(outcome.code).isEqualTo(415)
        assertThat(outcome.message).endsWith(": Validation error in vCard: KIND MUST NOT appear more than once & more")

        server.enqueue(MockResponse().setResponseCode(403).setHeader("Content-Type", "text/plain").setBody("VCard object exceeds the size limit"))
        assertThat((book.create("b.vcf", card) as PutOutcome.Rejected).message).endsWith(": VCard object exceeds the size limit")
    }

    @Test fun `deleting what is already gone is deleted`() {
        server.enqueue(MockResponse().setResponseCode(404))
        assertThat(book.delete(server.url("/dav/contacts/a.vcf"), "e1")).isEqualTo(DeleteOutcome.Deleted)
    }

    @Test fun `changes reports changed and removed cards`() {
        server.enqueue(
            multistatus(
                """
                <response><href>/dav/contacts/a.vcf</href><propstat><prop>
                  <getetag>"e2"</getetag>
                </prop><status>HTTP/1.1 200 OK</status></propstat></response>
                <response><href>/dav/contacts/gone.vcf</href><status>HTTP/1.1 404 Not Found</status></response>
                <sync-token>tok-2</sync-token>
                """,
            ),
        )
        val page = book.changes("tok-1") as ChangeSet.Page
        assertThat(page.changed.map { it.href.encodedPath }).containsExactly("/dav/contacts/a.vcf")
        assertThat(page.removed.map { it.encodedPath }).containsExactly("/dav/contacts/gone.vcf")
        assertThat(page.token).isEqualTo("tok-2")
    }

    @Test fun `writes carry Push-Dont-Notify when subscribed`() {
        val subscribed = AddressBookCollection(
            httpClient,
            server.url("/dav/contacts/"),
            pushRegistration = server.url("/push/sub-1"),
        )
        server.enqueue(MockResponse().setResponseCode(204))
        subscribed.delete(server.url("/dav/contacts/a.vcf"), null)
        assertThat(server.takeRequest().getHeader("Push-Dont-Notify")).isNotNull()
    }

    @Test fun `asks for vCard 4 where the address book offers it`() {
        val v4 = AddressBookCollection(httpClient, server.url("/dav/contacts/"), vCard4 = true)
        server.enqueue(multistatus(""))
        v4.fetch(listOf(server.url("/dav/contacts/a.vcf"))).getOrThrow()
        val body = server.takeRequest().body.readUtf8()
        assertThat(body).contains("content-type=\"text/vcard\"")
        assertThat(body).contains("version=\"4.0\"")
    }
}
