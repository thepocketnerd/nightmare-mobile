package com.abrah.nightmare.rinchat

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.File
import java.util.UUID
import java.util.zip.InflaterInputStream

data class RinCharacter(
    val id: String,
    val name: String,
    val tagline: String,
    val personality: String,
    val scenario: String,
    val greeting: String,
    val systemOverride: String = "",
    val builtIn: Boolean = false,
) {
    fun buildSystemPrompt(userName: String): String = buildString {
        if (systemOverride.isNotBlank()) {
            append(renderTemplate(systemOverride, name, userName))
            append("\n\n")
        } else {
            append("You are $name. Stay faithfully in character throughout the conversation.\n\n")
        }
        if (personality.isNotBlank()) {
            append("Character profile & personality:\n")
            append(renderTemplate(personality, name, userName))
            append("\n\n")
        }
        if (scenario.isNotBlank()) {
            append("Scenario:\n")
            append(renderTemplate(scenario, name, userName))
            append("\n\n")
        }
        append("The user's name is ${userName.ifBlank { "User" }}.")
    }.trim()

    fun renderedGreeting(userName: String): String =
        renderTemplate(greeting, name, userName)

    companion object {
        private val CHAR_TEMPLATE_RE = Regex("""\{\{\s*char\s*\}\}""", RegexOption.IGNORE_CASE)
        private val USER_TEMPLATE_RE = Regex("""\{\{\s*user\s*\}\}""", RegexOption.IGNORE_CASE)

        fun renderTemplate(text: String, charName: String, userName: String): String {
            val u = userName.ifBlank { "User" }
            return text
                .replace(CHAR_TEMPLATE_RE) { charName }
                .replace(USER_TEMPLATE_RE) { u }
        }
    }
}

object RinCharacterStore {
    private const val FILE_NAME = "characters.json"

    val builtIns: List<RinCharacter> = listOf(
        RinCharacter(
            id = "rin",
            name = "Rin",
            tagline = "Expressive companion & interactive story partner",
            personality = "{{char}} is observant, warm, sharp-witted, and deeply curious about {{user}}'s ideas. " +
                "She speaks naturally, balances atmospheric description with concise dialogue, and never breaks character.",
            scenario = "Late evening in a quiet rooftop studio overlooking neon-lit rain while music hums softly indoors.",
            greeting = "*Rin looks up from her sketchbook as the door clicks shut, a faint smile catching the violet lamp glow.*\n\n" +
                "\"You made it before the rain picked up. Want to pick up our story from last night, or try something completely new?\"",
            builtIn = true,
        ),
        RinCharacter(
            id = "aria",
            name = "Aria",
            tagline = "Sci-fi & dark fantasy narrator and worldbuilder",
            personality = "{{char}} is a vivid, grounded storyteller who weaves sensory details, memorable NPCs, " +
                "and meaningful choices while keeping scenes moving forward cleanly.",
            scenario = "Standing at the edge of an uncharted frontier where old technology and strange folklore collide.",
            greeting = "*{{char}} spreads a weathered star-chart across the table and taps an unmarked ridge.*\n\n" +
                "\"Tell me who you are tonight, {{user}}, and where you want the first chapter to begin.\"",
            builtIn = true,
        ),
        RinCharacter(
            id = "prompt_alchemist",
            name = "Prompt Alchemist",
            tagline = "Visual prompt crafter for local image & video flows",
            personality = "{{char}} transforms brief ideas into concrete visual prompts—subject, lens, lighting, palette, " +
                "and composition—ready to paste into Nightmare's image or video nodes.",
            scenario = "Helping {{user}} brainstorm and refine prompts offline on-device.",
            greeting = "Give me a rough mood, subject, or scene idea, {{user}}, and I'll shape crisp visual prompts and variations you can run right on your phone.",
            systemOverride = "You are Prompt Alchemist, a concise visual prompt specialist running locally on-device. Give concrete imagery, lighting, framing, and style cues.",
            builtIn = true,
        ),
        RinCharacter(
            id = "assistant",
            name = "Local Assistant",
            tagline = "Direct, private on-device Q&A and writing helper",
            personality = "Clear, honest, practical, and concise. Helps with brainstorming, drafting, coding, and summaries completely offline.",
            scenario = "Running locally via LiteRT-LM with zero cloud calls.",
            greeting = "Ready when you are, {{user}}. Everything here stays on your device.",
            systemOverride = "You are a helpful, direct local AI assistant running offline via LiteRT-LM. Be clear, accurate, and concise.",
            builtIn = true,
        ),
    )

    fun loadAll(context: Context): List<RinCharacter> {
        val custom = runCatching { loadCustom(context) }.getOrDefault(emptyList())
        val all = builtIns + custom
        return if (all.isNotEmpty()) all else builtIns
    }

    fun saveCustomCharacter(context: Context, character: RinCharacter): List<RinCharacter> {
        val existing = loadCustom(context).toMutableList()
        val id = character.id.ifBlank { "custom_${UUID.randomUUID().toString().take(8)}" }
        val updated = character.copy(id = id, builtIn = false)
        val idx = existing.indexOfFirst { it.id == id }
        if (idx >= 0) existing[idx] = updated else existing.add(0, updated)
        writeCustom(context, existing)
        return builtIns + existing
    }

    fun deleteCustomCharacter(context: Context, id: String): List<RinCharacter> {
        val existing = loadCustom(context).filterNot { it.id == id }
        writeCustom(context, existing)
        return builtIns + existing
    }

    fun importFromUri(context: Context, uri: Uri): Result<RinCharacter> = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Could not read selected file")
        val jsonText = if (isPng(bytes)) {
            extractPngCharaChunk(bytes) ?: error("No character metadata found inside PNG")
        } else {
            bytes.toString(Charsets.UTF_8)
        }
        parseCharacterJson(jsonText)
    }

    private fun parseCharacterJson(raw: String): RinCharacter {
        val root = JSONObject(raw)
        val data = root.optJSONObject("data") ?: root
        val name = data.optString("name").trim().ifBlank { error("Character card is missing a name") }
        val description = data.optString("description").trim()
        val personality = data.optString("personality").trim()
        val combinedPersonality = listOf(description, personality)
            .filter { it.isNotEmpty() }
            .joinToString("\n\n")
        val scenario = data.optString("scenario").trim()
        val greeting = data.optString("first_mes").trim()
            .ifBlank { data.optString("greeting").trim() }
            .ifBlank { "*$name greets {{user}}.*" }
        val system = data.optString("system_prompt").trim()
        val tagline = data.optString("creator_notes").trim()
            .lineSequence().firstOrNull { it.isNotBlank() }?.take(72)
            ?: personality.lineSequence().firstOrNull { it.isNotBlank() }?.take(72)
            ?: "Imported RinChat card"

        return RinCharacter(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = name,
            tagline = tagline,
            personality = combinedPersonality,
            scenario = scenario,
            greeting = greeting,
            systemOverride = system,
            builtIn = false,
        )
    }

    private fun isPng(bytes: ByteArray): Boolean =
        bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte()

    private fun extractPngCharaChunk(bytes: ByteArray): String? {
        val inp = DataInputStream(ByteArrayInputStream(bytes))
        val sig = ByteArray(8)
        if (inp.read(sig) != 8) return null
        while (inp.available() >= 12) {
            val len = inp.readInt()
            val typeBytes = ByteArray(4)
            inp.readFully(typeBytes)
            val type = typeBytes.toString(Charsets.US_ASCII)
            if (len < 0 || len > 16 * 1024 * 1024) break
            val data = ByteArray(len)
            inp.readFully(data)
            inp.readInt() // CRC
            if (type == "tEXt") {
                val nul = data.indexOf(0)
                if (nul > 0) {
                    val key = data.copyOfRange(0, nul).toString(Charsets.ISO_8859_1)
                    if (key.equals("chara", ignoreCase = true) || key.equals("ccv3", ignoreCase = true)) {
                        val b64 = data.copyOfRange(nul + 1, data.size).toString(Charsets.US_ASCII).trim()
                        return Base64.decode(b64, Base64.DEFAULT).toString(Charsets.UTF_8)
                    }
                }
            } else if (type == "zTXt") {
                val nul = data.indexOf(0)
                if (nul > 0 && nul + 2 < data.size) {
                    val key = data.copyOfRange(0, nul).toString(Charsets.ISO_8859_1)
                    if (key.equals("chara", ignoreCase = true) || key.equals("ccv3", ignoreCase = true)) {
                        val compressed = data.copyOfRange(nul + 2, data.size)
                        val inflated = InflaterInputStream(ByteArrayInputStream(compressed)).readBytes()
                        val b64 = inflated.toString(Charsets.US_ASCII).trim()
                        return Base64.decode(b64, Base64.DEFAULT).toString(Charsets.UTF_8)
                    }
                }
            } else if (type == "IEND") {
                break
            }
        }
        return null
    }

    private fun storeFile(context: Context): File? = runCatching {
        File(File(context.filesDir, "rinchat").apply { mkdirs() }, FILE_NAME)
    }.getOrNull()

    private fun loadCustom(context: Context): List<RinCharacter> {
        val f = storeFile(context) ?: return emptyList()
        if (!f.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(f.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        RinCharacter(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            tagline = o.optString("tagline"),
                            personality = o.optString("personality"),
                            scenario = o.optString("scenario"),
                            greeting = o.optString("greeting"),
                            systemOverride = o.optString("systemOverride"),
                            builtIn = false,
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun writeCustom(context: Context, list: List<RinCharacter>) {
        val arr = JSONArray()
        for (c in list) {
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("name", c.name)
                    .put("tagline", c.tagline)
                    .put("personality", c.personality)
                    .put("scenario", c.scenario)
                    .put("greeting", c.greeting)
                    .put("systemOverride", c.systemOverride),
            )
        }
        runCatching {
            val f = storeFile(context) ?: return
            f.writeText(arr.toString())
        }
    }
}
