package com.shieldstream.tv.desktop

import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Copia de los perfiles, sus listas, lo visto y los ajustes en un solo archivo, para llevarla a otro PC. Las claves y
 * las sesiones no van dentro: están cifradas para este usuario de Windows y en otro no valdrían.
 */
object Backup {
    private val NAMES = Regex("config\\.json|profiles\\.json|library-[\\w-]+\\.json|broken-sources\\.json|requests\\.json|estrenos-avisados\\.json")
    private val dir: File get() = ConfigStore.defaultFile().parentFile

    fun write(target: File, from: File = dir): Int {
        val files = from.listFiles().orEmpty().filter { it.isFile && NAMES.matches(it.name) }
        ZipOutputStream(target.outputStream().buffered()).use { zip ->
            files.forEach { f ->
                zip.putNextEntry(ZipEntry(f.name))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        return files.size
    }

    /** Lo que había queda al lado, con «.antes». Solo se aceptan los nombres conocidos: nada fuera de la carpeta de Bambi. */
    fun read(source: File, to: File = dir): Int {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(source.inputStream().buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory && NAMES.matches(entry.name)) entries[entry.name] = zip.readNBytes(64 * 1024 * 1024)
            }
        }
        require("profiles.json" in entries) { "Ese archivo no es una copia de Bambi." }
        to.mkdirs()
        entries.forEach { (name, bytes) ->
            val file = File(to, name)
            if (file.exists()) file.copyTo(File(to, "$name.antes"), overwrite = true)
            file.writeBytes(bytes)
        }
        return entries.size
    }

    fun chooseSave(): File? = dialog("Guardar la copia de Bambi", FileDialog.SAVE, "Copia de Bambi ${LocalDate.now()}.zip")
        ?.let { if (it.extension.equals("zip", true)) it else File(it.path + ".zip") }

    fun chooseOpen(): File? = dialog("Elige la copia de Bambi", FileDialog.LOAD, "*.zip")

    private fun dialog(title: String, mode: Int, name: String): File? {
        val dialog = FileDialog(null as Frame?, title, mode).apply { file = name; isVisible = true }
        return dialog.file?.let { File(dialog.directory, it) }
    }
}
