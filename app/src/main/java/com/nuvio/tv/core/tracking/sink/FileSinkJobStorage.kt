package com.nuvio.tv.core.tracking.sink

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/** Stores a queue snapshot as JSON, written atomically so a crash never leaves a half file. */
class FileSinkJobStorage(private val file: File) : SinkJobStorage {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override suspend fun load(): SinkQueueSnapshot = withContext(Dispatchers.IO) {
        runCatching { json.decodeFromString<SinkQueueSnapshot>(file.readText()) }
            .getOrDefault(SinkQueueSnapshot())
    }

    override suspend fun save(snapshot: SinkQueueSnapshot) = withContext(Dispatchers.IO) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeText(json.encodeToString(SinkQueueSnapshot.serializer(), snapshot))
        if (!temp.renameTo(file)) {
            file.delete()
            check(temp.renameTo(file)) { "Unable to save tracking queue" }
        }
    }
}
