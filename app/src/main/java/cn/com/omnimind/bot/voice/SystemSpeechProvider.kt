package cn.com.omnimind.bot.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.resume
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 免费语音引擎（社区补丁，不依赖任何云端 API Key）：
 * - 识别：系统 [SpeechRecognizer]，使用设备内置识别引擎（中文可用）
 * - 合成：系统 [TextToSpeech]，离线可用；输出统一转成 24 kHz mono PCM16-LE
 *
 * 接口约定与 [DeepSeekSpeechProvider] 完全一致：
 * - [transcribe] 输入 16 kHz mono PCM16-LE 帧流，帧流正常结束代表用户松手
 * - [synthesize] 输出 24 kHz mono PCM16-LE 块，由 SceneVoicePlaybackManager 经 AudioTrack 播放
 *
 * 已知取舍（docs/free-voice-patch.md）：
 * - 识别由系统引擎自行采音；传入的 PCM 帧仅用于感知"按下→松开"生命周期
 * - 各厂商 TTS 默认采样率不同（16k/22.05k 等），本类解析 WAV 头并线性重采样到 24 kHz
 * - 无 Google 服务的设备可能 [SpeechRecognizer.isRecognitionAvailable] 为 false，
 *   此时本引擎显示为"未就绪"，可改用 DeepSeek 引擎
 */
internal class SystemSpeechProvider : SpeechRecognitionProvider, SpeechSynthesisProvider {

    companion object {
        private const val TAG = "SystemSpeech"
        private const val OUT_SAMPLE_RATE = 24_000
        private const val CHUNK_BYTES = 4_800 // 100ms @ 24kHz mono 16bit

        /** 全局 Context；反射获取，避免改动宿主接线。 */
        internal fun appContextOrNull(): Context? = try {
            val current = Class.forName("android.app.ActivityThread")
                .getMethod("currentApplication")
                .invoke(null) as? Context
            current?.applicationContext
        } catch (t: Throwable) {
            Log.e(TAG, "obtain app context failed", t)
            null
        }

        /** 系统识别引擎是否可用（决定该引擎在设置里是否标记为就绪）。 */
        internal fun isSystemAsrAvailable(): Boolean {
            val context = appContextOrNull() ?: return false
            return runCatching { SpeechRecognizer.isRecognitionAvailable(context) }
                .getOrDefault(false)
        }
    }

    // ------------------------------------------------------------------ ASR

    override suspend fun transcribe(frames: Flow<ByteArray>): String {
        val context = appContextOrNull()
            ?: throw SpeechProviderException("configuration", "系统语音引擎初始化失败")
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            throw SpeechProviderException("configuration", "设备缺少系统语音识别引擎")
        }
        val main = Handler(Looper.getMainLooper())
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        val result = CompletableDeferred<String>()
        val partial = AtomicReference<String?>(null)

        main.post {
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            }
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {
                    bestText(partialResults)?.let { if (it.isNotBlank()) partial.set(it) }
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}
                override fun onError(error: Int) {
                    val fallback = partial.get()
                    when {
                        error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                            result.completeExceptionally(
                                SpeechProviderException("busy", "系统识别引擎忙，请稍后重试"),
                            )
                        error == SpeechRecognizer.ERROR_NO_MATCH ||
                            error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                            result.complete(fallback.orEmpty())
                        fallback.isNullOrBlank() ->
                            result.completeExceptionally(
                                SpeechProviderException("asr_error", "识别失败(code=$error)"),
                            )
                        else -> result.complete(fallback)
                    }
                }
                override fun onResults(results: Bundle?) {
                    result.complete(bestText(results) ?: partial.get().orEmpty())
                }
            })
            recognizer.startListening(intent)
        }

        try {
            // 帧流结束 = 用户松手；音频内容不使用，仅用于对齐生命周期
            frames.collect {}
            main.post { recognizer.stopListening() }
            val text = withContext(Dispatchers.IO) {
                withTimeoutOrNull(25_000L) { result.await() } ?: partial.get().orEmpty()
            }
            if (text.isBlank()) throw SpeechProviderException("no_speech", "没有识别到语音")
            return text
        } catch (e: SpeechProviderException) {
            throw e
        } catch (e: Exception) {
            throw SpeechProviderException("asr_error", e.message ?: "语音识别失败")
        } finally {
            main.post { runCatching { recognizer.destroy() } }
        }
    }

    private fun bestText(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()?.trim()

    // ------------------------------------------------------------------ TTS

    override fun synthesize(text: String, voiceId: String): Flow<ByteArray> = flow {
        if (text.isBlank()) throw SpeechProviderException("invalid_input", "没有可以朗读的文本")
        val context = appContextOrNull()
            ?: throw SpeechProviderException("configuration", "系统语音引擎初始化失败")
        val tts = createTts(context)
            ?: throw SpeechProviderException("configuration", "设备缺少系统语音合成引擎")
        val file = File(context.cacheDir, "system_tts_${System.nanoTime()}.wav")
        try {
            applyVoice(tts, voiceId)
            val utterance = "sys_tts_${System.nanoTime()}"
            val done = CompletableDeferred<Boolean>()
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == utterance) done.complete(true)
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId == utterance) done.complete(false)
                }
                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId == utterance) done.complete(false)
                }
            })
            val status = tts.synthesizeToFile(text, Bundle(), file, utterance)
            // 超时预算：按朗读速度 ≈ 4 字/秒，另加 20s 余量
            val timeoutMs = 20_000L + text.length / 4L * 1_000L
            val ok = status == TextToSpeech.SUCCESS &&
                withTimeoutOrNull(timeoutMs) { done.await() } == true
            if (!ok) throw SpeechProviderException("synthesis_error", "系统语音合成失败或超时")
            val pcm = wavToPcm24k(file.readBytes())
            var offset = 0
            while (offset < pcm.size) {
                val end = minOf(offset + CHUNK_BYTES, pcm.size)
                emit(pcm.copyOfRange(offset, end))
                offset = end
            }
        } finally {
            runCatching { tts.stop() }
            runCatching { tts.shutdown() }
            runCatching { file.delete() }
        }
    }.flowOn(Dispatchers.IO)

    /**
     * 在主线程创建 TextToSpeech 并等待初始化回调。
     * 构造完成后通过 holder 传递实例，避免在自身初始化表达式里引用 val。
     */
    private suspend fun createTts(context: Context): TextToSpeech? =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val holder = arrayOfNulls<TextToSpeech>(1)
                val engine = TextToSpeech(context.applicationContext) { status ->
                    val created = holder[0]
                    if (cont.isActive) {
                        if (status == TextToSpeech.SUCCESS && created != null) {
                            cont.resume(created)
                        } else {
                            runCatching { created?.shutdown() }
                            cont.resume(null)
                        }
                    } else {
                        runCatching { created?.shutdown() }
                    }
                }
                holder[0] = engine
                cont.invokeOnCancellation { runCatching { engine.shutdown() } }
            }
        }

    private fun applyVoice(tts: TextToSpeech, voiceId: String) {
        when (voiceId) {
            "system-en" -> {
                tts.setSpeechRate(1.0f)
                setLanguageOrFallback(tts, Locale.US)
            }
            "system-zh-fast" -> {
                tts.setSpeechRate(1.3f)
                setLanguageOrFallback(tts, Locale.SIMPLIFIED_CHINESE)
            }
            else -> {
                tts.setSpeechRate(1.0f)
                setLanguageOrFallback(tts, Locale.SIMPLIFIED_CHINESE)
            }
        }
    }

    private fun setLanguageOrFallback(tts: TextToSpeech, locale: Locale) {
        val status = tts.setLanguage(locale)
        if (status == TextToSpeech.LANG_MISSING_DATA ||
            status == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            tts.setLanguage(Locale.getDefault())
        }
    }

    // ------------------------------------------------- WAV 解析 / 重采样

    private class RawPcm(
        val data: ByteArray,
        val sampleRate: Int,
        val channels: Int,
        val bitsPerSample: Int,
    )

    private fun wavToPcm24k(bytes: ByteArray): ByteArray {
        val raw = parseWav(bytes)
            ?: throw SpeechProviderException("synthesis_error", "合成输出解析失败")
        val mono16 = when {
            raw.channels > 1 && raw.bitsPerSample == 16 -> downmixToMono(raw.data)
            raw.bitsPerSample == 8 -> widen8to16(raw.data)
            else -> raw.data
        }
        return if (raw.sampleRate != OUT_SAMPLE_RATE) {
            resampleLinear16(mono16, raw.sampleRate, OUT_SAMPLE_RATE)
        } else {
            mono16
        }
    }

    private fun parseWav(bytes: ByteArray): RawPcm? {
        if (bytes.size < 44) return null
        if (bytes[0] != 'R'.code.toByte() || bytes[1] != 'I'.code.toByte() ||
            bytes[2] != 'F'.code.toByte() || bytes[3] != 'F'.code.toByte() ||
            bytes[8] != 'W'.code.toByte() || bytes[9] != 'A'.code.toByte() ||
            bytes[10] != 'V'.code.toByte() || bytes[11] != 'E'.code.toByte()
        ) {
            return null
        }
        var offset = 12
        var rate = 0
        var channels = 0
        var bits = 0
        var dataStart = -1
        var dataLen = 0
        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val size = readLeInt(bytes, offset + 4)
            val body = offset + 8
            when (id) {
                "fmt " -> {
                    channels = readLeShort(bytes, body + 2)
                    rate = readLeInt(bytes, body + 4)
                    bits = readLeShort(bytes, body + 14)
                }
                "data" -> {
                    dataStart = body
                    dataLen = minOf(size, bytes.size - body)
                }
            }
            offset = body + size + (size % 2)
            if (dataStart >= 0) break
        }
        if (dataStart < 0 || rate <= 0 || channels <= 0 || bits == 0) return null
        return RawPcm(bytes.copyOfRange(dataStart, dataStart + dataLen), rate, channels, bits)
    }

    private fun readLeInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun readLeShort(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun downmixToMono(pcm: ByteArray): ByteArray {
        val frames = pcm.size / 4
        val out = ByteArray(frames * 2)
        for (i in 0 until frames) {
            val l = readLeShort(pcm, i * 4)
            val r = readLeShort(pcm, i * 4 + 2)
            val m = ((l + r) / 2).toShort()
            out[i * 2] = (m.toInt() and 0xFF).toByte()
            out[i * 2 + 1] = ((m.toInt() shr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun widen8to16(pcm: ByteArray): ByteArray {
        val out = ByteArray(pcm.size * 2)
        for (i in pcm.indices) {
            val v = ((pcm[i].toInt() and 0xFF) - 128) * 256
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
        }
        return out
    }

    /** 16-bit 线性插值重采样。 */
    private fun resampleLinear16(pcm: ByteArray, fromRate: Int, toRate: Int): ByteArray {
        if (fromRate == toRate || pcm.size < 4) return pcm
        val srcFrames = pcm.size / 2
        val dstFrames = (srcFrames.toLong() * toRate / fromRate).toInt()
        val out = ByteArray(dstFrames * 2)
        val step = fromRate.toDouble() / toRate
        for (i in 0 until dstFrames) {
            val pos = i * step
            val i0 = pos.toInt()
            val frac = (pos - i0).toFloat()
            val s0 = readLeShort(pcm, i0 * 2)
            val s1 = if (i0 + 1 < srcFrames) readLeShort(pcm, (i0 + 1) * 2) else s0
            val v = (s0 + (s1 - s0) * frac).toInt().toShort()
            out[i * 2] = (v.toInt() and 0xFF).toByte()
            out[i * 2 + 1] = ((v.toInt() shr 8) and 0xFF).toByte()
        }
        return out
    }
}
