package az.cloak

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val model = ViewModelProvider(this)[CloakModel::class.java]
        setContent {
            val dark = darkColorScheme(
                background = Color(0xff151a1b), surface = Color(0xff28302e),
                primary = Color(0xffb7f34c), onPrimary = Color(0xff151a1b),
                onBackground = Color(0xfff5f7f5), onSurface = Color(0xfff5f7f5)
            )
            MaterialTheme(colorScheme = if (model.lightTheme) lightColorScheme() else dark) {
                val picker = rememberLauncherForActivityResult(
                    ActivityResultContracts.PickVisualMedia()
                ) { uri -> uri?.let(model::load) }
                var page by remember { mutableIntStateOf(0) }
                var originalFraction by remember(model.output) { mutableFloatStateOf(0.5f) }
                val labels = listOf("Home", "History", "Settings", "Verify", "Consent")
                val pixelPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
                    it?.let(model::selectPixelImage)
                }
                val consentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
                    it?.let(model::selectConsent)
                }
                val consentVerifyPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
                    it?.let(model::verifyConsent)
                }
                val pickOriginal = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
                    it?.let { uri -> model.setVerificationImage(uri, true) }
                }
                val pickCandidate = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
                    it?.let { uri -> model.setVerificationImage(uri, false) }
                }
                val sourceDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
                    it?.let(model::load)
                }
                Scaffold(bottomBar = {
                    NavigationBar {
                        labels.forEachIndexed { i, label ->
                            NavigationBarItem(selected = page == i || (page in 5..6 && i == 4), onClick = { page = i },
                                icon = { Text(label.take(1)) }, label = { Text(label) })
                        }
                    }
                }) { padding ->
                    Column(Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("AZ Cloak", style = MaterialTheme.typography.headlineMedium)
                        when (page) {
                            0 -> {
                                Text("Experimental offline image processing. AI protection is unverified.")
                                Button(enabled = !model.busy, onClick = {
                                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                }) { Text("Select image") }
                                OutlinedButton(enabled = !model.busy, onClick = {
                                    sourceDocument.launch(arrayOf("image/*"))
                                }) { Text("Open original file") }
                                val original = model.original
                                val candidate = model.output
                                if (original != null) {
                                    val previewSize = Modifier.fillMaxWidth().heightIn(max = 280.dp)
                                    Box {
                                        Image((candidate ?: original).asImageBitmap(),
                                            if (candidate == null) "Original" else "Cloaked result", previewSize)
                                        if (candidate != null) {
                                            Image(original.asImageBitmap(), "Original comparison overlay",
                                                previewSize.drawWithContent {
                                                    clipRect(right = size.width * originalFraction) {
                                                        this@drawWithContent.drawContent()
                                                    }
                                                })
                                        }
                                    }
                                }
                                var chooseMode by remember { mutableStateOf(false) }
                                val modes = listOf("Light", "Balanced", "Strong", "Maximum", "Auto")
                                Box {
                                    OutlinedButton(enabled = !model.busy, onClick = { chooseMode = true }) {
                                        Text("Mode · " + modes[model.mode])
                                    }
                                    DropdownMenu(expanded = chooseMode, onDismissRequest = { chooseMode = false }) {
                                        modes.forEachIndexed { i, mode ->
                                            DropdownMenuItem(text = { Text(mode) }, onClick = {
                                                model.mode = i
                                                chooseMode = false
                                            })
                                        }
                                    }
                                }
                                Button(enabled = !model.busy && model.original != null, onClick = model::cloak) {
                                    Text("Cloak image")
                                }
                                if (model.processing) {
                                    LinearProgressIndicator(progress = { model.progress })
                                    Text("${model.stage} · ${if (model.mode in 2..3) "2 SqueezeNet models" else "SqueezeNet 1.1"} · ${model.elapsed} s")
                                    OutlinedButton(onClick = model::cancel) { Text("Cancel") }
                                }
                                if (model.output != null) {
                                    Text("Result ← Compare → Original")
                                    Slider(value = originalFraction, onValueChange = { originalFraction = it })
                                    Button(enabled = !model.busy, onClick = { model.save(false) }) { Text("Save PNG") }
                                    OutlinedButton(enabled = !model.busy, onClick = { model.save(true) }) {
                                        Text("Save lossless WebP")
                                    }
                                }
                                model.saved?.let { uri ->
                                    OutlinedButton(onClick = {
                                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                            type = contentResolver.getType(uri) ?: "image/*"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }, null))
                                    }) { Text("Share saved image") }
                                }
                            }
                            1 -> Text(model.history.ifBlank { "No saved exports" })
                            2 -> {
                                Text("Bundled models", style = MaterialTheme.typography.titleMedium)
                                Text("SqueezeNet 1.1-7 and 1.0-12 · ImageNet classification · Apache-2.0 · around 4.95 MB each · CPU/offline")
                                Text("Strong and Maximum use both models. The verifier measures these same checkpoints. CLIP research results are available in the project benchmarks.")
                                OutlinedButton(onClick = { model.lightTheme = !model.lightTheme }) {
                                    Text(if (model.lightTheme) "Use dark theme" else "Use light theme")
                                }
                                OutlinedButton(onClick = model::clearHistory) { Text("Clear history") }
                            }
                            3 -> {
                                Text("Verify Protection", style = MaterialTheme.typography.titleLarge)
                                OutlinedButton(enabled = !model.busy, onClick = {
                                    pickOriginal.launch(arrayOf("image/*"))
                                }) { Text("Select original") }
                                Text(model.verificationOriginalSize)
                                OutlinedButton(enabled = !model.busy, onClick = {
                                    pickCandidate.launch(arrayOf("image/*"))
                                }) { Text("Select processed image") }
                                Text(model.verificationCandidateSize)
                                Button(enabled = !model.busy, onClick = model::verifyPair) { Text("Verify locally") }
                                Text(model.verificationReport)
                                model.verificationDifference?.let { heatmap ->
                                    Image(heatmap.asImageBitmap(), "Amplified RGB difference map",
                                        Modifier.fillMaxWidth().heightIn(max = 280.dp))
                                    Text("Sampled maximum RGB difference · amplified ×32")
                                }
                            }
                            4 -> {
                                Text("AZ AI Consent", style = MaterialTheme.typography.titleLarge)
                                var mask by remember { mutableIntStateOf(31) }
                                var universal by remember { mutableStateOf(true) }
                                var method by remember { mutableIntStateOf(2) }
                                var pixelVisibility by remember { mutableIntStateOf(1) }
                                var combined by remember { mutableStateOf(false) }
                                Text(if (combined) "Combined Protection · uses the Home cloak mode" else "Consent Shield Only")
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Switch(checked = combined, enabled = !model.busy, onCheckedChange = { combined = it })
                                    Spacer(Modifier.width(8.dp))
                                    Text("Also apply AI Cloak")
                                }
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Checkbox(checked = universal || method >= 3, enabled = !model.busy && method < 3,
                                        onCheckedChange = { universal = it })
                                    Text("Prohibit all AI image editing")
                                }
                                if (universal) Text("Covers the entire image and includes AI training restrictions.")
                                ConsentRecord.restrictions.forEachIndexed { index, restriction ->
                                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        Checkbox(checked = universal || method >= 3 || mask and (1 shl index) != 0, enabled = !model.busy && !universal && method < 3,
                                            onCheckedChange = { mask = mask xor (1 shl index) })
                                        Text("Prohibit $restriction")
                                    }
                                }
                                listOf("Signed metadata only", "Unsigned watermark only", "Signed metadata and watermark",
                                    "Pixel Consent only", "Pixel Consent + signed metadata and watermark")
                                    .forEachIndexed { index, label ->
                                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                            RadioButton(selected = method == index, enabled = !model.busy,
                                                onClick = { method = index })
                                            Text(label)
                                        }
                                    }
                                if (method >= 3) {
                                    Text("Pixel Consent always uses the universal no-edit notice. Higher readability can make it more visible.")
                                    listOf("Minimal visibility", "Balanced visibility", "Maximum readability")
                                        .forEachIndexed { index, label ->
                                            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                                RadioButton(selected = pixelVisibility == index, enabled = !model.busy,
                                                    onClick = { pixelVisibility = index })
                                                Text(label)
                                            }
                                        }
                                }
                                OutlinedButton(enabled = !model.busy, onClick = {
                                    consentPicker.launch(arrayOf("image/png", "image/jpeg", "image/webp"))
                                }) { Text("Select image file") }
                                Text(model.consentSourceLabel)
                                Button(enabled = !model.busy && model.consentSource != null,
                                    onClick = { model.exportConsent(63, 5, true, 2) }) {
                                    Text("Maximum Protection")
                                }
                                Text("Uses all available layers that pass image quality checks.")
                                Button(enabled = !model.busy && model.consentSource != null && (method >= 3 || universal || mask > 0),
                                    onClick = { model.exportConsent(if (universal || method >= 3) 63 else mask, method, combined, pixelVisibility) }) {
                                    Text("Embed, verify and save")
                                }
                                if (model.consentActive) OutlinedButton(onClick = model::cancel) { Text("Cancel") }
                                model.consentSaved?.let { uri ->
                                    OutlinedButton(enabled = !model.busy, onClick = {
                                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                            type = contentResolver.getType(uri) ?: "image/*"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }, null))
                                    }) { Text("Share verified export") }
                                }
                                HorizontalDivider()
                                OutlinedButton(onClick = { page = 5 }) { Text("AI Consent Verification") }
                                OutlinedButton(onClick = { page = 6 }) { Text("Pixel Inspector") }
                                Text(model.consentReport)
                            }
                            5 -> {
                                Text("AI Consent Verification", style = MaterialTheme.typography.titleLarge)
                                OutlinedButton(onClick = { page = 4 }) { Text("Back to AZ AI Consent") }
                                OutlinedButton(enabled = !model.busy, onClick = {
                                    consentVerifyPicker.launch(arrayOf("image/png", "image/jpeg", "image/webp"))
                                }) { Text("Open image for local verification") }
                                Text(model.consentReport)
                                Text("Independent file and pixel detectors are available. External AI detection and compliance have not been tested.")
                            }
                            6 -> {
                                Text("Pixel Inspector", style = MaterialTheme.typography.titleLarge)
                                OutlinedButton(onClick = { page = 4 }) { Text("Back to AZ AI Consent") }
                                OutlinedButton(enabled = !model.busy, onClick = {
                                    pixelPicker.launch(arrayOf("image/*"))
                                }) { Text("Open photo") }
                                OutlinedButton(enabled = !model.busy && model.consentSource != null,
                                    onClick = { model.consentSource?.let(model::selectPixelImage) }) {
                                    Text("Inspect selected original")
                                }
                                OutlinedButton(enabled = !model.busy && model.consentSaved != null,
                                    onClick = { model.consentSaved?.let(model::selectPixelImage) }) {
                                    Text("Inspect saved export")
                                }
                                if (model.pixelSource != null) {
                                    listOf("Full image", "Actual pixel crop", "Contrast-enhanced crop").forEachIndexed { i, title ->
                                        OutlinedButton(enabled = !model.busy && model.pixelView != i,
                                            onClick = { model.loadPixelView(i) }) { Text(title) }
                                    }
                                }
                                model.pixelBitmap?.let { image ->
                                    if (model.pixelView == 0) {
                                        Image(image.asImageBitmap(), "Full image", Modifier.fillMaxWidth().heightIn(max = 340.dp))
                                    } else {
                                        var zoom by remember { mutableFloatStateOf(1f) }
                                        Text("Display zoom · ${zoom.toInt()}×")
                                        Slider(value = zoom, onValueChange = { zoom = it }, valueRange = 1f..4f, steps = 2)
                                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                                            Image(BitmapPainter(image.asImageBitmap(), filterQuality = FilterQuality.None),
                                                "Actual image pixel crop",
                                                Modifier.width((image.width * zoom).dp).height((image.height * zoom).dp))
                                        }
                                    }
                                    OutlinedButton(enabled = !model.busy, onClick = model::readPixelText) {
                                        Text("Run offline OCR on this view")
                                    }
                                    Text(model.pixelText)
                                }
                                Text("Display zoom does not change the OCR input. Contrast adjustment changes brightness only.")
                                if (model.consentReport.isNotBlank()) Text(model.consentReport)
                            }
                        }
                        if (model.status.isNotBlank()) Text(model.status)
                    }
                }
            }
        }
    }
}

class CloakModel(private val app: Application) : AndroidViewModel(app) {
    private val preferences = app.getSharedPreferences("exports", 0)
    var history by mutableStateOf(preferences.getString("history", "") ?: "")
        private set
    var original by mutableStateOf<Bitmap?>(null)
        private set
    var output by mutableStateOf<Bitmap?>(null)
        private set
    var saved by mutableStateOf<Uri?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var processing by mutableStateOf(false)
        private set
    var progress by mutableFloatStateOf(0f)
        private set
    var elapsed by mutableLongStateOf(0)
        private set
    var status by mutableStateOf("")
        private set
    var mode by mutableIntStateOf(1)
    var lightTheme by mutableStateOf(false)
    var stage by mutableStateOf("")
        private set
    private var verificationOriginal: Bitmap? = null
    private var verificationCandidate: Bitmap? = null
    private var verificationOriginalName by mutableStateOf("")
    private var verificationCandidateName by mutableStateOf("")
    val verificationOriginalSize get() = verificationOriginalName
    val verificationCandidateSize get() = verificationCandidateName
    var verificationDifference by mutableStateOf<Bitmap?>(null)
        private set
    var verificationReport by mutableStateOf("Independent AI protection testing is unavailable in this view.")
        private set
    private val cancelled = AtomicBoolean()
    private val power = app.getSystemService(PowerManager::class.java)

    private suspend fun decode(uri: Uri) = withContext(Dispatchers.IO) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.contentResolver, uri)) { decoder, info, _ ->
            require(info.size.width.toLong() * info.size.height <= 13_000_000) {
                "Full-resolution image exceeds 13 megapixels. Choose a smaller source image."
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
    }

    fun setVerificationImage(uri: Uri, isOriginal: Boolean) = run("Opening verification image…") {
        val image = decode(uri)
        val dimensions = "${image.width} × ${image.height}"
        if (isOriginal) {
            verificationOriginal = image
            verificationOriginalName = dimensions
        } else {
            verificationCandidate = image
            verificationCandidateName = dimensions
        }
        verificationReport = ""
        verificationDifference = null
        status = ""
    }

    fun verifyPair() = run("Verifying image pair locally…") {
        val a = verificationOriginal ?: original ?: error("Select an original image.")
        val b = verificationCandidate ?: output ?: error("Select a processed image.")
        verificationOriginalName = "${a.width} × ${a.height}"
        verificationCandidateName = "${b.width} × ${b.height}"
        verificationDifference = null
        verificationReport = if (a.width != b.width || a.height != b.height) {
            "Visual verification failed: dimensions differ. AI comparison skipped."
        } else withContext(Dispatchers.Default) {
            val fields = Engine.verify(pixels(a), pixels(b), a.width, a.height)
            val quality = if (fields[8] == 1.0) "Visual quality verified" else "Visual quality failed"
            val pixelStatus = if (fields[3] > 0) "Pixel changes detected" else "RGB pixels match"
            val modelStatus = if (fields[9] != fields[10]) "SqueezeNet class changed"
                              else "SqueezeNet class unchanged"
            String.format(Locale.ROOT,
                "%s · %s\nSSIM %.5f · PSNR %.2f dB\nMean/max RGB difference %.3f / %.0f" +
                    "\nChroma difference %.3f · edges %.3f → %.3f · alpha %s" +
                    "\n%s · class %.0f → %.0f · score RMS %.4f · margin change %+.4f" +
                    "\nSqueezeNet 1.0-12 class %.0f → %.0f · score RMS %.4f · margin change %+.4f" +
                    "\nThese checkpoints may be used in optimization. Independent protection was not tested here. Engine %s.",
                quality, pixelStatus, fields[0], fields[1], fields[2], fields[3], fields[4],
                fields[5], fields[6], if (fields[7] == 1.0) "preserved" else "changed",
                modelStatus, fields[9], fields[10], fields[11], fields[12], fields[13], fields[14], fields[15], fields[16], Engine.version())
        }
        if (a.width == b.width && a.height == b.height) {
            verificationDifference = withContext(Dispatchers.Default) { differencePreview(a, b) }
        }
        status = ""
    }

    private fun differencePreview(a: Bitmap, b: Bitmap): Bitmap {
        val scale = minOf(1.0, 640.0 / maxOf(a.width, a.height))
        val width = maxOf(1, (a.width * scale).toInt())
        val height = maxOf(1, (a.height * scale).toInt())
        val heat = IntArray(width * height)
        val rowA = IntArray(a.width)
        val rowB = IntArray(a.width)
        for (y in 0 until height) {
            val sourceY = y * a.height / height
            a.getPixels(rowA, 0, a.width, 0, sourceY, a.width, 1)
            b.getPixels(rowB, 0, b.width, 0, sourceY, b.width, 1)
            for (x in 0 until width) {
                val sourceX = x * a.width / width
                val p = rowA[sourceX]
                val q = rowB[sourceX]
                val red = kotlin.math.abs((p shr 16 and 255) - (q shr 16 and 255))
                val green = kotlin.math.abs((p shr 8 and 255) - (q shr 8 and 255))
                val blue = kotlin.math.abs((p and 255) - (q and 255))
                val level = (maxOf(red, green, blue) * 32).coerceAtMost(255)
                heat[y * width + x] = android.graphics.Color.rgb(level, level, level)
            }
        }
        return Bitmap.createBitmap(heat, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun pixels(image: Bitmap): IntArray = IntArray(image.width * image.height).also {
        image.getPixels(it, 0, image.width, 0, 0, image.width, image.height)
    }

    fun load(uri: Uri) = run("Opening full-resolution image…") {
        val image = decode(uri)
        original = image
        output = null
        saved = null
        status = "${image.width} × ${image.height}"
    }

    fun cloak() {
        val image = original ?: return
        val requested = mode
        run("Optimizing experimental image features…") {
            processing = true
            stage = "Preparing image and model"
            cancelled.set(false)
            progress = 0f
            elapsed = 0
            output = null
            saved = null
            val start = SystemClock.elapsedRealtime()
            val timer = viewModelScope.launch {
                while (processing) {
                    elapsed = (SystemClock.elapsedRealtime() - start) / 1000
                    delay(250)
                }
            }
            try {
                val (bitmap, metrics) = withContext(Dispatchers.Default) {
                    val pixels = pixels(image)
                    val actual = if (requested == 4 && (power?.isPowerSaveMode == true ||
                            Runtime.getRuntime().maxMemory() < 256L * 1024 * 1024)) 0 else requested
                    var lastIteration = -1
                    val result = Engine.process(pixels, image.width, image.height, actual) { iteration, limit ->
                        while (!cancelled.get() && (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE) {
                            Thread.sleep(250)
                        }
                        if (lastIteration != iteration) {
                            lastIteration = iteration
                            viewModelScope.launch {
                                progress = iteration.toFloat() / limit
                                stage = if (iteration == 0) "Evaluating source" else "Iteration $iteration / $limit"
                            }
                        }
                        !cancelled.get()
                    }
                    val candidate = if (result[2] > 0) Bitmap.createBitmap(
                        pixels, image.width, image.height, Bitmap.Config.ARGB_8888
                    ) else null
                    candidate to result
                }
                output = bitmap
                status = when {
                    bitmap == null && metrics[3] != 0.0 -> "Cancelled before a candidate passed verification."
                    bitmap == null -> "No candidate improved the model objective within the visual limits."
                    else -> String.format(Locale.ROOT, "%sSSIM %.5f · PSNR %.2f dB",
                        if (metrics[3] != 0.0) "Cancelled · best candidate retained · " else "",
                        metrics[0], metrics[1])
                }
            } finally {
                processing = false
                timer.cancel()
            }
        }
    }

    fun cancel() { cancelled.set(true) }

    fun save(webp: Boolean) {
        val image = output ?: return
        val extension = if (webp) "webp" else "png"
        val format = if (webp) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.PNG
        run("Saving lossless $extension…") {
            val name = "AZ-Cloak-${System.currentTimeMillis()}.$extension"
            saved = withContext(Dispatchers.IO) {
                val resolver = app.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/$extension")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
                try {
                    checkNotNull(resolver.openOutputStream(uri)).use {
                        check(image.compress(format, 100, it))
                    }
                    verifyExport(uri, image)
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    check(resolver.update(uri, values, null, null) == 1)
                    uri
                } catch (error: Throwable) {
                    resolver.delete(uri, null, null)
                    throw error
                }
            }
            history = (listOf(name) + history.lineSequence().filter { it.isNotBlank() }.take(49)).joinToString("\n")
            preferences.edit().putString("history", history).apply()
            status = "Verified export saved to gallery"
        }
    }

    private fun verifyExport(uri: Uri, expected: Bitmap) {
        val actual = ImageDecoder.decodeBitmap(
            ImageDecoder.createSource(app.contentResolver, uri)
        ) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        try {
            check(actual.width == expected.width && actual.height == expected.height) {
                "Export verification failed: dimensions changed."
            }
            val expectedRow = IntArray(expected.width)
            val actualRow = IntArray(actual.width)
            for (row in 0 until actual.height) {
                expected.getPixels(expectedRow, 0, expected.width, 0, row, expected.width, 1)
                actual.getPixels(actualRow, 0, actual.width, 0, row, actual.width, 1)
                check(expectedRow.contentEquals(actualRow)) {
                    "Export verification failed: decoded pixels changed."
                }
            }
        } finally {
            actual.recycle()
        }
    }

    var consentSource by mutableStateOf<Uri?>(null)
        private set
    var consentSourceLabel by mutableStateOf("No image selected")
        private set
    var consentSaved by mutableStateOf<Uri?>(null)
        private set
    var consentReport by mutableStateOf("")
        private set
    var consentActive by mutableStateOf(false)
        private set

    fun selectConsent(uri: Uri) {
        if (busy) return
        consentSource = uri
        consentSourceLabel = "Image selected"
        consentSaved = null
        consentReport = ""
        status = ""
    }

    fun verifyConsent(uri: Uri) = run("Reading consent restrictions…") {
        consentReport = withContext(Dispatchers.IO) { ConsentImages.verify(app, uri) }
        status = ""
    }

    fun exportConsent(mask: Int, method: Int, combined: Boolean, visibility: Int) {
        val source = consentSource ?: return
        val requested = if (method == 5) 3 else if (combined) mode else null
        run("Embedding and checking restrictions…") {
            consentReport = ""
            consentSaved = null
            consentActive = true
            cancelled.set(false)
            try {
                val exported = withContext(Dispatchers.IO) {
                    var last = -2
                    ConsentImages.export(app, source, mask, method, requested, visibility) { iteration, limit ->
                        if (iteration >= 0 && iteration != last) {
                            last = iteration
                            viewModelScope.launch { status = "Cloaking · iteration $iteration / $limit" }
                        }
                        if (requested != null) {
                            while (!cancelled.get() && (power?.currentThermalStatus ?: 0) >=
                                PowerManager.THERMAL_STATUS_SEVERE) Thread.sleep(250)
                        }
                        !cancelled.get()
                    }
                }
                consentSaved = exported.uri
                consentReport = exported.report
                history = (listOf(exported.name) + history.lineSequence().filter { it.isNotBlank() }.take(49)).joinToString("\n")
                preferences.edit().putString("history", history).apply()
                status = ""
            } finally { consentActive = false }
        }
    }

    var pixelSource by mutableStateOf<Uri?>(null)
        private set
    var pixelView by mutableIntStateOf(0)
        private set
    var pixelBitmap by mutableStateOf<Bitmap?>(null)
        private set
    var pixelText by mutableStateOf("")
        private set

    fun selectPixelImage(uri: Uri) {
        if (busy) return
        pixelSource = uri
        loadPixelView(0)
    }

    fun loadPixelView(view: Int) {
        val uri = pixelSource ?: return
        run("Reading image pixels…") {
            pixelBitmap = null
            pixelText = ""
            val image = withContext(Dispatchers.IO) { ConsentImages.inspectPixels(app, uri, view) }
            pixelView = view
            pixelBitmap = image
            status = ""
        }
    }

    fun readPixelText() {
        val image = pixelBitmap ?: return
        val selectedView = pixelView
        run("Running offline Tesseract…") {
            val text = withContext(Dispatchers.Default) { PixelOcr.recognize(app, image, selectedView == 0) }
            pixelText = if (text.isBlank()) "OCR found no text in this view." else "OCR transcript\n$text"
            status = ""
        }
    }

    fun clearHistory() {
        history = ""
        preferences.edit().remove("history").apply()
    }

    private fun run(message: String, work: suspend () -> Unit) {
        if (busy) return
        busy = true
        status = message
        viewModelScope.launch {
            try {
                work()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                status = error.message ?: "Image processing failed"
            } catch (_: OutOfMemoryError) {
                status = "Insufficient memory. Select a smaller image."
            } finally {
                busy = false
            }
        }
    }

    override fun onCleared() {
        cancel()
        super.onCleared()
    }
}
