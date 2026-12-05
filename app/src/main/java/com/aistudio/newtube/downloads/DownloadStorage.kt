package com.aistudio.newtube.downloads

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.aistudio.newtube.data.local.DownloadEntity
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class PublishedMediaResult(
    val contentUri: String?,
    val filePath: String?,
    val sizeBytes: Long
)

object DownloadStorage {

    const val PUBLIC_APP_FOLDER = "Suii-Tubee"

    fun getPartDir(context: Context): File {
        return File(context.cacheDir, "dl_parts").apply { mkdirs() }
    }

    fun getPublicFolderDisplayLabel(isAudioOnly: Boolean): String {
        return if (isAudioOnly) {
            "Music/$PUBLIC_APP_FOLDER/"
        } else {
            "Movies/$PUBLIC_APP_FOLDER/"
        }
    }

    fun resolveMimeAndExtension(formatLabel: String, isAudioOnly: Boolean): Pair<String, String> {
        val isWebm = formatLabel.contains("WEBM", ignoreCase = true) || formatLabel.contains("OPUS", ignoreCase = true)
        return if (isAudioOnly) {
            if (isWebm) "audio/webm" to "webm" else "audio/mp4" to "m4a"
        } else {
            if (isWebm) "video/webm" to "webm" else "video/mp4" to "mp4"
        }
    }

    fun sanitizeFileBaseName(title: String, resolution: String, isAudioOnly: Boolean): String {
        val cleaned = title
            .replace(Regex("[\\\\/:*?\"<>|]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(70)
            .ifBlank { "SuiiTube_Media" }
        val suffix = if (isAudioOnly) "Audio" else resolution.replace(Regex("[^a-zA-Z0-9]"), "")
        return if (suffix.isNotBlank()) "${cleaned}_$suffix" else cleaned
    }

    /**
     * Publishes a verified complete media file to Android's public Movies/Suii-Tubee or Music/Suii-Tubee
     * storage via MediaStore (API 29+) or public external directory + MediaScanner (API 24-28).
     */
    fun publishToPublicStorage(
        context: Context,
        tempFile: File,
        title: String,
        resolution: String,
        isAudioOnly: Boolean,
        mimeType: String,
        extension: String
    ): PublishedMediaResult? {
        if (!tempFile.exists() || tempFile.length() == 0L) return null
        val baseName = sanitizeFileBaseName(title, resolution, isAudioOnly)
        val fileName = "$baseName.$extension"

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            publishViaMediaStore(context, tempFile, baseName, fileName, isAudioOnly, mimeType)
        } else {
            publishLegacyPublicFile(context, tempFile, baseName, extension, isAudioOnly, mimeType)
        }
    }

    private fun publishViaMediaStore(
        context: Context,
        sourceFile: File,
        baseName: String,
        fileName: String,
        isAudioOnly: Boolean,
        mimeType: String
    ): PublishedMediaResult? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val relativeDir = if (isAudioOnly) {
            "${Environment.DIRECTORY_MUSIC}/$PUBLIC_APP_FOLDER"
        } else {
            "${Environment.DIRECTORY_MOVIES}/$PUBLIC_APP_FOLDER"
        }
        val collection = if (isAudioOnly) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.TITLE, baseName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativeDir)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(collection, values) ?: return null
        return try {
            resolver.openOutputStream(itemUri, "w")?.use { output ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
                output.flush()
            } ?: throw IllegalStateException("Failed to open MediaStore output stream")

            val doneValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, doneValues, null, null)
            PublishedMediaResult(
                contentUri = itemUri.toString(),
                filePath = null,
                sizeBytes = sourceFile.length()
            )
        } catch (_: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun publishLegacyPublicFile(
        context: Context,
        sourceFile: File,
        baseName: String,
        extension: String,
        isAudioOnly: Boolean,
        mimeType: String
    ): PublishedMediaResult? {
        val publicRoot = Environment.getExternalStoragePublicDirectory(
            if (isAudioOnly) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
        )
        val publicDir = File(publicRoot, PUBLIC_APP_FOLDER)
        val targetDir = if (publicDir.exists() || publicDir.mkdirs()) {
            publicDir
        } else {
            // Fallback to app external Movies/Music if legacy WRITE_EXTERNAL_STORAGE was denied
            File(
                context.getExternalFilesDir(if (isAudioOnly) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES),
                PUBLIC_APP_FOLDER
            ).apply { mkdirs() }
        }

        val destFile = uniqueDestinationFile(targetDir, baseName, extension)
        return try {
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(destFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                    output.flush()
                }
            }
            MediaScannerConnection.scanFile(
                context,
                arrayOf(destFile.absolutePath),
                arrayOf(mimeType),
                null
            )
            val contentUri = runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", destFile).toString()
            }.getOrNull()
            PublishedMediaResult(
                contentUri = contentUri,
                filePath = destFile.absolutePath,
                sizeBytes = destFile.length()
            )
        } catch (_: Throwable) {
            runCatching { destFile.delete() }
            null
        }
    }

    private fun uniqueDestinationFile(dir: File, baseName: String, extension: String): File {
        var candidate = File(dir, "$baseName.$extension")
        var counter = 1
        while (candidate.exists()) {
            candidate = File(dir, "${baseName}_($counter).$extension")
            counter++
        }
        return candidate
    }

    fun resolveViewUri(context: Context, entity: DownloadEntity): Uri? {
        entity.publicContentUri?.takeIf { it.isNotBlank() }?.let { uriStr ->
            val uri = Uri.parse(uriStr)
            val accessible = runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }.getOrDefault(false)
            if (accessible) return uri
        }
        val path = entity.outputFilePath
        if (!path.isNullOrBlank()) {
            val file = File(path)
            if (file.exists()) {
                return runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                }.getOrNull()
            }
        }
        return null
    }

    fun openDownloadedFile(context: Context, entity: DownloadEntity): Boolean {
        val uri = resolveViewUri(context, entity) ?: return false
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, entity.mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(Intent.createChooser(intent, entity.title).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        }.getOrDefault(false)
    }

    fun shareDownloadedFile(context: Context, entity: DownloadEntity): Boolean {
        val uri = resolveViewUri(context, entity) ?: return false
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = entity.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, entity.title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return runCatching {
            context.startActivity(Intent.createChooser(intent, "Share ${entity.title}").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            true
        }.getOrDefault(false)
    }

    fun deletePublishedAndPartFiles(context: Context, entity: DownloadEntity) {
        entity.publicContentUri?.takeIf { it.isNotBlank() }?.let { uriStr ->
            runCatching { context.contentResolver.delete(Uri.parse(uriStr), null, null) }
        }
        listOfNotNull(entity.outputFilePath, entity.videoFilePath, entity.audioFilePath)
            .forEach { path -> runCatching { File(path).delete() } }
        cleanupPartFiles(context, entity.id)
    }

    fun cleanupPartFiles(context: Context, downloadId: String) {
        val partDir = getPartDir(context)
        partDir.listFiles()?.filter { it.name.startsWith(downloadId) }?.forEach {
            runCatching { it.delete() }
        }
    }
}
