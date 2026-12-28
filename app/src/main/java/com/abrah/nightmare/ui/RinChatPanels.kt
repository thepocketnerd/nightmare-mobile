package com.abrah.nightmare.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.abrah.nightmare.R
import com.abrah.nightmare.rinchat.RinBackend
import com.abrah.nightmare.rinchat.RinCharacter
import com.abrah.nightmare.rinchat.RinConversation
import com.abrah.nightmare.rinchat.RinConversationStore
import com.abrah.nightmare.rinchat.RinModelEntry
import com.abrah.nightmare.rinchat.RinModelSource
import com.abrah.nightmare.rinchat.RinStageProgress
import kotlin.math.roundToInt

@Composable
internal fun RinModelsDialog(
    models: List<RinModelEntry>,
    loadedModelPath: String?,
    loadingModel: Boolean,
    generating: Boolean,
    backend: RinBackend,
    stageProgress: RinStageProgress?,
    onSelectBackend: (RinBackend) -> Unit,
    onPickFile: () -> Unit,
    onScanFolder: () -> Unit,
    onRefresh: () -> Unit,
    onLoadModel: (RinModelEntry) -> Unit,
    onCancelLoad: () -> Unit,
    onDeleteModel: (RinModelEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    var deletingEntry by remember { mutableStateOf<RinModelEntry?>(null) }

    deletingEntry?.let { entry ->
        ConfirmDelete(
            title = stringResource(R.string.rinchat_delete_model_title, entry.name),
            body = stringResource(R.string.rinchat_delete_model_body),
            onConfirm = { onDeleteModel(entry) },
            onDismiss = { deletingEntry = null },
        )
    }

    RinModalDialog(
        title = stringResource(R.string.rinchat_models_title),
        onDismiss = onDismiss,
        actions = {
            StudioOutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().testTag("rinchat_models_close"),
            ) {
                Text(stringResource(R.string.close))
            }
        },
    ) {
        Text(
            stringResource(R.string.rinchat_models_hint),
            style = NoteTextStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SectionHeading(stringResource(R.string.rinchat_backend_title))
        BackendSelectorRow(
            selected = backend,
            enabled = !loadingModel && !generating,
            onSelect = onSelectBackend,
        )

        DialogButtonStack {
            StudioButton(
                onClick = onPickFile,
                enabled = !loadingModel && !generating,
                modifier = Modifier.fillMaxWidth().testTag("rinchat_pick_model_file"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(Space.s))
                Text(stringResource(R.string.rinchat_pick_model_file))
            }
            StudioOutlinedButton(
                onClick = onScanFolder,
                enabled = !loadingModel && !generating,
                modifier = Modifier.fillMaxWidth().testTag("rinchat_scan_folder"),
            ) {
                Icon(ModelsIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(Space.s))
                Text(stringResource(R.string.rinchat_scan_folder))
            }
        }

        stageProgress?.let { prog ->
            StagingProgressCard(prog, onCancelLoad)
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionHeading(stringResource(R.string.rinchat_discovered_title))
            Spacer(Modifier.weight(1f))
            StudioTextButton(
                onClick = onRefresh,
                enabled = !loadingModel,
                modifier = Modifier.testTag("rinchat_refresh_models"),
            ) {
                Text(stringResource(R.string.rinchat_refresh))
            }
        }

        if (models.isEmpty()) {
            StudioCard {
                Text(
                    stringResource(R.string.rinchat_no_models_found),
                    style = NoteTextStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
                for (entry in models) {
                    val isLoaded = entry.playablePath != null && entry.playablePath == loadedModelPath
                    val sourceLabel = when {
                        entry.stagedPath != null && entry.source == RinModelSource.USB_OR_SAF ->
                            stringResource(R.string.rinchat_source_staged)
                        entry.source == RinModelSource.APP_STORAGE ->
                            stringResource(R.string.rinchat_source_app)
                        entry.source == RinModelSource.LOCAL_FILE ->
                            stringResource(R.string.rinchat_source_local)
                        else ->
                            stringResource(R.string.rinchat_source_usb)
                    }
                    val sizeText = formatRinBytes(entry.sizeBytes)
                    val meta = if (sizeText.isNotEmpty()) "$sourceLabel · $sizeText" else sourceLabel

                    StudioCard(selected = isLoaded) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.s),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    entry.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    meta,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (entry.stagedPath != null || entry.source == RinModelSource.APP_STORAGE || entry.safUri != null) {
                                HintIconButton(
                                    onClick = { deletingEntry = entry },
                                    hint = stringResource(R.string.delete),
                                    enabled = !loadingModel && !generating,
                                ) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }

                        if (isLoaded) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(
                                    Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.studio.success,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(
                                    stringResource(R.string.rinchat_model_loaded_badge),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.studio.success,
                                )
                            }
                        } else {
                            StudioButton(
                                onClick = { onLoadModel(entry) },
                                enabled = !loadingModel && !generating,
                                modifier = Modifier.fillMaxWidth().testTag("rinchat_load_model_${entry.name}"),
                            ) {
                                Text(
                                    stringResource(
                                        if (entry.needsStaging) R.string.rinchat_import_and_load
                                        else R.string.rinchat_load_model,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StagingProgressCard(
    progress: RinStageProgress,
    onCancel: () -> Unit,
) {
    StudioCard(selected = true) {
        Text(
            stringResource(R.string.rinchat_staging_file, progress.fileName),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (progress.totalBytes > 0L) {
            LinearProgressIndicator(
                progress = { progress.fraction },
                modifier = Modifier.fillMaxWidth(),
            )
            val pct = (progress.fraction * 100f).roundToInt()
            Text(
                "${formatRinBytes(progress.copiedBytes)} / ${formatRinBytes(progress.totalBytes)} ($pct%)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                formatRinBytes(progress.copiedBytes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        StudioOutlinedButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth().testTag("rinchat_cancel_staging"),
        ) {
            Text(stringResource(R.string.cancel))
        }
    }
}

@Composable
internal fun RinCharactersDialog(
    characters: List<RinCharacter>,
    activeCharacterId: String,
    generating: Boolean,
    onSelect: (RinCharacter) -> Unit,
    onSave: (RinCharacter) -> Unit,
    onDelete: (String) -> Unit,
    onImportCard: () -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by remember { mutableStateOf<RinCharacter?>(null) }
    var deleting by remember { mutableStateOf<RinCharacter?>(null) }

    editing?.let { initial ->
        RinCharacterEditorDialog(
            initial = initial,
            onSave = { updated ->
                onSave(updated)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }

    deleting?.let { target ->
        ConfirmDelete(
            title = stringResource(R.string.rinchat_delete_char_title, target.name),
            body = stringResource(R.string.rinchat_delete_char_body),
            onConfirm = { onDelete(target.id) },
            onDismiss = { deleting = null },
        )
    }

    RinModalDialog(
        title = stringResource(R.string.rinchat_characters_title),
        onDismiss = onDismiss,
        actions = {
            StudioOutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().testTag("rinchat_characters_close"),
            ) {
                Text(stringResource(R.string.close))
            }
        },
    ) {
        DialogButtonStack {
            StudioButton(
                onClick = {
                    editing = RinCharacter(
                        id = "",
                        name = "",
                        tagline = "",
                        personality = "",
                        scenario = "",
                        greeting = "",
                        systemOverride = "",
                        builtIn = false,
                    )
                },
                enabled = !generating,
                modifier = Modifier.fillMaxWidth().testTag("rinchat_new_character"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(Space.s))
                Text(stringResource(R.string.rinchat_new_character))
            }
            StudioOutlinedButton(
                onClick = onImportCard,
                enabled = !generating,
                modifier = Modifier.fillMaxWidth().testTag("rinchat_import_card"),
            ) {
                Text(stringResource(R.string.rinchat_import_card))
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
            for (c in characters) {
                val active = c.id == activeCharacterId
                StudioCard(
                    selected = active,
                    onClick = if (!generating) {
                        {
                            onSelect(c)
                            onDismiss()
                        }
                    } else null,
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(c.name, style = MaterialTheme.typography.titleMedium)
                                if (active) {
                                    Text(
                                        stringResource(R.string.rinchat_active_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.studio.accentText,
                                    )
                                }
                            }
                            if (c.tagline.isNotBlank()) {
                                Text(
                                    c.tagline,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (!c.builtIn) {
                            HintIconButton(
                                onClick = { editing = c },
                                hint = stringResource(R.string.rinchat_edit_character),
                                enabled = !generating,
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = null)
                            }
                            HintIconButton(
                                onClick = { deleting = c },
                                hint = stringResource(R.string.delete),
                                enabled = !generating,
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RinConversationsDialog(
    conversations: List<RinConversation>,
    characters: List<RinCharacter>,
    activeConversationId: String,
    activeCharacter: RinCharacter,
    busy: Boolean,
    onSelectConversation: (String) -> Unit,
    onNewConversation: (RinCharacter) -> Unit,
    onRenameConversation: (String, String) -> Unit,
    onDeleteConversation: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var deleting by remember { mutableStateOf<RinConversation?>(null) }
    var renaming by remember { mutableStateOf<RinConversation?>(null) }

    deleting?.let { target ->
        ConfirmDelete(
            title = stringResource(R.string.rinchat_delete_conv_title, target.title),
            body = stringResource(R.string.rinchat_delete_conv_body),
            onConfirm = { onDeleteConversation(target.id) },
            onDismiss = { deleting = null },
        )
    }

    renaming?.let { target ->
        RinRenameConversationDialog(
            initialTitle = target.title,
            onSave = { updated ->
                onRenameConversation(target.id, updated)
                renaming = null
            },
            onDismiss = { renaming = null },
        )
    }

    RinModalDialog(
        title = stringResource(R.string.rinchat_conversations_title),
        onDismiss = onDismiss,
        actions = {
            StudioOutlinedButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth().testTag("rinchat_conversations_close"),
            ) {
                Text(stringResource(R.string.close))
            }
        },
    ) {
        StudioButton(
            onClick = { onNewConversation(activeCharacter) },
            enabled = !busy,
            modifier = Modifier.fillMaxWidth().testTag("rinchat_new_conversation"),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Space.s))
            Text(stringResource(R.string.rinchat_new_chat_with, activeCharacter.name))
        }

        SectionHeading(stringResource(R.string.rinchat_start_with_character))
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Space.s),
        ) {
            for (c in characters) {
                Surface(
                    onClick = { onNewConversation(c) },
                    enabled = !busy,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("rinchat_new_conv_char_${c.id}"),
                    shape = RoundedCornerShape(Radius.control),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = null,
                            tint = MaterialTheme.studio.accentText,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(c.name, style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }

        SectionHeading(stringResource(R.string.rinchat_saved_conversations))
        Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
            for (conv in conversations) {
                val active = conv.id == activeConversationId
                val charName = characters.firstOrNull { it.id == conv.characterId }?.name ?: conv.characterId
                val msgCount = conv.messages.size
                val preview = RinConversationStore.lastPreview(conv.messages)
                StudioCard(
                    selected = active,
                    onClick = if (!busy) {
                        { onSelectConversation(conv.id) }
                    } else null,
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    conv.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (active) {
                                    Text(
                                        stringResource(R.string.rinchat_active_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.studio.accentText,
                                    )
                                }
                            }
                            Text(
                                stringResource(R.string.rinchat_conv_meta, charName, msgCount),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.studio.accentText,
                            )
                            if (preview.isNotBlank()) {
                                Text(
                                    preview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        HintIconButton(
                            onClick = { renaming = conv },
                            hint = stringResource(R.string.rinchat_rename_conv),
                            enabled = !busy,
                            modifier = Modifier.testTag("rinchat_rename_conv_${conv.id}"),
                        ) {
                            Icon(Icons.Filled.Edit, contentDescription = null)
                        }
                        HintIconButton(
                            onClick = { deleting = conv },
                            hint = stringResource(R.string.delete),
                            enabled = !busy || !active,
                            modifier = Modifier.testTag("rinchat_delete_conv_${conv.id}"),
                        ) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RinRenameConversationDialog(
    initialTitle: String,
    onSave: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    RinModalDialog(
        title = stringResource(R.string.rinchat_rename_conv),
        onDismiss = onDismiss,
        actions = {
            DialogButtonStack {
                StudioButton(
                    onClick = { onSave(title) },
                    enabled = title.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("rinchat_rename_conv_save"),
                ) {
                    Text(stringResource(R.string.save))
                }
                StudioOutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        },
    ) {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            singleLine = true,
            label = { Text(stringResource(R.string.rinchat_conv_title_label)) },
            modifier = Modifier.fillMaxWidth().testTag("rinchat_rename_conv_input"),
        )
    }
}

@Composable
internal fun RinCharacterEditorDialog(
    initial: RinCharacter,
    onSave: (RinCharacter) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial.name) }
    var tagline by remember(initial) { mutableStateOf(initial.tagline) }
    var personality by remember(initial) { mutableStateOf(initial.personality) }
    var scenario by remember(initial) { mutableStateOf(initial.scenario) }
    var greeting by remember(initial) { mutableStateOf(initial.greeting) }
    var systemOverride by remember(initial) { mutableStateOf(initial.systemOverride) }

    RinModalDialog(
        title = stringResource(
            if (initial.id.isBlank()) R.string.rinchat_new_character else R.string.rinchat_edit_character,
        ),
        onDismiss = onDismiss,
        actions = {
            DialogButtonStack {
                StudioButton(
                    onClick = {
                        onSave(
                            initial.copy(
                                name = name.trim(),
                                tagline = tagline.trim(),
                                personality = personality.trim(),
                                scenario = scenario.trim(),
                                greeting = greeting.trim(),
                                systemOverride = systemOverride.trim(),
                                builtIn = false,
                            ),
                        )
                    },
                    enabled = name.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("rinchat_save_character"),
                ) {
                    Text(stringResource(R.string.save))
                }
                StudioOutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        },
    ) {
        Text(
            stringResource(R.string.rinchat_template_hint),
            style = NoteTextStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            singleLine = true,
            label = { Text(stringResource(R.string.rinchat_char_name)) },
            modifier = Modifier.fillMaxWidth().testTag("rinchat_char_name_input"),
        )
        OutlinedTextField(
            value = tagline,
            onValueChange = { tagline = it },
            singleLine = true,
            label = { Text(stringResource(R.string.rinchat_char_tagline)) },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = personality,
            onValueChange = { personality = it },
            minLines = 3,
            maxLines = 6,
            label = { Text(stringResource(R.string.rinchat_char_personality)) },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = scenario,
            onValueChange = { scenario = it },
            minLines = 2,
            maxLines = 5,
            label = { Text(stringResource(R.string.rinchat_char_scenario)) },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = greeting,
            onValueChange = { greeting = it },
            minLines = 2,
            maxLines = 5,
            label = { Text(stringResource(R.string.rinchat_char_greeting)) },
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = systemOverride,
            onValueChange = { systemOverride = it },
            minLines = 2,
            maxLines = 5,
            label = { Text(stringResource(R.string.rinchat_char_system)) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
internal fun RinSettingsDialog(
    userName: String,
    backend: RinBackend,
    temperature: Float,
    topK: Int,
    topP: Float,
    maxTokens: Int,
    systemOverride: String,
    autoImagine: Boolean,
    onSave: (String, RinBackend, Float, Int, Float, Int, String, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember(userName) { mutableStateOf(userName) }
    var pickedBackend by remember(backend) { mutableStateOf(backend) }
    var temp by remember(temperature) { mutableFloatStateOf(temperature) }
    var k by remember(topK) { mutableIntStateOf(topK) }
    var p by remember(topP) { mutableFloatStateOf(topP) }
    var maxTok by remember(maxTokens) { mutableIntStateOf(maxTokens) }
    var override by remember(systemOverride) { mutableStateOf(systemOverride) }
    var imagine by remember(autoImagine) { mutableStateOf(autoImagine) }

    RinModalDialog(
        title = stringResource(R.string.rinchat_settings_title),
        onDismiss = onDismiss,
        actions = {
            DialogButtonStack {
                StudioButton(
                    onClick = {
                        onSave(name, pickedBackend, temp, k, p, maxTok, override, imagine)
                        onDismiss()
                    },
                    modifier = Modifier.fillMaxWidth().testTag("rinchat_save_settings"),
                ) {
                    Text(stringResource(R.string.save))
                }
                StudioOutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        },
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            singleLine = true,
            label = { Text(stringResource(R.string.rinchat_user_name)) },
            modifier = Modifier.fillMaxWidth().testTag("rinchat_user_name_input"),
        )

        SectionHeading(stringResource(R.string.rinchat_backend_title))
        BackendSelectorRow(
            selected = pickedBackend,
            enabled = true,
            onSelect = { pickedBackend = it },
        )

        RinSliderRow(
            label = stringResource(R.string.rinchat_temperature, String.format("%.2f", temp)),
            value = temp,
            range = 0.0f..1.5f,
            onValueChange = { temp = (it * 20f).roundToInt() / 20f },
        )
        RinSliderRow(
            label = stringResource(R.string.rinchat_top_k, k),
            value = k.toFloat(),
            range = 1f..100f,
            onValueChange = { k = it.roundToInt().coerceIn(1, 100) },
        )
        RinSliderRow(
            label = stringResource(R.string.rinchat_top_p, String.format("%.2f", p)),
            value = p,
            range = 0.1f..1.0f,
            onValueChange = { p = (it * 20f).roundToInt() / 20f },
        )
        RinSliderRow(
            label = stringResource(R.string.rinchat_max_tokens, maxTok),
            value = maxTok.toFloat(),
            range = 256f..4096f,
            onValueChange = { maxTok = ((it / 128f).roundToInt() * 128).coerceIn(256, 4096) },
        )

        OutlinedTextField(
            value = override,
            onValueChange = { override = it },
            minLines = 2,
            maxLines = 5,
            label = { Text(stringResource(R.string.rinchat_system_override)) },
            placeholder = { Text(stringResource(R.string.rinchat_system_override_hint)) },
            modifier = Modifier.fillMaxWidth(),
        )

        SwitchRow(
            label = stringResource(R.string.rinchat_auto_imagine),
            hint = stringResource(R.string.rinchat_auto_imagine_hint),
            checked = imagine,
            onChange = { imagine = it },
            modifier = Modifier.testTag("rinchat_auto_imagine_switch"),
        )
    }
}

@Composable
internal fun RinImagePromptDialog(
    initialPrompt: String,
    onGenerate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var prompt by remember(initialPrompt) { mutableStateOf(initialPrompt) }
    RinModalDialog(
        title = stringResource(R.string.rinchat_draw_dialog_title),
        onDismiss = onDismiss,
        actions = {
            DialogButtonStack {
                StudioButton(
                    onClick = {
                        onGenerate(prompt)
                        onDismiss()
                    },
                    enabled = prompt.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().testTag("rinchat_draw_confirm"),
                ) {
                    Text(stringResource(R.string.rinchat_draw_confirm))
                }
                StudioOutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.cancel))
                }
            }
        },
    ) {
        Text(
            stringResource(R.string.rinchat_draw_dialog_hint),
            style = NoteTextStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it },
            minLines = 3,
            maxLines = 7,
            label = { Text(stringResource(R.string.rinchat_draw_prompt_label)) },
            modifier = Modifier.fillMaxWidth().testTag("rinchat_draw_prompt_input"),
        )
    }
}

@Composable
private fun BackendSelectorRow(
    selected: RinBackend,
    enabled: Boolean,
    onSelect: (RinBackend) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.s),
    ) {
        for (b in RinBackend.entries) {
            val on = b == selected
            Surface(
                selected = on,
                enabled = enabled,
                onClick = { onSelect(b) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("rinchat_backend_${b.name.lowercase()}"),
                shape = RoundedCornerShape(Radius.control),
                color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
                contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                border = if (on) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(b.label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun RinSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        Slider(value = value, onValueChange = onValueChange, valueRange = range)
    }
}

@Composable
private fun RinModalDialog(
    title: String,
    onDismiss: () -> Unit,
    actions: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 24.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(Space.m),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        title,
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    HintIconButton(onClick = onDismiss, hint = stringResource(R.string.cd_close)) {
                        Icon(Icons.Filled.Close, contentDescription = null)
                    }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Space.m),
                    content = content,
                )
                actions()
            }
        }
    }
}

internal fun formatRinBytes(bytes: Long): String {
    if (bytes <= 0L) return ""
    val gb = bytes / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) return String.format(java.util.Locale.US, "%.2f GB", gb)
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(java.util.Locale.US, "%.0f MB", mb)
    } else {
        String.format(java.util.Locale.US, "%.0f KB", bytes / 1024.0)
    }
}
