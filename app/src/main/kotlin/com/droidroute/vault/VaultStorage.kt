package com.droidroute.vault

import java.io.File
import java.io.IOException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Persistence seam for vault records. The production implementation writes
 * ciphertext+IV+version into app-private storage; no plaintext ever reaches it.
 */
interface VaultStorage {
    @Throws(IOException::class)
    fun loadAll(): Map<String, VaultRecord>

    @Throws(IOException::class)
    fun put(id: String, record: VaultRecord)

    @Throws(IOException::class)
    fun delete(id: String)
}

/**
 * File-backed storage: one JSON document per record inside [directory], written
 * atomically via rename. Ids come from our own code, but stay defensive: characters
 * that could escape the directory are rejected.
 */
class FileVaultStorage(private val directory: File) : VaultStorage {

    private val json = Json { encodeDefaults = false }

    init {
        directory.mkdirs()
    }

    @Throws(IOException::class)
    override fun loadAll(): Map<String, VaultRecord> {
        val files = directory.listFiles { f -> f.isFile && f.name.endsWith(FILE_SUFFIX) } ?: return emptyMap()
        return files.associate { file ->
            val id = file.name.removeSuffix(FILE_SUFFIX)
            id to json.decodeFromString<VaultRecord>(file.readText())
        }
    }

    @Throws(IOException::class)
    override fun put(id: String, record: VaultRecord) {
        val target = fileFor(id)
        val tmp = File(directory, target.name + ".tmp")
        tmp.writeText(json.encodeToString(record))
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) {
                tmp.delete()
                throw IOException("vault record rename failed for id=$id")
            }
        }
    }

    @Throws(IOException::class)
    override fun delete(id: String) {
        fileFor(id).delete()
    }

    private fun fileFor(id: String): File {
        require(id.isNotEmpty() && id.none { it == '/' || it == '\\' || it == '.' }) {
            "unsupported vault id: $id"
        }
        return File(directory, id + FILE_SUFFIX)
    }

    private companion object {
        const val FILE_SUFFIX = ".vault.json"
    }
}
