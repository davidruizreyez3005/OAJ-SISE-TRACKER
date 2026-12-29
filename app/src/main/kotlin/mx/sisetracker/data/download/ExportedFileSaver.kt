package mx.sisetracker.data.download

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mx.sisetracker.data.capture.DownloadsSaver
import mx.sisetracker.data.sentencias.ExportedFile

/** Keeps an Excel file the user exported on the official page, next to the case's other downloads. */
class ExportedFileSaver(private val context: Context, private val downloads: DownloadsSaver, private val dir: File) {
    /** Null if it couldn't be written. On Android 8–9 it stays in the app's cache, to share (see [SavedFiles.openIntent]). */
    suspend fun save(export: ExportedFile): SavedFiles? {
        val expediente = export.expediente?.replace('/', '-')
        val name = when {
            export.neun == null -> "Resultados del buscador.xlsx"
            else -> "Expediente oficial ${expediente ?: "NEUN ${export.neun}"}.xlsx"
        }
        val file = File(dir, name)
        try {
            withContext(Dispatchers.IO) {
                dir.mkdirs()
                file.writeBytes(export.bytes)
            }
        } catch (e: IOException) {
            return null
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return SavedFiles(listOf(FileProvider.getUriForFile(context, "${context.packageName}.files", file).toString()), folder = null)
        }
        val folder = if (export.neun != null && export.expediente != null) caseFolder(export.expediente, export.neun) else FOLDER
        val uri: Uri? = downloads.saveToDownloads(file, XLSX_MIME_TYPE, folder)
        withContext(Dispatchers.IO) { file.delete() }
        return uri?.let { SavedFiles(listOf(it.toString()), folder) }
    }

    companion object {
        const val XLSX_MIME_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    }
}
