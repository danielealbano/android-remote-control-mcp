package com.danielealbano.androidremotecontrolmcp.debug

import android.content.BroadcastReceiver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.provider.ContactsContract.RawContacts
import android.util.Log
import androidx.core.graphics.createBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Debug-only [BroadcastReceiver] that gives a raw contact a photo for the contacts E2E test, which cannot set one with
 * `adb shell content write` (the contacts provider refuses it).
 *
 * It draws a 256×256 image, larger than the provider's 96 px thumbnail so the provider also stores a display photo,
 * and writes it as JPEG to `raw_contacts/<id>/display_photo`. Like [E2EConfigReceiver] it lives in the `debug`
 * source set and is gated on `android.permission.DUMP` in the debug manifest, held by the adb shell but not grantable
 * to apps. The write runs off the main thread, with [goAsync] keeping the broadcast open until it ends.
 *
 * **Usage** (from an E2E test via adb):
 * ```
 * adb shell am broadcast \
 *   -a com.danielealbano.androidremotecontrolmcp.debug.E2E_CONTACT_PHOTO \
 *   -n <app-id>/com.danielealbano.androidremotecontrolmcp.debug.E2EContactPhotoReceiver \
 *   --el raw_contact_id <id>
 * ```
 */
class E2EContactPhotoReceiver : BroadcastReceiver() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val rawContactId = intent.getLongExtra(EXTRA_RAW_CONTACT_ID, 0L)
        if (intent.action != ACTION_E2E_CONTACT_PHOTO || rawContactId <= 0L) {
            Log.w(TAG, "Ignoring action ${intent.action} for raw contact $rawContactId")
            return
        }
        val pending = goAsync()
        scope.launch {
            try {
                writePhoto(context, rawContactId)
                Log.i(TAG, "Photo written for raw contact $rawContactId")
            } catch (e: IOException) {
                Log.e(TAG, "The photo could not be written: ${e.javaClass.simpleName}")
            } catch (e: SecurityException) {
                Log.e(TAG, "The photo could not be written: ${e.javaClass.simpleName}")
            } finally {
                pending.finish()
            }
        }
    }

    private fun writePhoto(
        context: Context,
        rawContactId: Long,
    ) {
        val bitmap = createBitmap(PHOTO_SIZE, PHOTO_SIZE)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(PHOTO_RED, PHOTO_GREEN, PHOTO_BLUE))
        canvas.drawCircle(PHOTO_SIZE / 2f, PHOTO_SIZE / 2f, PHOTO_SIZE / 4f, Paint().apply { color = Color.WHITE })
        val jpeg = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }
        bitmap.recycle()
        val uri =
            Uri.withAppendedPath(
                ContentUris.withAppendedId(RawContacts.CONTENT_URI, rawContactId),
                RawContacts.DisplayPhoto.CONTENT_DIRECTORY,
            )
        val descriptor =
            context.contentResolver.openAssetFileDescriptor(uri, "rw") ?: throw IOException("no descriptor")
        descriptor.use { it.createOutputStream().use { output -> output.write(jpeg.toByteArray()) } }
    }

    companion object {
        private const val TAG = "E2E:ContactPhoto"
        const val ACTION_E2E_CONTACT_PHOTO = "com.danielealbano.androidremotecontrolmcp.debug.E2E_CONTACT_PHOTO"
        private const val EXTRA_RAW_CONTACT_ID = "raw_contact_id"
        private const val PHOTO_SIZE = 256
        private const val JPEG_QUALITY = 90
        private const val PHOTO_RED = 33
        private const val PHOTO_GREEN = 150
        private const val PHOTO_BLUE = 243
    }
}
