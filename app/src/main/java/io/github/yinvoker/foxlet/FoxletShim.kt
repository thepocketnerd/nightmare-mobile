package io.github.yinvoker.foxlet

import android.content.Context
import java.io.File

/**
 * Compatibility shim for the optional Foxlet offline translation AAR (`app/libs/foxlet-release.aar`),
 * which is built from source outside this repository and is not bundled in this build.
 */
data class LanguagePair(val source: String, val target: String)

class ModelFiles private constructor(val directory: File) {
    companion object {
        fun fromDirectory(dir: File): ModelFiles = ModelFiles(dir)
    }
}

data class ExternalModel(val pair: LanguagePair, val files: ModelFiles)

class FoxletTranslator internal constructor() {
    suspend fun translate(inputs: List<String>, model: ExternalModel): List<String> {
        throw UnsupportedOperationException(
            "Offline prompt translation (Foxlet) is not bundled in this build."
        )
    }
}

class Foxlet private constructor() {
    val translator: FoxletTranslator = FoxletTranslator()

    fun shutdown() = Unit

    companion object {
        fun create(context: Context): Foxlet = Foxlet()
    }
}
