package com.landropx.app.core.storage

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class ResumeKey(
    val name: String,
    val sizeBytes: Long,
    val category: PayloadCategory,
) {
    fun serialized(): String = "${category.wireCode}|$sizeBytes|$name"
}

data class ResumeEntry(
    val key: ResumeKey,
    val isMediaStoreUri: Boolean,
    val targetLocation: String,
    val receivedBytes: Long,
)

/**
 * Crash-safe binary journal persisted via atomic temp-file swap in app-private storage.
 * Tracks exact received byte offsets for incomplete .part and MediaStore IS_PENDING files.
 */
class ResumeJournal(
    private val journalFile: File,
) {
    private val lock = Any()
    private val entries = LinkedHashMap<String, ResumeEntry>()

    init {
        loadFromDisk()
    }

    fun getEntry(key: ResumeKey): ResumeEntry? = synchronized(lock) {
        entries[key.serialized()]
    }

    fun upsert(entry: ResumeEntry) = synchronized(lock) {
        entries[entry.key.serialized()] = entry
        persistToDiskLocked()
    }

    fun remove(key: ResumeKey) = synchronized(lock) {
        if (entries.remove(key.serialized()) != null) {
            persistToDiskLocked()
        }
    }

    fun snapshot(): List<ResumeEntry> = synchronized(lock) {
        entries.values.toList()
    }

    fun clearAll() = synchronized(lock) {
        entries.clear()
        runCatching { journalFile.delete() }
    }

    private fun loadFromDisk() {
        if (!journalFile.exists() || journalFile.length() <= 0L) return
        runCatching {
            DataInputStream(BufferedInputStream(FileInputStream(journalFile))).use { input ->
                val magic = input.readInt()
                if (magic != JOURNAL_MAGIC) return
                val count = input.readInt()
                if (count < 0 || count > 50_000) return
                repeat(count) {
                    val name = input.readUTF()
                    val sizeBytes = input.readLong()
                    val category = PayloadCategory.fromWireCode(input.readByte())
                    val isMediaUri = input.readBoolean()
                    val targetLocation = input.readUTF()
                    val receivedBytes = input.readLong()
                    val key = ResumeKey(name, sizeBytes, category)
                    if (receivedBytes > 0L && sizeBytes > 0L) {
                        entries[key.serialized()] = ResumeEntry(
                            key = key,
                            isMediaStoreUri = isMediaUri,
                            targetLocation = targetLocation,
                            receivedBytes = minOf(receivedBytes, sizeBytes),
                        )
                    }
                }
            }
        }
    }

    private fun persistToDiskLocked() {
        runCatching {
            journalFile.parentFile?.mkdirs()
            val bytesOut = ByteArrayOutputStream()
            DataOutputStream(bytesOut).use { out ->
                out.writeInt(JOURNAL_MAGIC)
                out.writeInt(entries.size)
                for (entry in entries.values) {
                    out.writeUTF(entry.key.name)
                    out.writeLong(entry.key.sizeBytes)
                    out.writeByte(entry.key.category.wireCode.toInt())
                    out.writeBoolean(entry.isMediaStoreUri)
                    out.writeUTF(entry.targetLocation)
                    out.writeLong(entry.receivedBytes)
                }
                out.flush()
            }
            val tmpFile = File(journalFile.parentFile, "${journalFile.name}.tmp")
            FileOutputStream(tmpFile).use { fos ->
                fos.write(bytesOut.toByteArray())
                fos.fd.sync()
            }
            if (journalFile.exists()) {
                journalFile.delete()
            }
            tmpFile.renameTo(journalFile)
        }
    }

    companion object {
        private const val JOURNAL_MAGIC = 0x4C524A31 // "LRJ1"
    }
}
