package de.jeanlucmakiola.floret.accounts.add

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.floret.accounts.R
import de.jeanlucmakiola.floret.components.GroupedRow
import de.jeanlucmakiola.floret.components.Position
import de.jeanlucmakiola.floret.components.positionOf
import java.text.DateFormat
import java.util.Date

/** The typed address is plain http: what that exposes, before anything is sent. */
@Composable
internal fun ConfirmCleartextStep(step: AddAccountStep.ConfirmCleartext) {
    GroupedRow(
        title = step.address,
        position = Position.Alone,
        leading = { Icon(Icons.Rounded.LockOpen, contentDescription = null) },
    )
    Spacer(Modifier.height(16.dp))
    QuirkNote(text = stringResource(R.string.add_account_cleartext_note))
}

/**
 * A certificate the phone does not trust, laid out for comparing against the
 * server's own. The fingerprint is the part that matters, so it comes first and
 * can be selected.
 */
@Composable
internal fun TrustCertificateStep(step: AddAccountStep.TrustCertificate) {
    val certificate = step.certificate
    val locale = LocalConfiguration.current.locales[0]
    val expires = DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(certificate.notAfterMillis))
    val rows = listOf(
        Triple(Icons.Rounded.Fingerprint, R.string.add_account_certificate_fingerprint, certificate.displayFingerprint),
        Triple(Icons.Rounded.Badge, R.string.add_account_certificate_subject, certificate.subject),
        Triple(Icons.Rounded.Verified, R.string.add_account_certificate_issuer, certificate.issuer),
        Triple(Icons.Rounded.Event, R.string.add_account_certificate_expires, expires),
    )
    SelectionContainer {
        Column {
            rows.forEachIndexed { index, (icon, title, value) ->
                GroupedRow(
                    title = AnnotatedString(stringResource(title)),
                    summary = if (index == 0) {
                        buildAnnotatedString { withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(value) } }
                    } else {
                        AnnotatedString(value)
                    },
                    position = positionOf(index, rows.size),
                    leading = { Icon(icon, contentDescription = null) },
                )
            }
        }
    }
    Spacer(Modifier.height(16.dp))
}
