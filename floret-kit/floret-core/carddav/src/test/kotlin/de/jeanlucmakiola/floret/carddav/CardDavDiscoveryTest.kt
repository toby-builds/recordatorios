package de.jeanlucmakiola.floret.carddav

import com.google.common.truth.Truth.assertThat
import de.jeanlucmakiola.caldav.DnsRecords
import de.jeanlucmakiola.caldav.DnsResolver
import de.jeanlucmakiola.caldav.ServiceDiscovery
import de.jeanlucmakiola.caldav.SrvRecord
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test

class CardDavDiscoveryTest {

    private val httpClient = OkHttpClient.Builder().followRedirects(false).build()
    private val server = MockWebServer()
    private lateinit var discovery: CardDavDiscovery

    @Before fun start() {
        server.start()
        discovery = CardDavDiscovery(httpClient, allowCleartext = true)
    }

    @After fun stop() = server.shutdown()

    private fun options(dav: String = "1, 3, addressbook") =
        MockResponse().setResponseCode(200).setHeader("DAV", dav)

    private fun multistatus(body: String) = MockResponse()
        .setResponseCode(207)
        .setHeader("Content-Type", "application/xml; charset=utf-8")
        .setBody(body)

    private fun principal(href: String) = multistatus(
        """
        <multistatus xmlns="DAV:"><response><href>/dav/</href>
          <propstat><prop><current-user-principal><href>$href</href></current-user-principal></prop>
          <status>HTTP/1.1 200 OK</status></propstat></response></multistatus>
        """,
    )

    private fun homeSet(vararg hrefs: String) = multistatus(
        """
        <multistatus xmlns="DAV:" xmlns:C="urn:ietf:params:xml:ns:carddav"><response>
          <href>/principals/me/</href>
          <propstat><prop><C:addressbook-home-set>${hrefs.joinToString("") { "<href>$it</href>" }}</C:addressbook-home-set></prop>
          <status>HTTP/1.1 200 OK</status></propstat></response></multistatus>
        """,
    )

    private fun book(href: String, types: String, name: String, extra: String = "") = """
        <response><href>$href</href><propstat><prop>
          <resourcetype>$types</resourcetype><displayname>$name</displayname>$extra
        </prop><status>HTTP/1.1 200 OK</status></propstat></response>
    """

    private fun listing(vararg responses: String) = multistatus(
        """
        <multistatus xmlns="DAV:" xmlns:C="urn:ietf:params:xml:ns:carddav"
                     xmlns:CS="http://calendarserver.org/ns/">${responses.joinToString("")}</multistatus>
        """,
    )

    @Test fun `finds the address books of a Nextcloud-shaped account`() {
        server.enqueue(options())
        server.enqueue(principal("/principals/me/"))
        server.enqueue(homeSet("/addressbooks/me/"))
        server.enqueue(
            listing(
                book("/addressbooks/me/", "<collection/>", "home"),
                book(
                    "/addressbooks/me/contacts/",
                    "<collection/><C:addressbook/>",
                    "Contacts",
                    "<supported-report-set><supported-report><report><sync-collection/></report></supported-report></supported-report-set>" +
                        "<C:supported-address-data><C:address-data-type content-type=\"text/vcard\" version=\"3.0\"/>" +
                        "<C:address-data-type content-type=\"text/vcard\" version=\"4.0\"/></C:supported-address-data>",
                ),
                book("/addressbooks/me/shared/", "<collection/><C:addressbook/><CS:shared/>", "Team"),
                book("/addressbooks/me/files/", "<collection/>", "Not an address book"),
            ),
        )

        val outcome = discovery.probe(server.url("/dav/")) as CardDavDiscovery.Outcome.Found

        assertThat(outcome.principal.encodedPath).isEqualTo("/principals/me/")
        assertThat(outcome.addressBooks.map { it.displayName }).containsExactly("Contacts", "Team").inOrder()
        assertThat(outcome.addressBooks[0].supportsSyncCollection).isTrue()
        assertThat(outcome.addressBooks[0].isShared).isFalse()
        assertThat(outcome.addressBooks[0].supportsVCard4).isTrue()
        assertThat(outcome.addressBooks[1].supportsVCard4).isFalse()
        assertThat(outcome.addressBooks[1].isShared).isTrue()
        assertThat(outcome.addressBooks.none { it.readOnly }).isTrue()
    }

    @Test fun `asks for the addressbook home set, not the calendar one`() {
        server.enqueue(options())
        server.enqueue(principal("/principals/me/"))
        server.enqueue(homeSet("/addressbooks/me/"))
        server.enqueue(listing())

        discovery.probe(server.url("/dav/"))

        server.takeRequest() // OPTIONS
        server.takeRequest() // principal
        assertThat(server.takeRequest().body.readUtf8()).contains("addressbook-home-set")
    }

    @Test fun `a home set that is itself the only address book`() {
        server.enqueue(options())
        server.enqueue(principal("/principals/me/"))
        server.enqueue(homeSet("/card/"))
        server.enqueue(listing(book("/card/", "<collection/><C:addressbook/>", "All")))

        val outcome = discovery.probe(server.url("/dav/")) as CardDavDiscovery.Outcome.Found
        assertThat(outcome.addressBooks.map { it.displayName }).containsExactly("All")
    }

    @Test fun `a 401 means sign in`() {
        server.enqueue(options())
        server.enqueue(MockResponse().setResponseCode(401).setHeader("WWW-Authenticate", "Basic realm=\"x\""))

        assertThat(discovery.probe(server.url("/dav/")))
            .isInstanceOf(CardDavDiscovery.Outcome.NeedsAuthentication::class.java)
    }

    @Test fun `a calendar-only server is not a contacts server`() {
        server.enqueue(options("1, 3, calendar-access"))
        server.enqueue(principal("/principals/me/"))

        val outcome = discovery.probe(server.url("/dav/"))
        assertThat(outcome).isEqualTo(
            CardDavDiscovery.Outcome.NotCardDav(
                CardDavDiscovery.Outcome.Cause.NO_CONTACTS_SUPPORT,
                "OPTIONS advertises 1, 3, calendar-access but not addressbook",
            ),
        )
    }

    @Test fun `no home set is no address books`() {
        server.enqueue(options())
        server.enqueue(principal("/principals/me/"))
        server.enqueue(homeSet())

        val outcome = discovery.probe(server.url("/dav/")) as CardDavDiscovery.Outcome.Failed
        assertThat(outcome.cause).isEqualTo(CardDavDiscovery.Outcome.Cause.NO_ADDRESS_BOOKS)
    }

    @Test fun `a typed http address is refused without the opt-in`() {
        val strict = CardDavDiscovery(httpClient)
        val outcome = strict.discover("http://example.com/") as CardDavDiscovery.Outcome.Failed
        assertThat(outcome.cause).isEqualTo(CardDavDiscovery.Outcome.Cause.INSECURE)
    }

    @Test fun `the ladder uses the carddav SRV label and well-known path`() {
        val asked = mutableListOf<String>()
        val dns = object : DnsResolver {
            override fun lookup(name: String): DnsRecords {
                asked += name
                return DnsRecords(listOf(SrvRecord(0, 0, 8443, "dav.example.com.")), emptyList())
            }
        }
        val candidates = ServiceDiscovery.candidatesFor("me@example.com", dns, ServiceDiscovery.Service.CARDDAV)

        assertThat(asked).containsExactly("_carddavs._tcp.example.com")
        assertThat(candidates.map { it.url.toString() }).containsExactly(
            "https://dav.example.com:8443/.well-known/carddav",
            "https://dav.example.com:8443/",
        ).inOrder()
    }
}
