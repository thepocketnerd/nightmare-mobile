package com.abrah.nightmare.vlm

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.abrah.nightmare.BackendProcess
import com.abrah.nightmare.MinorSafety
import com.abrah.nightmare.R
import com.abrah.nightmare.rinchat.RinBackend
import com.abrah.nightmare.rinchat.RinModelEntry
import com.abrah.nightmare.rinchat.RinModelStore
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.LogSeverity
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Runs `.litertlm` / `.task` models (from `Downloads/Nightmare/LiteRT` or RinChat storage) for image-gen
 * prompt enhancement (`EnhanceToggle`) and image description (`DescribeToggle`).
 */
internal object LiteRtPromptRunner {

    private const val TAG = "LiteRtPromptRunner"
    private const val MAX_IMAGE_SIDE = 1024

    private val engineLock = Any()
    private var engine: Engine? = null
    private var loadedKey: String? = null
    @Volatile private var activeConversation: Conversation? = null

    private val answering = AtomicInteger(0)
    private var trimOwed = false

    /** Hook registered by `RinChatSession` to close an idle chat engine when image-gen needs the RAM/NPU. */
    @Volatile var releaseIdleChatEngine: (() -> Unit)? = null

    fun availableModels(ctx: Context): List<RinModelEntry> =
        runCatching { RinModelStore.discoverModels(ctx.applicationContext) }.getOrDefault(emptyList())

    fun displayName(entry: RinModelEntry): String {
        val raw = entry.name
        val dot = raw.lastIndexOf('.')
        return if (dot > 0) raw.substring(0, dot) else raw
    }

    fun findModel(ctx: Context, key: String?): RinModelEntry? {
        if (key.isNullOrBlank()) return null
        val all = availableModels(ctx)
        return all.firstOrNull { it.id == key }
            ?: all.firstOrNull { it.playablePath != null && it.playablePath == key }
            ?: all.firstOrNull { it.name.equals(key, ignoreCase = true) }
    }

    fun cancelActive() {
        val conv = activeConversation ?: return
        runCatching { conv.cancelProcess() }
    }

    fun trim() {
        synchronized(answering) {
            if (answering.get() > 0) {
                trimOwed = true
                return
            }
        }
        unloadSync()
    }

    fun unloadSync() {
        synchronized(engineLock) {
            runCatching { activeConversation?.close() }
            activeConversation = null
            runCatching { engine?.close() }
            engine = null
            loadedKey = null
        }
    }

    private inline fun <T> whileAnswering(block: () -> T): T {
        synchronized(answering) { answering.incrementAndGet() }
        try {
            return block()
        } finally {
            val shouldTrim = synchronized(answering) {
                if (answering.decrementAndGet() == 0 && trimOwed) {
                    trimOwed = false
                    true
                } else {
                    false
                }
            }
            if (shouldTrim) unloadSync()
        }
    }

    fun rewrite(
        ctx: Context,
        entry: RinModelEntry,
        n: Int,
        ask: VisionPrompts.Ask,
        asks: Asks,
        onPart: (String) -> Unit = {},
    ): String = whileAnswering {
        runInference(ctx.applicationContext, entry, n, ask, asks, imageFile = null, onPart = onPart)
    }

    fun describe(
        ctx: Context,
        entry: RinModelEntry,
        n: Int,
        photo: Bitmap,
        ask: VisionPrompts.Ask,
        asks: Asks,
        onPart: (String) -> Unit = {},
    ): String = whileAnswering {
        val appCtx = ctx.applicationContext
        val imgFile = File(appCtx.cacheDir, "litert-vlm-$n.jpg")
        try {
            writeJpeg(photo, imgFile)
            runInference(appCtx, entry, n, ask, asks, imageFile = imgFile, onPart = onPart)
        } finally {
            runCatching { imgFile.delete() }
        }
    }

    private fun runInference(
        ctx: Context,
        entry: RinModelEntry,
        n: Int,
        ask: VisionPrompts.Ask,
        asks: Asks,
        imageFile: File?,
        onPart: (String) -> Unit,
    ): String {
        if (asks.isCancelled(n)) throw CancellationException("cancelled")

        val localFile = resolvePlayableFile(ctx, entry) { asks.isCancelled(n) }
        if (!localFile.isFile || !localFile.canRead()) {
            throw IOException("LiteRT-LM model file cannot be read: ${localFile.name}")
        }
        if (asks.isCancelled(n)) throw CancellationException("cancelled")

        val preferredBackend = EnhanceSettings.liteRtBackend(ctx)
        val activeEngine = ensureEngine(ctx, localFile, preferredBackend, ask.maxTokens, asks, n)

        if (asks.shows(n)) VisionDescriber.live.value = ""
        val soFar = StringBuilder()
        try {
            runBlocking(Dispatchers.IO) {
                if (asks.isCancelled(n)) throw CancellationException("cancelled")
                val cfg = ConversationConfig(
                    systemInstruction = Contents.of(ask.system),
                    initialMessages = emptyList(),
                    samplerConfig = SamplerConfig(
                        topK = 40,
                        topP = 0.95,
                        temperature = ask.temp.toDouble(),
                    ),
                    maxOutputToken = ask.maxTokens.coerceIn(128, 2048),
                )
                val conv = activeEngine.createConversation(cfg)
                activeConversation = conv
                try {
                    val contents = if (imageFile != null) {
                        Contents.of(
                            Content.ImageFile(imageFile.absolutePath),
                            Content.Text(ask.user),
                        )
                    } else {
                        Contents.of(ask.user)
                    }
                    conv.sendMessageStream(contents)
                        .catch { err -> throw err }
                        .collect { msg ->
                            if (asks.isCancelled(n)) {
                                runCatching { conv.cancelProcess() }
                                throw CancellationException("cancelled")
                            }
                            val delta = extractMessageText(msg)
                            if (delta.isNotEmpty()) {
                                soFar.append(delta)
                                val visible = MinorSafety.shown(PromptSources.stripThink(soFar.toString()))
                                if (asks.shows(n)) VisionDescriber.live.value = visible
                                onPart(delta)
                            }
                        }
                } finally {
                    activeConversation = null
                    runCatching { conv.close() }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val rawMsg = e.message.orEmpty()
            if (imageFile != null && looksLikeVisionUnsupported(rawMsg)) {
                throw IOException(ctx.getString(R.string.litert_vision_unsupported, displayName(entry)), e)
            }
            throw IOException(rawMsg.ifBlank { e.javaClass.simpleName }, e)
        } finally {
            if (asks.shows(n) || asks.isCancelled(n)) VisionDescriber.live.value = ""
        }

        val raw = soFar.toString()
        if (!MinorSafety.refuses(raw)) {
            raw.chunked(900).forEachIndexed { i, part -> Log.i(TAG, "raw answer ${i + 1}: $part") }
        }
        return PromptSources.stripThink(raw)
    }

    private fun resolvePlayableFile(ctx: Context, entry: RinModelEntry, isCancelled: () -> Boolean): File {
        entry.playablePath?.let { path ->
            val f = File(path)
            if (f.isFile && f.canRead() && f.length() > 0L) return f
        }
        if (entry.safUri != null) {
            return RinModelStore.stageSafModel(
                ctx,
                entry,
                onProgress = {},
                isCancelled = isCancelled,
            )
        }
        throw IOException("LiteRT-LM model path is unavailable: ${entry.name}")
    }

    private fun ensureEngine(
        ctx: Context,
        localFile: File,
        preferredBackend: RinBackend,
        maxTokens: Int,
        asks: Asks,
        n: Int,
    ): Engine {
        val tokenLimit = (maxTokens * 3).coerceIn(2048, 8192)
        val desiredKey = "${localFile.absolutePath}|${localFile.length()}|${preferredBackend.name}|$tokenLimit"
        synchronized(engineLock) {
            val current = engine
            if (current != null && loadedKey == desiredKey) {
                return current
            }
            // Release any previously held LiteRT engine before allocating a new one.
            runCatching { activeConversation?.close() }
            activeConversation = null
            runCatching { current?.close() }
            engine = null
            loadedKey = null

            // Ask an idle RinChat engine to yield so we don't keep two multi-GB LiteRT engines in RAM.
            runCatching { releaseIdleChatEngine?.invoke() }

            val needBytes = maxOf(3L shl 30, localFile.length() + (1L shl 30))
            freeMemoryFor(ctx, needBytes)
            if (asks.isCancelled(n)) throw CancellationException("cancelled")

            val backendsToTry = if (preferredBackend == RinBackend.CPU) {
                listOf(RinBackend.CPU)
            } else {
                listOf(preferredBackend, RinBackend.CPU)
            }
            var lastErr: Throwable? = null
            for (b in backendsToTry) {
                if (asks.isCancelled(n)) throw CancellationException("cancelled")
                val created = runCatching {
                    runCatching { Engine.setNativeMinLogSeverity(LogSeverity.ERROR) }
                    val litertBackend = when (b) {
                        RinBackend.CPU -> Backend.CPU()
                        RinBackend.GPU -> Backend.GPU()
                        RinBackend.NPU -> Backend.NPU(ctx.applicationInfo.nativeLibraryDir)
                    }
                    val cacheDir = File(ctx.cacheDir, "litertlm").apply { mkdirs() }.absolutePath
                    val cfg = EngineConfig(
                        modelPath = localFile.absolutePath,
                        backend = litertBackend,
                        maxNumTokens = tokenLimit,
                        cacheDir = cacheDir,
                    )
                    Engine(cfg).also { it.initialize() }
                }
                created.onSuccess { initialized ->
                    engine = initialized
                    loadedKey = desiredKey
                    if (b != preferredBackend) {
                        Log.w(TAG, "LiteRT-LM fell back from ${preferredBackend.label} to ${b.label} for ${localFile.name}")
                    }
                    return initialized
                }.onFailure { err ->
                    lastErr = err
                    Log.w(TAG, "Failed to initialize LiteRT-LM on ${b.label} for ${localFile.name}: ${err.message}")
                }
            }
            throw IOException(lastErr?.message ?: "Could not load LiteRT-LM model ${localFile.name}", lastErr)
        }
    }

    private fun freeMemoryFor(ctx: Context, needBytes: Long) {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val rendering = com.abrah.nightmare.RunLock.heldBy != null || com.abrah.nightmare.Backend.streaming()
        val song = com.abrah.nightmare.music.MusicNode.generating
        when (VisionDescriber.unloadFor(mi.availMem, BackendProcess.launchedKey != null, rendering, needBytes, song)) {
            VisionDescriber.Unload.NO -> Unit
            VisionDescriber.Unload.REFUSE -> throw IOException(
                if (song) ctx.getString(R.string.vlm_song_running) else VisionDescriber.RENDERING,
            )
            VisionDescriber.Unload.STOP -> {
                Log.i(TAG, "free ${mi.availMem shr 20} MB: unloading the checkpoint before LiteRT-LM")
                BackendProcess.stop()
            }
        }
    }

    private fun writeJpeg(photo: Bitmap, out: File) {
        val scale = minOf(1f, MAX_IMAGE_SIDE.toFloat() / maxOf(photo.width, photo.height))
        val w = maxOf(32, (photo.width * scale).toInt())
        val h = maxOf(32, (photo.height * scale).toInt())
        val scaled = if (w != photo.width || h != photo.height) Bitmap.createScaledBitmap(photo, w, h, true) else photo
        try {
            FileOutputStream(out).use { fos ->
                if (!scaled.compress(Bitmap.CompressFormat.JPEG, 92, fos)) {
                    throw IOException("Could not encode picture for LiteRT-LM")
                }
                fos.flush()
            }
        } finally {
            if (scaled !== photo) scaled.recycle()
        }
    }

    private fun extractMessageText(msg: Message): String {
        val parts = msg.contents.contents.mapNotNull { (it as? Content.Text)?.text }
        return if (parts.isNotEmpty()) parts.joinToString("") else ""
    }

    private fun looksLikeVisionUnsupported(message: String): Boolean {
        val lower = message.lowercase()
        return ("vision" in lower || "image" in lower || "modal" in lower || "encoder" in lower || "multimedia" in lower) &&
            ("not support" in lower || "unsupported" in lower || "not configured" in lower || "not enabled" in lower || "missing" in lower || "invalid" in lower || "failed" in lower)
    }
}
