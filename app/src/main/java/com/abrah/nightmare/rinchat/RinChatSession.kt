package com.abrah.nightmare.rinchat

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.abrah.nightmare.ImageStore
import com.abrah.nightmare.agent.CanvasHost
import com.abrah.nightmare.agent.graph
import com.abrah.nightmare.api.RunRequest
import com.abrah.nightmare.api.applyOverrides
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
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicLong

enum class RinRole {
    USER,
    CHARACTER,
}

data class RinMessage(
    val id: Long,
    val role: RinRole,
    val text: String,
    val imagePath: String? = null,
    val generatedImages: List<String> = emptyList(),
    val imagePrompt: String? = null,
    val stats: String? = null,
)

class RinChatSession(
    private val ctx: Context,
    private val scope: CoroutineScope,
    private val canvasHost: CanvasHost? = null,
) {
    private val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
        android.util.Log.e("RinChatSession", "RinChat unhandled coroutine error", throwable)
        error = throwable.message ?: throwable.javaClass.simpleName
    }
    private val sessionScope = CoroutineScope(
        scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]) + exceptionHandler,
    )

    private val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val msgIds = AtomicLong(1L)

    var characters by mutableStateOf(
        runCatching { RinCharacterStore.loadAll(ctx) }.getOrDefault(RinCharacterStore.builtIns).ifEmpty { RinCharacterStore.builtIns },
    )
        private set

    var activeCharacter by mutableStateOf(
        characters.firstOrNull { it.id == prefs.getString(KEY_CHAR_ID, null) }
            ?: characters.firstOrNull()
            ?: RinCharacterStore.builtIns.first(),
    )
        private set

    var userName by mutableStateOf(prefs.getString(KEY_USER_NAME, "User") ?: "User")
        private set

    var systemOverride by mutableStateOf(prefs.getString(KEY_SYSTEM_OVERRIDE, "") ?: "")
        private set

    var backend by mutableStateOf(
        prefs.getString(KEY_BACKEND, null)?.let { n -> RinBackend.entries.firstOrNull { it.name == n } }
            ?: RinBackend.CPU,
    )
        private set

    var temperature by mutableFloatStateOf(prefs.getFloat(KEY_TEMP, 0.7f))
        private set

    var topK by mutableIntStateOf(prefs.getInt(KEY_TOPK, 40))
        private set

    var topP by mutableFloatStateOf(prefs.getFloat(KEY_TOPP, 0.95f))
        private set

    var maxTokens by mutableIntStateOf(prefs.getInt(KEY_MAX_TOKENS, 1024))
        private set

    var autoImagine by mutableStateOf(prefs.getBoolean(KEY_AUTO_IMAGINE, true))
        private set

    var models by mutableStateOf<List<RinModelEntry>>(emptyList())
        private set

    var loadedModelPath by mutableStateOf<String?>(null)
        private set

    var loadedModelName by mutableStateOf<String?>(null)
        private set

    var loadingModel by mutableStateOf(false)
        private set

    var stageProgress by mutableStateOf<RinStageProgress?>(null)
        private set

    var generating by mutableStateOf(false)
        private set

    var generatingImage by mutableStateOf(false)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    var attachedImage by mutableStateOf<String?>(null)
        private set

    var conversations by mutableStateOf<List<RinConversation>>(emptyList())
        private set

    var activeConversationId by mutableStateOf("")
        private set

    val messages = mutableStateListOf<RinMessage>()

    private val engineLock = Any()
    @Volatile private var engine: Engine? = null
    @Volatile private var conversation: Conversation? = null
    @Volatile private var conversationDirty = true
    private var activeJob: Job? = null
    private var imageJob: Job? = null
    @Volatile private var cancelRequested = false

    init {
        com.abrah.nightmare.vlm.LiteRtPromptRunner.releaseIdleChatEngine = {
            val released = synchronized(engineLock) {
                if (!generating && !loadingModel && !generatingImage && engine != null) {
                    val c = conversation
                    val e = engine
                    conversation = null
                    engine = null
                    conversationDirty = true
                    c to e
                } else {
                    null
                }
            }
            if (released != null) {
                runCatching { released.first?.close() }
                runCatching { released.second?.close() }
                sessionScope.launch(Dispatchers.Main) {
                    if (!generating && !loadingModel && !generatingImage && engine == null) {
                        loadedModelPath = null
                        loadedModelName = null
                    }
                }
            }
        }
        runCatching { restoreOrCreateInitialConversation() }
        refreshModels(autoRestoreLast = true)
    }

    fun dismissError() {
        error = null
    }

    fun refreshModels(autoRestoreLast: Boolean = false) {
        sessionScope.launch {
            try {
                val found = withContext(Dispatchers.IO) {
                    runCatching { RinModelStore.discoverModels(ctx) }.getOrDefault(emptyList())
                }
                models = found
                com.abrah.nightmare.vlm.VisionDescriber.refreshLiteRt(ctx)
                if (autoRestoreLast && loadedModelPath == null && !loadingModel) {
                    val savedPath = runCatching { prefs.getString(KEY_LAST_MODEL_PATH, null) }.getOrNull()
                    if (!savedPath.isNullOrBlank()) {
                        val match = found.firstOrNull { it.playablePath == savedPath }
                        if (match != null) {
                            loadModel(match)
                        }
                    }
                }
            } catch (e: Throwable) {
                android.util.Log.e("RinChatSession", "Failed to refresh models", e)
            }
        }
    }

    fun importModelFile(uri: Uri) {
        error = null
        sessionScope.launch {
            try {
                val entry = withContext(Dispatchers.IO) { runCatching { RinModelStore.registerSingleFile(ctx, uri) }.getOrNull() }
                val updated = withContext(Dispatchers.IO) { runCatching { RinModelStore.discoverModels(ctx) }.getOrDefault(emptyList()) }
                models = updated
                com.abrah.nightmare.vlm.VisionDescriber.refreshLiteRt(ctx)
                if (entry == null) {
                    error = "Could not inspect the selected model file"
                    return@launch
                }
                val matched = updated.firstOrNull { it.id == entry.id || it.name == entry.name } ?: entry
                loadModel(matched)
            } catch (e: Throwable) {
                error = e.message ?: "Could not import model file"
            }
        }
    }

    fun scanFolder(treeUri: Uri) {
        error = null
        sessionScope.launch {
            try {
                withContext(Dispatchers.IO) { runCatching { RinModelStore.registerFolderTree(ctx, treeUri) } }
                val updated = withContext(Dispatchers.IO) { runCatching { RinModelStore.discoverModels(ctx) }.getOrDefault(emptyList()) }
                models = updated
                com.abrah.nightmare.vlm.VisionDescriber.refreshLiteRt(ctx)
                val modelCount = updated.size
                if (modelCount == 0) {
                    error = "No .litertlm or .task model files found in that folder"
                }
            } catch (e: Throwable) {
                error = e.message ?: "Could not scan folder"
            }
        }
    }

    fun loadModel(entry: RinModelEntry) {
        if (loadingModel || generating) return
        error = null
        cancelRequested = false
        loadingModel = true
        stageProgress = null
        activeJob = sessionScope.launch {
            try {
                val localFile = withContext(Dispatchers.IO) {
                    if (entry.needsStaging) {
                        RinModelStore.stageSafModel(
                            ctx,
                            entry,
                            onProgress = { p -> sessionScope.launch(Dispatchers.Main) { stageProgress = p } },
                            isCancelled = { cancelRequested },
                        )
                    } else {
                        File(entry.playablePath ?: error("Model path is unavailable"))
                    }
                }
                if (!localFile.isFile || !localFile.canRead()) {
                    error("Model file cannot be read: ${localFile.name}")
                    return@launch
                }
                prefs.edit().remove(KEY_LAST_MODEL_PATH).commit()
                val newEngine = withContext(Dispatchers.IO) {
                    com.abrah.nightmare.vlm.LiteRtPromptRunner.trim()
                    closeEngineSync()
                    runCatching { Engine.setNativeMinLogSeverity(LogSeverity.ERROR) }
                    val litertBackend = when (backend) {
                        RinBackend.CPU -> Backend.CPU()
                        RinBackend.GPU -> Backend.GPU()
                        RinBackend.NPU -> Backend.NPU(ctx.applicationInfo.nativeLibraryDir)
                    }
                    val cacheDir = File(ctx.cacheDir, "litertlm").apply { mkdirs() }.absolutePath
                    val cfg = EngineConfig(
                        modelPath = localFile.absolutePath,
                        backend = litertBackend,
                        maxNumTokens = (maxTokens * 3).coerceIn(2048, 8192),
                        cacheDir = cacheDir,
                    )
                    Engine(cfg).also { it.initialize() }
                }
                val old = synchronized(engineLock) {
                    val prev = conversation to engine
                    engine = newEngine
                    conversation = null
                    conversationDirty = true
                    prev
                }
                if (old.first != null || old.second != null) {
                    sessionScope.launch(Dispatchers.IO) {
                        runCatching { old.first?.close() }
                        runCatching { old.second?.close() }
                    }
                }
                loadedModelPath = localFile.absolutePath
                loadedModelName = entry.name
                prefs.edit().putString(KEY_LAST_MODEL_PATH, localFile.absolutePath).apply()
                models = withContext(Dispatchers.IO) { RinModelStore.discoverModels(ctx) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                closeEngineAsync()
                loadedModelPath = null
                loadedModelName = null
                error = e.message ?: e.javaClass.simpleName
            } finally {
                loadingModel = false
                stageProgress = null
            }
        }
    }

    fun deleteModel(entry: RinModelEntry) {
        if (loadingModel || generating) return
        val wasLoaded = entry.playablePath != null && entry.playablePath == loadedModelPath
        sessionScope.launch {
            try {
                if (wasLoaded) {
                    withContext(Dispatchers.IO) { closeEngineSync() }
                    loadedModelPath = null
                    loadedModelName = null
                    prefs.edit().remove(KEY_LAST_MODEL_PATH).apply()
                }
                withContext(Dispatchers.IO) { RinModelStore.deleteModel(ctx, entry) }
                models = withContext(Dispatchers.IO) { RinModelStore.discoverModels(ctx) }
                com.abrah.nightmare.vlm.VisionDescriber.refreshLiteRt(ctx)
            } catch (e: Throwable) {
                error = e.message ?: "Could not delete model"
            }
        }
    }

    fun selectCharacter(character: RinCharacter) {
        if (generating || generatingImage) return
        val starterOnly = messages.none { it.role == RinRole.USER } &&
            messages.all { it.generatedImages.isEmpty() }
        if (starterOnly) {
            activeCharacter = character
            prefs.edit().putString(KEY_CHAR_ID, character.id).apply()
            resetMessagesForCharacter(character)
            updateActiveConversationMeta(
                newCharacterId = character.id,
                newTitle = character.name,
                bumpTimestamp = false,
            )
            invalidateNativeConversation()
        } else {
            createConversation(character)
        }
    }

    fun createConversation(character: RinCharacter = activeCharacter) {
        if (generating || generatingImage) return
        persistActiveConversation(bumpTimestamp = false)
        activeCharacter = character
        prefs.edit().putString(KEY_CHAR_ID, character.id).apply()
        attachedImage = null
        error = null
        resetMessagesForCharacter(character)
        val created = RinConversation(
            id = RinConversationStore.newId(),
            characterId = character.id,
            title = character.name,
            updatedAtMs = System.currentTimeMillis(),
            messages = messages.toList(),
            customTitle = false,
        )
        conversations = listOf(created) + conversations
        activeConversationId = created.id
        prefs.edit().putString(KEY_ACTIVE_CONV_ID, created.id).apply()
        invalidateNativeConversation()
        flushConversationsToDisk()
    }

    fun selectConversation(conversationId: String) {
        if (generating || generatingImage) return
        if (conversationId == activeConversationId) return
        persistActiveConversation(bumpTimestamp = false)
        val target = conversations.firstOrNull { it.id == conversationId } ?: return
        activeConversationId = target.id
        prefs.edit().putString(KEY_ACTIVE_CONV_ID, target.id).apply()
        val charMatch = characters.firstOrNull { it.id == target.characterId } ?: activeCharacter
        activeCharacter = charMatch
        prefs.edit().putString(KEY_CHAR_ID, charMatch.id).apply()
        attachedImage = null
        error = null
        messages.clear()
        messages.addAll(target.messages)
        invalidateNativeConversation()
    }

    fun renameConversation(conversationId: String, newTitle: String) {
        val clean = newTitle.trim()
        if (clean.isEmpty()) return
        conversations = conversations.map { c ->
            if (c.id == conversationId) c.copy(title = clean, customTitle = true) else c
        }
        flushConversationsToDisk()
    }

    fun deleteConversation(conversationId: String) {
        if ((generating || generatingImage) && conversationId == activeConversationId) return
        val remaining = conversations.filterNot { it.id == conversationId }
        if (remaining.isEmpty()) {
            conversations = emptyList()
            createConversation(activeCharacter)
            return
        }
        conversations = remaining
        if (conversationId == activeConversationId) {
            val next = remaining.first()
            activeConversationId = next.id
            prefs.edit().putString(KEY_ACTIVE_CONV_ID, next.id).apply()
            val charMatch = characters.firstOrNull { it.id == next.characterId } ?: activeCharacter
            activeCharacter = charMatch
            prefs.edit().putString(KEY_CHAR_ID, charMatch.id).apply()
            attachedImage = null
            error = null
            messages.clear()
            messages.addAll(next.messages)
            invalidateNativeConversation()
        }
        flushConversationsToDisk()
    }

    fun saveCharacter(character: RinCharacter) {
        sessionScope.launch {
            try {
                val updated = withContext(Dispatchers.IO) {
                    RinCharacterStore.saveCustomCharacter(ctx, character)
                }
                characters = updated
                val saved = updated.firstOrNull { it.id == character.id && !it.builtIn }
                    ?: updated.firstOrNull { it.name == character.name && !it.builtIn }
                if (saved != null) {
                    selectCharacter(saved)
                }
            } catch (e: Throwable) {
                error = e.message ?: "Could not save character"
            }
        }
    }

    fun deleteCharacter(id: String) {
        if (generating) return
        sessionScope.launch {
            try {
                val updated = withContext(Dispatchers.IO) {
                    RinCharacterStore.deleteCustomCharacter(ctx, id)
                }
                characters = updated
                if (activeCharacter.id == id) {
                    val fallback = updated.firstOrNull() ?: RinCharacterStore.builtIns.first()
                    activeCharacter = fallback
                    prefs.edit().putString(KEY_CHAR_ID, fallback.id).apply()
                    resetMessagesForCharacter(fallback)
                    updateActiveConversationMeta(
                        newCharacterId = fallback.id,
                        newTitle = fallback.name,
                        bumpTimestamp = false,
                    )
                    invalidateNativeConversation()
                }
            } catch (e: Throwable) {
                error = e.message ?: "Could not delete character"
            }
        }
    }

    fun importCharacterCard(uri: Uri) {
        sessionScope.launch {
            try {
                val res = withContext(Dispatchers.IO) { RinCharacterStore.importFromUri(ctx, uri) }
                res.onSuccess { card ->
                    val updated = withContext(Dispatchers.IO) {
                        RinCharacterStore.saveCustomCharacter(ctx, card)
                    }
                    characters = updated
                    val added = updated.firstOrNull { it.id == card.id } ?: card
                    selectCharacter(added)
                }.onFailure { err ->
                    error = err.message ?: "Could not import character card"
                }
            } catch (e: Throwable) {
                error = e.message ?: "Could not import character card"
            }
        }
    }

    fun updateSettings(
        newUserName: String,
        newBackend: RinBackend,
        newTemp: Float,
        newTopK: Int,
        newTopP: Float,
        newMaxTokens: Int,
        newSystemOverride: String,
        newAutoImagine: Boolean = autoImagine,
    ) {
        val backendChanged = newBackend != backend
        val userChanged = newUserName.trim().ifBlank { "User" } != userName
        userName = newUserName.trim().ifBlank { "User" }
        backend = newBackend
        temperature = newTemp
        topK = newTopK
        topP = newTopP
        maxTokens = newMaxTokens
        systemOverride = newSystemOverride.trim()
        autoImagine = newAutoImagine
        prefs.edit()
            .putString(KEY_USER_NAME, userName)
            .putString(KEY_BACKEND, backend.name)
            .putFloat(KEY_TEMP, temperature)
            .putInt(KEY_TOPK, topK)
            .putFloat(KEY_TOPP, topP)
            .putInt(KEY_MAX_TOKENS, maxTokens)
            .putString(KEY_SYSTEM_OVERRIDE, systemOverride)
            .putBoolean(KEY_AUTO_IMAGINE, autoImagine)
            .apply()
        conversationDirty = true
        if (userChanged && messages.size == 1 && messages.first().role == RinRole.CHARACTER) {
            resetMessagesForCharacter(activeCharacter)
            persistActiveConversation(bumpTimestamp = false)
        }
        if (backendChanged && loadedModelPath != null) {
            val current = models.firstOrNull { it.playablePath == loadedModelPath }
            if (current != null) loadModel(current)
        }
    }

    fun attachImage(uri: String) {
        sessionScope.launch {
            try {
                val path = withContext(Dispatchers.IO) {
                    runCatching {
                        val bytes = if (uri.startsWith("content://")) {
                            ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { it.readBytes() }
                        } else {
                            File(uri).readBytes()
                        }
                        bytes?.let { data ->
                            val dir = File(ctx.filesDir, "rinchat/attachments").apply { mkdirs() }
                            File(dir, "img_${System.currentTimeMillis()}.jpg").apply { writeBytes(data) }.absolutePath
                        }
                    }.getOrNull()
                }
                if (path != null) attachedImage = path else error = "Could not read selected image"
            } catch (e: Throwable) {
                error = e.message ?: "Could not read selected image"
            }
        }
    }

    fun detachImage() {
        attachedImage = null
    }

    fun newChat() {
        createConversation(activeCharacter)
    }

    fun send(text: String) {
        val clean = text.trim()
        val img = attachedImage
        if ((clean.isEmpty() && img == null) || generating || loadingModel) return
        val drawPrompt = extractSlashDrawPrompt(clean)
        if (drawPrompt != null) {
            error = null
            attachedImage = null
            messages += RinMessage(msgIds.getAndIncrement(), RinRole.USER, clean, imagePath = img)
            persistActiveConversation(bumpTimestamp = true)
            generateImage(drawPrompt, targetMessageId = null)
            return
        }
        if (engine == null) {
            error = "Load a local .litertlm model first (or use /draw <prompt>)"
            return
        }
        error = null
        attachedImage = null
        messages += RinMessage(msgIds.getAndIncrement(), RinRole.USER, clean, imagePath = img)
        persistActiveConversation(bumpTimestamp = true)
        streamReply(promptText = clean, imagePath = img)
    }

    fun generateImage(prompt: String, targetMessageId: Long? = null) {
        val cleanPrompt = prompt.trim()
        val host = canvasHost ?: return
        if (cleanPrompt.isEmpty() || generatingImage) return
        error = null
        generatingImage = true
        imageJob = sessionScope.launch {
            try {
                val (paths, errMsg) = withContext(Dispatchers.IO) {
                    if (host.rendering()) {
                        return@withContext emptyList<String>() to "An image render is already running"
                    }
                    val req = RunRequest.parse(
                        JSONObject().put("flow", "current").put("prompt", cleanPrompt).toString(),
                    )
                    val applied = runCatching {
                        val updated = applyOverrides(host.graph(), host.types, req, null) { _, _ -> "" }
                        host.edit { s -> s.copy(workflow = s.workflow.copy(graph = updated)) }
                    }
                    if (applied.isFailure) {
                        val fallbackApplied = runCatching {
                            var g = host.graph()
                            val promptHolders = g.nodes.filter { n ->
                                host.types[n.type]?.widgets?.any { it.name == "prompt" } == true
                            }
                            if (promptHolders.isEmpty()) throw applied.exceptionOrNull()!!
                            for (n in promptHolders) g = g.withParam(n.id, "prompt", cleanPrompt)
                            host.edit { s -> s.copy(workflow = s.workflow.copy(graph = g)) }
                        }
                        if (fallbackApplied.isFailure) {
                            val ex = fallbackApplied.exceptionOrNull()
                            return@withContext emptyList<String>() to (ex?.message ?: "Active flow cannot accept a prompt")
                        }
                    }

                    val refused = host.run()
                    if (refused != null) {
                        return@withContext emptyList<String>() to refused
                    }
                    val (runErr, _, pictures) = host.lastRun()
                    val saved = saveGeneratedBitmaps(pictures.values.toList())
                    saved to runErr
                }

                if (paths.isNotEmpty()) {
                    if (targetMessageId != null) {
                        val idx = messages.indexOfFirst { it.id == targetMessageId }
                        if (idx >= 0) {
                            val existing = messages[idx]
                            messages[idx] = existing.copy(
                                generatedImages = existing.generatedImages + paths,
                                imagePrompt = cleanPrompt,
                            )
                        } else {
                            messages += RinMessage(
                                id = msgIds.getAndIncrement(),
                                role = RinRole.CHARACTER,
                                text = "",
                                generatedImages = paths,
                                imagePrompt = cleanPrompt,
                            )
                        }
                    } else {
                        messages += RinMessage(
                            id = msgIds.getAndIncrement(),
                            role = RinRole.CHARACTER,
                            text = "",
                            generatedImages = paths,
                            imagePrompt = cleanPrompt,
                        )
                    }
                }
                if (errMsg != null) error = errMsg
                if (paths.isNotEmpty()) persistActiveConversation(bumpTimestamp = true)
            } catch (_: CancellationException) {
                // Cancelled cleanly
            } catch (e: Throwable) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                generatingImage = false
            }
        }
    }

    fun showPictures(bitmaps: List<Bitmap>) {
        if (bitmaps.isEmpty()) return
        sessionScope.launch {
            try {
                val paths = withContext(Dispatchers.IO) { saveGeneratedBitmaps(bitmaps) }
                if (paths.isNotEmpty()) {
                    messages += RinMessage(
                        id = msgIds.getAndIncrement(),
                        role = RinRole.CHARACTER,
                        text = "",
                        generatedImages = paths,
                    )
                    persistActiveConversation(bumpTimestamp = true)
                }
            } catch (e: Throwable) {
                android.util.Log.e("RinChatSession", "Failed to show pictures", e)
            }
        }
    }

    fun suggestImagePrompt(message: RinMessage): String {
        message.imagePrompt?.takeIf { it.isNotBlank() }?.let { return it }
        val clean = message.text
            .replace(Regex("""[*_`#>\[\]()]"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(180)
        return if (clean.isBlank()) activeCharacter.name else "${activeCharacter.name}, $clean"
    }

    fun regenerateLast() {
        if (generating || loadingModel || engine == null) return
        if (messages.lastOrNull()?.role == RinRole.CHARACTER) {
            messages.removeAt(messages.lastIndex)
        }
        val lastUserIdx = messages.indexOfLast { it.role == RinRole.USER }
        if (lastUserIdx < 0) return
        val lastUser = messages[lastUserIdx]
        while (messages.size > lastUserIdx + 1) {
            messages.removeAt(messages.lastIndex)
        }
        conversationDirty = true
        persistActiveConversation(bumpTimestamp = true)
        streamReply(promptText = lastUser.text, imagePath = lastUser.imagePath)
    }

    fun stop() {
        cancelRequested = true
        activeJob?.cancel()
        imageJob?.cancel()
        if (generatingImage) {
            runCatching { canvasHost?.cancelRun() }
        }
        val conv = conversation
        if (conv != null) {
            sessionScope.launch(Dispatchers.IO) { runCatching { conv.cancelProcess() } }
        }
        generating = false
        generatingImage = false
        loadingModel = false
    }

    fun onCleared() {
        com.abrah.nightmare.vlm.LiteRtPromptRunner.releaseIdleChatEngine = null
        stop()
        closeEngineAsync()
        runCatching { sessionScope.coroutineContext[Job]?.cancelChildren() }
    }

    private fun streamReply(promptText: String, imagePath: String?) {
        val activeEngine = engine ?: return
        cancelRequested = false
        generating = true
        val replyId = msgIds.getAndIncrement()
        messages += RinMessage(replyId, RinRole.CHARACTER, "")
        val replyIndex = messages.lastIndex

        activeJob = sessionScope.launch {
            val acc = StringBuilder()
            val startedMs = System.currentTimeMillis()
            try {
                withContext(Dispatchers.IO) {
                    val (existingConv, isDirty) = synchronized(engineLock) { conversation to conversationDirty }
                    val conv = if (existingConv == null || isDirty) {
                        val history = messages.dropLast(2).mapNotNull { m ->
                            if (m.text.isBlank()) null
                            else when (m.role) {
                                RinRole.USER -> Message.user(m.text)
                                RinRole.CHARACTER -> Message.model(m.text)
                            }
                        }
                        val systemText = buildFullSystemPrompt()
                        val cfg = ConversationConfig(
                            systemInstruction = Contents.of(systemText),
                            initialMessages = history,
                            samplerConfig = SamplerConfig(
                                topK = topK,
                                topP = topP.toDouble(),
                                temperature = temperature.toDouble(),
                            ),
                            maxOutputToken = maxTokens,
                        )
                        val created = activeEngine.createConversation(cfg)
                        val oldToClose = synchronized(engineLock) {
                            if (engine !== activeEngine) {
                                created
                            } else {
                                val prev = conversation
                                conversation = created
                                conversationDirty = false
                                prev
                            }
                        }
                        if (oldToClose !== created) {
                            runCatching { oldToClose?.close() }
                            created
                        } else {
                            runCatching { created.close() }
                            throw CancellationException("Engine changed")
                        }
                    } else {
                        existingConv
                    }

                    val contents = if (imagePath != null) {
                        Contents.of(
                            Content.ImageFile(imagePath),
                            Content.Text(promptText.ifBlank { "Describe this image." }),
                        )
                    } else {
                        Contents.of(promptText)
                    }

                    conv.sendMessageStream(contents)
                        .catch { err -> throw err }
                        .collect { msg ->
                            if (cancelRequested) throw CancellationException("Cancelled")
                            val delta = extractMessageText(msg)
                            if (delta.isNotEmpty()) {
                                acc.append(delta)
                                val displaySnapshot = stripPartialImageTag(acc.toString())
                                sessionScope.launch(Dispatchers.Main) {
                                    if (replyIndex < messages.size && messages[replyIndex].id == replyId) {
                                        messages[replyIndex] = messages[replyIndex].copy(text = displaySnapshot)
                                    }
                                }
                            }
                        }
                }
                val elapsedSec = ((System.currentTimeMillis() - startedMs).coerceAtLeast(1L)) / 1000.0
                val statsText = String.format(java.util.Locale.US, "%.1fs · %s", elapsedSec, backend.label)
                val (cleanText, imagePrompt) = parseReplyAndImageTag(acc.toString())
                if (replyIndex < messages.size && messages[replyIndex].id == replyId) {
                    if (cleanText.isEmpty() && imagePrompt.isNullOrBlank()) {
                        messages.removeAt(replyIndex)
                    } else {
                        messages[replyIndex] = messages[replyIndex].copy(
                            text = cleanText,
                            imagePrompt = imagePrompt,
                            stats = statsText,
                        )
                        if (autoImagine && !imagePrompt.isNullOrBlank() && canvasHost != null) {
                            generateImage(imagePrompt, targetMessageId = replyId)
                        }
                    }
                }
            } catch (_: CancellationException) {
                if (replyIndex < messages.size && messages[replyIndex].id == replyId && acc.isBlank()) {
                    messages.removeAt(replyIndex)
                }
            } catch (e: Throwable) {
                if (replyIndex < messages.size && messages[replyIndex].id == replyId && acc.isBlank()) {
                    messages.removeAt(replyIndex)
                }
                error = e.message ?: e.javaClass.simpleName
                conversationDirty = true
            } finally {
                generating = false
                persistActiveConversation(bumpTimestamp = true)
            }
        }
    }

    private fun buildFullSystemPrompt(): String {
        val base = activeCharacter.buildSystemPrompt(userName)
        val imagineNote = if (autoImagine && canvasHost != null) {
            "\n\nInline scene images: When the user asks for a picture, photo, or visual scene, or when an illustration adds to the moment, you may put a single tag [image: concise visual prompt describing subject, lighting, framing] at the end of your reply."
        } else {
            ""
        }
        val extra = if (systemOverride.isBlank()) "" else "\n\nExtra instructions:\n$systemOverride"
        return "$base$imagineNote$extra"
    }

    private fun saveGeneratedBitmaps(bitmaps: List<Bitmap>): List<String> {
        if (bitmaps.isEmpty()) return emptyList()
        val dir = File(ctx.filesDir, "rinchat/generated").apply { mkdirs() }
        val stamp = System.currentTimeMillis()
        return bitmaps.mapIndexedNotNull { idx, bmp ->
            runCatching {
                val f = File(dir, "rin_${stamp}_$idx.png")
                f.writeBytes(ImageStore.encodePng(bmp))
                f.absolutePath
            }.getOrNull()
        }
    }

    private fun extractSlashDrawPrompt(clean: String): String? {
        val lower = clean.lowercase()
        val prefix = when {
            lower.startsWith("/draw ") -> 6
            lower.startsWith("/imagine ") -> 9
            else -> return null
        }
        return clean.substring(prefix).trim().takeIf { it.isNotEmpty() }
    }

    private fun stripPartialImageTag(raw: String): String {
        val withoutClosed = IMAGE_TAG_RE.replace(raw, "").trimEnd()
        val openIdx = withoutClosed.lastIndexOf('[')
        if (openIdx >= 0) {
            val tail = withoutClosed.substring(openIdx).lowercase()
            if (tail.startsWith("[image") || tail.startsWith("[draw") || tail.startsWith("[img")) {
                return withoutClosed.substring(0, openIdx).trimEnd()
            }
        }
        return withoutClosed
    }

    private fun parseReplyAndImageTag(raw: String): Pair<String, String?> {
        val match = IMAGE_TAG_RE.findAll(raw).lastOrNull()
        val prompt = match?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
        val cleaned = IMAGE_TAG_RE.replace(raw, "").replace(Regex("""\n{3,}"""), "\n\n").trim()
        return cleaned to prompt
    }

    private fun extractMessageText(msg: Message): String {
        val parts = msg.contents.contents.mapNotNull { (it as? Content.Text)?.text }
        return if (parts.isNotEmpty()) parts.joinToString("") else ""
    }

    private fun resetMessagesForCharacter(character: RinCharacter) {
        messages.clear()
        val greeting = character.renderedGreeting(userName)
        if (greeting.isNotBlank()) {
            messages += RinMessage(msgIds.getAndIncrement(), RinRole.CHARACTER, greeting)
        }
    }

    private fun restoreOrCreateInitialConversation() {
        val loaded = runCatching { RinConversationStore.loadAll(ctx) }.getOrDefault(emptyList())
        val maxExistingId = loaded.asSequence()
            .flatMap { it.messages.asSequence() }
            .maxOfOrNull { it.id } ?: 0L
        msgIds.set((maxExistingId + 1L).coerceAtLeast(1L))
        val savedConvId = runCatching { prefs.getString(KEY_ACTIVE_CONV_ID, null) }.getOrNull()
        val chosen = loaded.firstOrNull { it.id == savedConvId } ?: loaded.firstOrNull()
        if (chosen != null) {
            conversations = loaded
            activeConversationId = chosen.id
            val charMatch = characters.firstOrNull { it.id == chosen.characterId } ?: activeCharacter
            activeCharacter = charMatch
            messages.clear()
            messages.addAll(chosen.messages)
        } else {
            resetMessagesForCharacter(activeCharacter)
            val created = RinConversation(
                id = RinConversationStore.newId(),
                characterId = activeCharacter.id,
                title = activeCharacter.name,
                updatedAtMs = System.currentTimeMillis(),
                messages = messages.toList(),
                customTitle = false,
            )
            conversations = listOf(created)
            activeConversationId = created.id
            prefs.edit().putString(KEY_ACTIVE_CONV_ID, created.id).apply()
            RinConversationStore.saveAll(ctx, conversations)
        }
    }

    private fun updateActiveConversationMeta(
        newCharacterId: String,
        newTitle: String,
        bumpTimestamp: Boolean,
    ) {
        val snapshotMsgs = messages.toList()
        val now = System.currentTimeMillis()
        val updated = conversations.map { c ->
            if (c.id == activeConversationId) {
                c.copy(
                    characterId = newCharacterId,
                    title = if (c.customTitle && c.title.isNotBlank()) c.title else newTitle,
                    updatedAtMs = if (bumpTimestamp) now else c.updatedAtMs,
                    messages = snapshotMsgs,
                )
            } else {
                c
            }
        }
        conversations = if (bumpTimestamp) updated.sortedByDescending { it.updatedAtMs } else updated
        flushConversationsToDisk()
    }

    private fun persistActiveConversation(bumpTimestamp: Boolean) {
        if (activeConversationId.isBlank()) return
        val snapshotMsgs = messages.toList()
        val now = System.currentTimeMillis()
        var found = false
        val updated = conversations.map { c ->
            if (c.id == activeConversationId) {
                found = true
                val charName = characters.firstOrNull { it.id == c.characterId }?.name ?: activeCharacter.name
                c.copy(
                    title = RinConversationStore.deriveTitle(
                        messages = snapshotMsgs,
                        characterName = charName,
                        existingTitle = c.title,
                        customTitle = c.customTitle,
                    ),
                    updatedAtMs = if (bumpTimestamp) now else c.updatedAtMs,
                    messages = snapshotMsgs,
                )
            } else {
                c
            }
        }
        val finalList = if (found) updated else {
            listOf(
                RinConversation(
                    id = activeConversationId,
                    characterId = activeCharacter.id,
                    title = RinConversationStore.deriveTitle(snapshotMsgs, activeCharacter.name),
                    updatedAtMs = now,
                    messages = snapshotMsgs,
                ),
            ) + updated
        }
        conversations = if (bumpTimestamp) finalList.sortedByDescending { it.updatedAtMs } else finalList
        flushConversationsToDisk()
    }

    private fun flushConversationsToDisk() {
        val snapshot = conversations
        sessionScope.launch(Dispatchers.IO) {
            RinConversationStore.saveAll(ctx, snapshot)
        }
    }

    private fun invalidateNativeConversation() {
        val old = synchronized(engineLock) {
            val prev = conversation
            conversation = null
            conversationDirty = true
            prev
        }
        if (old != null) {
            sessionScope.launch(Dispatchers.IO) { runCatching { old.close() } }
        }
    }

    private fun closeEngineSync() {
        val (c, e) = synchronized(engineLock) {
            val pair = conversation to engine
            conversation = null
            engine = null
            conversationDirty = true
            pair
        }
        runCatching { c?.close() }
        runCatching { e?.close() }
    }

    private fun closeEngineAsync() {
        val (c, e) = synchronized(engineLock) {
            val pair = conversation to engine
            conversation = null
            engine = null
            conversationDirty = true
            pair
        }
        if (c != null || e != null) {
            sessionScope.launch(Dispatchers.IO) {
                runCatching { c?.close() }
                runCatching { e?.close() }
            }
        }
    }

    companion object {
        private val IMAGE_TAG_RE = Regex("""\[\s*(?:image|draw|img)\s*:\s*([^\]]+)\]""", RegexOption.IGNORE_CASE)
        private const val PREFS = "rinchat_prefs"
        private const val KEY_CHAR_ID = "char_id"
        private const val KEY_ACTIVE_CONV_ID = "active_conversation_id"
        private const val KEY_USER_NAME = "user_name"
        private const val KEY_SYSTEM_OVERRIDE = "system_override"
        private const val KEY_BACKEND = "backend"
        private const val KEY_TEMP = "temp"
        private const val KEY_TOPK = "topk"
        private const val KEY_TOPP = "topp"
        private const val KEY_MAX_TOKENS = "max_tokens"
        private const val KEY_AUTO_IMAGINE = "auto_imagine"
        private const val KEY_LAST_MODEL_PATH = "last_model_path"
    }
}
