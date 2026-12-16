package com.spacebachao.app.engine

import android.content.Context
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.CompatibilityList
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel

/**
 * On-device AI upscaling: Real-ESRGAN (general x4v3, BSD-3-Clause), a small network made for real photos,
 * run with LiteRT on the phone's GPU when it can, otherwise on the CPU. Nothing is uploaded.
 *
 * The model works on fixed squares ([tile] px in, [tile] x [scale] px out). The layout and number format are
 * read from the model itself, so either NHWC or NCHW and float or 8-bit models work.
 *
 * Must be created, used and closed on one thread (the GPU needs that).
 */
class SuperRes private constructor(
    private val interpreter: Interpreter,
    private val gpu: GpuDelegate?,
    val tile: Int,
    val scale: Int,
    private val nchw: Boolean,
    private val floatIn: Boolean,
    private val floatOut: Boolean,
) : Closeable {

    val onGpu: Boolean get() = gpu != null

    private val inBuf: ByteBuffer = ByteBuffer.allocateDirect(tile * tile * 3 * (if (floatIn) 4 else 1)).order(ByteOrder.nativeOrder())
    private val outSide = tile * scale
    private val outBuf: ByteBuffer = ByteBuffer.allocateDirect(outSide * outSide * 3 * (if (floatOut) 4 else 1)).order(ByteOrder.nativeOrder())
    private val inFloats = FloatArray(tile * tile * 3)
    private val outFloats = FloatArray(outSide * outSide * 3)
    private val outBytes = ByteArray(outSide * outSide * 3)

    /** Model output range: 0–1 (most) or 0–255. Found on the first square. */
    private var outMax255: Boolean? = null

    /** One square: [input] is [tile] x [tile] ARGB pixels, [output] receives (tile x scale)² ARGB pixels. */
    fun run(input: IntArray, output: IntArray) {
        val n = tile * tile
        inBuf.rewind()
        if (floatIn) {
            if (nchw) {
                for (i in 0 until n) {
                    val c = input[i]
                    inFloats[i] = ((c shr 16) and 0xFF) / 255f
                    inFloats[n + i] = ((c shr 8) and 0xFF) / 255f
                    inFloats[2 * n + i] = (c and 0xFF) / 255f
                }
            } else {
                var j = 0
                for (i in 0 until n) {
                    val c = input[i]
                    inFloats[j++] = ((c shr 16) and 0xFF) / 255f
                    inFloats[j++] = ((c shr 8) and 0xFF) / 255f
                    inFloats[j++] = (c and 0xFF) / 255f
                }
            }
            inBuf.asFloatBuffer().put(inFloats)
        } else {
            val bytes = ByteArray(n * 3)
            if (nchw) {
                for (i in 0 until n) {
                    val c = input[i]
                    bytes[i] = ((c shr 16) and 0xFF).toByte()
                    bytes[n + i] = ((c shr 8) and 0xFF).toByte()
                    bytes[2 * n + i] = (c and 0xFF).toByte()
                }
            } else {
                var j = 0
                for (i in 0 until n) {
                    val c = input[i]
                    bytes[j++] = ((c shr 16) and 0xFF).toByte()
                    bytes[j++] = ((c shr 8) and 0xFF).toByte()
                    bytes[j++] = (c and 0xFF).toByte()
                }
            }
            inBuf.put(bytes)
        }
        inBuf.rewind()
        outBuf.rewind()
        interpreter.run(inBuf, outBuf)
        outBuf.rewind()

        val m = outSide * outSide
        if (floatOut) {
            outBuf.asFloatBuffer().get(outFloats)
            val range255 = outMax255 ?: biggest(outFloats).let { it > 2f }.also { outMax255 = it }
            val k = if (range255) 1f else 255f
            if (nchw) {
                for (i in 0 until m) {
                    output[i] = argb(outFloats[i] * k, outFloats[m + i] * k, outFloats[2 * m + i] * k)
                }
            } else {
                var j = 0
                for (i in 0 until m) {
                    output[i] = argb(outFloats[j] * k, outFloats[j + 1] * k, outFloats[j + 2] * k)
                    j += 3
                }
            }
        } else {
            outBuf.get(outBytes)
            if (nchw) {
                for (i in 0 until m) {
                    output[i] = (0xFF shl 24) or ((outBytes[i].toInt() and 0xFF) shl 16) or
                        ((outBytes[m + i].toInt() and 0xFF) shl 8) or (outBytes[2 * m + i].toInt() and 0xFF)
                }
            } else {
                var j = 0
                for (i in 0 until m) {
                    output[i] = (0xFF shl 24) or ((outBytes[j].toInt() and 0xFF) shl 16) or
                        ((outBytes[j + 1].toInt() and 0xFF) shl 8) or (outBytes[j + 2].toInt() and 0xFF)
                    j += 3
                }
            }
        }
    }

    override fun close() {
        runCatching { interpreter.close() }
        runCatching { gpu?.close() }
    }

    private fun biggest(values: FloatArray): Float {
        var max = 0f
        for (v in values) if (v > max) max = v
        return max
    }

    private fun argb(r: Float, g: Float, b: Float): Int {
        val ri = (r + 0.5f).toInt().coerceIn(0, 255)
        val gi = (g + 0.5f).toInt().coerceIn(0, 255)
        val bi = (b + 0.5f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    companion object {
        const val ASSET = "ai/sr_x4.tflite"

        /** The model is inside the app (it is added when the app is built). */
        fun available(context: Context): Boolean =
            runCatching { context.assets.openFd(ASSET).use { true } }.getOrDefault(false)

        private fun load(context: Context): MappedByteBuffer {
            context.assets.openFd(ASSET).use { fd ->
                FileInputStream(fd.fileDescriptor).use { input ->
                    return input.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
                }
            }
        }

        /** Opens the model on the GPU if this phone supports it, else on the CPU. */
        fun open(context: Context, allowGpu: Boolean = true): SuperRes {
            val model = load(context)
            var gpu: GpuDelegate? = null
            var interpreter: Interpreter? = null
            if (allowGpu) {
                try {
                    if (CompatibilityList().isDelegateSupportedOnThisDevice) {
                        gpu = GpuDelegate()
                        interpreter = Interpreter(model, Interpreter.Options().addDelegate(gpu))
                    }
                } catch (e: Throwable) {
                    runCatching { gpu?.close() }
                    gpu = null
                    interpreter = null
                }
            }
            if (interpreter == null) {
                val threads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
                interpreter = Interpreter(model, Interpreter.Options().setNumThreads(threads).setUseXNNPACK(true))
            }
            val inT = interpreter.getInputTensor(0)
            val outT = interpreter.getOutputTensor(0)
            val inShape = inT.shape()
            val outShape = outT.shape()
            require(inShape.size == 4 && outShape.size == 4) { "Unexpected model" }
            val nchw = inShape[1] == 3 && inShape[3] != 3
            val tile = if (nchw) inShape[2] else inShape[1]
            val outSide = if (nchw) outShape[2] else outShape[1]
            require(tile > 0 && outSide % tile == 0) { "Unexpected model size" }
            return SuperRes(
                interpreter = interpreter,
                gpu = gpu,
                tile = tile,
                scale = outSide / tile,
                nchw = nchw,
                floatIn = inT.dataType() == DataType.FLOAT32,
                floatOut = outT.dataType() == DataType.FLOAT32,
            )
        }
    }
}
