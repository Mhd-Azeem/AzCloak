package az.cloak

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

internal object ConsentImages {
    private val empty = ByteArray(0)
    data class Export(val uri: Uri, val name: String, val report: String)

    private fun read(context: Context, uri: Uri): ByteArray =
        checkNotNull(context.contentResolver.openInputStream(uri)).use {
            val buffer = ByteArray(8192)
            val data = ByteArrayOutputStream()
            while (true) {
                val count = it.read(buffer)
                if (count < 0) break
                require(data.size() + count <= 64 * 1024 * 1024) { "Image file exceeds 64 MiB." }
                data.write(buffer, 0, count)
            }
            data.toByteArray()
        }

    private fun decode(bytes: ByteArray): Bitmap =
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
            require(info.size.width.toLong() * info.size.height <= 13_000_000) { "Image exceeds 13 megapixels." }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }
    private fun rgba(pixels: IntArray) = ByteArray(pixels.size * 4).also { out ->
        for (i in pixels.indices) {
            val p = pixels[i]
            out[i * 4] = (p shr 16).toByte()
            out[i * 4 + 1] = (p shr 8).toByte()
            out[i * 4 + 2] = p.toByte()
            out[i * 4 + 3] = (p ushr 24).toByte()
        }
    }
    private fun fromRgba(bytes: ByteArray, pixels: IntArray, offset: Int = 0) {
        for (i in pixels.indices) {
            val j = offset + i * 4
            pixels[i] = ((bytes[j + 3].toInt() and 255) shl 24) or
                ((bytes[j].toInt() and 255) shl 16) or ((bytes[j + 1].toInt() and 255) shl 8) or
                (bytes[j + 2].toInt() and 255)
        }
    }
    private fun recovered(pixels: IntArray) = Engine.consent(4, rgba(pixels), empty)

    fun verify(context: Context, uri: Uri): String {
        val bytes = read(context, uri)
        val bitmap = decode(bytes)
        return try { ConsentRecord.inspect(bytes, recovered(pixels(bitmap))).report }
        finally { bitmap.recycle() }
    }

    private fun dimensions(width: Int, height: Int, visibility: Int) =
        ByteBuffer.allocate(9).order(ByteOrder.LITTLE_ENDIAN).putInt(width).putInt(height)
            .put(visibility.toByte()).array()

    fun inspectPixels(context: Context, uri: Uri, view: Int): Bitmap {
        val bitmap = decode(read(context, uri))
        if (view == 0) return bitmap
        try {
            val crop = Engine.consent(if (view == 2) 10 else 8, rgba(pixels(bitmap)),
                dimensions(bitmap.width, bitmap.height, 0))
            val header = ByteBuffer.wrap(crop).order(ByteOrder.LITTLE_ENDIAN)
            val width = header.int
            val height = header.int
            val colors = IntArray(width * height)
            fromRgba(crop.copyOfRange(8, crop.size), colors)
            return Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888)
        } finally { bitmap.recycle() }
    }

    fun export(context: Context, source: Uri, flags: Int, method: Int, cloakMode: Int?, visibility: Int,
               proceed: (Int, Int) -> Boolean): Export {
        require(ConsentRecord.validMask(flags)) { "Select at least one restriction." }
        val started = android.os.SystemClock.elapsedRealtime()
        fun checkpoint() { check(proceed(-1, 0)) { "Cancelled." } }
        val sourceBytes = read(context, source)
        val original = decode(sourceBytes)
        val width = original.width
        val height = original.height
        val before = try { pixels(original) } finally { original.recycle() }
        val marker = ConsentRecord.marker(flags)
        val maximum = method == 5
        var pixel = method in 3..4
        var watermark = method in 1..2 || method == 4
        val signed = method != 1 && method != 3
        var rasterChanged = maximum || pixel || watermark || cloakMode != null
        var appliedCloak: Int? = null
        var actualVisibility = visibility
        var optical = false
        if (pixel || maximum) require(Engine.consent(1, sourceBytes, empty).isEmpty() && recovered(before).isEmpty()) {
            "Select the original without AZ Consent. Pixel changes could invalidate its existing signature or marker."
        }
        val expected = if (rasterChanged) before.clone() else before
        checkpoint()
        if (cloakMode != null) {
            val profiles = if (maximum) listOf(3, 2, 1, 0) else listOf(cloakMode)
            for (profile in profiles) {
                checkpoint()
                val stats = Engine.process(expected, width, height, profile) { i, n -> proceed(i, n) }
                check(stats[3] == 0.0) { "Cancelled." }
                if (stats[2] > 0) {
                    appliedCloak = profile
                    break
                }
                before.copyInto(expected)
            }
            check(appliedCloak != null || maximum) { "No valid AI cloak candidate was found. Choose Consent Shield Only to export the restrictions." }
        }
        if (maximum) {
            checkpoint()
            val options = dimensions(width, height, 2) + marker + rgba(before)
            val candidate = Engine.consent(11, rgba(expected), options)
            optical = candidate[0].toInt() and 4 != 0
            watermark = candidate[0].toInt() and 1 != 0
            pixel = candidate[0].toInt() and 2 != 0
            actualVisibility = candidate[1].toInt()
            fromRgba(candidate, expected, 2)
            rasterChanged = appliedCloak != null || pixel || watermark || optical
        }
        if (pixel && !maximum) {
            val marked = Engine.consent(7, rgba(expected), dimensions(width, height, visibility))
            fromRgba(marked, expected)
        }
        if (watermark && !maximum) {
            val raster = rgba(expected)
            val marked = Engine.consent(3, raster, marker)
            for (i in 2 until marked.size step 4) {
                val originalBlue = before[i / 4] and 255
                if (!pixel && kotlin.math.abs((marked[i].toInt() and 255) - originalBlue) > 3)
                    marked[i] = (2 * (raster[i].toInt() and 255) - (marked[i].toInt() and 255)).toByte()
            }
            fromRgba(marked, expected)
        }
        checkpoint()
        val format = when {
            rasterChanged || sourceBytes.firstOrNull() == 137.toByte() -> "png"
            sourceBytes.firstOrNull() == 255.toByte() -> "jpeg"
            else -> "webp"
        }
        val encoded = if (rasterChanged) {
            val bitmap = Bitmap.createBitmap(expected, width, height, Bitmap.Config.ARGB_8888)
            try { ByteArrayOutputStream().use { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream))
                stream.toByteArray()
            } } finally { bitmap.recycle() }
        } else sourceBytes
        val sealed = if (signed) ConsentRecord.seal(encoded, marker, watermark) else encoded
        val resolver = context.contentResolver
        val name = "AZ-Consent-${System.currentTimeMillis()}.$format"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/$format")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        checkpoint()
        val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { it.write(sealed) }
            checkpoint()
            val saved = read(context, uri)
            val final = decode(saved)
            val outputPixels = try {
                check(final.width == width && final.height == height) { "Export changed image resolution." }
                pixels(final)
            } finally { final.recycle() }
            check(outputPixels.contentEquals(expected)) { "Export changed decoded pixels." }
            val quality = if (rasterChanged) Engine.verify(before, outputPixels, width, height) else null
            val qualityPassed = quality == null || if (pixel || maximum) {
                quality[0] >= 0.99 && quality[1] >= 40 && quality[7] == 1.0 &&
                    quality[6] + 0.05 >= quality[5] * 0.98
            } else quality[8] == 1.0
            check(qualityPassed) { "Final export failed visual quality requirements. Try a lower visibility setting." }
            val recovered = recovered(outputPixels)
            if (watermark) check(recovered.contentEquals(marker)) { "Watermark did not survive export." }
            val inspection = ConsentRecord.inspect(saved, recovered)
            if (signed) check(inspection.valid) { inspection.report }
            checkpoint()
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            check(resolver.update(uri, values, null, null) == 1)
            val fidelity = if (quality == null) "SSIM 1.00000 · PSNR ∞ (identical decoded pixels)"
                else String.format(Locale.ROOT, "SSIM %.5f · PSNR %.2f dB", quality[0], quality[1])
            val elapsed = (android.os.SystemClock.elapsedRealtime() - started) / 1000.0
            val headline = if (maximum) {
                val level = if (pixel) listOf("Minimal", "Balanced", "Maximum")[actualVisibility] else "omitted"
                "Maximum Protection\nSigned consent: verified · Pixel notice: $level · " +
                    "Optical consent: ${if (optical) "applied" else "omitted"} · " +
                    "Watermark: ${if (watermark) "verified" else "omitted"} · " +
                    "AI cloak: ${appliedCloak?.let { listOf("Light", "Balanced", "Strong", "Maximum")[it] } ?: "no valid candidate"}\n" +
                    "External AI recognition and compliance have not been verified."
            } else if (pixel) "Pixel notice saved and pixels verified. Readability has not been verified for this export."
                else "Consent restrictions have been embedded and locally verified."
            val layers = if (signed || watermark) "\n${inspection.report}" else ""
            return Export(uri, name, "$headline\n" +
                "$width × $height preserved · ${format.uppercase(Locale.ROOT)} · $elapsed s\n$fidelity$layers")
        } catch (error: Throwable) {
            resolver.delete(uri, null, null)
            throw error
        }
    }
}
