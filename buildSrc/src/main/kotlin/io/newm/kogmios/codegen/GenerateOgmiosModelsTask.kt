package io.newm.kogmios.codegen

import java.io.File
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

@CacheableTask
abstract class GenerateOgmiosModelsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val cardanoSchema: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val ogmiosSchema: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    init {
        group = "code generation"
        description = "Deterministically generates Kotlin models and open unions from pinned Ogmios v7.0.0 JSON schemas."
    }

    @TaskAction
    fun generate() {
        val cardanoFile: File = cardanoSchema.get().asFile
        val ogmiosFile: File = ogmiosSchema.get().asFile
        val targetDir: File = outputDir.get().asFile

        if (targetDir.exists()) {
            targetDir.deleteRecursively()
        }
        targetDir.mkdirs()

        val parsed = OgmiosSchemaParser.parseAndVerify(cardanoFile, ogmiosFile)
        val emittedFiles = KotlinModelEmitter.emitAll(parsed)

        emittedFiles.toSortedMap().forEach { (relativePath, content) ->
            val outFile = File(targetDir, relativePath)
            outFile.parentFile.mkdirs()
            val normalized = content.replace("\r\n", "\n").trimEnd() + "\n"
            outFile.writeText(normalized, Charsets.UTF_8)
        }
    }
}
