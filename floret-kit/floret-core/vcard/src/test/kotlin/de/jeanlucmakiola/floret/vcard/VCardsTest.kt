package de.jeanlucmakiola.floret.vcard

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import java.util.Base64

class VCardsTest {

    private fun card(vararg lines: String) =
        (listOf("BEGIN:VCARD") + lines + "END:VCARD").joinToString("\r\n", postfix = "\r\n")

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)

    // ------------------------------------------------------------------ parse

    @Test fun `reads the core fields of a 3_0 card`() {
        val contact = VCards.parse(
            card(
                "VERSION:3.0",
                "UID:abc-1",
                "FN:Ada Lovelace",
                "N:Lovelace;Ada;Augusta;Countess;",
                "NICKNAME:Ada",
                "EMAIL;TYPE=INTERNET,WORK,pref:ada@example.com",
                "EMAIL;TYPE=INTERNET,HOME:ada@home.example",
                "TEL;TYPE=CELL,VOICE:+44 20 1234",
                "ORG:Analytical Engines;Research",
                "TITLE:Mathematician",
                "NOTE:First programmer",
                "BDAY:1815-12-10",
                "CATEGORIES:Friends,Work",
                "PHOTO;ENCODING=b;TYPE=JPEG:" + Base64.getEncoder().encodeToString(jpeg),
            ),
        )!!

        assertThat(contact.uid).isEqualTo("abc-1")
        assertThat(contact.kind).isEqualTo(Contact.Kind.INDIVIDUAL)
        assertThat(contact.formattedName).isEqualTo("Ada Lovelace")
        assertThat(contact.name).isEqualTo(Name("Ada", "Lovelace", "Augusta", "Countess", null))
        assertThat(contact.nickname).isEqualTo("Ada")
        assertThat(contact.emails).containsExactly(
            Labeled("ada@example.com", setOf("work"), preferred = true),
            Labeled("ada@home.example", setOf("home")),
        ).inOrder()
        assertThat(contact.phones).containsExactly(Labeled("+44 20 1234", setOf("cell")))
        assertThat(contact.organization).isEqualTo("Analytical Engines")
        assertThat(contact.title).isEqualTo("Mathematician")
        assertThat(contact.note).isEqualTo("First programmer")
        assertThat(contact.birthday).isEqualTo(Birthday(1815, 12, 10))
        assertThat(contact.categories).containsExactly("Friends", "Work").inOrder()
        assertThat(contact.photo).isEqualTo(Photo(jpeg, "image/jpeg"))
    }

    @Test fun `no card is null`() {
        assertThat(VCards.parse("")).isNull()
        assertThat(VCards.parse("BEGIN:VCALENDAR\r\nEND:VCALENDAR\r\n")).isNull()
    }

    @Test fun `4_0 pref parameter and urn uid`() {
        val contact = VCards.parse(
            card(
                "VERSION:4.0",
                "UID:urn:uuid:0e7b4a5c-0000-4000-8000-000000000001",
                "FN:Bob",
                "EMAIL;TYPE=work;PREF=1:bob@example.com",
            ),
        )!!
        assertThat(contact.uid).isEqualTo("0e7b4a5c-0000-4000-8000-000000000001")
        assertThat(contact.emails.single().preferred).isTrue()
    }

    @Test fun `display name falls back through the other fields`() {
        assertThat(Contact(name = Name(given = "Ada", family = "Lovelace")).displayName).isEqualTo("Ada Lovelace")
        assertThat(Contact(organization = "ACME").displayName).isEqualTo("ACME")
        assertThat(Contact(emails = listOf(Labeled("x@example.com"))).displayName).isEqualTo("x@example.com")
    }

    // ------------------------------------------------------------- birthdays

    @Test fun `apple birthday without a year`() {
        val contact = VCards.parse(card("VERSION:3.0", "FN:A", "BDAY;X-APPLE-OMIT-YEAR=1604:1604-04-15"))!!
        assertThat(contact.birthday).isEqualTo(Birthday(null, 4, 15))
    }

    @Test fun `4_0 partial date birthday`() {
        val contact = VCards.parse(card("VERSION:4.0", "FN:A", "BDAY:--0415"))!!
        assertThat(contact.birthday).isEqualTo(Birthday(null, 4, 15))
    }

    @Test fun `3_0 dashed birthday without a year`() {
        val contact = VCards.parse(card("VERSION:3.0", "FN:A", "BDAY:--04-15"))!!
        assertThat(contact.birthday).isEqualTo(Birthday(null, 4, 15))
    }

    @Test fun `a yearless birthday writes back in each version's convention`() {
        val v3 = VCards.write(Contact(uid = "u", formattedName = "A", birthday = Birthday(null, 4, 15)))
        assertThat(v3).contains("X-APPLE-OMIT-YEAR=1604")
        assertThat(VCards.parse(v3)!!.birthday).isEqualTo(Birthday(null, 4, 15))

        val base4 = card("VERSION:4.0", "UID:u", "FN:A")
        val v4 = VCards.write(Contact(uid = "u", formattedName = "A", birthday = Birthday(null, 4, 15)), base4)
        assertThat(v4).contains("BDAY:--0415")
        assertThat(VCards.parse(v4)!!.birthday).isEqualTo(Birthday(null, 4, 15))
    }

    // ---------------------------------------------------------------- groups

    @Test fun `apple group card`() {
        val contact = VCards.parse(
            card(
                "VERSION:3.0",
                "UID:g1",
                "FN:Family",
                "N:Family;;;;",
                "X-ADDRESSBOOKSERVER-KIND:group",
                "X-ADDRESSBOOKSERVER-MEMBER:urn:uuid:m1",
                "X-ADDRESSBOOKSERVER-MEMBER:urn:uuid:m2",
            ),
        )!!
        assertThat(contact.kind).isEqualTo(Contact.Kind.GROUP)
        assertThat(contact.members).containsExactly("m1", "m2").inOrder()
    }

    @Test fun `4_0 group card`() {
        val contact = VCards.parse(
            card("VERSION:4.0", "UID:g1", "FN:Team", "KIND:group", "MEMBER:urn:uuid:m1", "MEMBER:mailto:x@example.com"),
        )!!
        assertThat(contact.kind).isEqualTo(Contact.Kind.GROUP)
        assertThat(contact.members).containsExactly("m1", "mailto:x@example.com").inOrder()
    }

    @Test fun `members of a non-group card are ignored`() {
        val contact = VCards.parse(card("VERSION:3.0", "FN:A", "X-ADDRESSBOOKSERVER-MEMBER:urn:uuid:m1"))!!
        assertThat(contact.members).isEmpty()
    }

    @Test fun `groups write in each version's convention`() {
        val group = Contact(
            uid = "g1",
            kind = Contact.Kind.GROUP,
            formattedName = "Team",
            members = listOf("0e7b4a5c-0000-4000-8000-000000000001"),
        )
        val v3 = VCards.write(group)
        assertThat(v3).contains("X-ADDRESSBOOKSERVER-KIND:group")
        assertThat(v3).contains("X-ADDRESSBOOKSERVER-MEMBER:urn:uuid:0e7b4a5c-0000-4000-8000-000000000001")
        assertThat(VCards.parse(v3)).isEqualTo(group)

        val v4 = VCards.write(group, card("VERSION:4.0", "UID:g1", "FN:Team"))
        assertThat(v4).contains("KIND:group")
        assertThat(v4).contains("MEMBER:urn:uuid:0e7b4a5c-0000-4000-8000-000000000001")
        assertThat(VCards.parse(v4)).isEqualTo(group)
    }

    // ----------------------------------------------------------------- write

    @Test fun `a new card is 3_0 with a uid, FN and N`() {
        val written = VCards.write(Contact(name = Name(given = "Ada", family = "Lovelace")), productId = "-//Test//EN")
        assertThat(written).contains("VERSION:3.0")
        assertThat(written).contains("FN:Ada Lovelace")
        assertThat(written).contains("N:Lovelace;Ada")
        assertThat(written).contains("PRODID:-//Test//EN")
        assertThat(VCards.parse(written)!!.uid).isNotEmpty()
    }

    @Test fun `round trip keeps every field`() {
        val contact = Contact(
            uid = "u1",
            formattedName = "Ada Lovelace",
            name = Name("Ada", "Lovelace", prefix = "Countess"),
            nickname = "Ada",
            emails = listOf(Labeled("ada@example.com", setOf("work"), true), Labeled("ada@home.example", setOf("home"))),
            phones = listOf(Labeled("+44 20 1234", setOf("cell"), true)),
            organization = "Analytical Engines",
            title = "Mathematician",
            photo = Photo(jpeg, "image/jpeg"),
            note = "Line one\nLine two, with; punctuation",
            birthday = Birthday(1815, 12, 10),
            categories = listOf("Friends", "Work"),
        )
        assertThat(VCards.parse(VCards.write(contact))).isEqualTo(contact)

        val base4 = card("VERSION:4.0", "UID:u1", "FN:x")
        assertThat(VCards.parse(VCards.write(contact, base4))).isEqualTo(contact)
    }

    @Test fun `an edit keeps everything the model does not know`() {
        val base = card(
            "VERSION:3.0",
            "PRODID:-//Apple Inc.//iPhone OS 17//EN",
            "UID:u1",
            "FN:Ada Lovelace",
            "N:Lovelace;Ada;;;",
            "ADR;TYPE=HOME:;;12 St James's Sq;London;;SW1;UK",
            "URL:https://example.com/ada",
            "X-SOCIALPROFILE;TYPE=mastodon:https://social.example/@ada",
            "item1.EMAIL;TYPE=INTERNET:ada@example.com",
            "item1.X-ABLabel:Partner",
            "TEL;TYPE=CELL:+44 20 1234",
        )
        val contact = VCards.parse(base)!!
        val edited = contact.copy(phones = listOf(Labeled("+44 20 9999", setOf("work"))))

        val written = VCards.write(edited, base)

        assertThat(written).contains("ADR;TYPE=HOME:;;12 St James's Sq;London;;SW1;UK")
        assertThat(written).contains("URL:https://example.com/ada")
        assertThat(written).contains("X-SOCIALPROFILE;TYPE=mastodon:https://social.example/@ada")
        assertThat(written).contains("PRODID:-//Apple Inc.//iPhone OS 17//EN")
        // The labelled email kept its group, and with it its label.
        assertThat(written).contains("item1.EMAIL;TYPE=INTERNET:ada@example.com")
        assertThat(written).contains("item1.X-ABLabel:Partner")
        assertThat(written).doesNotContain("+44 20 1234")
        assertThat(VCards.parse(written)).isEqualTo(edited)
    }

    @Test fun `a removed email takes its apple label with it`() {
        val base = card(
            "VERSION:3.0",
            "UID:u1",
            "FN:Ada",
            "item1.EMAIL;TYPE=INTERNET:ada@example.com",
            "item1.X-ABLabel:Partner",
            "EMAIL:other@example.com",
        )
        val contact = VCards.parse(base)!!
        val written = VCards.write(contact.copy(emails = contact.emails.drop(1)), base)
        assertThat(written).doesNotContain("Partner")
        assertThat(written).contains("other@example.com")
    }

    @Test fun `preference moves between emails`() {
        val base = card(
            "VERSION:3.0",
            "UID:u1",
            "FN:Ada",
            "EMAIL;TYPE=INTERNET,pref:a@example.com",
            "EMAIL;TYPE=INTERNET:b@example.com",
        )
        val contact = VCards.parse(base)!!
        val swapped = contact.copy(emails = contact.emails.map { it.copy(preferred = !it.preferred) })
        val written = VCards.write(swapped, base)
        assertThat(VCards.parse(written)!!.emails.map { it.preferred }).containsExactly(false, true).inOrder()
    }

    @Test fun `organisation units survive a renamed organisation`() {
        val base = card("VERSION:3.0", "UID:u1", "FN:Ada", "ORG:Old Name;Research")
        val written = VCards.write(VCards.parse(base)!!.copy(organization = "New Name"), base)
        assertThat(written).contains("ORG:New Name;Research")
    }

    @Test fun `a 2_1 card is written back as 3_0`() {
        val base = card("VERSION:2.1", "UID:u1", "FN:Ada", "N:Lovelace;Ada;;;", "TEL;CELL:123")
        val written = VCards.write(VCards.parse(base)!!.copy(note = "hi"), base)
        assertThat(written).contains("VERSION:3.0")
        assertThat(VCards.parse(written)!!.phones.single()).isEqualTo(Labeled("123", setOf("cell")))
    }

    @Test fun `an unchanged contact leaves the card's own fields alone`() {
        val base = card(
            "VERSION:3.0",
            "UID:u1",
            "FN:Ada",
            "N:Lovelace;Ada;;;",
            "EMAIL;TYPE=INTERNET,WORK,X-CUSTOM:ada@example.com",
            "BDAY:1815-12-10",
        )
        val written = VCards.write(VCards.parse(base)!!, base)
        // X-CUSTOM is not a type the model carries; an untouched email keeps it.
        assertThat(written).contains("X-CUSTOM")
        assertThat(written).contains("BDAY:1815-12-10")
    }

    @Test fun `a blank formatted name is derived`() {
        val written = VCards.write(Contact(uid = "u", formattedName = "  ", organization = "ACME"))
        assertThat(written).contains("FN:ACME")
    }

    // ------------------------------------------------------ review fixes

    @Test fun `properties of the other version survive an edit`() {
        val base3 = card(
            "VERSION:3.0", "UID:u1", "FN:Ada",
            "GENDER:F", "ANNIVERSARY:20100101", "RELATED;TYPE=spouse:urn:uuid:x",
        )
        val written3 = VCards.write(VCards.parse(base3)!!.copy(note = "n"), base3)
        assertThat(written3).contains("GENDER:F")
        assertThat(written3).contains("ANNIVERSARY:2010-01-01")
        assertThat(written3).contains("RELATED;TYPE=spouse:urn:uuid:x")

        val base4 = card("VERSION:4.0", "UID:u1", "FN:Ada", "CLASS:PRIVATE", "SORT-STRING:Lovelace")
        val written4 = VCards.write(VCards.parse(base4)!!.copy(note = "n"), base4)
        assertThat(written4).contains("CLASS:PRIVATE")
        assertThat(written4).contains("SORT-STRING:Lovelace")
    }

    @Test fun `only the lowest PREF is preferred, and rankings survive an edit`() {
        val base = card(
            "VERSION:4.0", "UID:u1", "FN:Ada",
            "EMAIL;PREF=1:a@example.com",
            "EMAIL;PREF=2:b@example.com",
            "EMAIL:c@example.com",
        )
        val contact = VCards.parse(base)!!
        assertThat(contact.emails.map { it.preferred }).containsExactly(true, false, false).inOrder()

        val written = VCards.write(contact.copy(emails = contact.emails + Labeled("d@example.com")), base)
        assertThat(written).contains("EMAIL;PREF=1:a@example.com")
        assertThat(written).contains("EMAIL;PREF=2:b@example.com")
    }

    @Test fun `members keep their urn prefix whatever the uid looks like`() {
        val base = card(
            "VERSION:3.0", "UID:g1", "FN:Team",
            "X-ADDRESSBOOKSERVER-KIND:group",
            "X-ADDRESSBOOKSERVER-MEMBER:urn:uuid:abc-not-uuid",
        )
        val group = VCards.parse(base)!!
        val written = VCards.write(group.copy(members = group.members + "other"), base)
        assertThat(written).contains("X-ADDRESSBOOKSERVER-MEMBER:urn:uuid:abc-not-uuid")
        assertThat(written).contains("X-ADDRESSBOOKSERVER-MEMBER:urn:uuid:other")
    }

    @Test fun `impossible birthdays are refused up front`() {
        assertThrows<java.time.DateTimeException> { Birthday(null, 2, 30) }
        assertThrows<java.time.DateTimeException> { Birthday(2023, 2, 29) }
        Birthday(null, 2, 29)
        Birthday(2024, 2, 29)
    }

    @Test fun `an unreadable base is no base`() {
        val written = VCards.write(Contact(formattedName = "Bob"), base = "not a vcard")
        assertThat(written).contains("UID:")
        assertThat(written).contains("N:")
    }

    @Test fun `a UTC date-time birthday is read`() {
        val contact = VCards.parse(card("VERSION:3.0", "FN:A", "BDAY:1990-03-15T00:00:00Z"))!!
        assertThat(contact.birthday).isEqualTo(Birthday(1990, 3, 15))
    }

    @Test fun `un-starring the first does not promote the second`() {
        val base = card(
            "VERSION:4.0", "UID:u1", "FN:Ada",
            "EMAIL;PREF=1:a@example.com",
            "EMAIL;PREF=2:b@example.com",
            "EMAIL;TYPE=work:c@example.com",
        )
        val contact = VCards.parse(base)!!
        val unstarred = contact.copy(emails = contact.emails.map { it.copy(preferred = false) })
        assertThat(VCards.parse(VCards.write(unstarred, base))!!.emails.map { it.preferred })
            .containsExactly(false, false, false).inOrder()

        val removed = contact.copy(emails = contact.emails.drop(1))
        assertThat(VCards.parse(VCards.write(removed, base))!!.emails.map { it.preferred })
            .containsExactly(false, false).inOrder()
    }

    @Test fun `TYPE=pref ranks first next to a numeric PREF`() {
        val contact = VCards.parse(
            card("VERSION:4.0", "UID:u1", "FN:A", "TEL;TYPE=cell,pref:+1", "TEL;PREF=3:+2"),
        )!!
        assertThat(contact.phones.map { it.preferred }).containsExactly(true, false).inOrder()
    }

    @Test fun `a member uid with a colon still gets its urn`() {
        val group = Contact(uid = "g", kind = Contact.Kind.GROUP, formattedName = "G", members = listOf("abc:123"))
        assertThat(VCards.write(group)).contains("X-ADDRESSBOOKSERVER-MEMBER:urn:uuid:abc:123")
    }

    private inline fun <reified T : Throwable> assertThrows(block: () -> Unit) {
        org.junit.jupiter.api.assertThrows<T>(block)
    }
}
