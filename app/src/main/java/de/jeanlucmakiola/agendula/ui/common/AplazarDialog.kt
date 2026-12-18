package de.jeanlucmakiola.agendula.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.jeanlucmakiola.agendula.R

/** Los aplazos que ofrece la hoja del aviso, en minutos. */
val APLAZOS = listOf(3, 10, 30, 60)

/**
 * La hoja del aviso para aplazarlo: cuanto tiempo. Elegir mueve la hora en el
 * telefono en el acto; el servidor se entera detras.
 */
@Composable
fun AplazarDialog(
    onElegir: (Int) -> Unit,
    onCerrar: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(stringResource(R.string.reminder_aplazar_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                APLAZOS.forEach { minutos ->
                    OutlinedButton(
                        onClick = { onElegir(minutos) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(aplazoLabel(minutos), modifier = Modifier.padding(vertical = 4.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCerrar) { Text(stringResource(android.R.string.cancel)) }
        },
    )
}

/** "10 minutos", "1 hora". */
@Composable
private fun aplazoLabel(minutos: Int): String =
    if (minutos % 60 == 0) pluralStringResource(R.plurals.duration_hours, minutos / 60, minutos / 60)
    else pluralStringResource(R.plurals.duration_minutes, minutos, minutos)
