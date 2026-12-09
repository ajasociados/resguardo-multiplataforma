package rd.ajasociados.vigentedoc

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/** Bloqueo de la app con huella, rostro o el bloqueo de pantalla. Se bloquea al abrirla y al salir de ella. */
object AppLock {
    var locked by mutableStateOf(true)
    var error by mutableStateOf<String?>(null)
    /** Mientras se usa un selector del sistema (fotos, archivos, compartir) la app pasa a segundo plano: no se bloquea. */
    private var picker = false

    fun pickerOpen() { picker = true }

    private val authenticators get() = if (Build.VERSION.SDK_INT >= 30) BIOMETRIC_WEAK or DEVICE_CREDENTIAL else BIOMETRIC_WEAK

    fun enabled(ctx: Context) = Notifier.prefs(ctx).getBoolean("lock.enabled", true)
    fun setEnabled(ctx: Context, v: Boolean) { Notifier.prefs(ctx).edit().putBoolean("lock.enabled", v).apply(); if (!v) locked = false }
    fun available(ctx: Context) = BiometricManager.from(ctx).canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS

    fun onStart(ctx: Context) { picker = false; if (!enabled(ctx) || !available(ctx)) locked = false }
    fun onStop(ctx: Context) { if (!picker && enabled(ctx) && available(ctx)) locked = true }

    /** Pide la identificación; `done(true)` si se aprobó. */
    fun authenticate(activity: FragmentActivity, title: String, done: (Boolean) -> Unit) {
        if (!available(activity)) { done(true); return }
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { done(true) }
            override fun onAuthenticationError(code: Int, msg: CharSequence) { done(false) }
        })
        val info = BiometricPrompt.PromptInfo.Builder().setTitle(title)
        if (Build.VERSION.SDK_INT >= 30) info.setAllowedAuthenticators(authenticators) else info.setNegativeButtonText(T("Cancelar", "Cancel"))
        prompt.authenticate(info.build())
    }

    fun unlock(activity: FragmentActivity) {
        authenticate(activity, T("Abrir tus documentos", "Open your documents")) { ok ->
            if (ok) { locked = false; error = null } else error = T("No se pudo desbloquear. Inténtalo de nuevo.", "Couldn't unlock. Try again.")
        }
    }
}

@Composable
fun LockScreen() {
    val activity = LocalContext.current as FragmentActivity
    LaunchedEffect(Unit) { AppLock.unlock(activity) }
    Column(
        Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Brand.navy, Brand.blue))).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Image(painterResource(R.mipmap.ic_launcher), null, Modifier.size(120.dp).clip(RoundedCornerShape(28.dp)))
        Spacer(Modifier.height(18.dp))
        Text("Resguardo", color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold)
        Text(T("Tus documentos están protegidos", "Your documents are protected"), color = Color.White, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(20.dp))
        Button(onClick = { AppLock.unlock(activity) }, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Brand.navy)) {
            Icon(Icons.Filled.Fingerprint, null); Spacer(Modifier.width(8.dp)); Text(T("Desbloquear", "Unlock"), fontWeight = FontWeight.SemiBold)
        }
        AppLock.error?.let { Spacer(Modifier.height(10.dp)); Text(it, color = Color.White) }
    }
}
