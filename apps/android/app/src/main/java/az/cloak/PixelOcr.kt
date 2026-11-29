package az.cloak

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

internal object PixelOcr {
    @Synchronized
    fun recognize(context: Context, image: Bitmap, fullPhoto: Boolean): String {
        val root = File(context.filesDir, "pixel-ocr-4.1.0")
        val data = File(root, "tessdata/eng.traineddata")
        if (!data.isFile) {
            check(data.parentFile?.mkdirs() == true || data.parentFile?.isDirectory == true)
            val pending = File(data.parentFile, "eng.pending")
            try {
                context.assets.open("ocr/eng.traineddata").use { source ->
                    pending.outputStream().use { source.copyTo(it) }
                }
                check(pending.renameTo(data)) { "Could not install offline OCR language data." }
            } finally { pending.delete() }
        }
        val tess = TessBaseAPI()
        try {
            check(tess.init(root.absolutePath, "eng")) { "Could not initialize offline Tesseract." }
            tess.setPageSegMode(if (fullPhoto) TessBaseAPI.PageSegMode.PSM_SPARSE_TEXT
                else TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK)
            tess.setImage(image)
            return tess.getUTF8Text().orEmpty().trim()
        } finally { tess.recycle() }
    }
}
