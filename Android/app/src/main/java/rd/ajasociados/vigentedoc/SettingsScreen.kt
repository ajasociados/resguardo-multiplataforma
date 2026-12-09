package rd.ajasociados.vigentedoc

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity

@Composable
fun SettingsScreen(store: DocStore) {
    val ctx = LocalContext.current
    val activity = ctx as FragmentActivity
    var lock by remember { mutableStateOf(AppLock.enabled(ctx)) }
    var alerts by remember { mutableStateOf(Notifier.enabled(ctx)) }
    var hour by remember { mutableStateOf(Notifier.hour(ctx)) }
    var hourMenu by remember { mutableStateOf(false) }
    val askNotif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ScreenTitle(T("Ajustes", "Settings"))

        SectionLabel(T("Privacidad", "Privacy"))
        Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(T("Pedir huella o bloqueo de pantalla al abrir", "Ask for fingerprint or screen lock when opening"), Modifier.weight(1f))
                Switch(lock, { on ->
                    if (on) { AppLock.setEnabled(ctx, true); lock = true }
                    else AppLock.authenticate(activity, T("Quitar el bloqueo de Resguardo", "Turn off the Resguardo lock")) { ok -> if (ok) { AppLock.setEnabled(ctx, false); lock = false } }
                }, enabled = AppLock.available(ctx))
            }
            Text(if (AppLock.available(ctx)) T("La app se bloquea al abrirla y cada vez que sales de ella. No se pueden hacer capturas de pantalla. Tus documentos se guardan solo en este teléfono.",
                "The app locks when you open it and every time you leave it. Screenshots are blocked. Your documents are stored only on this phone.")
                else T("Configura un bloqueo de pantalla o huella en el teléfono para poder bloquear la app.", "Set up a screen lock or fingerprint on the phone to be able to lock the app."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        BackupSection(store)

        SectionLabel(T("Avisos", "Reminders"))
        Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(T("Avisos de vencimiento", "Expiry reminders"), Modifier.weight(1f))
                Switch(alerts, { on ->
                    alerts = on; Notifier.setEnabled(ctx, on)
                    if (on && Build.VERSION.SDK_INT >= 33) askNotif.launch(Manifest.permission.POST_NOTIFICATIONS)
                })
            }
            if (alerts) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(T("Hora del aviso", "Reminder time"), Modifier.weight(1f))
                Box {
                    OutlinedButton(onClick = { hourMenu = true }) { Text("%02d:00".format(hour)) }
                    DropdownMenu(hourMenu, { hourMenu = false }) {
                        (6..21).forEach { h -> DropdownMenuItem(text = { Text("%02d:00".format(h)) }, onClick = { hour = h; Notifier.setHour(ctx, h); hourMenu = false }) }
                    }
                }
            }
            Text(T("6, 3 y 1 mes antes de que venza cada documento, una semana antes y el mismo día.",
                "6, 3 and 1 month before each document expires, one week before and on the day."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        SectionLabel(T("Idioma", "Language"))
        Row(Modifier.fillMaxWidth().panel().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("auto" to T("Automático", "Automatic"), "es" to "Español", "en" to "English").forEach { (code, name) ->
                FilterChip(Lang.mode == code, { Lang.mode = code; Notifier.prefs(ctx).edit().putString("lang", code).apply() }, label = { Text(name) })
            }
        }

        SectionLabel("Dock (Beta)")
        Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(T("Estilo", "Style"), Modifier.weight(1f))
                FilterChip(!DockPrefs.floating, { DockPrefs.setFloating(ctx, false) }, label = { Text(T("Clásico", "Classic")) })
                FilterChip(DockPrefs.floating, { DockPrefs.setFloating(ctx, true) }, label = { Text(T("Flotante", "Floating")) })
            }
            if (DockPrefs.floating) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(T("Títulos en el Dock", "Labels in the Dock"), Modifier.weight(1f))
                    Switch(DockPrefs.labels, { DockPrefs.setLabels(ctx, it) })
                }
            }
        }

        SectionLabel("Resguardo")
        Column(Modifier.fillMaxWidth().panel().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "1.0"
            Text(T("Versión ", "Version ") + version)
            Text(T("Desarrollado por AJ Asociados", "Made by AJ Asociados"))
            Text(T("Sin cuentas ni servidores: nadie más ve tus documentos.", "No accounts or servers: no one else sees your documents."),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
