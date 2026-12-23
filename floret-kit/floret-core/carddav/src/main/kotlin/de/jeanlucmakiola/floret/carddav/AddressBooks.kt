package de.jeanlucmakiola.floret.carddav

import at.bitfire.dav4jvm.Property
import at.bitfire.dav4jvm.Response
import at.bitfire.dav4jvm.property.AddressbookDescription
import at.bitfire.dav4jvm.property.CurrentUserPrivilegeSet
import at.bitfire.dav4jvm.property.DisplayName
import at.bitfire.dav4jvm.property.MaxVCardSize
import at.bitfire.dav4jvm.property.ResourceType
import at.bitfire.dav4jvm.property.SupportedAddressData
import at.bitfire.dav4jvm.property.SupportedReportSet
import at.bitfire.dav4jvm.property.push.PushTransports
import at.bitfire.dav4jvm.property.push.Topic
import de.jeanlucmakiola.caldav.CollectionClassifier
import de.jeanlucmakiola.caldav.ETag
import de.jeanlucmakiola.caldav.FetchFailure
import de.jeanlucmakiola.caldav.PushSupport
import okhttp3.HttpUrl

/** An address book that survived classification, and what we know about it. */
data class AddressBookInfo(
    val url: HttpUrl,
    val displayName: String?,
    val description: String?,
    val readOnly: Boolean,
    /** A share rather than the user's own address book. */
    val isShared: Boolean,
    val supportsSyncCollection: Boolean,
    val maxResourceSize: Long?,
    /**
     * `supported-address-data` lists vCard 4.0. Pass it to
     * [AddressBookCollection]: without asking for 4.0, sabre (Nextcloud) hands
     * every card over converted down to 3.0.
     */
    val supportsVCard4: Boolean = false,
    /** WebDAV-Push over Web Push, when the server offers it for this address book. */
    val push: PushSupport? = null,
)

/** Picks the address books out of a Depth-1 listing of a home set. */
object AddressBookClassifier {

    /**
     * The properties [classify] reads, requested **by name**: `allprop` may
     * legitimately omit the privilege set and the report set (RFC 3744 §3.7,
     * RFC 3253 §3.1.5), so naming them is the only way to get them.
     */
    val PROPERTIES = arrayOf(
        ResourceType.NAME,
        DisplayName.NAME,
        AddressbookDescription.NAME,
        SupportedReportSet.NAME,
        CurrentUserPrivilegeSet.NAME,
        MaxVCardSize.NAME,
        SupportedAddressData.NAME,
        PushTransports.NAME,
        Topic.NAME,
    )

    /** `CS:shared`, which sabre and Nextcloud add on a shared address book. */
    private val SHARED = Property.Name("http://calendarserver.org/ns/", "shared")

    /** The address book [response] describes, or null when it is not one. */
    fun classify(response: Response): AddressBookInfo? {
        val resourceType = response[ResourceType::class.java] ?: return null
        // A positive test on the set, as for calendars: an address book is
        // whatever says `carddav:addressbook`, whatever else it also says.
        if (ResourceType.ADDRESSBOOK !in resourceType.types) return null

        val privileges = response[CurrentUserPrivilegeSet::class.java]
        // Absent means writable (RFC 3744 §3.7 lets a server withhold it); a 403
        // on write is handled where it happens.
        val readOnly = privileges != null && !privileges.mayWriteContent && !privileges.mayBind

        return AddressBookInfo(
            url = response.href,
            displayName = response[DisplayName::class.java]?.displayName?.takeIf { it.isNotBlank() },
            description = response[AddressbookDescription::class.java]?.description?.takeIf { it.isNotBlank() },
            readOnly = readOnly,
            isShared = SHARED in resourceType.types,
            // A hint, not a contract; the sync falls back when the report fails.
            supportsSyncCollection =
                response[SupportedReportSet::class.java]?.reports?.contains(SupportedReportSet.SYNC_COLLECTION) == true,
            maxResourceSize = response[MaxVCardSize::class.java]?.maxSize,
            supportsVCard4 = response[SupportedAddressData::class.java]?.hasVCard4() == true,
            push = CollectionClassifier.pushSupport(response),
        )
    }
}

/**
 * A vCard together with the body it was served with.
 *
 * ⚠️ [eTag] arrived **in the same response as [vCard]**, and only such a pair is
 * ever stored — the same rule as `RemoteResource` for calendars.
 */
data class RemoteCard(val href: HttpUrl, val eTag: ETag?, val vCard: String)

/** What an `addressbook-multiget` returned, and what it did not. */
data class CardFetchResult(
    val cards: List<RemoteCard>,
    /** Asked for, not answered — the server simply omitted them. */
    val missing: List<HttpUrl>,
    /** Asked for, answered, and refused or empty. */
    val failed: List<FetchFailure>,
    /** Answered without being asked for, and not applied. */
    val unsolicited: List<HttpUrl>,
)
