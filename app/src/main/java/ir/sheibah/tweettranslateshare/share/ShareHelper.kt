package ir.sheibah.tweettranslateshare.share

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

object ShareHelper {

    /** Files that are handed to other apps live here and are exposed via FileProvider. */
    fun shareDir(context: Context): File = File(context.cacheDir, "shared").apply { mkdirs() }

    fun copyToClipboard(context: Context, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("translation", text))
    }

    /**
     * Sends the card (plus optional photos) and the caption to Eitaa through Android Share.
     * The caption is also expected to be on the clipboard, because Eitaa may ignore EXTRA_TEXT.
     * Returns nothing; shows the system chooser unless a preferred package is configured.
     */
    fun sendToEitaa(
        activity: Activity,
        cardFile: File,
        photoFiles: List<File>,
        text: String,
        preferredPackage: String,
        sendPhotosSeparately: Boolean,
    ) {
        val uris = arrayListOf(uriFor(activity, cardFile))
        if (sendPhotosSeparately) photoFiles.forEach { uris += uriFor(activity, it) }

        fun buildIntent(): Intent {
            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uris[0])
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "image/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                }
            }
            return intent.apply {
                if (text.isNotBlank()) putExtra(Intent.EXTRA_TEXT, text)
                // ClipData makes the read permission reach the target app and the chooser.
                clipData = ClipData.newUri(activity.contentResolver, "tweet", uris[0]).apply {
                    uris.drop(1).forEach { addItem(ClipData.Item(it)) }
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        val pkg = preferredPackage.trim()
        if (pkg.isNotEmpty()) {
            try {
                activity.startActivity(buildIntent().setPackage(pkg))
                return
            } catch (_: ActivityNotFoundException) {
                // Package not installed or not handling images: fall back to the chooser below.
            }
        }
        activity.startActivity(Intent.createChooser(buildIntent(), "ارسال به ایتا"))
    }

    private fun uriFor(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}
