package com.example.system

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/**
 * Secure FileProvider & Content URI wrapper for sharing and opening downloaded content across Android apps
 * without FileUriExposedException or storage permission exceptions.
 * Strictly blocks sharing any file located inside Secret Media Vault directories.
 */
object VeloFileSharing {

    fun getAuthority(context: Context): String = "${context.packageName}.fileprovider"

    fun getShareableUri(context: Context, file: File): Uri? {
        if (!file.exists() || !file.isFile) return null
        val canonical = try {
            file.canonicalPath
        } catch (_: Exception) {
            return null
        }
        val secretDir = File(context.filesDir, "secret_vault").canonicalPath + File.separator
        val previewDir = File(context.cacheDir, "vault_preview").canonicalPath + File.separator
        if (canonical.startsWith(secretDir) || canonical.startsWith(previewDir)) {
            return null
        }
        return try {
            FileProvider.getUriForFile(context, getAuthority(context), file)
        } catch (_: Exception) {
            null
        }
    }

    fun shareFile(
        context: Context,
        file: File,
        mimeType: String,
        title: String
    ): Result<Unit> {
        val contentUri = getShareableUri(context, file)
            ?: return Result.failure(IllegalArgumentException("File cannot be shared."))
        return shareContentUri(context, contentUri, mimeType, title)
    }

    fun shareContentUri(
        context: Context,
        contentUri: Uri,
        mimeType: String,
        title: String
    ): Result<Unit> {
        val safeMime = mimeType.ifBlank { "*/*" }
        val isActivity = context is android.app.Activity
        return try {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = safeMime
                putExtra(Intent.EXTRA_STREAM, contentUri)
                putExtra(Intent.EXTRA_SUBJECT, title)
                clipData = ClipData.newRawUri(title, contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(sendIntent, "Share $title").apply {
                if (!isActivity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            Result.success(Unit)
        } catch (t: Throwable) {
            Result.failure(if (t is Exception) t else IllegalStateException("Unable to share file."))
        }
    }

    fun openWithExternalApp(
        context: Context,
        file: File,
        mimeType: String,
        title: String
    ): Result<Unit> {
        val contentUri = getShareableUri(context, file)
            ?: return Result.failure(IllegalArgumentException("File cannot be opened externally."))
        return openContentUriExternally(context, contentUri, mimeType, title)
    }

    fun openContentUriExternally(
        context: Context,
        contentUri: Uri,
        mimeType: String,
        title: String
    ): Result<Unit> {
        val safeMime = mimeType.ifBlank { "*/*" }
        val isActivity = context is android.app.Activity
        return try {
            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, safeMime)
                clipData = ClipData.newRawUri(title, contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (!isActivity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(viewIntent, "Open $title with").apply {
                if (!isActivity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(chooser)
            Result.success(Unit)
        } catch (t: Throwable) {
            Result.failure(if (t is Exception) t else IllegalStateException("No compatible app found."))
        }
    }

    /**
     * Safely opens any source string (content://, http(s)://, file://, or raw local path)
     * in an external app without ever throwing FileUriExposedException.
     */
    fun openSourceExternally(
        context: Context,
        rawSource: String,
        mimeType: String,
        title: String
    ): Result<Unit> {
        val trimmed = rawSource.trim()
        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("Empty media source."))
        }
        return when {
            trimmed.startsWith("content://", ignoreCase = true) ||
                trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> {
                openContentUriExternally(context, Uri.parse(trimmed), mimeType, title)
            }
            trimmed.startsWith("file://", ignoreCase = true) -> {
                val path = try { Uri.parse(trimmed).path.orEmpty() } catch (_: Throwable) { "" }
                if (path.isNotBlank()) {
                    openWithExternalApp(context, File(path), mimeType, title)
                } else {
                    Result.failure(IllegalArgumentException("Unsupported local file path."))
                }
            }
            else -> openWithExternalApp(context, File(trimmed), mimeType, title)
        }
    }
}
