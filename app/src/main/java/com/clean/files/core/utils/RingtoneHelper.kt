package com.clean.files.core.utils

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import com.clean.files.data.model.FileItem
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

object RingtoneHelper {

    fun showSetAsRingtoneDialog(context: Context, song: FileItem) {
        val options = arrayOf(
            "📞 Phone Ringtone",
            "🔔 Notification Sound",
            "⏰ Alarm Sound"
        )

        MaterialAlertDialogBuilder(context)
            .setTitle("Set as Sound / Ringtone")
            .setItems(options) { dialog, which ->
                val type = when (which) {
                    0 -> RingtoneManager.TYPE_RINGTONE
                    1 -> RingtoneManager.TYPE_NOTIFICATION
                    2 -> RingtoneManager.TYPE_ALARM
                    else -> RingtoneManager.TYPE_RINGTONE
                }
                val label = when (which) {
                    0 -> "Phone Ringtone"
                    1 -> "Notification Sound"
                    2 -> "Alarm Sound"
                    else -> "Ringtone"
                }
                applyRingtone(context, song, type, label)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun applyRingtone(context: Context, song: FileItem, type: Int, label: String = "Ringtone") {
        // Android 6.0+ Write System Settings permission check
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (!Settings.System.canWrite(context)) {
                MaterialAlertDialogBuilder(context)
                    .setTitle("Permission Needed")
                    .setMessage("To set this song as your $label, please allow 'Modify system settings'.")
                    .setPositiveButton("Allow") { _, _ ->
                        try {
                            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                                data = Uri.parse("package:${context.packageName}")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            Toast.makeText(context, "Please enable permission in Settings", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
                return
            }
        }

        val targetFile = File(song.path)
        if (!targetFile.exists()) {
            Toast.makeText(context, "Audio file not found on storage", Toast.LENGTH_SHORT).show()
            return
        }

        // Scan file and register as media audio
        MediaScannerConnection.scanFile(
            context.applicationContext,
            arrayOf(targetFile.absolutePath),
            arrayOf(song.mimeType.ifEmpty { "audio/*" })
        ) { _, uri ->
            (context as? Activity)?.runOnUiThread {
                try {
                    val finalUri = uri ?: song.uri
                    val resolver = context.contentResolver

                    // Update MediaStore flags
                    val values = ContentValues().apply {
                        put(MediaStore.Audio.Media.IS_RINGTONE, type == RingtoneManager.TYPE_RINGTONE)
                        put(MediaStore.Audio.Media.IS_NOTIFICATION, type == RingtoneManager.TYPE_NOTIFICATION)
                        put(MediaStore.Audio.Media.IS_ALARM, type == RingtoneManager.TYPE_ALARM)
                        put(MediaStore.Audio.Media.IS_MUSIC, true)
                    }

                    try {
                        resolver.update(finalUri, values, null, null)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }

                    RingtoneManager.setActualDefaultRingtoneUri(context, type, finalUri)
                    Toast.makeText(context, "Successfully set as $label! 🎵", Toast.LENGTH_LONG).show()
                } catch (e: Exception) {
                    e.printStackTrace()
                    Toast.makeText(context, "Unable to set $label: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}
