package rd.ajasociados.vigentedoc

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.delay
import java.util.concurrent.Executors

// Escáner con silueta: la cámara muestra la forma del documento, el OCR busca la MRZ (las líneas con <<<)
// y, si la encuentra y cuadran sus dígitos de control, devuelve los datos y una foto recortada del documento.

/** Lo leído: la MRZ (si la hay), el tipo y las fotos (frente y, si se tomó, parte trasera). */
class ScanResult(val mrz: MrzData?, val kind: DocKind?, val images: List<Bitmap> = emptyList()) {
    companion object {
        /** Junta frente y parte trasera (o varias páginas): la primera MRZ que aparezca manda. */
        fun merge(parts: List<ScanResult>): ScanResult {
            val m = parts.firstNotNullOfOrNull { it.mrz }
            return ScanResult(m, m?.kind ?: parts.firstNotNullOfOrNull { it.kind }, parts.flatMap { it.images })
        }
    }
}

enum class Silhouette(val aspect: Float) { PASSPORT(125f / 88f), CARD(85.6f / 54f), VISA(125f / 88f) }

/**
 * Texto del OCR por renglones, de izquierda a derecha. ML Kit puede partir una línea de la MRZ en varios
 * bloques y devolverlos desordenados; así las líneas <<< quedan enteras y en orden.
 */
fun ocrRows(t: Text): String {
    val lines = t.textBlocks.flatMap { it.lines }.filter { it.boundingBox != null }.sortedBy { it.boundingBox!!.centerY() }
    val rows = mutableListOf<MutableList<Text.Line>>()
    for (l in lines) {
        val b = l.boundingBox!!
        val first = rows.lastOrNull()?.first()?.boundingBox
        if (first != null && kotlin.math.abs(first.centerY() - b.centerY()) < minOf(first.height(), b.height()) / 2) rows.last() += l
        else rows += mutableListOf(l)
    }
    return rows.joinToString("\n") { row -> row.sortedBy { it.boundingBox!!.left }.joinToString("") { it.text } }
}

/** La MRZ del texto reconocido: primero por renglones y, si no, tal como lo dio ML Kit. */
fun findMrz(t: Text): MrzData? = Mrz.find(ocrRows(t)) ?: Mrz.find(t.text)

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

/** Rectángulo de la silueta dentro de la vista (igual para dibujar y para recortar la foto). */
private fun guide(w: Float, h: Float, s: Silhouette): Rect {
    val gw = w * 0.9f
    val gh = gw / s.aspect
    val top = (h - gh) / 2f - h * 0.04f
    return Rect(Offset((w - gw) / 2f, top), Size(gw, gh))
}

@Composable
fun IdScanDialog(initial: DocKind, onClose: () -> Unit, onResult: (ScanResult) -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var denied by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; denied = !it }
    LaunchedEffect(Unit) { if (!granted) { AppLock.pickerOpen(); ask.launch(Manifest.permission.CAMERA) } }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            when {
                granted -> ScanCamera(initial, onClose, onResult)
                else -> Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.NoPhotography, null, tint = Color.White, modifier = Modifier.size(56.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(if (denied) T("Resguardo necesita la cámara para leer el documento. Puedes permitirlo en Ajustes › Apps › Resguardo › Permisos.",
                        "Resguardo needs the camera to read the document. You can allow it in Settings › Apps › Resguardo › Permissions.")
                        else T("Pidiendo permiso para usar la cámara…", "Asking for camera permission…"), color = Color.White, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    if (denied) Button(onClick = {
                        AppLock.pickerOpen()
                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", ctx.packageName, null)))
                    }) { Text(T("Abrir ajustes", "Open settings")) }
                    TextButton(onClick = onClose) { Text(T("Cerrar", "Close"), color = Color.White) }
                }
            }
        }
    }
}

@Composable
private fun ScanCamera(initial: DocKind, onClose: () -> Unit, onResult: (ScanResult) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var shape by remember { mutableStateOf(when (initial) { DocKind.PASSPORT -> Silhouette.PASSPORT; DocKind.VISA -> Silhouette.VISA; else -> Silhouette.CARD }) }
    var backSide by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<MrzData?>(null) }
    var torch by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(false) }
    /** El frente ya tomado mientras se escanea la parte trasera. */
    var front by remember { mutableStateOf<ScanResult?>(null) }
    var askBack by remember { mutableStateOf(false) }
    val back = backSide || (front != null && !askBack)
    val state = remember { ScanState() }
    state.shape = shape
    val preview = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    var camera by remember { mutableStateOf<Camera?>(null) }

    DisposableEffect(Unit) {
        val executor = Executors.newSingleThreadExecutor()
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            val provider = future.get()
            // A 640×480 (lo que CameraX da por defecto) las letras de la MRZ son demasiado pequeñas para el OCR.
            // La vista previa usa la misma relación para que el recorte coincida con la silueta.
            val res = ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(android.util.Size(1920, 1080),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
            val p = Preview.Builder().setResolutionSelector(res).build().also { it.surfaceProvider = preview.surfaceProvider }
            val analysis = ImageAnalysis.Builder().setResolutionSelector(res).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
            analysis.setAnalyzer(executor) { proxy ->
                val media = proxy.image
                if (state.done || media == null) { proxy.close(); return@setAnalyzer }
                val rotation = proxy.imageInfo.rotationDegrees
                recognizer.process(InputImage.fromMediaImage(media, rotation))
                    .addOnSuccessListener { text ->
                        state.lastText = text.text
                        val m = findMrz(text)
                        val manual = state.capture
                        // Dos lecturas iguales seguidas: evita guardar un número mal leído.
                        if ((m != null && m == state.previous) || manual) {
                            state.done = true
                            val bmp = runCatching { crop(rotate(proxy.toBitmap(), rotation), state) }.getOrNull()
                            val r = ScanResult(m, m?.kind ?: guessKind(text.text), listOfNotNull(bmp))
                            ContextCompat.getMainExecutor(ctx).execute { found = m; state.result = r }
                        }
                        state.previous = m
                    }
                    .addOnCompleteListener { proxy.close() }
            }
            runCatching {
                provider.unbindAll()
                camera = provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, p, analysis)
            }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose {
            runCatching { future.get().unbindAll() }
            executor.shutdown(); recognizer.close()
        }
    }
    LaunchedEffect(torch, camera) { camera?.cameraControl?.enableTorch(torch) }
    LaunchedEffect(Unit) { delay(12_000); hint = true }
    // Al leerla, se muestra un momento en verde y se devuelve.
    LaunchedEffect(state.result) {
        val r = state.result ?: return@LaunchedEffect
        delay(if (r.mrz != null) 700 else 0)
        val f = front
        when {
            f != null -> onResult(ScanResult.merge(listOf(f, r)))
            // Pasaporte con MRZ: listo. Cédulas, licencias y documentos sin MRZ: se ofrece la parte trasera
            // (en muchas cédulas la MRZ está detrás).
            shape != Silhouette.CARD && r.mrz != null -> onResult(r)
            else -> { front = r; askBack = true }
        }
    }
    fun scanBack() {
        askBack = false; found = null
        state.previous = null; state.capture = false; state.result = null; state.done = false
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView({ preview }, Modifier.fillMaxSize())
        TrackSize(state)
        Overlay(shape, found != null, back)
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, T("Volver", "Back"), tint = Color.White) }
                Text(T("Escanear documento", "Scan document"), color = Color.White, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = { torch = !torch }) {
                    Icon(if (torch) Icons.Filled.FlashOn else Icons.Filled.FlashOff, T("Linterna", "Torch"), tint = Color.White)
                }
            }
            if (front == null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(shape == Silhouette.PASSPORT, { shape = Silhouette.PASSPORT }, { Text(T("Pasaporte", "Passport")) },
                        leadingIcon = { Icon(Icons.Filled.CardTravel, null) }, colors = chipColors())
                    FilterChip(shape == Silhouette.CARD, { shape = Silhouette.CARD }, { Text(T("Cédula / ID", "ID card")) },
                        leadingIcon = { Icon(Icons.Filled.Badge, null) }, colors = chipColors())
                    FilterChip(shape == Silhouette.VISA, { shape = Silhouette.VISA }, { Text(T("Visado", "Visa")) },
                        leadingIcon = { Icon(Icons.Filled.Approval, null) }, colors = chipColors())
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!backSide, { backSide = false }, { Text(T("Frente", "Front")) }, colors = chipColors())
                    FilterChip(backSide, { backSide = true }, { Text(T("Parte trasera", "Back")) }, colors = chipColors())
                }
            }
            Spacer(Modifier.weight(1f))
            Column(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.55f)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (askBack) {
                    Text(T("¿El documento tiene datos en la parte trasera? (cédulas, licencias, carnés de seguro…)",
                        "Does the document have details on the back? (ID cards, licenses, insurance cards…)"), color = Color.White, textAlign = TextAlign.Center)
                    Button(onClick = { scanBack() }, Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.PhotoCamera, null); Spacer(Modifier.width(6.dp)); Text(T("Escanear la parte trasera", "Scan the back"))
                    }
                    TextButton(onClick = { front?.let(onResult) }) { Text(T("No, terminar", "No, finish"), color = Color.White) }
                    return@Column
                }
                Text(when {
                    found != null -> T("¡Leído! ", "Read! ") + "${found!!.kind.title} · ${found!!.documentNumber}"
                    back -> T("Ahora la parte trasera: colócala dentro del marco.", "Now the back: place it inside the frame.")
                    shape == Silhouette.PASSPORT -> T("Abre el pasaporte en la página de la foto y encaja las líneas con <<< en la franja de abajo.",
                        "Open the passport on the photo page and fit the lines with <<< into the bottom band.")
                    shape == Silhouette.VISA -> T("Abre el pasaporte en la página del visado y encaja sus líneas con <<< en la franja de abajo.",
                        "Open the passport on the visa page and fit its <<< lines into the bottom band.")
                    else -> T("Pon la cara de la tarjeta que tiene las líneas con <<< dentro del marco.",
                        "Place the side of the card with the <<< lines inside the frame.")
                }, color = if (found != null) Brand.green else Color.White, textAlign = TextAlign.Center, fontWeight = if (found != null) FontWeight.Bold else null)
                if (hint && found == null && !back) Text(T("¿No tiene líneas <<<? Toma la foto y escribe los datos a mano.",
                    "No <<< lines? Take the photo and type the details by hand."), color = Color.White.copy(alpha = 0.8f),
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                OutlinedButton(onClick = { state.capture = true }, enabled = found == null) {
                    Icon(Icons.Filled.PhotoCamera, null, tint = Color.White); Spacer(Modifier.width(6.dp))
                    Text(if (back) T("Tomar la foto de la parte trasera", "Take the photo of the back") else T("Tomar la foto sin MRZ", "Take the photo without MRZ"), color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun chipColors() = FilterChipDefaults.filterChipColors(containerColor = Color.Black.copy(alpha = 0.4f), labelColor = Color.White,
    iconColor = Color.White, selectedContainerColor = Color.White, selectedLabelColor = Color.Black, selectedLeadingIconColor = Color.Black)

/** Estado que comparten la cámara (hilo aparte) y la pantalla. */
private class ScanState {
    @Volatile var done = false
    @Volatile var capture = false
    @Volatile var previous: MrzData? = null
    @Volatile var lastText = ""
    @Volatile var shape = Silhouette.PASSPORT
    @Volatile var viewW = 0f
    @Volatile var viewH = 0f
    var result by mutableStateOf<ScanResult?>(null)
}

private fun rotate(b: Bitmap, degrees: Int): Bitmap =
    if (degrees == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)

/** Recorta la foto a la silueta (la vista muestra la imagen ampliada para llenar la pantalla). */
private fun crop(b: Bitmap, s: ScanState): Bitmap {
    val vw = s.viewW; val vh = s.viewH
    if (vw <= 0 || vh <= 0) return b
    val scale = maxOf(vw / b.width, vh / b.height)
    val dx = (b.width * scale - vw) / 2f; val dy = (b.height * scale - vh) / 2f
    val g = guide(vw, vh, s.shape)
    val pad = g.width * 0.03f
    val l = ((g.left - pad + dx) / scale).toInt().coerceIn(0, b.width - 1)
    val t = ((g.top - pad + dy) / scale).toInt().coerceIn(0, b.height - 1)
    val r = ((g.right + pad + dx) / scale).toInt().coerceIn(l + 1, b.width)
    val btm = ((g.bottom + pad + dy) / scale).toInt().coerceIn(t + 1, b.height)
    return Bitmap.createBitmap(b, l, t, r - l, btm - t)
}

/** Fondo oscurecido con el hueco del documento, la foto, la zona MRZ y las esquinas. */
@Composable
private fun Overlay(shape: Silhouette, ok: Boolean, back: Boolean) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = with(density) { maxWidth.toPx() }; val h = with(density) { maxHeight.toPx() }
        val g = guide(w, h, shape)
        val accent = if (ok) Brand.green else Color.White
        Canvas(Modifier.fillMaxSize()) {
            val hole = Path().apply {
                fillType = PathFillType.EvenOdd
                addRect(Rect(Offset.Zero, size))
                addRoundRect(androidx.compose.ui.geometry.RoundRect(g, CornerRadius(24f)))
            }
            drawPath(hole, Color.Black.copy(alpha = 0.55f))
            val dash = PathEffect.dashPathEffect(floatArrayOf(18f, 12f))
            val line = Stroke(width = 3f, pathEffect = dash)
            // Foto del titular (en la parte trasera no hay).
            if (!back) {
            val photo = if (shape != Silhouette.CARD)
                Rect(Offset(g.left + g.width * 0.04f, g.top + g.height * 0.2f), Size(g.width * 0.27f, g.height * 0.5f))
            else Rect(Offset(g.left + g.width * 0.05f, g.top + g.height * 0.2f), Size(g.width * 0.28f, g.height * 0.55f))
            drawRoundRect(accent.copy(alpha = 0.8f), photo.topLeft, photo.size, CornerRadius(10f), style = line)
            drawCircle(accent.copy(alpha = 0.6f), photo.width * 0.22f, Offset(photo.center.x, photo.top + photo.height * 0.38f), style = Stroke(3f))
            drawArc(accent.copy(alpha = 0.6f), 180f, 180f, false, Offset(photo.left + photo.width * 0.15f, photo.top + photo.height * 0.62f),
                Size(photo.width * 0.7f, photo.height * 0.6f), style = Stroke(3f))
            }
            // Zona MRZ: 2 líneas en el pasaporte, 3 en la tarjeta.
            val rows = if (shape != Silhouette.CARD) 2 else 3
            val mrzTop = g.top + g.height * (if (shape != Silhouette.CARD) 0.76f else 0.66f)
            val mrzH = g.bottom - g.height * 0.05f - mrzTop
            drawRoundRect(accent.copy(alpha = 0.15f), Offset(g.left + g.width * 0.03f, mrzTop), Size(g.width * 0.94f, mrzH), CornerRadius(8f))
            repeat(rows) { i ->
                val y = mrzTop + mrzH * (i + 0.5f) / rows
                drawLine(accent.copy(alpha = 0.7f), Offset(g.left + g.width * 0.06f, y), Offset(g.right - g.width * 0.06f, y), 3f, pathEffect = dash)
            }
            // Esquinas.
            val c = 48f; val sw = if (ok) 9f else 6f
            listOf(g.topLeft to Offset(1f, 1f), Offset(g.right, g.top) to Offset(-1f, 1f),
                Offset(g.left, g.bottom) to Offset(1f, -1f), g.bottomRight to Offset(-1f, -1f)).forEach { (p, d) ->
                drawLine(accent, p, Offset(p.x + c * d.x, p.y), sw); drawLine(accent, p, Offset(p.x, p.y + c * d.y), sw)
            }
        }
        val dp = with(density) { Offset(g.left.toDp().value, g.top.toDp().value) }
        Text(when {
                back -> T("PARTE TRASERA", "BACK")
                shape == Silhouette.PASSPORT -> T("PÁGINA DE DATOS", "DATA PAGE")
                shape == Silhouette.VISA -> T("VISADO", "VISA")
                else -> T("CÉDULA (lado con <<<)", "ID CARD (side with <<<)")
            },
            color = accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
            modifier = Modifier.offset(dp.x.dp + 14.dp, dp.y.dp + 10.dp))
    }
}

/** Registra el tamaño de la vista para recortar la foto igual que la silueta. */
@Composable
private fun TrackSize(state: ScanState) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        state.viewW = with(density) { maxWidth.toPx() }; state.viewH = with(density) { maxHeight.toPx() }
    }
}

// ---------- Chip NFC ----------

/** Paso 2: leer el chip con los datos de la MRZ. Si no hay NFC o el documento no tiene chip, se sigue sin él. */
@Composable
fun ChipReadDialog(mrz: MrzData, onRescan: () -> Unit, onDone: (ChipReader.Result?) -> Unit) {
    val ctx = LocalContext.current
    val activity = ctx.findActivity()
    var nfc by remember { mutableStateOf(NfcShare.state(ctx)) }
    var step by remember { mutableStateOf<ChipReader.Step?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<ChipReader.Result?>(null) }
    LaunchedEffect(Unit) { while (true) { delay(1000); nfc = NfcShare.state(ctx) } }
    LaunchedEffect(result) { result?.let { delay(600); onDone(it) } }
    ReaderMode(activity, nfc == NfcShare.State.READY && result == null) { tag ->
        error = null
        try {
            val r = ChipReader.read(tag, mrz) { s -> ContextCompat.getMainExecutor(ctx).execute { step = s } }
            ContextCompat.getMainExecutor(ctx).execute { result = r }
        } catch (e: Exception) {
            val m = (e as? ChipReader.Failure)?.message ?: T("No se pudo leer el chip.", "Couldn't read the chip.")
            ContextCompat.getMainExecutor(ctx).execute { step = null; error = m }
        }
    }
    AlertDialog(onDismissRequest = {},
        icon = { Icon(if (result != null) Icons.Filled.Verified else Icons.Filled.Nfc, null, Modifier.size(40.dp), tint = if (result != null) Brand.green else MaterialTheme.colorScheme.primary) },
        title = { Text(T("Leer el chip", "Read the chip")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${mrz.kind.title} · ${mrz.documentNumber}", fontWeight = FontWeight.Bold)
                when (nfc) {
                    NfcShare.State.NONE -> Text(T("Este teléfono no tiene NFC. Se guardan los datos leídos con la cámara.",
                        "This phone has no NFC. The details read by the camera are saved."))
                    NfcShare.State.OFF -> Text(T("El NFC está apagado. Actívalo para leer el chip, o sigue sin él.",
                        "NFC is off. Turn it on to read the chip, or continue without it."))
                    NfcShare.State.READY -> {
                        Text(T("Acerca el documento a la parte trasera del teléfono y no lo muevas.",
                            "Hold the document against the back of the phone and don't move it."), style = MaterialTheme.typography.titleSmall)
                        Text(if (mrz.kind == DocKind.PASSPORT) T("En el pasaporte, el chip suele estar en la tapa trasera o en la página de la foto.",
                            "In passports the chip is usually in the back cover or the photo page.")
                            else T("En las tarjetas, el chip está dentro de la tarjeta; apóyala completa.", "In cards the chip is inside; lay the whole card flat."),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        step?.let { s ->
                            Text(when (s) {
                                ChipReader.Step.CONNECTING -> T("Conectando con el chip…", "Connecting to the chip…")
                                ChipReader.Step.AUTHENTICATING -> T("Abriendo el chip con los datos de la MRZ…", "Opening the chip with the MRZ data…")
                                ChipReader.Step.READING_DATA -> T("Leyendo los datos…", "Reading the data…")
                                ChipReader.Step.READING_PHOTO -> T("Leyendo la foto (unos segundos)…", "Reading the photo (a few seconds)…")
                                ChipReader.Step.DONE -> T("¡Listo!", "Done!")
                            })
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        error?.let { Text(it, color = Validity.EXPIRED.color) }
                    }
                }
            }
        },
        confirmButton = {
            if (nfc == NfcShare.State.OFF) TextButton(onClick = { AppLock.pickerOpen(); ctx.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) }) { Text(T("Activar NFC", "Turn on NFC")) }
            else TextButton(onClick = { onDone(null) }, enabled = step == null || error != null) {
                Text(if (nfc == NfcShare.State.NONE) T("Continuar", "Continue") else T("Seguir sin chip", "Continue without chip"))
            }
        },
        dismissButton = {
            Row {
                if (nfc == NfcShare.State.OFF) TextButton(onClick = { onDone(null) }) { Text(T("Sin chip", "No chip")) }
                if (error != null) TextButton(onClick = onRescan) { Text(T("Escanear otra vez", "Scan again")) }
            }
        })
}

/** Activa el modo lector de NFC mientras esta pantalla está abierta. `onTag` corre en un hilo aparte. */
@Composable
fun ReaderMode(activity: Activity?, enabled: Boolean, onTag: (Tag) -> Unit) {
    val current by rememberUpdatedState(onTag)
    DisposableEffect(activity, enabled) {
        val adapter = activity?.let { NfcAdapter.getDefaultAdapter(it) }
        if (enabled && adapter != null) {
            adapter.enableReaderMode(activity, { current(it) },
                NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
                Bundle().apply { putInt(NfcAdapter.EXTRA_READER_PRESENCE_CHECK_DELAY, 1000) })
        }
        onDispose { if (adapter != null) runCatching { adapter.disableReaderMode(activity) } }
    }
}
