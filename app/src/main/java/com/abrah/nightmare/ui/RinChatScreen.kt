package com.abrah.nightmare.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abrah.nightmare.R
import com.abrah.nightmare.canvas.RunLogState
import com.abrah.nightmare.rinchat.RinChatSession
import com.abrah.nightmare.rinchat.RinMessage
import com.abrah.nightmare.rinchat.RinRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun RinChatScreen(
    session: RinChatSession,
    modifier: Modifier = Modifier,
    runLog: RunLogState? = null,
    runAspect: Float = 1f,
) {
    var showModels by rememberSaveable { mutableStateOf(false) }
    var showCharacters by rememberSaveable { mutableStateOf(false) }
    var showConversations by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var drawForMessage by remember { mutableStateOf<Pair<Long?, String>?>(null) }

    val pickModelLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) session.importModelFile(uri)
    }

    val scanFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) session.scanFolder(uri)
    }

    val importCardLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) session.importCharacterCard(uri)
    }

    val pickImage = com.abrah.nightmare.canvas.rememberImagePick(onPicked = session::attachImage)

    if (showModels) {
        RinModelsDialog(
            models = session.models,
            loadedModelPath = session.loadedModelPath,
            loadingModel = session.loadingModel,
            generating = session.generating,
            backend = session.backend,
            stageProgress = session.stageProgress,
            onSelectBackend = { b ->
                session.updateSettings(
                    session.userName,
                    b,
                    session.temperature,
                    session.topK,
                    session.topP,
                    session.maxTokens,
                    session.systemOverride,
                )
            },
            onPickFile = { pickModelLauncher.launch(arrayOf("*/*")) },
            onScanFolder = { scanFolderLauncher.launch(null) },
            onRefresh = { session.refreshModels(autoRestoreLast = false) },
            onLoadModel = { entry ->
                session.loadModel(entry)
                if (!entry.needsStaging) showModels = false
            },
            onCancelLoad = session::stop,
            onDeleteModel = session::deleteModel,
            onDismiss = { showModels = false },
        )
    }

    if (showCharacters) {
        RinCharactersDialog(
            characters = session.characters,
            activeCharacterId = session.activeCharacter.id,
            generating = session.generating || session.generatingImage,
            onSelect = session::selectCharacter,
            onSave = session::saveCharacter,
            onDelete = session::deleteCharacter,
            onImportCard = { importCardLauncher.launch(arrayOf("application/json", "image/png", "*/*")) },
            onDismiss = { showCharacters = false },
        )
    }

    if (showConversations) {
        RinConversationsDialog(
            conversations = session.conversations,
            characters = session.characters,
            activeConversationId = session.activeConversationId,
            activeCharacter = session.activeCharacter,
            busy = session.generating || session.generatingImage,
            onSelectConversation = { id ->
                session.selectConversation(id)
                showConversations = false
            },
            onNewConversation = { character ->
                session.createConversation(character)
                showConversations = false
            },
            onRenameConversation = session::renameConversation,
            onDeleteConversation = session::deleteConversation,
            onDismiss = { showConversations = false },
        )
    }

    if (showSettings) {
        RinSettingsDialog(
            userName = session.userName,
            backend = session.backend,
            temperature = session.temperature,
            topK = session.topK,
            topP = session.topP,
            maxTokens = session.maxTokens,
            systemOverride = session.systemOverride,
            autoImagine = session.autoImagine,
            onSave = session::updateSettings,
            onDismiss = { showSettings = false },
        )
    }

    drawForMessage?.let { (targetId, initialPrompt) ->
        RinImagePromptDialog(
            initialPrompt = initialPrompt,
            onGenerate = { prompt -> session.generateImage(prompt, targetMessageId = targetId) },
            onDismiss = { drawForMessage = null },
        )
    }

    Column(modifier.fillMaxSize()) {
        RinHeaderBar(
            characterName = session.activeCharacter.name,
            loadedModelName = session.loadedModelName,
            backendLabel = session.backend.label,
            conversationCount = session.conversations.size,
            loadingModel = session.loadingModel,
            generating = session.generating || session.generatingImage,
            onOpenCharacters = { showCharacters = true },
            onOpenConversations = { showConversations = true },
            onOpenModels = {
                session.refreshModels(autoRestoreLast = false)
                showModels = true
            },
            onOpenSettings = { showSettings = true },
        )

        session.error?.let { msg ->
            ErrorNotice(
                text = msg,
                modifier = Modifier.fillMaxWidth().padding(top = Space.xs),
                onClose = session::dismissError,
            )
        }

        session.stageProgress?.let { prog ->
            Box(Modifier.fillMaxWidth().padding(top = Space.s)) {
                StagingProgressCard(prog, session::stop)
            }
        }

        if (session.loadedModelPath == null && session.stageProgress == null) {
            RinNoModelBanner(
                loading = session.loadingModel,
                discoveredCount = session.models.size,
                onPickFile = { pickModelLauncher.launch(arrayOf("*/*")) },
                onScanFolder = { scanFolderLauncher.launch(null) },
                onOpenModels = {
                    session.refreshModels(autoRestoreLast = false)
                    showModels = true
                },
            )
        }

        RinMessageList(
            conversationId = session.activeConversationId,
            messages = session.messages,
            characterName = session.activeCharacter.name,
            busy = session.generating || session.loadingModel,
            generatingImage = session.generatingImage,
            runLog = runLog,
            runAspect = runAspect,
            canRegenerate = !session.generating && !session.loadingModel && session.loadedModelPath != null &&
                session.messages.any { it.role == RinRole.USER },
            onRegenerate = session::regenerateLast,
            onDrawForMessage = { msg ->
                drawForMessage = msg.id to session.suggestImagePrompt(msg)
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )

        session.attachedImage?.let { path ->
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))) {
                    RinChatPicture(path)
                }
                HintIconButton(onClick = session::detachImage, hint = stringResource(R.string.rinchat_detach_image)) {
                    Icon(Icons.Filled.Close, contentDescription = null)
                }
            }
        }

        RinComposerBar(
            busy = session.generating || session.generatingImage,
            loadingModel = session.loadingModel,
            hasAttachment = session.attachedImage != null,
            onAttach = pickImage,
            onSend = session::send,
            onStop = session::stop,
        )
    }
}

@Composable
private fun RinHeaderBar(
    characterName: String,
    loadedModelName: String?,
    backendLabel: String,
    conversationCount: Int,
    loadingModel: Boolean,
    generating: Boolean,
    onOpenCharacters: () -> Unit,
    onOpenConversations: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.xs),
    ) {
        Surface(
            onClick = onOpenCharacters,
            modifier = Modifier.heightIn(min = 48.dp).testTag("rinchat_character_button"),
            shape = RoundedCornerShape(Radius.control),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Filled.Person,
                    contentDescription = null,
                    tint = MaterialTheme.studio.accentText,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    characterName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 104.dp),
                )
            }
        }

        Surface(
            onClick = onOpenModels,
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("rinchat_model_button"),
            shape = RoundedCornerShape(Radius.control),
            color = if (loadedModelName != null) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            else MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(
                1.dp,
                if (loadedModelName != null) MaterialTheme.studio.accentText else MaterialTheme.colorScheme.outline,
            ),
        ) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    CubeIcon,
                    contentDescription = null,
                    tint = if (loadedModelName != null) MaterialTheme.studio.accentText
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = when {
                        loadingModel -> stringResource(R.string.rinchat_loading_model)
                        loadedModelName != null -> "${loadedModelName.substringBeforeLast('.')} · $backendLabel"
                        else -> stringResource(R.string.rinchat_pick_model_short)
                    },
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Surface(
            onClick = onOpenConversations,
            enabled = !generating,
            modifier = Modifier
                .widthIn(min = 48.dp)
                .heightIn(min = 48.dp)
                .testTag("rinchat_conversations_button"),
            shape = RoundedCornerShape(Radius.control),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    AgentIcon,
                    contentDescription = stringResource(R.string.rinchat_conversations_title),
                    tint = MaterialTheme.studio.accentText,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = conversationCount.coerceAtLeast(1).toString(),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }

        HintIconButton(
            onClick = onOpenSettings,
            hint = stringResource(R.string.rinchat_settings_title),
            enabled = !generating,
            modifier = Modifier.testTag("rinchat_settings_button"),
        ) {
            Icon(Icons.Filled.Settings, contentDescription = null)
        }
    }
}

@Composable
private fun RinNoModelBanner(
    loading: Boolean,
    discoveredCount: Int,
    onPickFile: () -> Unit,
    onScanFolder: () -> Unit,
    onOpenModels: () -> Unit,
) {
    StudioCard(Modifier.padding(top = Space.s)) {
        Text(
            stringResource(R.string.rinchat_welcome_title),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            stringResource(R.string.rinchat_welcome_body),
            style = NoteTextStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                StudioButton(
                    onClick = onPickFile,
                    modifier = Modifier.fillMaxWidth().testTag("rinchat_banner_pick_file"),
                ) {
                    Text(stringResource(R.string.rinchat_pick_model_file))
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    StudioOutlinedButton(
                        onClick = onScanFolder,
                        modifier = Modifier.weight(1f).testTag("rinchat_banner_scan_usb"),
                    ) {
                        Text(
                            stringResource(R.string.rinchat_scan_usb_short),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (discoveredCount > 0) {
                        StudioTonalButton(
                            onClick = onOpenModels,
                            modifier = Modifier.weight(1f).testTag("rinchat_banner_browse_found"),
                        ) {
                            Text(
                                stringResource(R.string.rinchat_found_count, discoveredCount),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RinMessageList(
    conversationId: String,
    messages: List<RinMessage>,
    characterName: String,
    busy: Boolean,
    generatingImage: Boolean,
    runLog: RunLogState?,
    runAspect: Float,
    canRegenerate: Boolean,
    onRegenerate: () -> Unit,
    onDrawForMessage: (RinMessage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    var follow by remember(conversationId) { mutableStateOf(true) }
    val dragging by listState.interactionSource.collectIsDraggedAsState()
    val countState by rememberUpdatedState(messages.size)
    val live = runLog?.takeIf { it.running }

    LaunchedEffect(conversationId) {
        follow = true
        if (messages.isNotEmpty()) {
            runCatching { listState.scrollToItem((messages.size - 1).coerceAtLeast(0)) }
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { dragging to listState.canScrollForward }.collect { (drag, more) ->
            if (!more) follow = true else if (drag) follow = false
        }
    }

    val lastTextLen = messages.lastOrNull()?.text?.length ?: 0
    val lastImgCount = messages.lastOrNull()?.generatedImages?.size ?: 0
    LaunchedEffect(conversationId, messages.size, lastTextLen, lastImgCount, busy, live?.lines?.size) {
        if (follow && countState > 0) {
            val extra = (if (live != null) 1 else 0) + (if (busy) 1 else 0)
            val target = (countState - 1 + extra).coerceAtLeast(0)
            runCatching { listState.animateScrollToItem(target) }
        }
    }

    val lastCharIdx = messages.indexOfLast { it.role == RinRole.CHARACTER }

    LazyColumn(
        modifier = modifier.padding(top = Space.s),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        itemsIndexed(messages, key = { _, m -> m.id }) { idx, msg ->
            when (msg.role) {
                RinRole.USER -> RinUserBubble(msg)
                RinRole.CHARACTER -> RinCharacterCard(
                    message = msg,
                    characterName = characterName,
                    showRegenerate = idx == lastCharIdx && canRegenerate,
                    canDraw = !generatingImage && !busy,
                    onRegenerate = onRegenerate,
                    onDraw = { onDrawForMessage(msg) },
                )
            }
        }
        if (live != null) {
            item(key = "rinchat_runframe") {
                com.abrah.nightmare.canvas.RunFrame(live, runAspect, Modifier.fillMaxWidth())
            }
        }
        if (busy && live == null && messages.lastOrNull()?.text.isNullOrBlank()) {
            item(key = "rinchat_busy") {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = Space.s))
            }
        }
    }
}

@Composable
private fun RinUserBubble(message: RinMessage) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
        message.imagePath?.let { path ->
            Box(Modifier.widthIn(max = 260.dp).padding(bottom = Space.xs)) {
                RinChatPicture(path)
            }
        }
        if (message.text.isNotBlank()) {
            Text(
                message.text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
            CopyAction(message.text)
        }
    }
}

@Composable
private fun RinCharacterCard(
    message: RinMessage,
    characterName: String,
    showRegenerate: Boolean,
    canDraw: Boolean,
    onRegenerate: () -> Unit,
    onDraw: () -> Unit,
) {
    if (message.text.isBlank() && message.generatedImages.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(start = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                characterName,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.studio.accentText,
            )
            message.stats?.let { st ->
                Text(
                    st,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            for (imgPath in message.generatedImages) {
                RinChatPicture(imgPath)
            }
            if (message.text.isNotBlank()) {
                MarkdownText(message.text, Modifier.fillMaxWidth())
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (message.text.isNotBlank()) {
                CopyAction(message.text)
            }
            if (canDraw && message.text.isNotBlank()) {
                StudioTextButton(
                    onClick = onDraw,
                    modifier = Modifier.testTag("rinchat_draw_scene_${message.id}"),
                ) {
                    Text(stringResource(R.string.rinchat_draw_scene))
                }
            }
            if (showRegenerate) {
                StudioTextButton(
                    onClick = onRegenerate,
                    modifier = Modifier.testTag("rinchat_regenerate"),
                ) {
                    Text(stringResource(R.string.rinchat_regenerate))
                }
            }
        }
    }
}

@Composable
private fun RinChatPicture(path: String) {
    val bmp by produceState<ImageBitmap?>(null, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, o)
                var s = 1
                while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= 1024) s *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap()
            }.getOrNull()
        }
    }
    bmp?.let {
        Image(it, contentDescription = null, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)))
    }
}

@Composable
private fun RinComposerBar(
    busy: Boolean,
    loadingModel: Boolean,
    hasAttachment: Boolean,
    onAttach: () -> Unit,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = Space.s)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HintIconButton(
            onClick = onAttach,
            hint = stringResource(R.string.rinchat_attach_image),
            enabled = !busy && !loadingModel,
            modifier = Modifier.testTag("rinchat_attach_button"),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextField(
            value = text,
            onValueChange = { text = it },
            placeholder = { Text(stringResource(R.string.rinchat_input_hint)) },
            maxLines = 5,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                disabledContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.weight(1f).testTag("rinchat_input"),
        )
        val canSend = text.isNotBlank() || hasAttachment
        HintFilledIconButton(
            hint = stringResource(if (busy) R.string.rinchat_stop else R.string.rinchat_send),
            onClick = {
                if (busy) onStop()
                else {
                    onSend(text)
                    text = ""
                }
            },
            enabled = busy || (!loadingModel && canSend),
            modifier = Modifier.testTag("rinchat_send_button"),
        ) {
            if (busy) {
                Icon(StopIcon, contentDescription = null, modifier = Modifier.size(18.dp))
            } else {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(20.dp))
            }
        }
    }
}
