package com.abrah.nightmare.rinchat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.abrah.nightmare.ModelStorage
import java.io.File
import java.io.FileOutputStream

enum class RinBackend(val label: String) {
    CPU("CPU"),
    GPU("GPU"),
    NPU("NPU"),
}

enum class RinModelSource {
    APP_STORAGE,
    LOCAL_FILE,
    USB_OR_SAF,
}

data class RinModelEntry(
    val id: String,
    val name: String,
    val localPath: String?,
    val safUri: String?,
    val sizeBytes: Long,
    val source: RinModelSource,
    val stagedPath: String? = null,
) {
    val playablePath: String? get() = stagedPath ?: localPath
    val needsStaging: Boolean get() = playablePath == null && safUri != null
}

data class RinStageProgress(
    val fileName: String,
    val copiedBytes: Long,
    val totalBytes: Long,
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (copiedBytes.toDouble() / totalBytes.toDouble()).toFloat().coerceIn(0f, 1f) else 0f
}

object RinModelStore {
    private const val PREFS = "rinchat_prefs"
    private const val KEY_FOLDERS = "saf_folders"
    private const val KEY_FILES = "saf_files"
    private const val LITE_RT_FOLDER = "LiteRT"
    private val EXTENSIONS = setOf("litertlm", "task")

    fun stagedDir(context: Context): File = runCatching {
        val root = runCatching { ModelStorage.root(context) }.getOrNull()
        if (root != null && (root.canWrite() || root.mkdirs())) {
            File(root, "litertlm").apply { mkdirs() }
        } else {
            fallbackStagedDir(context)
        }
    }.getOrElse { fallbackStagedDir(context) }

    fun fallbackStagedDir(context: Context): File = runCatching {
        File(context.filesDir, "rinchat/models").apply { mkdirs() }
    }.getOrElse { File(context.cacheDir, "rinchat_models").apply { mkdirs() } }

    fun isModelFileName(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext in EXTENSIONS
    }

    fun registerFolderTree(context: Context, treeUri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val set = prefs.getStringSet(KEY_FOLDERS, emptySet())?.toMutableSet() ?: mutableSetOf()
        set += treeUri.toString()
        prefs.edit().putStringSet(KEY_FOLDERS, set).apply()
    }

    fun registerSingleFile(context: Context, fileUri: Uri): RinModelEntry? {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                fileUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        val meta = queryMeta(context, fileUri) ?: return null
        val direct = resolveDirectFilePath(fileUri)
        if (direct != null && File(direct).isFile && File(direct).canRead()) {
            val f = File(direct)
            val entry = RinModelEntry(
                id = "file:${f.absolutePath}",
                name = f.name,
                localPath = f.absolutePath,
                safUri = fileUri.toString(),
                sizeBytes = f.length().coerceAtLeast(meta.sizeBytes),
                source = RinModelSource.LOCAL_FILE,
            )
            saveSafFileRecord(context, fileUri.toString(), entry.name, entry.sizeBytes)
            return entry
        }

        val staged = existingStagedFile(context, meta.name)
        saveSafFileRecord(context, fileUri.toString(), meta.name, meta.sizeBytes)
        return RinModelEntry(
            id = "saf:${meta.name}:${fileUri}",
            name = meta.name,
            localPath = null,
            safUri = fileUri.toString(),
            sizeBytes = meta.sizeBytes,
            source = RinModelSource.USB_OR_SAF,
            stagedPath = staged?.absolutePath,
        )
    }

    fun discoverModels(context: Context): List<RinModelEntry> = runCatching {
        val out = linkedMapOf<String, RinModelEntry>()

        // 1. Models in Downloads/Nightmare/LiteRT, app storage & fallback internal storage
        val dirs = linkedSetOf<File>()
        val hasAllFilesAccess = runCatching { ModelStorage.hasAccess() }.getOrDefault(false)
        runCatching {
            val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (dl != null) {
                val nightmareDir = File(dl, ModelStorage.FOLDER)
                val liteRtDir = File(nightmareDir, LITE_RT_FOLDER)
                if (hasAllFilesAccess && ModelStorage.place(context) == ModelStorage.Place.DOWNLOAD) {
                    runCatching { liteRtDir.mkdirs() }
                }
                dirs += liteRtDir
                if (hasAllFilesAccess) {
                    dirs += nightmareDir
                    dirs += dl
                }
            }
        }
        runCatching {
            val root = ModelStorage.root(context)
            dirs += File(root, LITE_RT_FOLDER)
            dirs += File(root, "models")
        }
        runCatching { dirs += stagedDir(context) }
        runCatching { dirs += fallbackStagedDir(context) }

        for (dir in dirs) {
            if (!runCatching { dir.isDirectory }.getOrDefault(false)) continue
            scanLocalDir(dir, maxDepth = 2).forEach { file ->
                val appStaged = runCatching { stagedDir(context).absolutePath }.getOrNull()
                val appFallback = runCatching { fallbackStagedDir(context).absolutePath }.getOrNull()
                val isApp = (appStaged != null && file.absolutePath.startsWith(appStaged)) ||
                    (appFallback != null && file.absolutePath.startsWith(appFallback))
                out.putIfAbsent(
                    file.name.lowercase(),
                    RinModelEntry(
                        id = "file:${file.absolutePath}",
                        name = file.name,
                        localPath = file.absolutePath,
                        safUri = null,
                        sizeBytes = runCatching { file.length() }.getOrDefault(0L),
                        source = if (isApp) RinModelSource.APP_STORAGE else RinModelSource.LOCAL_FILE,
                        stagedPath = if (isApp) file.absolutePath else null,
                    ),
                )
            }
        }

        // 2. Persisted individually picked files (storage or USB)
        runCatching {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val fileRecords = prefs.getStringSet(KEY_FILES, emptySet()).orEmpty()
            for (rec in fileRecords) {
                val parts = rec.split('|', limit = 3)
                if (parts.size < 2) continue
                val uriStr = parts[0]
                val name = parts[1]
                val recordedSize = parts.getOrNull(2)?.toLongOrNull() ?: 0L
                val uri = Uri.parse(uriStr)
                val direct = resolveDirectFilePath(uri)?.takeIf {
                    runCatching { File(it).isFile && File(it).canRead() }.getOrDefault(false)
                }
                val staged = existingStagedFile(context, name)
                val liveSize = direct?.let { runCatching { File(it).length() }.getOrNull() } ?: staged?.length() ?: recordedSize
                val key = name.lowercase()
                if (!out.containsKey(key)) {
                    out[key] = RinModelEntry(
                        id = "saf:$name:$uriStr",
                        name = name,
                        localPath = direct,
                        safUri = uriStr,
                        sizeBytes = liveSize,
                        source = if (direct != null) RinModelSource.LOCAL_FILE else RinModelSource.USB_OR_SAF,
                        stagedPath = staged?.absolutePath,
                    )
                }
            }
        }

        // 3. Persisted SAF / USB OTG folder trees
        runCatching {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val folderUris = prefs.getStringSet(KEY_FOLDERS, emptySet()).orEmpty()
            for (treeStr in folderUris) {
                val treeUri = Uri.parse(treeStr)
                runCatching {
                    scanSafTree(context, treeUri, maxDepth = 2).forEach { entry ->
                        val staged = existingStagedFile(context, entry.name)
                        val merged = entry.copy(stagedPath = staged?.absolutePath ?: entry.stagedPath)
                        out.putIfAbsent(entry.name.lowercase(), merged)
                    }
                }
            }
        }

        out.values.sortedWith(
            compareByDescending<RinModelEntry> { it.playablePath != null }
                .thenBy { it.name.lowercase() },
        )
    }.getOrDefault(emptyList())

    fun stageSafModel(
        context: Context,
        entry: RinModelEntry,
        onProgress: (RinStageProgress) -> Unit,
        isCancelled: () -> Boolean,
    ): File {
        entry.playablePath?.let { path ->
            val existing = File(path)
            if (existing.isFile && existing.canRead() && existing.length() > 0L) return existing
        }
        val uriStr = entry.safUri ?: error("Model source URI is missing")
        val uri = Uri.parse(uriStr)
        val safeName = sanitizeName(entry.name)
        val destDir = stagedDir(context).let { dir ->
            if (dir.canWrite() || dir.mkdirs()) dir else fallbackStagedDir(context)
        }
        val target = File(destDir, safeName)
        if (target.isFile && target.length() > 0L && (entry.sizeBytes <= 0L || target.length() == entry.sizeBytes)) {
            return target
        }

        val tmp = File(destDir, "$safeName.part")
        if (tmp.exists()) tmp.delete()
        val total = entry.sizeBytes.takeIf { it > 0L } ?: (queryMeta(context, uri)?.sizeBytes ?: 0L)
        var copied = 0L

        val input = context.contentResolver.openInputStream(uri)
            ?: error("Cannot open selected model (re-attach USB drive or re-pick file)")
        input.use { src ->
            FileOutputStream(tmp).use { dst ->
                val buf = ByteArray(1024 * 1024)
                var lastReport = 0L
                while (true) {
                    if (isCancelled()) {
                        tmp.delete()
                        error("Model import cancelled")
                    }
                    val n = src.read(buf)
                    if (n <= 0) break
                    dst.write(buf, 0, n)
                    copied += n
                    val now = System.currentTimeMillis()
                    if (now - lastReport >= 120L || copied == total) {
                        lastReport = now
                        onProgress(RinStageProgress(safeName, copied, total))
                    }
                }
                dst.flush()
            }
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
        onProgress(RinStageProgress(safeName, copied, copied.coerceAtLeast(total)))
        return target
    }

    fun deleteModel(context: Context, entry: RinModelEntry) {
        entry.stagedPath?.let { runCatching { File(it).delete() } }
        if (entry.source == RinModelSource.APP_STORAGE) {
            entry.localPath?.let { runCatching { File(it).delete() } }
        }
        if (entry.safUri != null) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val updated = prefs.getStringSet(KEY_FILES, emptySet()).orEmpty()
                .filterNot { it.startsWith("${entry.safUri}|") }
                .toSet()
            prefs.edit().putStringSet(KEY_FILES, updated).apply()
        }
    }

    private fun existingStagedFile(context: Context, name: String): File? {
        val safe = sanitizeName(name)
        return listOf(
            File(stagedDir(context), safe),
            File(fallbackStagedDir(context), safe),
        ).firstOrNull { it.isFile && it.length() > 0L }
    }

    private fun scanLocalDir(dir: File, maxDepth: Int): List<File> {
        if (maxDepth < 0 || !runCatching { dir.isDirectory }.getOrDefault(false)) return emptyList()
        val files = mutableListOf<File>()
        val children = runCatching { dir.listFiles() }.getOrNull().orEmpty()
        for (child in children) {
            val isFile = runCatching { child.isFile && child.canRead() }.getOrDefault(false)
            if (isFile && isModelFileName(child.name)) {
                files += child
            } else if (!runCatching { child.isFile }.getOrDefault(false) && maxDepth > 0 && !child.name.startsWith(".")) {
                val isDir = runCatching { child.isDirectory }.getOrDefault(false)
                if (isDir) files += scanLocalDir(child, maxDepth - 1)
            }
        }
        return files
    }

    private fun scanSafTree(context: Context, treeUri: Uri, maxDepth: Int): List<RinModelEntry> {
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return emptyList()
        val out = mutableListOf<RinModelEntry>()
        fun walk(docId: String, depth: Int) {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_SIZE,
            )
            runCatching {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
                    val idxId = c.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val idxName = c.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val idxMime = c.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val idxSize = c.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                    while (c.moveToNext()) {
                        val childId = if (idxId >= 0) c.getString(idxId) else continue
                        val name = if (idxName >= 0) c.getString(idxName).orEmpty() else continue
                        val mime = if (idxMime >= 0) c.getString(idxMime).orEmpty() else ""
                        val size = if (idxSize >= 0 && !c.isNull(idxSize)) c.getLong(idxSize) else 0L
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            if (depth > 0) walk(childId, depth - 1)
                        } else if (isModelFileName(name)) {
                            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                            val direct = resolveDirectFilePath(docUri)?.takeIf {
                                runCatching { File(it).isFile && File(it).canRead() }.getOrDefault(false)
                            }
                            out += RinModelEntry(
                                id = "saf:$name:$docUri",
                                name = name,
                                localPath = direct,
                                safUri = docUri.toString(),
                                sizeBytes = direct?.let { runCatching { File(it).length() }.getOrNull() } ?: size,
                                source = if (direct != null) RinModelSource.LOCAL_FILE else RinModelSource.USB_OR_SAF,
                            )
                        }
                    }
                }
            }
        }
        runCatching { walk(rootDocId, maxDepth) }
        return out
    }

    private fun resolveDirectFilePath(uri: Uri): String? {
        if (uri.scheme == "file") return uri.path
        if (uri.authority == "com.android.externalstorage.documents") {
            val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
            val parts = docId.split(':', limit = 2)
            if (parts.size == 2 && parts[0].equals("primary", ignoreCase = true)) {
                return "${Environment.getExternalStorageDirectory().absolutePath}/${parts[1]}"
            }
        }
        return null
    }

    private data class UriMeta(val name: String, val sizeBytes: Long)

    private fun queryMeta(context: Context, uri: Uri): UriMeta? {
        var name = uri.lastPathSegment?.substringAfterLast('/') ?: "model.litertlm"
        var size = 0L
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0 && !c.isNull(ni)) name = c.getString(ni)
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        }
        return UriMeta(name, size)
    }

    private fun saveSafFileRecord(context: Context, uri: String, name: String, sizeBytes: Long) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val existing = prefs.getStringSet(KEY_FILES, emptySet()).orEmpty()
            .filterNot { it.startsWith("$uri|") }
            .toMutableSet()
        existing += "$uri|${name.replace('|', '_')}|$sizeBytes"
        prefs.edit().putStringSet(KEY_FILES, existing).apply()
    }

    private fun sanitizeName(name: String): String {
        val cleaned = name.replace(Regex("""[^a-zA-Z0-9._-]"""), "_")
        return if (isModelFileName(cleaned)) cleaned else "$cleaned.litertlm"
    }
}
