package ir.sheibah.tweettranslateshare.queue

import kotlinx.serialization.json.Json
import java.io.File

/** Persists the whole queue as one small JSON file in the app's private storage. */
class QueueStore(private val file: File) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(): QueueFile = try {
        if (file.exists()) json.decodeFromString(QueueFile.serializer(), file.readText()) else QueueFile()
    } catch (_: Exception) {
        // Unreadable file: keep a copy for inspection and start with an empty queue.
        runCatching { file.renameTo(File(file.parentFile, file.name + ".bad")) }
        QueueFile()
    }

    fun save(data: QueueFile) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(QueueFile.serializer(), data))
        if (!tmp.renameTo(file)) {
            file.writeText(tmp.readText())
            tmp.delete()
        }
    }
}
