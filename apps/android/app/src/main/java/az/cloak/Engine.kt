package az.cloak

internal fun interface ProcessingCallback {
    fun proceed(iteration: Int, limit: Int): Boolean
}

internal object Engine {
    init { System.loadLibrary("azcloak_jni") }

    external fun version(): String
    external fun consent(operation: Int, input: ByteArray, options: ByteArray): ByteArray
    external fun verify(original: IntArray, candidate: IntArray, width: Int, height: Int): DoubleArray

    external fun process(
        pixels: IntArray,
        width: Int,
        height: Int,
        mode: Int,
        callback: ProcessingCallback
    ): DoubleArray
}
