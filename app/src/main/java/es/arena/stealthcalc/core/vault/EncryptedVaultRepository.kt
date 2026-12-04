/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package es.arena.stealthcalc.core.vault

import android.content.Context
import es.arena.stealthcalc.core.security.DiscreetAccessGate
import es.arena.stealthcalc.core.security.VaultCryptoEngine
import es.arena.stealthcalc.core.shelter.ShelterIntegrationController
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID

/**
 * Local-first encrypted repository storing private notes, imported files, and Shelter companion
 * app targets inside the app's private internal directory (`/data/user/<profileId>/<pkg>/files/vault_store`).
 *
 * Every record and filename is stored under opaque UUID identifiers (`<uuid>.vnote`, `<uuid>.vblob`,
 * `<uuid>.vmeta`) encrypted with AES-256-GCM and record-bound AAD (`VNOTE_V1:<uuid>`, etc.) so an
 * attacker cannot swap ciphertexts or infer filenames/sizes from directory listings.
 */
class EncryptedVaultRepository(
    context: Context,
    private val cryptoEngine: VaultCryptoEngine
) {

    data class VaultNote(
        val id: String,
        val title: String,
        val category: String,
        val content: String,
        val createdAtMs: Long,
        val updatedAtMs: Long
    )

    data class VaultFileEntry(
        val id: String,
        val originalName: String,
        val mimeType: String,
        val plainSizeBytes: Long,
        val sha256Hex: String,
        val importedAtMs: Long
    )

    data class ShelterTargetApp(
        val packageName: String,
        val label: String,
        val autoFreezeOnLock: Boolean
    )

    private val baseVaultDir = File(context.filesDir, DiscreetAccessGate.VAULT_DIR_NAME)
    private val notesDir: File
        get() = File(baseVaultDir, "notes").apply { if (!exists()) mkdirs() }
    private val blobsDir: File
        get() = File(baseVaultDir, "blobs").apply { if (!exists()) mkdirs() }
    private val shelterTargetsFile: File
        get() = File(baseVaultDir, "shelter_targets.vcfg")

    // -------------------- Encrypted Notes --------------------

    fun listNotes(dek: ByteArray): List<VaultNote> {
        val files = notesDir.listFiles { f -> f.isFile && f.name.endsWith(EXT_NOTE) }
            ?: return emptyList()
        val notes = mutableListOf<VaultNote>()
        for (file in files) {
            val id = file.name.removeSuffix(EXT_NOTE)
            if (!isSafeUuid(id)) continue
            try {
                val plain = cryptoEngine.decryptPayload(dek, file.readBytes(), aadNote(id))
                notes.add(deserializeNote(id, plain))
                VaultCryptoEngine.wipeBytes(plain)
            } catch (_: Exception) {
                // Corrupted or tampered note skipped safely
            }
        }
        return notes.sortedByDescending { it.updatedAtMs }
    }

    fun saveNote(
        dek: ByteArray,
        title: String,
        category: String,
        content: String,
        existingId: String? = null
    ): VaultNote {
        val cleanTitle = title.trim().ifEmpty { "Nota sin título" }.take(200)
        val cleanCategory = category.trim().ifEmpty { "General" }.take(64)
        require(content.length <= MAX_NOTE_CHARS) {
            "El contenido excede el límite máximo permitido."
        }

        val now = System.currentTimeMillis()
        val id = if (existingId != null && isSafeUuid(existingId)) existingId else UUID.randomUUID().toString()
        val existingCreatedAt = if (existingId != null) {
            readNoteByIdOrNull(dek, id)?.createdAtMs ?: now
        } else {
            now
        }

        val note = VaultNote(
            id = id,
            title = cleanTitle,
            category = cleanCategory,
            content = content,
            createdAtMs = existingCreatedAt,
            updatedAtMs = now
        )

        val serialized = serializeNote(note)
        try {
            val encrypted = cryptoEngine.encryptPayload(dek, serialized, aadNote(id))
            DiscreetAccessGate.writeAtomically(File(notesDir, "$id$EXT_NOTE"), encrypted)
        } finally {
            VaultCryptoEngine.wipeBytes(serialized)
        }
        return note
    }

    fun deleteNote(id: String): Boolean {
        if (!isSafeUuid(id)) return false
        val target = File(notesDir, "$id$EXT_NOTE")
        if (!target.exists()) return false
        DiscreetAccessGate.shredFile(target)
        return true
    }

    private fun readNoteByIdOrNull(dek: ByteArray, id: String): VaultNote? {
        if (!isSafeUuid(id)) return null
        val file = File(notesDir, "$id$EXT_NOTE")
        if (!file.exists()) return null
        return try {
            val plain = cryptoEngine.decryptPayload(dek, file.readBytes(), aadNote(id))
            try {
                deserializeNote(id, plain)
            } finally {
                VaultCryptoEngine.wipeBytes(plain)
            }
        } catch (_: Exception) {
            null
        }
    }

    // -------------------- Encrypted Files --------------------

    fun listFiles(dek: ByteArray): List<VaultFileEntry> {
        val metaFiles = blobsDir.listFiles { f -> f.isFile && f.name.endsWith(EXT_META) }
            ?: return emptyList()
        val entries = mutableListOf<VaultFileEntry>()
        for (metaFile in metaFiles) {
            val id = metaFile.name.removeSuffix(EXT_META)
            if (!isSafeUuid(id)) continue
            val blobFile = File(blobsDir, "$id$EXT_BLOB")
            if (!blobFile.exists()) continue
            try {
                val plainMeta = cryptoEngine.decryptPayload(dek, metaFile.readBytes(), aadMeta(id))
                entries.add(deserializeFileMeta(id, plainMeta))
                VaultCryptoEngine.wipeBytes(plainMeta)
            } catch (_: Exception) {
                // Skip tampered entry
            }
        }
        return entries.sortedByDescending { it.importedAtMs }
    }

    @Throws(IllegalArgumentException::class)
    fun importFileStream(
        dek: ByteArray,
        originalName: String,
        mimeType: String,
        inputStream: InputStream
    ): VaultFileEntry {
        val rawBytes = readBoundedBytes(inputStream, MAX_FILE_BYTES)
        return try {
            val id = UUID.randomUUID().toString()
            val sha256 = VaultCryptoEngine.sha256Hex(rawBytes)
            val entry = VaultFileEntry(
                id = id,
                originalName = sanitizeDisplayFileName(originalName),
                mimeType = mimeType.ifBlank { "application/octet-stream" }.take(128),
                plainSizeBytes = rawBytes.size.toLong(),
                sha256Hex = sha256,
                importedAtMs = System.currentTimeMillis()
            )
            val encryptedBlob = cryptoEngine.encryptPayload(dek, rawBytes, aadBlob(id))
            val plainMeta = serializeFileMeta(entry)
            val encryptedMeta = try {
                cryptoEngine.encryptPayload(dek, plainMeta, aadMeta(id))
            } finally {
                VaultCryptoEngine.wipeBytes(plainMeta)
            }

            DiscreetAccessGate.writeAtomically(File(blobsDir, "$id$EXT_BLOB"), encryptedBlob)
            DiscreetAccessGate.writeAtomically(File(blobsDir, "$id$EXT_META"), encryptedMeta)
            entry
        } finally {
            VaultCryptoEngine.wipeBytes(rawBytes)
        }
    }

    @Throws(IllegalStateException::class)
    fun decryptFileBytes(dek: ByteArray, id: String): ByteArray {
        require(isSafeUuid(id)) { "Identificador inválido" }
        val blobFile = File(blobsDir, "$id$EXT_BLOB")
        check(blobFile.exists()) { "Archivo cifrado no encontrado" }
        return cryptoEngine.decryptPayload(dek, blobFile.readBytes(), aadBlob(id))
    }

    fun deleteFileEntry(id: String): Boolean {
        if (!isSafeUuid(id)) return false
        val blobFile = File(blobsDir, "$id$EXT_BLOB")
        val metaFile = File(blobsDir, "$id$EXT_META")
        val existed = blobFile.exists() || metaFile.exists()
        DiscreetAccessGate.shredFile(blobFile)
        DiscreetAccessGate.shredFile(metaFile)
        return existed
    }

    // -------------------- Encrypted Shelter Target Apps --------------------

    fun listShelterTargets(dek: ByteArray): List<ShelterTargetApp> {
        if (!shelterTargetsFile.exists()) return emptyList()
        return try {
            val plain = cryptoEngine.decryptPayload(dek, shelterTargetsFile.readBytes(), AAD_SHELTER_CFG)
            try {
                deserializeShelterTargets(plain)
            } finally {
                VaultCryptoEngine.wipeBytes(plain)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Throws(IllegalArgumentException::class)
    fun addShelterTarget(
        dek: ByteArray,
        packageName: String,
        label: String,
        autoFreezeOnLock: Boolean = true
    ): List<ShelterTargetApp> {
        val cleanPkg = packageName.trim()
        require(ShelterIntegrationController.isValidAndroidPackageName(cleanPkg)) {
            "Nombre de paquete Android inválido (ej. org.thoughtcrime.securesms)."
        }
        val cleanLabel = label.trim().ifEmpty { cleanPkg }.take(80)
        val updated = listShelterTargets(dek)
            .filterNot { it.packageName == cleanPkg }
            .plus(ShelterTargetApp(cleanPkg, cleanLabel, autoFreezeOnLock))
            .sortedBy { it.label.lowercase() }
        saveShelterTargets(dek, updated)
        return updated
    }

    fun removeShelterTarget(dek: ByteArray, packageName: String): List<ShelterTargetApp> {
        val updated = listShelterTargets(dek).filterNot { it.packageName == packageName.trim() }
        saveShelterTargets(dek, updated)
        return updated
    }

    private fun saveShelterTargets(dek: ByteArray, list: List<ShelterTargetApp>) {
        val serialized = serializeShelterTargets(list)
        try {
            val encrypted = cryptoEngine.encryptPayload(dek, serialized, AAD_SHELTER_CFG)
            DiscreetAccessGate.writeAtomically(shelterTargetsFile, encrypted)
        } finally {
            VaultCryptoEngine.wipeBytes(serialized)
        }
    }

    // -------------------- Binary Serialization Helpers --------------------

    private fun serializeNote(note: VaultNote): ByteArray {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            out.writeByte(RECORD_VERSION_1)
            out.writeUTF(note.title)
            out.writeUTF(note.category)
            val contentBytes = note.content.toByteArray(Charsets.UTF_8)
            out.writeInt(contentBytes.size)
            out.write(contentBytes)
            VaultCryptoEngine.wipeBytes(contentBytes)
            out.writeLong(note.createdAtMs)
            out.writeLong(note.updatedAtMs)
        }
        return baos.toByteArray()
    }

    private fun deserializeNote(id: String, bytes: ByteArray): VaultNote {
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            val v = input.readByte().toInt()
            check(v == RECORD_VERSION_1) { "Unsupported note format $v" }
            val title = input.readUTF()
            val category = input.readUTF()
            val contentLen = input.readInt()
            check(contentLen in 0..(MAX_NOTE_CHARS * 4)) { "Invalid content length" }
            val contentBytes = ByteArray(contentLen)
            input.readFully(contentBytes)
            val content = String(contentBytes, Charsets.UTF_8)
            VaultCryptoEngine.wipeBytes(contentBytes)
            val createdAt = input.readLong()
            val updatedAt = input.readLong()
            return VaultNote(id, title, category, content, createdAt, updatedAt)
        }
    }

    private fun serializeFileMeta(entry: VaultFileEntry): ByteArray {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            out.writeByte(RECORD_VERSION_1)
            out.writeUTF(entry.originalName)
            out.writeUTF(entry.mimeType)
            out.writeLong(entry.plainSizeBytes)
            out.writeUTF(entry.sha256Hex)
            out.writeLong(entry.importedAtMs)
        }
        return baos.toByteArray()
    }

    private fun deserializeFileMeta(id: String, bytes: ByteArray): VaultFileEntry {
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            val v = input.readByte().toInt()
            check(v == RECORD_VERSION_1) { "Unsupported file meta format $v" }
            val name = input.readUTF()
            val mime = input.readUTF()
            val size = input.readLong()
            val sha = input.readUTF()
            val importedAt = input.readLong()
            return VaultFileEntry(id, name, mime, size, sha, importedAt)
        }
    }

    private fun serializeShelterTargets(targets: List<ShelterTargetApp>): ByteArray {
        val baos = ByteArrayOutputStream()
        DataOutputStream(baos).use { out ->
            out.writeByte(RECORD_VERSION_1)
            out.writeInt(targets.size)
            for (t in targets) {
                out.writeUTF(t.packageName)
                out.writeUTF(t.label)
                out.writeBoolean(t.autoFreezeOnLock)
            }
        }
        return baos.toByteArray()
    }

    private fun deserializeShelterTargets(bytes: ByteArray): List<ShelterTargetApp> {
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            val v = input.readByte().toInt()
            check(v == RECORD_VERSION_1) { "Unsupported targets format $v" }
            val count = input.readInt()
            check(count in 0..500) { "Invalid targets count" }
            val result = ArrayList<ShelterTargetApp>(count)
            repeat(count) {
                val pkg = input.readUTF()
                val label = input.readUTF()
                val freeze = input.readBoolean()
                if (ShelterIntegrationController.isValidAndroidPackageName(pkg)) {
                    result.add(ShelterTargetApp(pkg, label, freeze))
                }
            }
            return result
        }
    }

    companion object {
        private const val RECORD_VERSION_1 = 1
        private const val EXT_NOTE = ".vnote"
        private const val EXT_BLOB = ".vblob"
        private const val EXT_META = ".vmeta"
        private const val AAD_SHELTER_CFG = "VSHELTER_TARGETS_V1"
        const val MAX_NOTE_CHARS = 65_536
        const val MAX_FILE_BYTES = 20 * 1024 * 1024 // 20 MiB bounded in-memory encryption limit

        private val SAFE_UUID_REGEX = Regex("^[0-9a-fA-F-]{36}$")

        private fun aadNote(id: String) = "VNOTE_V1:$id"
        private fun aadBlob(id: String) = "VBLOB_V1:$id"
        private fun aadMeta(id: String) = "VMETA_V1:$id"

        fun isSafeUuid(value: String): Boolean = SAFE_UUID_REGEX.matches(value)

        fun sanitizeDisplayFileName(raw: String): String {
            val cleaned = raw.replace('/', '_').replace('\\', '_').replace('\u0000', '_').trim()
            return cleaned.ifEmpty { "archivo_privado.bin" }.take(180)
        }

        private fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray {
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > maxBytes) {
                    buf.fill(0)
                    throw IllegalArgumentException(
                        "El archivo supera el límite de seguridad de ${maxBytes / (1024 * 1024)} MB."
                    )
                }
                out.write(buf, 0, read)
            }
            buf.fill(0)
            return out.toByteArray()
        }
    }
}
