@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package rd.ajasociados.vigentedoc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.Instant
import java.time.ZoneOffset

@Composable
fun ScreenTitle(text: String) = Text(text, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold,
    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))

@Composable
fun SectionLabel(text: String) = Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(top = 10.dp, start = 4.dp))

/** Fondo de las tarjetas y filas. */
@Composable
fun Modifier.panel(): Modifier = this.background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(18.dp))

/** Hoja a pantalla completa con volver y, si hay, Guardar. */
@Composable
fun FullDialog(title: String, onClose: () -> Unit, onSave: (() -> Unit)?, saveEnabled: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.systemBarsPadding().imePadding()) {
                Row(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, T("Volver", "Back")) }
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1)
                    onSave?.let { Button(onClick = it, enabled = saveEnabled) { Text(T("Guardar", "Save")) } }
                }
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
            }
        }
    }
}

@Composable
fun Field(value: String, label: String, singleLine: Boolean = true, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = singleLine)

/** Fecha que puede quedar vacía (se guarda como medianoche UTC). */
@Composable
fun OptionalDateField(label: String, value: Long?, onChange: (Long?) -> Unit) {
    var pick by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = { pick = true }, Modifier.weight(1f)) {
            Icon(Icons.Filled.CalendarMonth, null); Spacer(Modifier.width(6.dp))
            Text(if (value == null) label else "$label: ${longDate(value)}", Modifier.weight(1f))
        }
        if (value != null) IconButton(onClick = { onChange(null) }) { Icon(Icons.Filled.Clear, T("Quitar fecha", "Remove date")) }
    }
    if (pick) {
        val state = rememberDatePickerState(initialSelectedDateMillis = value ?: today().toMs())
        DatePickerDialog(onDismissRequest = { pick = false },
            confirmButton = { TextButton(onClick = {
                onChange(state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toMs() }); pick = false
            }) { Text("OK") } },
            dismissButton = { TextButton(onClick = { pick = false }) { Text(T("Cancelar", "Cancel")) } }) { DatePicker(state) }
    }
}

@Composable
fun Confirm(title: String, text: String? = null, action: String = T("Borrar", "Delete"), onYes: () -> Unit, onDismiss: () -> Unit) =
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = text?.let { { Text(it) } },
        confirmButton = { TextButton(onClick = { onDismiss(); onYes() }) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(T("Cancelar", "Cancel")) } })
