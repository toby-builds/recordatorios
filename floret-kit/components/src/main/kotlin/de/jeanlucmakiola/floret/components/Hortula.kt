package de.jeanlucmakiola.floret.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ExitToApp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Hortula's own colours, fixed rather than taken from the app's dynamic scheme:
 * the one place a sibling service shows its face inside the app. The green is
 * the brand's light-scheme primary, dark enough for cream body text (6:1).
 */
private val HortulaGreen = Color(0xFF466145)
private val HortulaCream = Color(0xFFFAF6F0)

/** The Hortula symbol, untinted: the caller's [Icon] colours it. */
@Composable
fun hortulaSymbol(): ImageVector = ImageVector.vectorResource(R.drawable.floret_hortula_symbol)

/** The bloom in cream on Hortula green, sized like a settings row's icon chip. */
@Composable
fun HortulaChip(modifier: Modifier = Modifier, size: Dp = 40.dp, symbolSize: Dp = 24.dp) {
    Box(
        modifier = modifier.size(size).clip(CircleShape).background(HortulaGreen),
        contentAlignment = Alignment.Center,
    ) {
        Icon(hortulaSymbol(), contentDescription = null, tint = HortulaCream, modifier = Modifier.size(symbolSize))
    }
}

/**
 * The settings row that points at Hortula, the family's hosted sync service:
 * what it does in the title, who makes it in the summary, and Hortula's own
 * colours in the chip. [onClick] opens [HortulaScreen].
 *
 * It sits quietly between the About card and "Support development", never as a
 * prompt or banner. Apps without sync (offline editions) leave it out.
 */
@Composable
fun HortulaRow(appName: String, position: Position, onClick: () -> Unit) {
    GroupedRow(
        title = stringResource(R.string.hortula_row_title),
        summary = stringResource(R.string.hortula_row_summary, appName),
        position = position,
        leading = { HortulaChip() },
        onClick = onClick,
    )
}

/**
 * A one-line pointer under the provider list of "Add account", for the people
 * that list doesn't fit: no account with any of those services, and no wish for
 * app passwords or server addresses. Deliberately not a row: it must not read as one
 * more provider to choose. [onClick] opens [HortulaScreen].
 */
@Composable
fun HortulaNotice(appName: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        color = Color.Transparent,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth().padding(horizontal = GroupedListInset),
    ) {
        // Same columns as a GroupedRow above it, without its container.
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            HortulaChip()
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.hortula_notice_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    text = stringResource(R.string.hortula_notice_summary, appName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * What Hortula is, for someone who tapped [HortulaRow]: a hero in Hortula's
 * colours, what people come for (no setup, every device, family, privacy), an honest status (not open, paid, the app
 * stays free and works without it) and one button to the waitlist.
 *
 * No prices: there are none yet, and the Play build must not show web prices
 * once there are.
 */
@Composable
fun HortulaScreen(
    appName: String,
    onBack: () -> Unit,
    visible: Boolean,
) {
    val context = LocalContext.current
    val waitlistUrl = stringResource(R.string.hortula_waitlist_url)

    CollapsingScaffold(
        title = stringResource(R.string.hortula_name),
        onBack = onBack,
        predictiveBack = true,
        visible = visible,
    ) {
        HortulaHero(appName)
        Spacer(Modifier.height(16.dp))

        // Ordered by what people come for: no setup, every device, family.
        PointRow(Icons.Rounded.CheckCircle, stringResource(R.string.hortula_point_setup_title), stringResource(R.string.hortula_point_setup_summary, appName), Position.Top)
        PointRow(Icons.Rounded.Refresh, stringResource(R.string.hortula_point_devices_title), stringResource(R.string.hortula_point_devices_summary), Position.Middle)
        PointRow(Icons.Rounded.Person, stringResource(R.string.hortula_point_family_title), stringResource(R.string.hortula_point_family_summary), Position.Middle)
        PointRow(Icons.Rounded.Lock, stringResource(R.string.hortula_point_private_title), stringResource(R.string.hortula_point_private_summary), Position.Middle)
        PointRow(Icons.AutoMirrored.Rounded.ExitToApp, stringResource(R.string.hortula_point_leave_title), stringResource(R.string.hortula_point_leave_summary), Position.Bottom)

        Spacer(Modifier.height(16.dp))
        IconInfoCard(
            icon = Icons.Rounded.Info,
            iconContentDescription = null,
            iconAlignment = Alignment.Top,
            iconTopPadding = 2.dp,
            modifier = Modifier.padding(horizontal = GroupedListInset),
        ) {
            Text(stringResource(R.string.hortula_status_title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.hortula_status, appName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(24.dp))

        // Hortula's colours, like the hero: the button belongs to the service,
        // not to the app's theme.
        Button(
            colors = ButtonDefaults.buttonColors(containerColor = HortulaGreen, contentColor = HortulaCream),
            onClick = {
                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(waitlistUrl))) }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GroupedListInset)
                .height(56.dp),
        ) {
            Text(stringResource(R.string.hortula_waitlist_button), style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.hortula_waitlist_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GroupedListInset),
        )
        Spacer(Modifier.height(24.dp))
    }
}

/** The one loud element: Hortula's green with the bloom, the promise and who makes it. */
@Composable
private fun HortulaHero(appName: String) {
    Surface(
        color = HortulaGreen,
        contentColor = HortulaCream,
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GroupedListInset),
    ) {
        Column(Modifier.padding(24.dp)) {
            Icon(hortulaSymbol(), contentDescription = null, tint = HortulaCream, modifier = Modifier.size(48.dp))
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.hortula_hero_title), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.hortula_hero_byline, appName),
                style = MaterialTheme.typography.bodyMedium,
                color = HortulaCream.copy(alpha = 0.85f),
            )
        }
    }
}

@Composable
private fun PointRow(icon: ImageVector, title: String, summary: String, position: Position) {
    GroupedRow(
        title = title,
        summary = summary,
        position = position,
        leading = { Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
    )
}
