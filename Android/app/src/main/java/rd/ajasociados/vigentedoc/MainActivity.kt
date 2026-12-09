package rd.ajasociados.vigentedoc

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/** Preferencias del Dock (Beta), alineadas con BarraFlotante.swift en iOS. */
object DockPrefs {
    var floating by mutableStateOf(true)
    var labels by mutableStateOf(true)

    fun load(ctx: android.content.Context) {
        val p = Notifier.prefs(ctx)
        floating = p.getBoolean("barra.flotante", true)
        labels = p.getBoolean("barra.titulos", true)
    }

    fun setFloating(ctx: android.content.Context, v: Boolean) {
        floating = v
        Notifier.prefs(ctx).edit().putBoolean("barra.flotante", v).apply()
    }

    fun setLabels(ctx: android.content.Context, v: Boolean) {
        labels = v
        Notifier.prefs(ctx).edit().putBoolean("barra.titulos", v).apply()
    }
}

class MainActivity : androidx.fragment.app.FragmentActivity() {
    private lateinit var store: DocStore

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Bóveda: no se permiten capturas y la vista previa de apps recientes sale en blanco
        // (salvo en la versión de prueba, para hacer las capturas de la tienda).
        if (applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0)
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        Lang.mode = Notifier.prefs(this).getString("lang", "auto") ?: "auto"
        DockPrefs.load(this)
        Notifier.createChannel(this)
        store = DocStore(applicationContext)
        setContent { VigenteTheme { Root(store) } }
        if (savedInstanceState == null) handle(intent)
    }

    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); handle(intent) }

    /** Un archivo .resguardo abierto o compartido desde otra app (WhatsApp, Archivos, correo…). */
    private fun handle(i: android.content.Intent?) {
        val uri: android.net.Uri? = when (i?.action) {
            android.content.Intent.ACTION_VIEW -> i.data
            android.content.Intent.ACTION_SEND ->
                if (android.os.Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(android.content.Intent.EXTRA_STREAM, android.net.Uri::class.java)
                else @Suppress("DEPRECATION") i.getParcelableExtra(android.content.Intent.EXTRA_STREAM)
            else -> null
        }
        if (uri != null) store.receiveUri(uri)
    }

    override fun onStart() { super.onStart(); AppLock.onStart(this) }
    override fun onStop() { super.onStop(); AppLock.onStop(this) }
}

@Composable
fun VigenteTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (dark) darkColorScheme(primary = Color(0xFF6DB3F2), onPrimary = Color(0xFF00213F), secondary = Brand.green,
        primaryContainer = Color(0xFF173B6E), onPrimaryContainer = Color.White, surfaceContainer = Color(0xFF1A2130), background = Color(0xFF0E131C), surface = Color(0xFF0E131C))
    else lightColorScheme(primary = Brand.blue, onPrimary = Color.White, secondary = Brand.green,
        primaryContainer = Color(0xFFDCEBFA), onPrimaryContainer = Brand.navy, background = Color(0xFFF3F5F9), surface = Color(0xFFF3F5F9))
    MaterialTheme(colorScheme = scheme, content = content)
}

private enum class Tab(val icon: ImageVector) {
    DOCS(Icons.Filled.FolderCopy),
    EXPIRY(Icons.Filled.EventAvailable),
    PROFILE(Icons.Filled.AccountCircle),
    SETTINGS(Icons.Filled.Settings);

    val label: String
        @Composable get() = when (this) {
            DOCS -> T("Documentos", "Documents")
            EXPIRY -> T("Vigencia", "Validity")
            PROFILE -> T("Mi ficha", "My info")
            SETTINGS -> T("Ajustes", "Settings")
        }
}

@Composable
private fun Root(store: DocStore) {
    var tab by rememberSaveable { mutableStateOf(Tab.DOCS) }
    if (AppLock.locked) { LockScreen(); return }
    ProfileImportDialogs(store)
    BackupRestoreDialogs(store)
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Scaffold(
        bottomBar = {
            val entries = Tab.entries
            if (!DockPrefs.floating) {
                NavigationBar {
                    for (t in entries) {
                        NavigationBarItem(
                            selected = tab == t,
                            onClick = { tab = t },
                            icon = {
                                if (t == Tab.EXPIRY && store.attentionCount > 0) {
                                    BadgedBox(badge = { Badge { Text("${store.attentionCount}") } }) {
                                        Icon(t.icon, contentDescription = t.label)
                                    }
                                } else {
                                    Icon(t.icon, contentDescription = t.label)
                                }
                            },
                            label = { Text(t.label, maxLines = 1) },
                        )
                    }
                }
            } else if (!imeVisible) {
                val oscuroSi = isSystemInDarkTheme()
                val capsula = RoundedCornerShape(32.dp)
                val vidrioBarra = if (oscuroSi) {
                    Brush.verticalGradient(listOf(Color(0xDE12203A), Color(0xEB0B1426)))
                } else {
                    Brush.verticalGradient(listOf(Color(0xEBFFFFFF), Color(0xD9F3F7FE)))
                }
                val selectedIndex = entries.indexOf(tab)
                val animatedIndex by animateFloatAsState(
                    targetValue = selectedIndex.toFloat(),
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
                    label = "pillPos"
                )
                var arrastrandoBarra by remember { mutableStateOf(false) }
                val haptic = LocalHapticFeedback.current
                val primaryColor = MaterialTheme.colorScheme.primary
                val showLabels = DockPrefs.labels

                Box(
                    Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(if (showLabels) 64.dp else 54.dp)
                            .shadow(
                                elevation = if (oscuroSi) 18.dp else 14.dp,
                                shape = capsula,
                                ambientColor = if (oscuroSi) Color.Black.copy(alpha = 0.6f) else Brand.blue.copy(alpha = 0.18f),
                                spotColor = if (oscuroSi) Color.Black.copy(alpha = 0.6f) else Brand.blue.copy(alpha = 0.18f)
                            )
                            .clip(capsula)
                            .background(vidrioBarra)
                            .border(
                                BorderStroke(
                                    1.dp,
                                    if (oscuroSi) Color.White.copy(alpha = 0.15f) else Color.White.copy(alpha = 0.7f)
                                ),
                                capsula
                            )
                            .padding(horizontal = 6.dp, vertical = 5.dp)
                            .pointerInput(entries) {
                                detectDragGestures(
                                    onDragStart = { offset ->
                                        arrastrandoBarra = true
                                        val paso = size.width.toFloat() / entries.size
                                        val idx = (offset.x / paso).toInt().coerceIn(0, entries.size - 1)
                                        val t = entries[idx]
                                        if (tab != t) {
                                            tab = t
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    },
                                    onDragEnd = { arrastrandoBarra = false },
                                    onDragCancel = { arrastrandoBarra = false },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        val paso = size.width.toFloat() / entries.size
                                        val idx = (change.position.x / paso).toInt().coerceIn(0, entries.size - 1)
                                        val t = entries[idx]
                                        if (tab != t) {
                                            tab = t
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                )
                            }
                    ) {
                        val tabWidth = maxWidth / entries.size

                        // Cápsula activa deslizante con física elástica de resorte (Estilo Instagram)
                        Box(
                            modifier = Modifier
                                .width(tabWidth)
                                .fillMaxHeight()
                                .offset { IntOffset(x = (animatedIndex * tabWidth.toPx()).roundToInt(), y = 0) }
                                .scale(scaleX = if (arrastrandoBarra) 1.15f else 1.0f, scaleY = 1.0f)
                                .clip(RoundedCornerShape(26.dp))
                                .background(primaryColor.copy(alpha = if (oscuroSi) 0.22f else 0.14f))
                                .border(
                                    BorderStroke(0.5.dp, primaryColor.copy(alpha = if (oscuroSi) 0.35f else 0.22f)),
                                    RoundedCornerShape(26.dp)
                                )
                        )

                        // Pestañas
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            for (t in entries) {
                                val sel = tab == t
                                val color by animateColorAsState(
                                    targetValue = if (sel) primaryColor else (if (oscuroSi) Color(0xFF94A7C4) else Color(0xFF64748B)),
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    label = "tabColor"
                                )
                                val iconScale by animateFloatAsState(
                                    targetValue = if (sel) 1.15f else 1f,
                                    animationSpec = spring(dampingRatio = 0.55f, stiffness = 480f),
                                    label = "tabScale"
                                )
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(26.dp))
                                        .clickable {
                                            if (tab != t) {
                                                tab = t
                                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            }
                                        },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    if (t == Tab.EXPIRY && store.attentionCount > 0) {
                                        BadgedBox(badge = { Badge { Text("${store.attentionCount}") } }) {
                                            Icon(
                                                t.icon,
                                                contentDescription = t.label,
                                                tint = color,
                                                modifier = Modifier
                                                    .size(22.dp)
                                                    .graphicsLayer { scaleX = iconScale; scaleY = iconScale }
                                            )
                                        }
                                    } else {
                                        Icon(
                                            t.icon,
                                            contentDescription = t.label,
                                            tint = color,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .graphicsLayer { scaleX = iconScale; scaleY = iconScale }
                                        )
                                    }
                                    if (showLabels) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            t.label,
                                            fontSize = 10.5.sp,
                                            fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium,
                                            color = color,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad)) {
            when (tab) {
                Tab.DOCS -> DocumentsScreen(store)
                Tab.EXPIRY -> ExpiryScreen(store)
                Tab.PROFILE -> ProfileScreen(store)
                Tab.SETTINGS -> SettingsScreen(store)
            }
        }
    }
}
