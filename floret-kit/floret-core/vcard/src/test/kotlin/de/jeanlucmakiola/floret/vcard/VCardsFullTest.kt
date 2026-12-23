package de.jeanlucmakiola.floret.vcard

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

/** The fields beyond the core set: what Nextcloud Contacts shows and edits. */
class VCardsFullTest {

    private fun card(vararg lines: String) =
        (listOf("BEGIN:VCARD") + lines + "END:VCARD").joinToString("\r\n", postfix = "\r\n")

    /** A contact with every field set, years and no years mixed. */
    private val full = Contact(
        uid = "full-1",
        formattedName = "Dr. Ada Augusta King",
        name = Name(given = "Ada", family = "King", additional = "Augusta", prefix = "Dr.", suffix = "PhD"),
        nickname = "Ada",
        phoneticGivenName = "AY-da",
        phoneticFamilyName = "KING",
        emails = listOf(Labeled("ada@example.org", setOf("work"), preferred = true), Labeled("ada@home.example", label = "Partner")),
        phones = listOf(Labeled("+44 20 1234", setOf("cell")), Labeled("+44 20 9999", setOf("work", "fax"))),
        organization = "Analytical Engines",
        department = "Research",
        title = "Mathematician",
        role = "Programmer",
        addresses = listOf(
            PostalAddress(street = "12 St James's Square", locality = "London", postalCode = "SW1Y 4JH", country = "UK", types = setOf("home")),
            PostalAddress(poBox = "PO 7", extended = "Floor 2", street = "1 Engine Way", locality = "Bath", region = "Somerset", postalCode = "BA1", country = "UK", label = "Workshop"),
        ),
        urls = listOf(Labeled("https://ada.example.org", setOf("home")), Labeled("https://engines.example", label = "Company")),
        impps = listOf(Labeled("xmpp:ada@example.org", setOf("xmpp")), Labeled("+44 7700 900123", setOf("signal"))),
        socialProfiles = listOf(Labeled("https://github.com/ada", setOf("github")), Labeled("https://mastodon.social/@ada", setOf("mastodon"))),
        cloudIds = listOf(Labeled("ada@cloud.example.org", setOf("home"))),
        related = listOf(Labeled("William King", setOf("spouse")), Labeled("urn:uuid:0e7b4a5c-0000-4000-8000-000000000002", setOf("child"))),
        note = "First programmer.\nLiked poetry.",
        birthday = Birthday(1815, 12, 10),
        anniversary = Birthday(null, 7, 8),
        deathDate = Birthday(1852, 11, 27),
        birthPlace = "London",
        deathPlace = "Marylebone",
        gender = Gender("F", "woman"),
        manager = "Charles Babbage",
        relationship = "friend",
        pronouns = listOf("she/her"),
        timeZone = "Europe/London",
        languages = listOf("en", "fr"),
        geo = listOf("51.5074,-0.1278"),
        categories = listOf("Friends", "Science"),
    )

    @Test fun `every field survives a new 3_0 card`() {
        val written = VCards.write(full)
        assertThat(written).contains("VERSION:3.0")
        assertThat(VCards.parse(written)).isEqualTo(full)
    }

    @Test fun `every field survives a 4_0 card`() {
        val base = card("VERSION:4.0", "UID:full-1", "FN:Ada")
        val written = VCards.write(full, base = base)
        assertThat(written).contains("VERSION:4.0")
        assertThat(VCards.parse(written)).isEqualTo(full)
        // 4.0 spells a yearless date as a partial date, not Apple's placeholder.
        assertThat(written).contains("ANNIVERSARY:--0708")
        assertThat(written).doesNotContain("1604")
    }

    @Test fun `3_0 yearless dates use Apple's convention`() {
        val written = VCards.write(Contact(formattedName = "x", anniversary = Birthday(null, 7, 8), deathDate = Birthday(null, 2, 29)))
        assertThat(written).contains("X-APPLE-OMIT-YEAR=1604")
        val back = VCards.parse(written)!!
        assertThat(back.anniversary).isEqualTo(Birthday(null, 7, 8))
        assertThat(back.deathDate).isEqualTo(Birthday(null, 2, 29))
    }

    @Test fun `reads a card as Nextcloud writes it`() {
        val contact = VCards.parse(
            card(
                "VERSION:3.0",
                "UID:nc-1",
                "FN:Grace Hopper",
                "N:Hopper;Grace;Brewster;RAdm.;",
                "X-PHONETIC-FIRST-NAME:GRAY-s",
                "X-PHONETIC-LAST-NAME:HOP-er",
                "ORG:US Navy;Computing;Unit 3",
                "TITLE:Rear admiral",
                "ROLE:Computer scientist",
                "ADR;TYPE=WORK:;;1 Navy Way;Arlington;VA;22202;USA",
                "URL;TYPE=HOME:https://grace.example",
                "IMPP;TYPE=SIGNAL:+1 555 0100",
                "IMPP;TYPE=MATRIX:matrix:u/grace:example.org",
                "X-SOCIALPROFILE;TYPE=MASTODON:https://mastodon.social/@grace",
                "CLOUD;TYPE=WORK:grace@cloud.example.org",
                "RELATED;TYPE=SPOUSE;VALUE=text:Vincent Hopper",
                "ANNIVERSARY:1930-06-15",
                "DEATHDATE:1992-01-01",
                "BIRTHPLACE:New York City",
                "DEATHPLACE:Arlington",
                "GENDER:F;woman",
                "X-MANAGERSNAME:Howard Aiken",
                "RELATIONSHIP:COLLEAGUE",
                "PRONOUNS:she/her",
                "TZ:America/New_York",
                "LANG:en",
                "GEO:38.88;-77.10",
            ),
        )!!
        assertThat(contact.name).isEqualTo(Name("Grace", "Hopper", "Brewster", "RAdm.", null))
        assertThat(contact.phoneticGivenName).isEqualTo("GRAY-s")
        assertThat(contact.phoneticFamilyName).isEqualTo("HOP-er")
        assertThat(contact.organization).isEqualTo("US Navy")
        assertThat(contact.department).isEqualTo("Computing")
        assertThat(contact.role).isEqualTo("Computer scientist")
        assertThat(contact.addresses).containsExactly(
            PostalAddress(street = "1 Navy Way", locality = "Arlington", region = "VA", postalCode = "22202", country = "USA", types = setOf("work")),
        )
        assertThat(contact.urls).containsExactly(Labeled("https://grace.example", setOf("home")))
        assertThat(contact.impps).containsExactly(
            Labeled("+1 555 0100", setOf("signal")),
            Labeled("matrix:u/grace:example.org", setOf("matrix")),
        )
        assertThat(contact.socialProfiles).containsExactly(Labeled("https://mastodon.social/@grace", setOf("mastodon")))
        assertThat(contact.cloudIds).containsExactly(Labeled("grace@cloud.example.org", setOf("work")))
        assertThat(contact.related).containsExactly(Labeled("Vincent Hopper", setOf("spouse")))
        assertThat(contact.anniversary).isEqualTo(Birthday(1930, 6, 15))
        assertThat(contact.deathDate).isEqualTo(Birthday(1992, 1, 1))
        assertThat(contact.birthPlace).isEqualTo("New York City")
        assertThat(contact.deathPlace).isEqualTo("Arlington")
        assertThat(contact.gender).isEqualTo(Gender("F", "woman"))
        assertThat(contact.manager).isEqualTo("Howard Aiken")
        assertThat(contact.relationship).isEqualTo("colleague")
        assertThat(contact.pronouns).containsExactly("she/her")
        assertThat(contact.timeZone).isEqualTo("America/New_York")
        assertThat(contact.languages).containsExactly("en")
        assertThat(contact.geo).containsExactly("38.88,-77.1")
    }

    @Test fun `an edit keeps types as the card spells them and the units below the department`() {
        val base = card(
            "VERSION:3.0", "UID:nc-1", "FN:Grace", "ORG:US Navy;Computing;Unit 3",
            "IMPP;TYPE=SIGNAL:+1 555 0100", "X-CUSTOM:keep me",
        )
        val read = VCards.parse(base)!!
        val written = VCards.write(read.copy(title = "Admiral", impps = read.impps + Labeled("@grace:example.org", setOf("matrix"))), base = base)
        assertThat(written).contains("IMPP;TYPE=SIGNAL:+1 555 0100")
        assertThat(written).contains("IMPP;TYPE=MATRIX:@grace:example.org")
        assertThat(written).contains("ORG:US Navy;Computing;Unit 3")
        assertThat(written).contains("X-CUSTOM:keep me")
    }

    @Test fun `apple labels are read, changed, added and removed`() {
        val base = card(
            "VERSION:3.0", "UID:l-1", "FN:Lab",
            "item1.EMAIL;TYPE=INTERNET:a@example.org",
            "item1.X-ABLabel:Partner",
            "item2.URL:https://example.org",
            "item2.X-ABLabel:_\$!<HomePage>!\$_",
            "TEL;TYPE=CELL:+1",
        )
        val read = VCards.parse(base)!!
        assertThat(read.emails.single().label).isEqualTo("Partner")
        assertThat(read.urls.single().label).isEqualTo("HomePage")

        // Untouched, Apple's own spelling of its built-in label stays.
        assertThat(VCards.write(read.copy(note = "n"), base = base)).contains("X-ABLabel:_\$!<HomePage>!\$_")

        val edited = read.copy(
            emails = listOf(read.emails.single().copy(label = "Spouse")),
            urls = listOf(read.urls.single().copy(label = null)),
            phones = listOf(read.phones.single().copy(label = "Boat")),
        )
        val written = VCards.write(edited, base = base)
        val back = VCards.parse(written)!!
        assertThat(back.emails.single().label).isEqualTo("Spouse")
        assertThat(back.urls.single().label).isNull()
        assertThat(back.phones.single().label).isEqualTo("Boat")
        assertThat(written).doesNotContain("HomePage")
        // The phone's new label got a group of its own, past the card's.
        assertThat(written).contains("item3.TEL")
        assertThat(written).contains("item3.X-ABLabel:Boat")
    }

    @Test fun `removing every new field clears it from the card`() {
        val written = VCards.write(full)
        val cleared = Contact(uid = "full-1", formattedName = "Ada")
        val back = VCards.parse(VCards.write(cleared, base = written))!!
        assertThat(back).isEqualTo(cleared)
    }

    @Test fun `a bad geo value is left out rather than written`() {
        val back = VCards.parse(VCards.write(Contact(formattedName = "x", geo = listOf("north", "91,0", "1.5,2.5"))))!!
        assertThat(back.geo).containsExactly("1.5,2.5")
    }

    @Test fun `an address left as it was keeps its own parameters and group`() {
        val base = card(
            "VERSION:4.0", "UID:a-1", "FN:Adr",
            "item1.ADR;TYPE=home;LABEL=\"1 Way\\nBath\";GEO=\"geo:51.3,-2.3\":;;1 Way;Bath;;;",
            "item1.X-ABLabel:Cottage",
            "ADR;TYPE=work:;;2 Work Rd;Bath;;;",
        )
        val read = VCards.parse(base)!!
        assertThat(read.addresses.first().label).isEqualTo("Cottage")
        // Only the second address changes.
        val edited = read.copy(addresses = listOf(read.addresses[0], read.addresses[1].copy(street = "3 Work Rd")))
        val written = VCards.write(edited, base = base)
        assertThat(written).contains("GEO=\"geo:51.3,-2.3\"")
        assertThat(written).contains("item1.ADR")
        assertThat(written).contains("item1.X-ABLabel:Cottage")
        assertThat(VCards.parse(written)!!.addresses.map { it.street }).containsExactly("1 Way", "3 Work Rd").inOrder()
    }

    @Test fun `an organisation card in each version's convention`() {
        val org = Contact(uid = "o-1", kind = Contact.Kind.ORGANIZATION, formattedName = "Northwind", organization = "Northwind")
        val v3 = VCards.write(org)
        assertThat(v3).contains("X-ABShowAs:COMPANY")
        assertThat(VCards.parse(v3)!!.kind).isEqualTo(Contact.Kind.ORGANIZATION)
        val v4 = VCards.write(org, base = card("VERSION:4.0", "UID:o-1", "FN:x"))
        assertThat(v4).contains("KIND:org")
        assertThat(VCards.parse(v4)!!.kind).isEqualTo(Contact.Kind.ORGANIZATION)
        // Back to a person: the flag goes.
        val person = VCards.write(org.copy(kind = Contact.Kind.INDIVIDUAL, name = Name(given = "Ada")), base = v3)
        assertThat(person).doesNotContain("X-ABShowAs")
        assertThat(VCards.parse(person)!!.kind).isEqualTo(Contact.Kind.INDIVIDUAL)
    }

    @Test fun `apple's X-ANNIVERSARY is read`() {
        val contact = VCards.parse(card("VERSION:3.0", "FN:x", "X-ANNIVERSARY:2010-06-12"))!!
        assertThat(contact.anniversary).isEqualTo(Birthday(2010, 6, 12))
    }
}
