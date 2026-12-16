package com.example.system

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.app.Activity
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

class VeloNotificationManager(private val context: Context) {

    companion object {
        const val CHANNEL_SYNC = "velo_sync_alerts"
        const val CHANNEL_SECURITY = "velo_security_alerts"
        const val CHANNEL_OFFLINE = "velo_offline_ready"
        const val CHANNEL_DOWNLOADS = "velo_downloads_complete"

        fun openSystemNotificationSettings(context: Context): Result<Unit> {
            return try {
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    }
                } else {
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                }
                if (context !is Activity) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                Result.success(Unit)
            } catch (_: Throwable) {
                openSystemAppPermissionsSettings(context)
            }
        }

        fun openSystemAppPermissionsSettings(context: Context): Result<Unit> {
            return try {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.fromParts("package", context.packageName, null)
                    if (context !is Activity) {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                }
                context.startActivity(intent)
                Result.success(Unit)
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }

    init {
        createChannels()
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return

            val downloadsChannel = NotificationChannel(
                CHANNEL_DOWNLOADS,
                "Downloads",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Completion alerts for downloaded files with 1-tap Open in Velo and Share actions."
            }

            val syncChannel = NotificationChannel(
                CHANNEL_SYNC,
                "Cross-Device E2EE Sync",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Alerts when encrypted shortcuts, passwords, or reading pages sync across devices."
            }

            val securityChannel = NotificationChannel(
                CHANNEL_SECURITY,
                "Privacy & Security Shield",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts for blocked tracker surges, HTTPS upgrades, and vault activity."
            }

            val offlineChannel = NotificationChannel(
                CHANNEL_OFFLINE,
                "Offline Reading Cache",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Notifications when web pages are archived for offline access."
            }

            manager.createNotificationChannels(
                listOf(downloadsChannel, syncChannel, securityChannel, offlineChannel)
            )
        }
    }

    fun hasNotificationPermission(): Boolean {
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val systemEnabled = try {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        } catch (_: Throwable) {
            true
        }
        return runtimeGranted && systemEnabled
    }

    /**
     * Posts a rich Android system notification when a file finishes downloading.
     * - Tapping the notification body or "Open in Velo" fires ACTION_VIEW targeted at Velo Browser's
     *   registered intent filters (PDF, MP4/Video, JPEG/PNG/Image, Audio) with read-URI permission,
     *   or opens a compatible external viewer for archives/APKs/other files.
     * - Tapping "Share" launches the Android share sheet directly with the file's content URI.
     */
    fun notifyDownloadComplete(
        downloadKey: String,
        title: String,
        mimeType: String,
        byteSize: Long,
        contentUri: Uri?,
        savedToGallery: Boolean = false
    ) {
        if (!hasNotificationPermission()) return

        try {
            val safeMime = mimeType.ifBlank { "*/*" }
            val lowerMime = safeMime.lowercase()
            val handledByVeloIntentFilter = lowerMime == "application/pdf" ||
                lowerMime.startsWith("video/") ||
                lowerMime.startsWith("image/") ||
                lowerMime.startsWith("audio/")

            // Only attach content:// URIs to PendingIntents (never file:// to prevent FileUriExposedException)
            val safeContentUri = contentUri?.takeIf { it.scheme.equals("content", ignoreCase = true) }
            val baseRequestCode = 20000 + (downloadKey.hashCode() and 0x7FFF)

            val openIntent = if (safeContentUri != null) {
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(safeContentUri, safeMime)
                    clipData = ClipData.newRawUri(title, safeContentUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    if (handledByVeloIntentFilter) {
                        setPackage(context.packageName)
                    }
                }
            } else {
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
            }

            val openPendingIntent = PendingIntent.getActivity(
                context,
                baseRequestCode,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val sizeLabel = when {
                byteSize >= 1024L * 1024L -> "${"%.1f".format(byteSize / (1024.0 * 1024.0))} MB"
                byteSize > 0L -> "${(byteSize / 1024L).coerceAtLeast(1L)} KB"
                else -> "Saved"
            }
            val locationLabel = if (savedToGallery) "Downloads/Velo & Gallery" else "Downloads/Velo"
            val bodyText = "$sizeLabel • $locationLabel • Tap to open in Velo"

            val builder = NotificationCompat.Builder(context, CHANNEL_DOWNLOADS)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("Download complete: $title")
                .setContentText(bodyText)
                .setStyle(NotificationCompat.BigTextStyle().bigText("$title\n$sizeLabel • Saved to $locationLabel"))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setAutoCancel(true)
                .setContentIntent(openPendingIntent)
                .addAction(
                    android.R.drawable.ic_menu_view,
                    if (handledByVeloIntentFilter) "Open in Velo" else "Open",
                    openPendingIntent
                )

            if (safeContentUri != null) {
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = safeMime
                    putExtra(Intent.EXTRA_STREAM, safeContentUri)
                    putExtra(Intent.EXTRA_SUBJECT, title)
                    clipData = ClipData.newRawUri(title, safeContentUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooserIntent = Intent.createChooser(sendIntent, "Share $title").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val sharePendingIntent = PendingIntent.getActivity(
                    context,
                    baseRequestCode + 1,
                    chooserIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(
                    android.R.drawable.ic_menu_share,
                    "Share",
                    sharePendingIntent
                )
            }

            NotificationManagerCompat.from(context).notify(baseRequestCode, builder.build())
        } catch (_: Throwable) {
            // Permission revoked or OEM notification restriction — never crash the app
        }
    }

    fun notifyOfflinePageCached(title: String, sizeKb: Long) {
        sendNotification(
            channelId = CHANNEL_OFFLINE,
            notificationId = 1001,
            title = "Saved for Offline Reading",
            body = "$title (${sizeKb.coerceAtLeast(1)} KB encrypted & cached locally)"
        )
    }

    fun notifySyncUpdate(summary: String) {
        sendNotification(
            channelId = CHANNEL_SYNC,
            notificationId = 1002,
            title = "Velo E2EE Sync Updated",
            body = summary
        )
    }

    fun notifySecurityAlert(title: String, body: String) {
        sendNotification(
            channelId = CHANNEL_SECURITY,
            notificationId = 1003,
            title = title,
            body = body
        )
    }

    private fun sendNotification(
        channelId: String,
        notificationId: Int,
        title: String,
        body: String
    ) {
        if (!hasNotificationPermission()) return

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Permission revoked at runtime
        }
    }
}
