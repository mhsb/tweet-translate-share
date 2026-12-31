package ir.sheibah.videoyar

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri

private const val EITAA = "ir.eitaa.messenger"

/** Sends only the video file(s): no tweet text. Falls back to the chooser if Eitaa is missing. */
fun eitaaIntent(context: Context, uris: List<Uri>): Intent {
    val send = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
    } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    }
    send.type = "video/*"
    val clip = ClipData.newRawUri("video", uris.first())
    uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
    send.clipData = clip
    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

    send.setPackage(EITAA)
    if (send.resolveActivity(context.packageManager) != null) return send

    send.setPackage(null)
    return Intent.createChooser(send, "ارسال فیلم")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
}

fun viewIntent(uri: Uri): Intent = Intent(Intent.ACTION_VIEW)
    .setDataAndType(uri, "video/*")
    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
