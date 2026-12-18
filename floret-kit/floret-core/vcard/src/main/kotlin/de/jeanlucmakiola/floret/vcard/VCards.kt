package de.jeanlucmakiola.floret.vcard

import ezvcard.VCard
import ezvcard.VCardVersion
import ezvcard.io.text.VCardReader
import ezvcard.io.text.VCardWriter
import ezvcard.parameter.ImageType
import ezvcard.property.Address
import ezvcard.property.Anniversary
import ezvcard.property.Birthplace
import ezvcard.property.Categories
import ezvcard.property.DateOrTimeProperty
import ezvcard.property.Deathdate
import ezvcard.property.Deathplace
import ezvcard.property.Geo
import ezvcard.property.Impp
import ezvcard.property.Language
import ezvcard.property.RawProperty
import ezvcard.property.Related
import ezvcard.property.Role
import ezvcard.property.Timezone
import ezvcard.property.Url
import ezvcard.property.Email
import ezvcard.property.FormattedName
import ezvcard.property.Kind
import ezvcard.property.Member
import ezvcard.property.Nickname
import ezvcard.property.Note
import ezvcard.property.Organization
import ezvcard.property.StructuredName
import ezvcard.property.Telephone
import ezvcard.property.Title
import ezvcard.property.Uid
import ezvcard.property.VCardProperty
import ezvcard.util.PartialDate
import java.io.StringWriter
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoField
import java.time.temporal.Temporal
import java.util.UUID
import ezvcard.property.Birthday as BirthdayProperty
import ezvcard.property.Gender as GenderProperty
import ezvcard.property.Photo as PhotoProperty

/** Reads a [Contact] out of a vCard, and writes one back into it. */
object VCards {

    /**
     * The first card in [text], or null when there is none.
     *
     * Lenient by design: ez-vcard skips a line it cannot read and carries on,
     * which is what a contact list wants. One odd property on a card from
     * another client must not hide the whole contact.
     */
    fun parse(text: String): Contact? = firstCard(text)?.let(::read)

    /**
     * [contact] as a vCard.
     *
     * With a [base] — the card [contact] was read from — only the fields that
     * changed are rewritten, and everything else on the card stays as it was:
     * addresses, URLs, IM handles, a photo given by URL, another client's
     * `X-` properties. Rewriting a card from the model alone would quietly strip
     * all of that from the server the first time a phone number is corrected.
     *
     * The base's version is kept (2.1 becomes 3.0, which every CardDAV server
     * must accept, RFC 6352 §5.1.1). A new card is 3.0: the version every server
     * and client reads, where 4.0 support is still patchy.
     *
     * @param productId written as `PRODID`, e.g. `-//Pigeon//EN`; the base's is
     *   kept when null
     */
    fun write(contact: Contact, base: String? = null, productId: String? = null): String {
        val parsed = base?.let(::firstCard)
        val card = parsed ?: VCard()
        // From the parsed card only: a base that is not a vCard is no base, and
        // comparing against its empty reading would skip UID and N.
        val old = parsed?.let(::read)
        val version = when (card.version) {
            null, VCardVersion.V2_1 -> VCardVersion.V3_0
            else -> card.version
        }
        val v4 = version == VCardVersion.V4_0

        if (old == null || contact.uid != old.uid) {
            val uid = contact.uid?.takeIf { it.isNotBlank() } ?: old?.uid ?: UUID.randomUUID().toString()
            // 4.0 spells a UUID as a URN (RFC 6350 §6.7.6); 3.0 as it is.
            card.uid = Uid(if (v4 && isUuid(uid)) "$URN_UUID$uid" else uid)
        }
        if (old == null || contact.kind != old.kind || contact.members != old.members) {
            writeKind(card, contact, v4)
        }
        if (old == null || contact.name != old.name) {
            card.structuredName = contact.name?.takeIf { !it.isEmpty }?.let { name ->
                StructuredName().apply {
                    given = name.given?.blankToNull()
                    family = name.family?.blankToNull()
                    name.additional?.blankToNull()?.let { additionalNames += it }
                    name.prefix?.blankToNull()?.let { prefixes += it }
                    name.suffix?.blankToNull()?.let { suffixes += it }
                }
            } ?: StructuredName().takeIf { version == VCardVersion.V3_0 }
            // ⚠️ `N` is required in 3.0 (RFC 2426 §5), so an empty one stays
            // rather than nothing; 4.0 made it optional.
        }
        if (old == null || contact.nickname != old.nickname) {
            card.nickname = contact.nickname?.blankToNull()?.let { Nickname().apply { values += it } }
        }
        if (old == null || contact.emails != old.emails) {
            writeEmails(card, contact.emails, v4)
        }
        if (old == null || contact.phones != old.phones) {
            writePhones(card, contact.phones, v4)
        }
        if (old == null || contact.organization != old.organization || contact.department != old.department) {
            // Units below the department are not in the model; they stay.
            val units = card.organization?.values?.drop(2).orEmpty()
            val org = contact.organization?.blankToNull()
            val department = contact.department?.blankToNull()
            card.organization = if (org == null && department == null) {
                null
            } else {
                Organization().apply { values += listOfNotNull(org.orEmpty(), department ?: units.firstOrNull()?.let { "" }) + units }
            }
        }
        if (old == null || contact.role != old.role) {
            val rest = card.roles.drop(1)
            card.removeProperties(Role::class.java)
            contact.role?.blankToNull()?.let { card.addRole(Role(it)) }
            rest.forEach(card::addRole)
        }
        if (old == null || contact.phoneticGivenName != old.phoneticGivenName) setRaw(card, X_PHONETIC_FIRST, contact.phoneticGivenName)
        if (old == null || contact.phoneticFamilyName != old.phoneticFamilyName) setRaw(card, X_PHONETIC_LAST, contact.phoneticFamilyName)
        if (old == null || contact.manager != old.manager) setRaw(card, X_MANAGERSNAME, contact.manager)
        if (old == null || contact.relationship != old.relationship) setRaw(card, RELATIONSHIP, contact.relationship?.uppercase())
        if (old == null || contact.addresses != old.addresses) writeAddresses(card, contact.addresses, v4)
        if (old == null || contact.urls != old.urls) {
            writeItems(card, contact.urls, v4, card.urls, upperTypes = false, remove = { card.removeProperties(Url::class.java) }) { Url(it) }
        }
        if (old == null || contact.impps != old.impps) {
            val existing = card.impps + card.getExtendedProperties(IMPP)
            writeItems(
                card, contact.impps, v4, existing, upperTypes = true,
                remove = {
                    card.removeProperties(Impp::class.java)
                    card.removeExtendedProperty(IMPP)
                },
                valueOf = ::imppValue,
                // A handle ez-vcard could not read as a URI came back raw, marked
                // `VALUE=uri`; written as it was, without that mark.
                setValue = { property, _ -> (property as? RawProperty)?.dataType = null },
                // New ones as written, without a URI check: a handle such as `+49 151 …` is no URI.
            ) { RawProperty(IMPP, it) }
        }
        if (old == null || contact.socialProfiles != old.socialProfiles) {
            writeItems(
                card, contact.socialProfiles, v4, card.getExtendedProperties(X_SOCIALPROFILE), upperTypes = false,
                remove = { card.removeExtendedProperty(X_SOCIALPROFILE) },
            ) { RawProperty(X_SOCIALPROFILE, it) }
        }
        if (old == null || contact.cloudIds != old.cloudIds) {
            writeItems(
                card, contact.cloudIds, v4, card.getExtendedProperties(CLOUD), upperTypes = true,
                remove = { card.removeExtendedProperty(CLOUD) },
            ) { RawProperty(CLOUD, it) }
        }
        if (old == null || contact.related != old.related) {
            writeItems(
                card, contact.related, v4, card.relations, upperTypes = false,
                remove = { card.removeProperties(Related::class.java) },
                valueOf = { (it as Related).uri ?: it.text },
            ) { value -> Related().apply { if (URI_VALUE.containsMatchIn(value)) uri = value else text = value } }
        }
        if (old == null || contact.anniversary != old.anniversary) {
            card.anniversary = contact.anniversary?.let { writeDate(it, v4, ::Anniversary, ::Anniversary) }
            card.removeExtendedProperty(X_ANNIVERSARY)
        }
        if (old == null || contact.deathDate != old.deathDate) {
            card.deathdate = contact.deathDate?.let { writeDate(it, v4, ::Deathdate, ::Deathdate) }
        }
        if (old == null || contact.birthPlace != old.birthPlace) {
            card.birthplace = contact.birthPlace?.blankToNull()?.let { Birthplace(it) }
        }
        if (old == null || contact.deathPlace != old.deathPlace) {
            card.deathplace = contact.deathPlace?.blankToNull()?.let { Deathplace(it) }
        }
        if (old == null || contact.gender != old.gender) {
            card.gender = contact.gender?.takeIf { it.sex != null || !it.identity.isNullOrBlank() }?.let { g ->
                GenderProperty(g.sex?.uppercase()).apply { text = g.identity?.blankToNull() }
            }
        }
        if (old == null || contact.pronouns != old.pronouns) {
            card.removeExtendedProperty(PRONOUNS)
            contact.pronouns.mapNotNull { it.blankToNull() }.forEach { card.addExtendedProperty(PRONOUNS, oneLine(it)) }
        }
        if (old == null || contact.timeZone != old.timeZone) {
            card.timezone = contact.timeZone?.blankToNull()?.let { Timezone(it) }
        }
        if (old == null || contact.languages != old.languages) {
            card.removeProperties(Language::class.java)
            contact.languages.mapNotNull { it.blankToNull() }.forEach { card.addLanguage(Language(it)) }
        }
        if (old == null || contact.geo != old.geo) {
            card.removeProperties(Geo::class.java)
            contact.geo.mapNotNull(::geoOf).forEach { card.addGeo(it) }
        }
        if (old == null || contact.title != old.title) {
            val rest = card.titles.drop(1)
            card.removeProperties(Title::class.java)
            contact.title?.blankToNull()?.let { card.addTitle(Title(it)) }
            rest.forEach(card::addTitle)
        }
        if (old == null || contact.photo != old.photo) {
            // Only embedded photos are ours; one given by URL stays.
            card.photos.filter { it.data != null }.forEach { card.removeProperty(it) }
            contact.photo?.let { photo ->
                card.addPhoto(PhotoProperty(photo.bytes, ImageType.find(null, photo.mediaType, null)))
            }
        }
        if (old == null || contact.note != old.note) {
            card.removeProperties(Note::class.java)
            contact.note?.blankToNull()?.let { card.addNote(Note(it)) }
        }
        if (old == null || contact.birthday != old.birthday) {
            card.birthday = contact.birthday?.let { writeDate(it, v4, ::BirthdayProperty, ::BirthdayProperty) }
        }
        if (old == null || contact.categories != old.categories) {
            card.removeProperties(Categories::class.java)
            contact.categories.filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { values ->
                card.addCategories(Categories().apply { this.values += values })
            }
        }
        if (old == null || contact.formattedName != old.formattedName || card.formattedName == null) {
            // FN is required in 3.0 and 4.0. Derived rather than left blank.
            val fn = contact.copy(formattedName = contact.formattedName?.blankToNull()).displayName
            card.formattedName = FormattedName(fn)
        }
        dropOrphanedLabels(card)
        productId?.let { card.setProductId(it) }

        val out = StringWriter()
        VCardWriter(out, version).use { writer ->
            writer.isAddProdId = false
            // ⚠️ Not version-strict: by default ez-vcard drops every property
            // the target version does not define — GENDER, ANNIVERSARY and
            // RELATED from a 3.0 card, LABEL and CLASS from a 4.0 one — and
            // the first edit synced back would delete them from the server.
            writer.isVersionStrict = false
            // ⚠️ Every component, empty ones too: N has five and ADR seven (RFC 2426 §3.1.2,
            // §3.2.1; RFC 6350 §6.2.2, §6.3.1). sabre (Nextcloud) refuses a card whose N or ADR
            // has fewer with a 415, and ez-vcard drops trailing empty ones unless told not to:
            // a new organisation card went out as `N:` and was refused.
            writer.isIncludeTrailingSemicolons = true
            writer.write(card)
        }
        return out.toString()
    }

    /**
     * The reader and writer directly, not the `Ezvcard` facade: the facade's
     * signatures name freemarker and jackson types (for hCard and jCard), and
     * loading it without them on the classpath fails.
     */
    private fun firstCard(text: String): VCard? = VCardReader(text).use { it.readNext() }

    private fun read(card: VCard): Contact {
        val v3Kind = card.getExtendedProperty(X_KIND)?.value
        val kind = when {
            card.kind?.isGroup == true || v3Kind.equals("group", ignoreCase = true) -> Contact.Kind.GROUP
            card.kind?.isOrg == true || card.getExtendedProperty(X_ABSHOWAS)?.value.equals("company", ignoreCase = true) -> Contact.Kind.ORGANIZATION
            card.kind?.isLocation == true -> Contact.Kind.LOCATION
            else -> Contact.Kind.INDIVIDUAL
        }
        val members = if (kind == Contact.Kind.GROUP) {
            (card.members.mapNotNull { it.uri } + card.getExtendedProperties(X_MEMBER).mapNotNull { it.value })
                .map(::bareUid)
                .filter { it.isNotEmpty() }
                .distinct()
        } else {
            emptyList()
        }
        return Contact(
            uid = card.uid?.value?.let(::bareUid)?.takeIf { it.isNotEmpty() },
            kind = kind,
            formattedName = card.formattedName?.value?.blankToNull(),
            name = card.structuredName?.let { n ->
                Name(
                    given = n.given?.blankToNull(),
                    family = n.family?.blankToNull(),
                    additional = n.additionalNames.joinToString(" ").blankToNull(),
                    prefix = n.prefixes.joinToString(" ").blankToNull(),
                    suffix = n.suffixes.joinToString(" ").blankToNull(),
                ).takeIf { !it.isEmpty }
            },
            nickname = card.nickname?.values?.firstOrNull()?.blankToNull(),
            emails = card.emails.let { emails ->
                val preferred = preferredFlags(emails)
                emails.withIndex().mapNotNull { (i, email) ->
                    val value = email.value?.trim()?.blankToNull() ?: return@mapNotNull null
                    labeled(value, email.parameters.types, preferred[i], labelOf(card, email))
                }
            },
            phones = card.telephoneNumbers.let { phones ->
                val preferred = preferredFlags(phones)
                phones.withIndex().mapNotNull { (i, tel) ->
                    val value = (tel.text ?: tel.uri?.number)?.trim()?.blankToNull() ?: return@mapNotNull null
                    labeled(value, tel.parameters.types, preferred[i], labelOf(card, tel))
                }
            },
            organization = card.organization?.values?.firstOrNull()?.blankToNull(),
            title = card.titles.firstOrNull()?.value?.blankToNull(),
            photo = card.photos.firstNotNullOfOrNull { p ->
                val data = p.data ?: return@firstNotNullOfOrNull null
                Photo(data, p.contentType?.mediaType ?: sniff(data))
            },
            note = card.notes.mapNotNull { it.value?.blankToNull() }.joinToString("\n\n").blankToNull(),
            birthday = card.birthday?.let(::readDate),
            categories = card.categoriesList.flatMap { it.values }.mapNotNull { it.trim().blankToNull() }.distinct(),
            members = members,
            phoneticGivenName = raw(card, X_PHONETIC_FIRST),
            phoneticFamilyName = raw(card, X_PHONETIC_LAST),
            department = card.organization?.values?.getOrNull(1)?.blankToNull(),
            role = card.roles.firstOrNull()?.value?.blankToNull(),
            addresses = card.addresses.let { addresses ->
                val preferred = preferredFlags(addresses)
                addresses.withIndex().mapNotNull { (i, adr) ->
                    PostalAddress(
                        poBox = adr.poBox?.blankToNull(),
                        extended = adr.extendedAddress?.blankToNull(),
                        street = adr.streetAddress?.blankToNull(),
                        locality = adr.locality?.blankToNull(),
                        region = adr.region?.blankToNull(),
                        postalCode = adr.postalCode?.blankToNull(),
                        country = adr.country?.blankToNull(),
                        types = typesOf(adr.parameters.types),
                        preferred = preferred[i],
                        label = labelOf(card, adr),
                    ).takeIf { !it.isEmpty }
                }
            },
            urls = readList(card, card.urls) { it.value },
            impps = readList(card, card.impps + card.getExtendedProperties(IMPP), ::imppValue),
            socialProfiles = readList(card, card.getExtendedProperties(X_SOCIALPROFILE)) { it.value },
            cloudIds = readList(card, card.getExtendedProperties(CLOUD)) { it.value },
            related = readList(card, card.relations) { it.uri ?: it.text },
            anniversary = card.anniversary?.let(::readDate)
                ?: raw(card, X_ANNIVERSARY)?.let { text -> readDate(Anniversary(text)) ?: parseIsoDate(text) },
            deathDate = card.deathdate?.let(::readDate),
            birthPlace = card.birthplace?.text?.blankToNull(),
            deathPlace = card.deathplace?.text?.blankToNull(),
            gender = card.gender?.let { g ->
                Gender(g.gender?.blankToNull()?.uppercase(), g.text?.blankToNull()).takeIf { it.sex != null || it.identity != null }
            },
            manager = raw(card, X_MANAGERSNAME),
            relationship = raw(card, RELATIONSHIP)?.lowercase(),
            pronouns = card.getExtendedProperties(PRONOUNS).mapNotNull { it.value?.trim()?.blankToNull() },
            timeZone = card.timezone?.let { tz -> tz.text ?: tz.offset?.toString() }?.blankToNull(),
            languages = card.languages.mapNotNull { it.value?.trim()?.blankToNull() },
            geo = card.geos.mapNotNull { g ->
                val lat = g.latitude ?: return@mapNotNull null
                val lon = g.longitude ?: return@mapNotNull null
                "${trimNumber(lat)},${trimNumber(lon)}"
            },
        )
    }

    /** The properties' values, types, preference and labels, in the card's order. */
    private fun <P : VCardProperty> readList(card: VCard, properties: List<P>, valueOf: (P) -> String?): List<Labeled> {
        val preferred = preferredFlags(properties)
        return properties.withIndex().mapNotNull { (i, property) ->
            val value = valueOf(property)?.trim()?.blankToNull() ?: return@mapNotNull null
            labeled(value, property.parameters.types, preferred[i], labelOf(card, property))
        }
    }

    private fun imppValue(property: VCardProperty): String? = when (property) {
        is Impp -> property.uri?.toString()
        is RawProperty -> property.value
        else -> null
    }

    private fun raw(card: VCard, name: String): String? = card.getExtendedProperty(name)?.value?.trim()?.blankToNull()

    /** The label Apple ties to [property] through its group, without Apple's `_$!<…>!$_` wrapping. */
    private fun labelOf(card: VCard, property: VCardProperty): String? {
        val group = property.group ?: return null
        val raw = card.getExtendedProperties(X_ABLABEL).firstOrNull { it.group.equals(group, ignoreCase = true) }?.value ?: return null
        return appleLabel(raw).blankToNull()
    }

    private fun appleLabel(raw: String): String = APPLE_LABEL.matchEntire(raw.trim())?.groupValues?.get(1) ?: raw.trim()

    private fun typesOf(raw: List<String>): Set<String> =
        raw.map { it.lowercase() }.filterNot { it in NOISE_TYPES }.toSet()

    private fun trimNumber(value: Double): String = value.toBigDecimal().stripTrailingZeros().toPlainString()

    private fun parseIsoDate(text: String): Birthday? = runCatching {
        val date = LocalDate.parse(text.trim().take(10))
        Birthday(date.year.takeUnless { it == APPLE_NO_YEAR }, date.monthValue, date.dayOfMonth)
    }.getOrNull()

    private fun labeled(value: String, rawTypes: List<String>, preferred: Boolean, label: String?) = Labeled(
        value = value,
        types = typesOf(rawTypes),
        preferred = preferred,
        label = label,
    )

    /**
     * Which of [properties] are preferred, by position: those holding the
     * best rank. `PREF` is a ranking (RFC 6350 §5.3), so `PREF=2` next to a
     * `PREF=1` is not "preferred"; 3.0's `TYPE=pref` ranks as 1, as ez-vcard
     * itself converts it.
     *
     * By position, not in a set: properties hash by value, and a set would
     * lose one the moment its parameters change.
     */
    private fun preferredFlags(properties: List<VCardProperty>): List<Boolean> {
        val ranks = properties.map(::rankOf)
        val best = ranks.filterNotNull().minOrNull()
        return ranks.map { it != null && it == best }
    }

    private fun rankOf(property: VCardProperty): Int? =
        property.parameters.pref
            ?: 1.takeIf { property.parameters.types.any { it.equals("pref", ignoreCase = true) } }

    /**
     * Makes the written properties say exactly what [wanted] says. A restored
     * `PREF=2` turns "preferred" the moment the `PREF=1` beside it is removed
     * or un-starred; when that happens, the list is written plainly instead:
     * `PREF=1` / `TYPE=pref` on the preferred, nothing on the rest.
     */
    private fun settlePreference(
        written: List<VCardProperty>,
        wanted: List<Boolean>,
        v4: Boolean,
        addV3: (VCardProperty) -> Unit,
    ) {
        if (preferredFlags(written) == wanted) return
        written.zip(wanted).forEach { (property, preferred) ->
            property.parameters.types.removeIf { it.equals("pref", ignoreCase = true) }
            setPreferred(property, preferred, v4) { addV3(property) }
        }
    }

    private fun writeKind(card: VCard, contact: Contact, v4: Boolean) {
        card.kind = null
        card.removeProperties(Member::class.java)
        card.removeExtendedProperty(X_KIND)
        card.removeExtendedProperty(X_MEMBER)
        card.removeExtendedProperty(X_ABSHOWAS)
        val group = contact.kind == Contact.Kind.GROUP
        // Apple, sabre and Nextcloud spell every member `urn:uuid:<uid>`,
        // whatever the UID looks like; a value that is already a URI stays.
        val memberUris = contact.members.map { if (MEMBER_URI.containsMatchIn(it)) it else "$URN_UUID$it" }
        if (v4) {
            card.kind = when (contact.kind) {
                Contact.Kind.INDIVIDUAL -> null
                Contact.Kind.GROUP -> Kind.group()
                Contact.Kind.ORGANIZATION -> Kind.org()
                Contact.Kind.LOCATION -> Kind.location()
            }
            if (group) memberUris.forEach { card.addMember(Member(it)) }
        } else if (group) {
            // 3.0 has no KIND. Apple's extension is what iCloud, Nextcloud,
            // sabre and DAVx5 read and write for a group card.
            card.addExtendedProperty(X_KIND, "group")
            memberUris.forEach { card.addExtendedProperty(X_MEMBER, it) }
        } else if (contact.kind == Contact.Kind.ORGANIZATION) {
            // 3.0's organisation card is Apple's: what iCloud and macOS read, and Nextcloud keeps.
            card.addExtendedProperty(X_ABSHOWAS, "COMPANY")
        }
    }

    private fun writeEmails(card: VCard, emails: List<Labeled>, v4: Boolean) = writeItems(
        card, emails, v4, card.emails, upperTypes = false,
        remove = { card.removeProperties(Email::class.java) },
        valueOf = { (it as Email).value },
        // The same address, whatever its case, keeps its property — and with it
        // the group that ties an Apple `X-ABLabel` to it.
        matches = { stored, wanted -> stored.trim().equals(wanted.trim(), ignoreCase = true) },
        setValue = { property, value -> (property as Email).value = value },
    ) { Email(it) }

    private fun writePhones(card: VCard, phones: List<Labeled>, v4: Boolean) = writeItems(
        card, phones, v4, card.telephoneNumbers, upperTypes = false,
        remove = { card.removeProperties(Telephone::class.java) },
        valueOf = { (it as Telephone).let { tel -> tel.text ?: tel.uri?.number } },
    ) { Telephone(it) }

    /**
     * Writes a list of typed, preferred, labelled values. A value already on
     * the card keeps its property, so its parameters, its group and the
     * noise types (`internet`, `voice`) stay; a `TYPE` whose spelling only
     * differs in case is kept as the card spells it. New types are written
     * lower case, or upper case ([upperTypes]) where Nextcloud does so.
     */
    private fun writeItems(
        card: VCard,
        wanted: List<Labeled>,
        v4: Boolean,
        existing: List<VCardProperty>,
        upperTypes: Boolean,
        remove: () -> Unit,
        valueOf: (VCardProperty) -> String? = ::simpleValue,
        matches: (stored: String, wanted: String) -> Boolean = { stored, value -> stored.trim() == value.trim() },
        setValue: (VCardProperty, String) -> Unit = { _, _ -> },
        create: (String) -> VCardProperty,
    ) {
        val pool = existing.toMutableList()
        val wasPreferred = existing.zip(preferredFlags(existing)).filter { it.second }.map { it.first }
        remove()
        val kept = wanted.filter { it.value.isNotBlank() }
        val written = kept.map { item ->
            val match = pool.firstOrNull { stored -> valueOf(stored)?.let { matches(it, item.value) } == true }
                ?.also { pool.remove(it) }
            val property = match ?: create(item.value)
            if (match != null) setValue(property, item.value)
            val types = property.parameters.types
            val before = types.toList()
            val preference = Preference.of(property)
            types.clear()
            types += before.filter { it.lowercase() in KEPT_TYPES }
            item.types.forEach { type ->
                types += before.firstOrNull { it.equals(type, ignoreCase = true) } ?: if (upperTypes) type.uppercase() else type
            }
            val matchWasPreferred = match != null && wasPreferred.any { it === match }
            if (match != null && matchWasPreferred == item.preferred) {
                preference.restore(property) { property.parameters.types += "pref" }
            } else {
                setPreferred(property, item.preferred, v4) { property.parameters.types += "pref" }
            }
            card.addProperty(property)
            property
        }
        settlePreference(written, kept.map { it.preferred }, v4) { it.parameters.types += "pref" }
        applyLabels(card, written, kept.map { it.label })
    }

    private fun simpleValue(property: VCardProperty): String? = when (property) {
        is RawProperty -> property.value
        is Url -> property.value
        else -> null
    }

    private fun writeAddresses(card: VCard, addresses: List<PostalAddress>, v4: Boolean) {
        fun key(a: PostalAddress) = listOf(a.poBox, a.extended, a.street, a.locality, a.region, a.postalCode, a.country)
            .joinToString("\u001F") { it?.trim().orEmpty() }
        fun key(a: Address) = listOf(a.poBox, a.extendedAddress, a.streetAddress, a.locality, a.region, a.postalCode, a.country)
            .joinToString("\u001F") { it?.trim().orEmpty() }
        val kept = addresses.filter { !it.isEmpty }
        val byKey = kept.associateBy { key(it) }
        writeItems(
            card,
            kept.map { Labeled(key(it), it.types, it.preferred, it.label) },
            v4,
            card.addresses,
            upperTypes = false,
            remove = { card.removeProperties(Address::class.java) },
            valueOf = { key(it as Address) },
            matches = { stored, wanted -> stored == wanted },
        ) { k ->
            val a = byKey.getValue(k)
            Address().apply {
                poBox = a.poBox?.blankToNull()
                extendedAddress = a.extended?.blankToNull()
                streetAddress = a.street?.blankToNull()
                locality = a.locality?.blankToNull()
                region = a.region?.blankToNull()
                postalCode = a.postalCode?.blankToNull()
                country = a.country?.blankToNull()
            }
        }
    }

    /**
     * Gives each written property the label the model has for it: the
     * `X-ABLabel` of its group is changed, added (in a fresh `itemN` group)
     * or removed. Labels of properties no longer on the card go in
     * [dropOrphanedLabels].
     */
    private fun applyLabels(card: VCard, written: List<VCardProperty>, labels: List<String?>) {
        val existing = card.getExtendedProperties(X_ABLABEL)
        written.zip(labels).forEach { (property, label) ->
            val current = property.group?.let { group -> existing.firstOrNull { it.group.equals(group, ignoreCase = true) } }
            val wanted = label?.trim()?.blankToNull()
            when {
                wanted == null -> current?.let(card::removeProperty)
                current != null -> if (appleLabel(current.value.orEmpty()) != wanted) current.value = oneLine(wanted)
                else -> {
                    val group = property.group ?: freshGroup(card).also { property.group = it }
                    card.addExtendedProperty(X_ABLABEL, oneLine(wanted)).group = group
                }
            }
        }
    }

    /** `itemN`, one past the highest such group on the card. */
    private fun freshGroup(card: VCard): String {
        val highest = card.properties.mapNotNull { p -> p.group?.let { ITEM_GROUP.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() } }.maxOrNull() ?: 0
        return "item${highest + 1}"
    }

    private fun setRaw(card: VCard, name: String, value: String?) {
        card.removeExtendedProperty(name)
        value?.blankToNull()?.let { card.addExtendedProperty(name, oneLine(it)) }
    }

    /** Raw properties are written as they are: a line break would end the property. */
    private fun oneLine(text: String) = text.replace(Regex("[\\r\\n]+"), " ").trim()

    private fun geoOf(text: String): Geo? {
        val parts = text.split(',', ';').map { it.trim().toDoubleOrNull() }
        val lat = parts.getOrNull(0) ?: return null
        val lon = parts.getOrNull(1) ?: return null
        return if (parts.size == 2 && lat in -90.0..90.0 && lon in -180.0..180.0) Geo(lat, lon) else null
    }

    /**
     * How a property said it was preferred, to put back unchanged when the
     * model's flag did not change — a `PREF=2` stays 2, not 1.
     */
    private class Preference(val pref: Int?, val typePref: Boolean) {
        fun restore(property: VCardProperty, addTypePref: () -> Unit) {
            property.parameters.pref = pref
            if (typePref) addTypePref()
        }

        companion object {
            fun of(property: VCardProperty) = Preference(
                pref = property.parameters.pref,
                typePref = property.parameters.types.any { it.equals("pref", ignoreCase = true) },
            )
        }
    }

    /**
     * 4.0 says "preferred" with `PREF=1`; 3.0 with `TYPE=pref`. The caller has
     * already dropped `TYPE=pref`.
     */
    private fun setPreferred(property: VCardProperty, preferred: Boolean, v4: Boolean, addV3: () -> Unit) {
        property.parameters.removeAll("PREF")
        if (!preferred) return
        if (v4) property.parameters.pref = 1 else addV3()
    }

    private fun readDate(bday: DateOrTimeProperty): Birthday? {
        // Apple's "no year": a 1604 placeholder, flagged by X-APPLE-OMIT-YEAR.
        val omitYear = bday.getParameter(X_APPLE_OMIT_YEAR) != null
        bday.date?.let { date -> return fromTemporal(date, omitYear) }
        bday.partialDate?.let { partial ->
            val month = partial.month ?: return null
            val day = partial.date ?: return null
            return runCatching { Birthday(partial.year?.takeUnless { omitYear }, month, day) }.getOrNull()
        }
        // 3.0 cards written as `--MMDD` or `--MM-DD` reach here as text.
        val text = bday.text?.trim() ?: return null
        val match = NO_YEAR.matchEntire(text) ?: return null
        return runCatching {
            Birthday(null, match.groupValues[1].toInt(), match.groupValues[2].toInt())
        }.getOrNull()
    }

    private fun fromTemporal(temporal: Temporal, omitYear: Boolean): Birthday? = runCatching {
        // `BDAY:1990-03-15T00:00:00Z` arrives as an Instant, which has no
        // calendar fields of its own.
        val date = if (temporal is Instant) temporal.atOffset(ZoneOffset.UTC) else temporal
        val year = if (date.isSupported(ChronoField.YEAR)) date.get(ChronoField.YEAR) else null
        Birthday(
            year = year?.takeUnless { omitYear || it == APPLE_NO_YEAR },
            month = date.get(ChronoField.MONTH_OF_YEAR),
            day = date.get(ChronoField.DAY_OF_MONTH),
        )
    }.getOrNull()

    /** [date] in the version's convention: a partial date in 4.0, Apple's 1604 placeholder in 3.0. */
    private fun <P : DateOrTimeProperty> writeDate(date: Birthday, v4: Boolean, full: (Temporal) -> P, partial: (PartialDate) -> P): P {
        date.year?.let { return full(LocalDate.of(it, date.month, date.day)) }
        if (v4) {
            return partial(PartialDate.builder().month(date.month).date(date.day).build())
        }
        // 3.0 has no partial dates. Apple's convention is the one other clients
        // (DAVx5, Nextcloud, Thunderbird) understand.
        return full(LocalDate.of(APPLE_NO_YEAR, date.month, date.day)).apply {
            setParameter(X_APPLE_OMIT_YEAR, APPLE_NO_YEAR.toString())
        }
    }

    /**
     * Apple ties a label to a property through a group name:
     * `item1.EMAIL:…` and `item1.X-ABLabel:Partner`. A label whose property is
     * gone would attach itself to nothing and is dropped with it.
     */
    private fun dropOrphanedLabels(card: VCard) {
        val labels = card.getExtendedProperties(X_ABLABEL)
        if (labels.isEmpty()) return
        val groups = card.properties
            .filter { it.group != null && !(it is ezvcard.property.RawProperty && it.propertyName.equals(X_ABLABEL, true)) }
            .mapTo(mutableSetOf()) { it.group.lowercase() }
        labels.filter { it.group != null && it.group.lowercase() !in groups }.forEach { card.removeProperty(it) }
    }

    private fun sniff(data: ByteArray): String = when {
        data.size >= 3 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() -> "image/jpeg"
        data.size >= 8 && data[0] == 0x89.toByte() && data[1] == 'P'.code.toByte() -> "image/png"
        data.size >= 6 && data[0] == 'G'.code.toByte() && data[1] == 'I'.code.toByte() -> "image/gif"
        else -> "image/jpeg"
    }

    /** `urn:uuid:abc` → `abc`. Group members and 4.0 UIDs carry the prefix. */
    private fun bareUid(value: String): String = value.trim().let {
        if (it.startsWith(URN_UUID, ignoreCase = true)) it.substring(URN_UUID.length) else it
    }

    private fun isUuid(value: String) = runCatching { UUID.fromString(value) }.isSuccess

    private fun String.blankToNull(): String? = takeIf { it.isNotBlank() }

    private const val URN_UUID = "urn:uuid:"
    private const val X_KIND = "X-ADDRESSBOOKSERVER-KIND"
    private const val X_ABSHOWAS = "X-ABShowAs"
    private const val X_MEMBER = "X-ADDRESSBOOKSERVER-MEMBER"
    private const val X_ABLABEL = "X-ABLabel"
    private const val X_APPLE_OMIT_YEAR = "X-APPLE-OMIT-YEAR"
    private const val APPLE_NO_YEAR = 1604
    private const val X_PHONETIC_FIRST = "X-PHONETIC-FIRST-NAME"
    private const val X_PHONETIC_LAST = "X-PHONETIC-LAST-NAME"
    private const val X_MANAGERSNAME = "X-MANAGERSNAME"
    private const val X_SOCIALPROFILE = "X-SOCIALPROFILE"
    private const val X_ANNIVERSARY = "X-ANNIVERSARY"
    private const val CLOUD = "CLOUD"
    private const val IMPP = "IMPP"
    private const val PRONOUNS = "PRONOUNS"
    private const val RELATIONSHIP = "RELATIONSHIP"

    /** Apple's built-in labels: `_$!<HomePage>!$_`. */
    private val APPLE_LABEL = Regex("_\\\$!<(.*)>!\\\$_")

    private val ITEM_GROUP = Regex("item(\\d+)", RegexOption.IGNORE_CASE)

    /** A related person given as a URI (`urn:uuid:…`, `mailto:…`, a web address) rather than a name. */
    private val URI_VALUE = Regex("^(urn|mailto|https?|sip|tel|xmpp):", RegexOption.IGNORE_CASE)

    /** `TYPE`s every client adds and nobody reads: kept on the card, not in the model. */
    private val NOISE_TYPES = setOf("pref", "internet", "voice", "x400")

    /** The noise a rewritten property keeps; `pref` is set afresh from the model. */
    private val KEPT_TYPES = NOISE_TYPES - "pref"

    /**
     * A member that is already a URI. Only the schemes members use, so a UID
     * that merely contains a colon is still given its `urn:uuid:`.
     */
    private val MEMBER_URI = Regex("^(urn|mailto|https?|sip|tel):", RegexOption.IGNORE_CASE)

    private val NO_YEAR = Regex("""--(\d{2})-?(\d{2})""")
}
