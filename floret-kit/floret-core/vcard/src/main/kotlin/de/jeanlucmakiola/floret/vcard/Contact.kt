package de.jeanlucmakiola.floret.vcard

import java.time.LocalDate
import java.time.MonthDay

/**
 * The fields of a vCard the apps show and edit.
 *
 * Deliberately not the whole card: [VCards.write] merges a changed contact back
 * into the card it came from, so addresses, URLs, IM handles, Apple labels and
 * anything a server or another client added survive an edit made here.
 */
data class Contact(
    /** The card's `UID`, without a `urn:uuid:` prefix. Null on a card that has none. */
    val uid: String? = null,
    val kind: Kind = Kind.INDIVIDUAL,
    /** `FN`. Required by the format; [VCards.write] derives one when this is blank. */
    val formattedName: String? = null,
    val name: Name? = null,
    val nickname: String? = null,
    val emails: List<Labeled> = emptyList(),
    val phones: List<Labeled> = emptyList(),
    val organization: String? = null,
    val title: String? = null,
    val photo: Photo? = null,
    val note: String? = null,
    val birthday: Birthday? = null,
    /**
     * `CATEGORIES`. Nextcloud's contacts app shows these as its groups, so a
     * group can be either this or a [Kind.GROUP] card.
     */
    val categories: List<String> = emptyList(),
    /** The [uid]s of a [Kind.GROUP] card's members. Empty for anything else. */
    val members: List<String> = emptyList(),
    /** `X-PHONETIC-FIRST-NAME`, as Apple and Nextcloud write it. */
    val phoneticGivenName: String? = null,
    /** `X-PHONETIC-LAST-NAME`. */
    val phoneticFamilyName: String? = null,
    /** The second component of `ORG`; further units stay on the card. */
    val department: String? = null,
    /** `ROLE`: what someone does, next to [title]. */
    val role: String? = null,
    /** `ADR`. */
    val addresses: List<PostalAddress> = emptyList(),
    /** `URL`, websites. */
    val urls: List<Labeled> = emptyList(),
    /**
     * `IMPP`, messengers. The value is the handle as the card has it (often a
     * URI such as `xmpp:ada@example.org`); the service is a [Labeled.types]
     * entry (`signal`, `matrix`, …), as Nextcloud writes it.
     */
    val impps: List<Labeled> = emptyList(),
    /** `X-SOCIALPROFILE`: profile URLs, the network in [Labeled.types] (`github`, `mastodon`, …). */
    val socialProfiles: List<Labeled> = emptyList(),
    /** `CLOUD`: federated cloud IDs (`ada@cloud.example.org`). */
    val cloudIds: List<Labeled> = emptyList(),
    /**
     * `RELATED`: other people, by name or URI, the relation in [Labeled.types]
     * (`spouse`, `child`, `colleague`, …).
     */
    val related: List<Labeled> = emptyList(),
    /** `ANNIVERSARY` (or Apple's `X-ANNIVERSARY`). */
    val anniversary: Birthday? = null,
    /** `DEATHDATE`. */
    val deathDate: Birthday? = null,
    /** `BIRTHPLACE`, as text. */
    val birthPlace: String? = null,
    /** `DEATHPLACE`, as text. */
    val deathPlace: String? = null,
    val gender: Gender? = null,
    /** `X-MANAGERSNAME`: the line manager, by name. */
    val manager: String? = null,
    /** Nextcloud's "relationship to you" (`RELATIONSHIP`): `spouse`, `friend`, … */
    val relationship: String? = null,
    /** `PRONOUNS` (RFC 9554). */
    val pronouns: List<String> = emptyList(),
    /** `TZ`, as text (an IANA zone such as `Europe/Berlin`, or an offset). */
    val timeZone: String? = null,
    /** `LANG`: language tags such as `de`, `en-GB`. */
    val languages: List<String> = emptyList(),
    /** `GEO`, as `latitude,longitude`. */
    val geo: List<String> = emptyList(),
) {
    /** The name to show: [formattedName], else one built from the other fields. */
    val displayName: String
        get() = formattedName?.takeIf { it.isNotBlank() }
            ?: name?.display()?.takeIf { it.isNotBlank() }
            ?: nickname?.takeIf { it.isNotBlank() }
            ?: organization?.takeIf { it.isNotBlank() }
            ?: emails.firstOrNull()?.value
            ?: phones.firstOrNull()?.value
            ?: ""

    enum class Kind { INDIVIDUAL, GROUP, ORGANIZATION, LOCATION }
}

/** `N`, the structured name. */
data class Name(
    val given: String? = null,
    val family: String? = null,
    /** Middle names. */
    val additional: String? = null,
    val prefix: String? = null,
    val suffix: String? = null,
) {
    /** Prefix, given, additional, family, suffix: the western reading order. */
    fun display(): String =
        listOf(prefix, given, additional, family, suffix)
            .mapNotNull { it?.trim()?.takeIf(String::isNotEmpty) }
            .joinToString(" ")

    val isEmpty: Boolean get() = display().isEmpty()
}

/**
 * An email address or phone number and its `TYPE`s.
 *
 * @property types lowercased `TYPE` values such as `home`, `work`, `cell`,
 *   without `pref` (that is [preferred]) and without the `internet` and `voice`
 *   noise every client adds
 */
data class Labeled(
    val value: String,
    val types: Set<String> = emptySet(),
    val preferred: Boolean = false,
    /**
     * A label of the user's own (Apple's `X-ABLabel` in the property's group),
     * shown in place of the type: "Partner", "Holiday home". Apple's built-in
     * `_$!<HomePage>!$_` reads as `HomePage`.
     */
    val label: String? = null,
)

/** `ADR`: a postal address, its components in the vCard's order, and its types and label as [Labeled] has them. */
data class PostalAddress(
    val poBox: String? = null,
    val extended: String? = null,
    val street: String? = null,
    val locality: String? = null,
    val region: String? = null,
    val postalCode: String? = null,
    val country: String? = null,
    val types: Set<String> = emptySet(),
    val preferred: Boolean = false,
    val label: String? = null,
) {
    /** No component has text. */
    val isEmpty: Boolean
        get() = listOf(poBox, extended, street, locality, region, postalCode, country).all { it.isNullOrBlank() }
}

/**
 * `GENDER`: [sex] is `M`, `F`, `O`, `N` or `U` (RFC 6350 §6.2.7), [identity]
 * free text beside it.
 */
data class Gender(val sex: String? = null, val identity: String? = null)

/** An embedded photo. URL photos are left on the card and not read. */
class Photo(val bytes: ByteArray, val mediaType: String) {
    override fun equals(other: Any?): Boolean =
        other is Photo && other.mediaType == mediaType && other.bytes.contentEquals(bytes)

    override fun hashCode(): Int = 31 * bytes.contentHashCode() + mediaType.hashCode()

    override fun toString(): String = "Photo($mediaType, ${bytes.size} bytes)"
}

/**
 * A date with the year optional, as `BDAY`, `ANNIVERSARY` and `DEATHDATE`
 * hold it: plenty of birthdays are stored without one.
 */
data class Birthday(val year: Int?, val month: Int, val day: Int) {
    init {
        // A real date, so writing it never fails: February 29 only in a leap
        // year, and in any year when there is none.
        MonthDay.of(month, day)
        year?.let { LocalDate.of(it, month, day) }
    }
}
