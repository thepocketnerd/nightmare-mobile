package com.abrah.nightmare.ui

import android.content.Context
import androidx.annotation.StringRes
import com.abrah.nightmare.R

data class GuideEntry(
    val path: String,
    val title: String,
    val sectionTitleRes: Int,
)

data class GuideSectionGroup(
    val id: String,
    @StringRes val titleRes: Int,
    val entries: List<GuideEntry>,
)

data class GuideDocument(
    val path: String,
    val title: String,
    val description: String?,
    val body: String,
    val sectionTitleRes: Int,
)

data class GuideSearchHit(
    val entry: GuideEntry,
    val snippet: String?,
)

object GuideCatalog {
    val sections: List<GuideSectionGroup> = listOf(
        GuideSectionGroup(
            id = "overview",
            titleRes = R.string.guide_sec_overview,
            entries = listOf(
                GuideEntry("index.md", "Home", R.string.guide_sec_overview),
                GuideEntry("features.md", "Everything it does", R.string.guide_sec_overview),
                GuideEntry("demo.md", "Demo video", R.string.guide_sec_overview),
            ),
        ),
        GuideSectionGroup(
            id = "start",
            titleRes = R.string.guide_sec_start,
            entries = listOf(
                GuideEntry("start/index.md", "Getting started", R.string.guide_sec_start),
                GuideEntry("start/install.md", "Install and check your phone", R.string.guide_sec_start),
                GuideEntry("start/first-picture.md", "Your first picture", R.string.guide_sec_start),
                GuideEntry("start/canvas.md", "The canvas", R.string.guide_sec_start),
            ),
        ),
        GuideSectionGroup(
            id = "howto",
            titleRes = R.string.guide_sec_howto,
            entries = listOf(
                GuideEntry("howto/flux2-klein-android.md", "Run FLUX.2 Klein on Android", R.string.guide_sec_howto),
                GuideEntry("howto/sdxl-offline-android.md", "Run Stable Diffusion and SDXL offline", R.string.guide_sec_howto),
                GuideEntry("howto/comfyui-workflows-android.md", "Use ComfyUI-style workflows", R.string.guide_sec_howto),
                GuideEntry("howto/ai-video-android.md", "Make AI videos with Wan 2.2", R.string.guide_sec_howto),
                GuideEntry("howto/ai-music-android.md", "Make songs with ACE-Step", R.string.guide_sec_howto),
                GuideEntry("howto/which-phones.md", "Check which phones can do it", R.string.guide_sec_howto),
                GuideEntry("compare/offline-ai-image-apps-android.md", "Compare apps for offline AI images", R.string.guide_sec_howto),
            ),
        ),
        GuideSectionGroup(
            id = "flows",
            titleRes = R.string.guide_sec_flows,
            entries = listOf(
                GuideEntry("flows/index.md", "Flows overview", R.string.guide_sec_flows),
                GuideEntry("flows/text-to-image.md", "Text to image", R.string.guide_sec_flows),
                GuideEntry("flows/image-to-image.md", "Image to image", R.string.guide_sec_flows),
                GuideEntry("flows/inpaint.md", "Inpaint", R.string.guide_sec_flows),
                GuideEntry("flows/add-objects.md", "Add Objects", R.string.guide_sec_flows),
                GuideEntry("flows/upscale.md", "Upscale a photo", R.string.guide_sec_flows),
                GuideEntry("flows/face-edit.md", "Edit a face", R.string.guide_sec_flows),
                GuideEntry("flows/advanced.md", "Advanced: LoRA, ControlNet, IP-Adapter", R.string.guide_sec_flows),
                GuideEntry("flows/image-edit.md", "Image edit", R.string.guide_sec_flows),
                GuideEntry("flows/remove-background.md", "Remove background", R.string.guide_sec_flows),
                GuideEntry("flows/character.md", "Character from one picture", R.string.guide_sec_flows),
                GuideEntry("flows/video.md", "Video", R.string.guide_sec_flows),
                GuideEntry("flows/music.md", "Music", R.string.guide_sec_flows),
                GuideEntry("flows/batch.md", "Batching", R.string.guide_sec_flows),
            ),
        ),
        GuideSectionGroup(
            id = "models",
            titleRes = R.string.guide_sec_models,
            entries = listOf(
                GuideEntry("models/index.md", "Models overview", R.string.guide_sec_models),
                GuideEntry("models/manage.md", "Download, switch and delete", R.string.guide_sec_models),
                GuideEntry("models/bring-your-own.md", "Bring your own", R.string.guide_sec_models),
                GuideEntry("models/loras.md", "LoRAs and embeddings", R.string.guide_sec_models),
            ),
        ),
        GuideSectionGroup(
            id = "reference",
            titleRes = R.string.guide_sec_reference,
            entries = listOf(
                GuideEntry("reference/index.md", "Reference overview", R.string.guide_sec_reference),
                GuideEntry("reference/nodes.md", "Nodes and their settings", R.string.guide_sec_reference),
                GuideEntry("reference/results.md", "Results", R.string.guide_sec_reference),
                GuideEntry("reference/settings.md", "Settings", R.string.guide_sec_reference),
                GuideEntry("reference/api.md", "Local API", R.string.guide_sec_reference),
                GuideEntry("reference/agent.md", "Chat", R.string.guide_sec_reference),
                GuideEntry("reference/memory.md", "Memory and speed", R.string.guide_sec_reference),
            ),
        ),
        GuideSectionGroup(
            id = "more",
            titleRes = R.string.guide_sec_more,
            entries = listOf(
                GuideEntry("troubleshooting.md", "Troubleshooting", R.string.guide_sec_more),
                GuideEntry("glossary.md", "Glossary", R.string.guide_sec_more),
                GuideEntry("credits.md", "Credits", R.string.guide_sec_more),
                GuideEntry("privacy.md", "Privacy policy", R.string.guide_sec_more),
                GuideEntry("building.md", "Building from source", R.string.guide_sec_more),
            ),
        ),
    )

    val allEntries: List<GuideEntry> = sections.flatMap { it.entries }
    private val byPath: Map<String, GuideEntry> = allEntries.associateBy { it.path }

    @Volatile
    private var cachedRawTexts: Map<String, String>? = null

    fun entryFor(path: String): GuideEntry? = byPath[path]

    fun loadDocument(context: Context, path: String): GuideDocument? {
        val raw = readRawAsset(context, path) ?: return null
        val entry = byPath[path]
        val parsed = parseMarkdownDocument(raw, fallbackTitle = entry?.title ?: path)
        return GuideDocument(
            path = path,
            title = parsed.title,
            description = parsed.description,
            body = parsed.body,
            sectionTitleRes = entry?.sectionTitleRes ?: R.string.guide_sec_more,
        )
    }

    fun search(context: Context, query: String): List<GuideSearchHit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val corpus = ensureCorpus(context)
        val lower = q.lowercase()
        val hits = mutableListOf<Pair<Int, GuideSearchHit>>()
        for (entry in allEntries) {
            val raw = corpus[entry.path].orEmpty()
            val titleMatch = entry.title.lowercase().contains(lower)
            val bodyPlain = stripFrontmatter(raw)
            val idx = bodyPlain.lowercase().indexOf(lower)
            if (titleMatch || idx >= 0) {
                val snippet = if (idx >= 0) extractSnippet(bodyPlain, idx, q.length) else null
                val score = (if (titleMatch) 2 else 0) + (if (idx >= 0) 1 else 0)
                hits += score to GuideSearchHit(entry, snippet)
            }
        }
        return hits.sortedByDescending { it.first }.map { it.second }
    }

    fun resolveGuideHref(currentPath: String, rawHref: String): String? {
        val href = rawHref.trim()
        if (href.startsWith("http://", ignoreCase = true) || href.startsWith("https://", ignoreCase = true)) {
            return null
        }
        val withoutAnchor = href.substringBefore('#')
        if (withoutAnchor.isEmpty()) return currentPath
        val baseDir = currentPath.substringBeforeLast('/', "")
        val combined = if (baseDir.isEmpty()) withoutAnchor else "$baseDir/$withoutAnchor"
        val stack = mutableListOf<String>()
        for (part in combined.split('/')) {
            when (part) {
                "", "." -> Unit
                ".." -> if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex)
                else -> stack += part
            }
        }
        val normalized = stack.joinToString("/")
        return if (byPath.containsKey(normalized)) normalized else null
    }

    private fun readRawAsset(context: Context, path: String): String? =
        runCatching {
            context.assets.open("guide/$path").bufferedReader().use { it.readText() }
        }.getOrNull()

    private fun ensureCorpus(context: Context): Map<String, String> {
        cachedRawTexts?.let { return it }
        val map = buildMap {
            for (entry in allEntries) {
                readRawAsset(context, entry.path)?.let { put(entry.path, it) }
            }
        }
        cachedRawTexts = map
        return map
    }

    private fun extractSnippet(text: String, matchIdx: Int, matchLen: Int): String {
        val clean = text.replace(Regex("\\s+"), " ")
        val rawPrefix = text.substring(0, matchIdx).replace(Regex("\\s+"), " ")
        val center = rawPrefix.length
        val start = (center - 48).coerceAtLeast(0)
        val end = (center + matchLen + 84).coerceAtMost(clean.length)
        val slice = clean.substring(start, end).trim()
        return buildString {
            if (start > 0) append("…")
            append(slice)
            if (end < clean.length) append("…")
        }
    }

    private data class ParsedDoc(
        val title: String,
        val description: String?,
        val body: String,
    )

    private fun stripFrontmatter(raw: String): String {
        val norm = raw.replace("\r\n", "\n")
        if (!norm.startsWith("---\n")) return norm
        val end = norm.indexOf("\n---\n", startIndex = 4)
        return if (end >= 0) norm.substring(end + 5) else norm
    }

    private fun parseMarkdownDocument(raw: String, fallbackTitle: String): ParsedDoc {
        val norm = raw.replace("\r\n", "\n")
        var yamlTitle: String? = null
        var yamlDesc: String? = null
        var content = norm
        if (norm.startsWith("---\n")) {
            val end = norm.indexOf("\n---\n", startIndex = 4)
            if (end >= 0) {
                val fm = norm.substring(4, end)
                content = norm.substring(end + 5)
                for (line in fm.lines()) {
                    val trimmed = line.trim()
                    if (trimmed.startsWith("title:")) {
                        yamlTitle = trimmed.removePrefix("title:").trim().trim('"', '\'')
                    } else if (trimmed.startsWith("description:")) {
                        yamlDesc = trimmed.removePrefix("description:").trim().trim('"', '\'')
                    }
                }
            }
        }
        val cleaned = cleanGuideHtml(content)
        val lines = cleaned.lines()
        val firstHeadingIdx = lines.indexOfFirst { it.isNotBlank() }
        var headingTitle: String? = null
        val bodyLines = if (firstHeadingIdx >= 0 && lines[firstHeadingIdx].trimStart().startsWith("# ")) {
            headingTitle = lines[firstHeadingIdx].trimStart().removePrefix("# ").trim()
            lines.drop(firstHeadingIdx + 1)
        } else {
            lines
        }
        return ParsedDoc(
            title = headingTitle ?: yamlTitle ?: fallbackTitle,
            description = yamlDesc,
            body = bodyLines.joinToString("\n").trim(),
        )
    }

    private fun cleanGuideHtml(input: String): String {
        var s = input
        // Remove MkDocs layout divs, figures, and word break hints without touching placeholder tags like <id> or <version>
        s = s.replace(Regex("""<div\b[^>]*>""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""</div>""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""<figure\b[^>]*>""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""</figure>""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""<wbr\s*/?>""", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("""<figcaption\b[^>]*>(.*?)</figcaption>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))) { m ->
            val caption = m.groupValues[1].trim()
            if (caption.isEmpty()) "" else "\n_${caption}_\n"
        }
        s = s.replace(Regex("""<video\b[^>]*>.*?</video>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))) {
            "\n!!! note \"Demo video\"\n    Watch the 65-second showcase video online at [nightmare-mobile user guide](https://abrahampaulj.github.io/nightmare-mobile/demo/).\n"
        }
        // Strip MkDocs attr_list suffixes such as `{ .screen }`
        s = s.replace(Regex("""\{\s*\.[a-zA-Z0-9_-]+\s*\}"""), "")
        return s
    }
}
