package az.cloak

internal fun interface ProcessingCallback {
    fun proceed(iteration: Int, limit: Int): Boolean
}

internal object Engine {
    init { System.loadLibrary("azcloak_jni") }

    external fun process(
        pixels: IntArray,
        width: Int,
        height: Int,
        mode: Int,
        callback: ProcessingCallback
    ): DoubleArray
}
