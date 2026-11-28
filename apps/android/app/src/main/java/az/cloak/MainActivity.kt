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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
                val labels = listOf("Home", "History", "Settings")
                Scaffold(bottomBar = {
                    NavigationBar {
                        labels.forEachIndexed { i, label ->
                            NavigationBarItem(selected = page == i, onClick = { page = i },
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
                                    Text("Elapsed · ${model.elapsed} s")
                                    OutlinedButton(onClick = model::cancel) { Text("Cancel") }
                                }
                                if (model.output != null) {
                                    Text("Result ← Compare → Original")
                                    Slider(value = originalFraction, onValueChange = { originalFraction = it })
                                    Button(enabled = !model.busy, onClick = model::save) { Text("Save PNG") }
                                }
                                model.saved?.let { uri ->
                                    OutlinedButton(onClick = {
                                        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                                            type = "image/png"
                                            putExtra(Intent.EXTRA_STREAM, uri)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }, null))
                                    }) { Text("Share saved image") }
                                }
                            }
                            1 -> Text(model.history.ifBlank { "No saved exports" })
                            2 -> {
                                OutlinedButton(onClick = { model.lightTheme = !model.lightTheme }) {
                                    Text(if (model.lightTheme) "Use dark theme" else "Use light theme")
                                }
                                OutlinedButton(onClick = model::clearHistory) { Text("Clear history") }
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
    private val cancelled = AtomicBoolean()
    private val power = app.getSystemService(PowerManager::class.java)

    fun load(uri: Uri) = run("Opening image…") {
        val image = withContext(Dispatchers.IO) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.contentResolver, uri)) { decoder, info, _ ->
                require(info.size.width.toLong() * info.size.height <= 12_000_000) {
                    "Images up to 12 megapixels are supported on Android"
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            }
        }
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
                    val pixels = IntArray(image.width * image.height)
                    image.getPixels(pixels, 0, image.width, 0, 0, image.width, image.height)
                    val actual = if (requested == 4 && (power?.isPowerSaveMode == true ||
                            Runtime.getRuntime().maxMemory() < 256L * 1024 * 1024)) 0 else requested
                    var lastIteration = -1
                    val result = Engine.process(pixels, image.width, image.height, actual) { iteration, limit ->
                        while (!cancelled.get() && (power?.currentThermalStatus ?: 0) >= PowerManager.THERMAL_STATUS_SEVERE) {
                            Thread.sleep(250)
                        }
                        if (lastIteration != iteration) {
                            lastIteration = iteration
                            viewModelScope.launch { progress = iteration.toFloat() / limit }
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
                    bitmap == null -> "No candidate passed verification."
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

    fun save() {
        val image = output ?: return
        run("Saving lossless PNG…") {
            val name = "AZ-Cloak-${System.currentTimeMillis()}.png"
            saved = withContext(Dispatchers.IO) {
                val resolver = app.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
                try {
                    checkNotNull(resolver.openOutputStream(uri)).use {
                        check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                    verifyPng(uri, image)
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
            status = "Saved to gallery"
        }
    }

    private fun verifyPng(uri: Uri, expected: Bitmap) {
        val actual = ImageDecoder.decodeBitmap(
            ImageDecoder.createSource(app.contentResolver, uri)
        ) { decoder, _, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        try {
            check(actual.width == expected.width && actual.height == expected.height) {
                "PNG verification failed: dimensions changed."
            }
            val expectedRow = IntArray(expected.width)
            val actualRow = IntArray(actual.width)
            for (row in 0 until actual.height) {
                expected.getPixels(expectedRow, 0, expected.width, 0, row, expected.width, 1)
                actual.getPixels(actualRow, 0, actual.width, 0, row, actual.width, 1)
                check(expectedRow.contentEquals(actualRow)) {
                    "PNG verification failed: decoded pixels changed."
                }
            }
        } finally {
            actual.recycle()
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
