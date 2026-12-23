package de.jeanlucmakiola.floret.vcard

import com.google.common.truth.Truth.assertThat
import ezvcard.VCardVersion
import ezvcard.io.text.VCardReader
import org.junit.jupiter.api.Test

/**
 * What [VCards.write] sends is a valid card of its version, as ez-vcard's
 * validator reads RFC 2426 and RFC 6350: organisations and people with an
 * organisation, new and merged into a server's card. sabre (Nextcloud)
 * refuses a card with a property twice that may appear once, so those are
 * counted too.
 */
class VCardsValidityTest {
    private fun card(vararg lines: String) = (listOf("BEGIN:VCARD") + lines + "END:VCARD").joinToString("\r\n", postfix = "\r\n")

    /** A person as Nextcloud serves it in 4.0. */
    private val nextcloud4 = card(
        "VERSION:4.0", "PRODID:-//Sabre//Sabre VObject 4.5.6//EN", "UID:7c4b6a0e-1111-4222-8333-944455556666",
        "REV;VALUE=TIMESTAMP:20251201T101010Z", "FN:Simona Schulze", "EMAIL;TYPE=work:s@example.org", "N:Schulze;Simona;;;", "ORG:Acme GmbH",
    )

    /** The same person as a 3.0 server keeps it. */
    private val nextcloud3 = card(
        "VERSION:3.0", "PRODID:-//Sabre//Sabre VObject 4.5.6//EN", "UID:7c4b6a0e-1111-4222-8333-944455556666",
        "FN:Simona Schulze", "EMAIL;TYPE=INTERNET,WORK:s@example.org", "N:Schulze;Simona;;;", "ORG:Acme GmbH",
    )

    private val organization = Contact(uid = "org-1", kind = Contact.Kind.ORGANIZATION, formattedName = "Acme GmbH", organization = "Acme GmbH")
    private val person = Contact(uid = "p-1", formattedName = "Jo Doe", name = Name(given = "Jo", family = "Doe"), organization = "Acme GmbH", department = "Sales")

    /** Every card written for organisations, with the version it is in. */
    private fun written(): List<Pair<String, String>> {
        val merged = listOf(nextcloud3, nextcloud4).flatMap { base ->
            val read = VCards.parse(base)!!
            listOf(
                VCards.write(read.copy(kind = Contact.Kind.ORGANIZATION, name = null, formattedName = "Acme GmbH"), base = base, productId = PRODID),
                VCards.write(read.copy(organization = "Acme AG; Berlin, Mitte", department = "Sales \\ Support"), base = base, productId = PRODID),
                // Back to a person: the organisation's marks go.
                VCards.write(read, base = VCards.write(read.copy(kind = Contact.Kind.ORGANIZATION), base = base), productId = PRODID),
            )
        }
        val fresh = listOf(organization, person).map { VCards.write(it, productId = PRODID) }
        return (fresh + merged).map { text -> text to text.lineSequence().first { it.startsWith("VERSION:") }.removePrefix("VERSION:") }
    }

    @Test
    fun `cards for organisations are valid in their version`() {
        for ((text, version) in written()) {
            val card = VCardReader(text).use { it.readNext() }
            val v = VCardVersion.valueOfByStr(version)
            // W09 is a TYPE value the RFC does not list for the property (EMAIL;TYPE=work in 3.0): what
            // Apple, Nextcloud and sabre write and read every day, and not a reason to refuse a card.
            val problems = card.validate(v).flatMap { (property, list) -> list.filter { it.code != 9 }.map { "${property?.javaClass?.simpleName}: $it" } }
            assertThat(problems).isEmpty()
        }
    }

    @Test
    fun `no property that may appear once is there twice`() {
        // sabre's rules (Sabre\VObject\Component\VCard::getValidationRules): more than one is a 415.
        val once = setOf("VERSION", "UID", "N", "KIND", "BDAY", "ANNIVERSARY", "GENDER", "PRODID", "REV", "FN")
        for ((text, _) in written()) {
            val names = text.lineSequence().filter { it.isNotEmpty() && !it.startsWith(" ") }
                .map { it.substringBefore(':').substringBefore(';').substringAfter('.').uppercase() }.toList()
            for (name in once) assertThat(names.count { it == name }).isAtMost(1)
        }
    }

    @Test
    fun `N and ADR carry every component, as sabre requires`() {
        // Sabre\VObject\Property\Text: N needs 5 values, ADR 7; fewer is a 415 from Nextcloud.
        val withAddress = person.copy(addresses = listOf(PostalAddress(street = "Am Markt 1", locality = "Berlin")))
        val texts = written().map { it.first } + VCards.write(withAddress, productId = PRODID)
        for (text in texts) {
            for (line in text.lines()) {
                val value = line.substringAfter(':')
                when (line.substringBefore(':').substringBefore(';').substringAfter('.')) {
                    "N" -> assertThat(value.split(';')).hasSize(5)
                    "ADR" -> assertThat(value.split(';')).hasSize(7)
                }
            }
        }
        assertThat(VCards.write(organization, productId = PRODID)).contains("\r\nN:;;;;\r\n")
    }

    @Test
    fun `an organisation is marked the way its version reads it`() {
        val v3 = VCards.write(organization, productId = PRODID)
        assertThat(v3).contains("X-ABShowAs:COMPANY")
        assertThat(v3).doesNotContain("KIND")
        val v4 = VCards.write(VCards.parse(nextcloud4)!!.copy(kind = Contact.Kind.ORGANIZATION, name = null), base = nextcloud4, productId = PRODID)
        assertThat(v4).contains("KIND:org")
        assertThat(v4).doesNotContain("X-ABShowAs")
    }

    private companion object {
        const val PRODID = "-//Pigeon//EN"
    }
}
