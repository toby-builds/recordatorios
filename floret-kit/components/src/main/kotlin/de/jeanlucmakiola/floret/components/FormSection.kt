package de.jeanlucmakiola.floret.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import de.jeanlucmakiola.floret.identity.collapseExit
import de.jeanlucmakiola.floret.identity.expandEnter

/**
 * A form section that reveals/hides with the family's expand+fade motion — the
 * shared wrapper for the optional fields behind a "More fields" toggle in the
 * edit forms. [content] is laid out in a full-width [Column].
 */
@Composable
fun OptionalFormSection(visible: Boolean, content: @Composable ColumnScope.() -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = expandEnter(),
        exit = collapseExit(),
    ) {
        Column(modifier = Modifier.fillMaxWidth().revealOnFocus(), content = content)
    }
}
