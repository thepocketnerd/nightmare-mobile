package com.abrah.nightmare.rinchat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class RinConversation(
    val id: String,
    val characterId: String,
    val title: String,
    val updatedAtMs: Long,
    val messages: List<RinMessage>,
    val customTitle: Boolean = false,
)

object RinConversationStore {
    private const val FILE_NAME = "conversations.json"
    private val ioLock = Any()

    fun newId(): String = "conv_${UUID.randomUUID().toString().take(12)}"

    fun deriveTitle(
        messages: List<RinMessage>,
        characterName: String,
        existingTitle: String = "",
        customTitle: Boolean = false,
    ): String {
        if (customTitle && existingTitle.isNotBlank()) return existingTitle
        val firstUser = messages.firstOrNull { it.role == RinRole.USER }
        val text = firstUser?.text?.trim()?.replace('\n', ' ')?.replace(WHITESPACE_RE, " ").orEmpty()
        if (text.isNotEmpty()) {
            return if (text.length <= 44) text else text.take(43).trimEnd() + "…"
        }
        if (firstUser?.imagePath != null) return "$characterName · Image"
        return characterName
    }

    fun lastPreview(messages: List<RinMessage>): String {
        val last = messages.lastOrNull { it.text.isNotBlank() || it.generatedImages.isNotEmpty() || it.imagePath != null }
            ?: return ""
        val clean = last.text.trim().replace('\n', ' ').replace(WHITESPACE_RE, " ")
        if (clean.isNotEmpty()) {
            return if (clean.length <= 96) clean else clean.take(95).trimEnd() + "…"
        }
        return if (last.generatedImages.isNotEmpty() || last.imagePath != null) "[Image]" else ""
    }

    fun loadAll(context: Context): List<RinConversation> = synchronized(ioLock) {
        val file = storeFile(context) ?: return emptyList()
        if (!file.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val charId = o.optString("characterId").takeIf { it.isNotBlank() } ?: continue
                    val title = o.optString("title").ifBlank { charId }
                    val updatedAt = o.optLong("updatedAtMs", System.currentTimeMillis())
                    val customTitle = o.optBoolean("customTitle", false)
                    val msgsArr = o.optJSONArray("messages")
                    val msgs = buildList {
                        if (msgsArr != null) {
                            for (j in 0 until msgsArr.length()) {
                                val mo = msgsArr.optJSONObject(j) ?: continue
                                val mId = mo.optLong("id", (j + 1).toLong())
                                val roleName = mo.optString("role")
                                val role = RinRole.entries.firstOrNull { it.name == roleName } ?: RinRole.CHARACTER
                                val text = mo.optString("text", "")
                                val imgPath = mo.optString("imagePath").takeIf { it.isNotBlank() && mo.has("imagePath") && !mo.isNull("imagePath") }
                                val genArr = mo.optJSONArray("generatedImages")
                                val genImgs = buildList {
                                    if (genArr != null) {
                                        for (k in 0 until genArr.length()) {
                                            genArr.optString(k).takeIf { it.isNotBlank() }?.let(::add)
                                        }
                                    }
                                }
                                val imgPrompt = mo.optString("imagePrompt").takeIf { it.isNotBlank() && mo.has("imagePrompt") && !mo.isNull("imagePrompt") }
                                val stats = mo.optString("stats").takeIf { it.isNotBlank() && mo.has("stats") && !mo.isNull("stats") }
                                add(
                                    RinMessage(
                                        id = mId,
                                        role = role,
                                        text = text,
                                        imagePath = imgPath,
                                        generatedImages = genImgs,
                                        imagePrompt = imgPrompt,
                                        stats = stats,
                                    ),
                                )
                            }
                        }
                    }
                    add(
                        RinConversation(
                            id = id,
                            characterId = charId,
                            title = title,
                            updatedAtMs = updatedAt,
                            messages = msgs,
                            customTitle = customTitle,
                        ),
                    )
                }
            }.sortedByDescending { it.updatedAtMs }
        }.getOrDefault(emptyList())
    }

    fun saveAll(context: Context, list: List<RinConversation>) {
        synchronized(ioLock) {
            val arr = JSONArray()
            for (c in list) {
                val msgsArr = JSONArray()
                for (m in c.messages) {
                    val genArr = JSONArray()
                    for (g in m.generatedImages) genArr.put(g)
                    msgsArr.put(
                        JSONObject()
                            .put("id", m.id)
                            .put("role", m.role.name)
                            .put("text", m.text)
                            .put("imagePath", m.imagePath)
                            .put("generatedImages", genArr)
                            .put("imagePrompt", m.imagePrompt)
                            .put("stats", m.stats),
                    )
                }
                arr.put(
                    JSONObject()
                        .put("id", c.id)
                        .put("characterId", c.characterId)
                        .put("title", c.title)
                        .put("updatedAtMs", c.updatedAtMs)
                        .put("customTitle", c.customTitle)
                        .put("messages", msgsArr),
                )
            }
            runCatching {
                val file = storeFile(context) ?: return
                val tmp = File(file.parentFile, "$FILE_NAME.tmp")
                tmp.writeText(arr.toString())
                if (!tmp.renameTo(file)) {
                    file.writeText(arr.toString())
                    runCatching { tmp.delete() }
                }
            }
        }
    }

    private fun storeFile(context: Context): File? = runCatching {
        File(File(context.filesDir, "rinchat").apply { mkdirs() }, FILE_NAME)
    }.getOrNull()

    private val WHITESPACE_RE = Regex("""\s+""")
}
