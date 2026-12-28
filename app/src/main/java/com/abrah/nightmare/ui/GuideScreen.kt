package com.abrah.nightmare.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.abrah.nightmare.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun GuideScreen(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current.applicationContext
    val pageStack = remember { mutableStateListOf<String>() }
    val currentPath = pageStack.lastOrNull()
    var query by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<GuideSearchHit>>(emptyList()) }
    var currentDoc by remember { mutableStateOf<GuideDocument?>(null) }

    BackHandler {
        if (pageStack.isNotEmpty()) {
            pageStack.removeAt(pageStack.lastIndex)
        } else {
            onClose()
        }
    }

    LaunchedEffect(currentPath) {
        currentDoc = if (currentPath == null) {
            null
        } else {
            withContext(Dispatchers.IO) {
                GuideCatalog.loadDocument(context, currentPath)
            }
        }
    }

    LaunchedEffect(query) {
        val q = query.trim()
        searchResults = if (q.isEmpty()) {
            emptyList()
        } else {
            withContext(Dispatchers.IO) {
                GuideCatalog.search(context, q)
            }
        }
    }

    val openPage: (String) -> Unit = { path ->
        if (pageStack.lastOrNull() != path) {
            pageStack.add(path)
        }
    }

    val sideways = shortWindow()
    Column(
        modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .then(if (sideways) Modifier.padding(horizontal = 12.dp, vertical = 4.dp) else Modifier.padding(16.dp)),
    ) {
        if (currentPath == null) {
            ScreenHeader(
                title = stringResource(R.string.drawer_guide),
                onClose = null,
                onMenu = null,
            )
            Text(
                text = stringResource(R.string.guide_page_count, GuideCatalog.allEntries.size),
                style = NoteTextStyle,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text(stringResource(R.string.guide_search_hint)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        HintIconButton(
                            onClick = { query = "" },
                            hint = stringResource(R.string.guide_clear_search),
                            modifier = Modifier.testTag("guide_search_clear"),
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = null)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(Radius.control),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.studio.accentText,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("guide_search_input"),
            )
            Spacer(Modifier.height(10.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .keepScrollInside(),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (query.trim().isNotEmpty()) {
                    if (searchResults.isEmpty()) {
                        item {
                            StudioCard {
                                Text(
                                    text = stringResource(R.string.guide_no_results),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        items(searchResults, key = { it.entry.path }) { hit ->
                            GuideEntryCard(
                                entry = hit.entry,
                                subtitle = hit.snippet ?: stringResource(hit.entry.sectionTitleRes),
                                onClick = { openPage(hit.entry.path) },
                            )
                        }
                    }
                } else {
                    for (section in GuideCatalog.sections) {
                        item(key = "sec_${section.id}") {
                            Spacer(Modifier.height(4.dp))
                            SectionHeading(title = stringResource(section.titleRes))
                        }
                        items(section.entries, key = { it.path }) { entry ->
                            GuideEntryCard(
                                entry = entry,
                                subtitle = null,
                                onClick = { openPage(entry.path) },
                            )
                        }
                    }
                }
            }
        } else {
            val doc = currentDoc
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HintIconButton(
                    onClick = { if (pageStack.isNotEmpty()) pageStack.removeAt(pageStack.lastIndex) },
                    hint = stringResource(R.string.guide_back),
                    modifier = Modifier.testTag("guide_back_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null)
                }
                Spacer(Modifier.width(4.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = doc?.title ?: GuideCatalog.entryFor(currentPath)?.title.orEmpty(),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val secRes = doc?.sectionTitleRes ?: GuideCatalog.entryFor(currentPath)?.sectionTitleRes
                    if (secRes != null) {
                        Text(
                            text = stringResource(secRes),
                            style = NoteTextStyle,
                            color = MaterialTheme.studio.accentText,
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val scrollState = rememberScrollState()
            LaunchedEffect(currentPath) {
                scrollState.scrollTo(0)
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .keepScrollInside()
                    .verticalScroll(scrollState)
                    .padding(top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (doc != null) {
                    if (!doc.description.isNullOrBlank()) {
                        Text(
                            text = doc.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    GuideMarkdown(
                        markdown = doc.body,
                        currentPath = doc.path,
                        onNavigatePage = openPage,
                    )
                }
            }
        }
    }
}

@Composable
private fun GuideEntryCard(
    entry: GuideEntry,
    subtitle: String?,
    onClick: () -> Unit,
) {
    val tag = remember(entry.path) {
        "guide_item_${entry.path.replace('/', '_').replace('.', '_')}"
    }
    StudioCard(
        onClick = onClick,
        modifier = Modifier.testTag(tag),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
