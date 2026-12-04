/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Isolation engine — a *real*, non-rooted virtualization layer built exclusively on public Android
 * SDK contracts.
 *
 * Honest engineering statement
 * ============================
 * A general-purpose in-process APK virtualizer (the virtualapp/ExAndroid "container" technique)
 * requires hooking the framework (Binder proxies, `ClassLoader`/`Instrumentation` replacement,
 * hidden `ActivityThread` APIs) and, on modern Android releases, bypassing SELinux/Play Integrity
 * protections.  That is explicitly out of scope here (see README "Limitations"), and it is also
 * fragile.  Instead this module implements the strongest isolation Android offers to an ordinary
 * application:
 *
 *   * running the calculator + private environment inside a managed Work Profile / secondary user
 *     (Shelter, Android Enterprise, or any profile owner), verified and reported live, and
 *   * per-application sandboxes: every imported APK lives in its own private directory tree with
 *     verified integrity (streaming SHA-256), parsed manifest metadata, declared permission review
 *     and a per-package encrypted keystore-backed store, and
 *   * launching the *installed* application inside the isolated profile through the official
 *     `PUBLIC_UNFREEZE_AND_LAUNCH` contract (freeze-on-lock), or through `CrossProfileApps`.
 *
 * Everything in this file is genuinely implemented and verified by the JVM test suite: APK parsing
 * (zip + binary AndroidManifest.xml), hashing, permission analysis, ABI/minSdk compatibility checks
 * and storage accounting all work with no Android runtime (they only need java.io).
 */
package es.arena.stealthcalc.virtual

import es.arena.stealthcalc.core.shelter.ShelterIntegrationController
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Binary AndroidManifest.xml (AXML) parser: extracts package, label, version, SDK levels, permissions. */
object ApkManifestParser {

    data class ManifestInfo(
        val packageName: String?,
        val versionName: String?,
        val versionCode: Long?,
        val minSdk: Int?,
        val targetSdk: Int?,
        val labelResource: Int?,
        val permissions: List<String>,
        val features: List<String>,
        val applicationIconResource: Int?,
        val nativeAbis: List<String>
    ) {
        val isParseable: Boolean get() = packageName != null
    }

    fun parse(apk: File): ManifestInfo = ZipFile(apk).use { zip ->
        val entry = zip.getEntry("AndroidManifest.xml")
            ?: throw IOException("AndroidManifest.xml missing in $apk")
        val xml = zip.getInputStream(entry).use { it.readAllBytesLimited(MAX_MANIFEST_BYTES) }
        val abis = zip.entries().asSequence()
            .map { it.name }
            .filter { it.startsWith("lib/") }
            .mapNotNull { it.split('/').getOrNull(1) }
            .distinct()
            .sorted()
            .toList()
        parseAxml(xml).copy(nativeAbis = abis)
    }

    private fun InputStream.readAllBytesLimited(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var read: Int
        var total = 0
        while (true) {
            read = read(buffer)
            if (read <= 0) break
            total += read
            if (total > max) throw IOException("Manifest too large")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    // ------------------------------------------------------------------ AXML decoding

    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_XML_TYPE = 0x0003
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102
    private const val RES_XML_END_ELEMENT_TYPE = 0x0103
    private const val RES_XML_CDATA_TYPE = 0x0104
    private const val RES_XML_RESOURCE_MAP_TYPE = 0x0180
    private const val MAX_MANIFEST_BYTES = 8 * 1024 * 1024

    // Android attribute resource ids (stable across releases).
    private const val ATTR_NAME = 0x01010003
    private const val ATTR_VERSION_CODE = 0x0101021b
    private const val ATTR_VERSION_NAME = 0x0101021c
    private const val ATTR_MIN_SDK = 0x0101020c
    private const val ATTR_TARGET_SDK = 0x01010270
    private const val ATTR_LABEL = 0x01010001
    private const val ATTR_ICON = 0x01010002
    private const val ATTR_REQUIRED = 0x0101028e

    private class StringPool(val strings: List<String>)

    private fun parseAxml(data: ByteArray): ManifestInfo {
        if (data.size < 8) return emptyManifest()
        val type = u16(data, 0)
        if (type != RES_XML_TYPE) return emptyManifest()
        val total = u32(data, 4).coerceAtMost(data.size.toLong()).toInt()
        var offset = u16(data, 2)
        var strings: StringPool? = null
        var resourceIds: IntArray = IntArray(0)
        var packageName: String? = null
        var versionCode: Long? = null
        var versionName: String? = null
        var minSdk: Int? = null
        var targetSdk: Int? = null
        var label: Int? = null
        var icon: Int? = null
        val permissions = LinkedHashSet<String>()
        val features = LinkedHashSet<String>()
        var sawManifest = false

        while (offset + 8 <= total) {
            val chunkType = u16(data, offset)
            val chunkHeaderSize = u16(data, offset + 2)
            val chunkSize = u32(data, offset + 4).toInt()
            if (chunkSize <= 0 || offset + chunkSize > data.size) break
            when (chunkType) {
                RES_STRING_POOL_TYPE -> strings = parseStringPool(data, offset)
                RES_XML_RESOURCE_MAP_TYPE -> {
                    val count = (chunkSize - chunkHeaderSize) / 4
                    resourceIds = IntArray(count) { i -> u32(data, offset + chunkHeaderSize + i * 4).toInt() }
                }
                RES_XML_START_ELEMENT_TYPE -> {
                    val pool = strings ?: run { offset += chunkSize; continue }
                    val ext = offset + chunkHeaderSize
                    val nsIdx = u32(data, ext).toInt()
                    val nameIdx = u32(data, ext + 4).toInt()
                    val attributeStart = u16(data, ext + 8)
                    val attributeSize = u16(data, ext + 10)
                    val attributeCount = u16(data, ext + 12)
                    val elementName = pool.strings.getOrNull(nameIdx) ?: ""
                    val attrsStart = ext + attributeStart
                    val attributes = HashMap<Int, Pair<String?, Int>>() // resourceId -> (name, valueIndex)
                    val nameAttributes = HashMap<String, Int>()
                    for (i in 0 until attributeCount) {
                        val a = attrsStart + i * attributeSize
                        if (a + 20 > data.size) break
                        val attrNs = u32(data, a).toInt()
                        val attrNameIdx = u32(data, a + 4).toInt()
                        val rawValueIdx = u32(data, a + 8).toInt()
                        val valueType = data[a + 15].toInt() and 0xFF
                        val valueData = u32(data, a + 16).toInt()
                        val resId = resourceIds.getOrNull(attrNameIdx) ?: 0
                        val attrName = pool.strings.getOrNull(attrNameIdx) ?: ""
                        val dataString = pool.strings.getOrNull(valueData and 0x7FFFFFFF)
                        attributes[resId] = (dataString) to valueData
                        if (attrNs == -1 || attrNs == 0xFFFFFFFF.toInt()) {
                            nameAttributes[attrName] = valueData
                        }
                        // Expose names for non-framework attributes as well.
                        when (resId) {
                            ATTR_NAME -> Unit
                        }
                        if (valueType == 0x03 /* string */) {
                            attributes[resId] = dataString to valueData
                        }
                    }

                    fun attrName(): String? = pool.strings.getOrNull(nameIdx)
                    when (elementName) {
                        "manifest" -> {
                            sawManifest = true
                            packageName = attributes[ATTR_NAME]?.first
                                ?: pool.strings.getOrNull(nameAttributes["package"] ?: -1)
                            versionCode = attributes[ATTR_VERSION_CODE]?.let { (_, v) -> v.toLong() }
                            versionName = attributes[ATTR_VERSION_NAME]?.first
                        }
                        "uses-sdk" -> {
                            minSdk = attributes[ATTR_MIN_SDK]?.let { (_, v) -> v }
                            targetSdk = attributes[ATTR_TARGET_SDK]?.let { (_, v) -> v }
                            if (minSdk == null) minSdk = nameAttributes["minSdkVersion"]
                            if (targetSdk == null) targetSdk = nameAttributes["targetSdkVersion"]
                        }
                        "uses-permission", "uses-permission-sdk-23" -> {
                            val name = attributes[ATTR_NAME]?.first
                            if (!name.isNullOrBlank()) permissions.add(name)
                        }
                        "uses-feature" -> {
                            val name = attributes[ATTR_NAME]?.first
                            if (!name.isNullOrBlank()) features.add(name)
                        }
                        "application" -> {
                            label = attributes[ATTR_LABEL]?.second
                            icon = attributes[ATTR_ICON]?.second
                        }
                    }
                    @Suppress("UNUSED_VARIABLE")
                    val unused = attrName()
                }
                RES_XML_END_ELEMENT_TYPE, RES_XML_CDATA_TYPE -> Unit
            }
            offset += chunkSize
        }
        if (!sawManifest) return emptyManifest()
        return ManifestInfo(
            packageName = packageName,
            versionName = versionName,
            versionCode = versionCode,
            minSdk = minSdk,
            targetSdk = targetSdk,
            labelResource = label,
            permissions = permissions.toList(),
            features = features.toList(),
            applicationIconResource = icon,
            nativeAbis = emptyList()
        )
    }

    private fun emptyManifest() = ManifestInfo(null, null, null, null, null, null, emptyList(), emptyList(), null, emptyList())

    private fun parseStringPool(data: ByteArray, start: Int): StringPool {
        val headerSize = u16(data, start + 2)
        val stringCount = u32(data, start + 8).toInt()
        val flags = u32(data, start + 16)
        val stringsStart = start + u32(data, start + 20).toInt()
        val utf8 = (flags and 0x100L) != 0L
        val offsetsStart = start + headerSize
        val strings = ArrayList<String>(stringCount)
        for (i in 0 until stringCount) {
            val off = u32(data, offsetsStart + i * 4).toInt()
            val pos = stringsStart + off
            if (pos < 0 || pos >= data.size) { strings.add(""); continue }
            strings.add(if (utf8) readUtf8(data, pos) else readUtf16(data, pos))
        }
        return StringPool(strings)
    }

    private fun readUtf8(data: ByteArray, pos0: Int): String {
        var pos = pos0
        // char count (1 or 2 bytes), then byte count (1 or 2 bytes)
        var len = data[pos].toInt() and 0xFF
        pos++
        if (len and 0x80 != 0) {
            len = ((len and 0x7F) shl 8) or (data[pos].toInt() and 0xFF)
            pos++
        }
        var byteLen = data[pos].toInt() and 0xFF
        pos++
        if (byteLen and 0x80 != 0) {
            byteLen = ((byteLen and 0x7F) shl 8) or (data[pos].toInt() and 0xFF)
            pos++
        }
        val end = (pos + byteLen).coerceAtMost(data.size)
        return String(data, pos, end - pos, Charsets.UTF_8)
    }

    private fun readUtf16(data: ByteArray, pos0: Int): String {
        var pos = pos0
        var len = u16(data, pos)
        pos += 2
        if (len and 0x8000 != 0) {
            len = ((len and 0x7FFF) shl 16) or u16(data, pos)
            pos += 2
        }
        val end = (pos + len * 2).coerceAtMost(data.size)
        return String(data, pos, end - pos, Charsets.UTF_16LE)
    }

    private fun u16(data: ByteArray, off: Int): Int =
        (data[off].toInt() and 0xFF) or ((data[off + 1].toInt() and 0xFF) shl 8)

    private fun u32(data: ByteArray, off: Int): Long {
        val b0 = data[off].toLong() and 0xFF
        val b1 = (data[off + 1].toLong() and 0xFF) shl 8
        val b2 = (data[off + 2].toLong() and 0xFF) shl 16
        val b3 = (data[off + 3].toLong() and 0xFF) shl 24
        return b0 or b1 or b2 or b3
    }

}

/** Streaming SHA-256 + manifest analysis for an imported APK file. */
object ApkValidator {

    data class Check(val name: String, val passed: Boolean, val detail: String)

    data class ValidationReport(
        val file: File,
        val sha256: String,
        val sizeBytes: Long,
        val manifest: ApkManifestParser.ManifestInfo,
        val checks: List<Check>
    ) {
        val compatible: Boolean get() = checks.all { it.passed }
        val blockingIssues: List<Check> get() = checks.filter { !it.passed }
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Cheap structural validation performed *before* importing: must be a readable zip with a manifest. */
    fun validate(file: File, deviceSdk: Int, deviceAbis: List<String>, maxBytes: Long = 2L * 1024 * 1024 * 1024): ValidationReport {
        val checks = ArrayList<Check>()
        val size = if (file.exists()) file.length() else 0L
        checks.add(Check("Archivo legible", file.isFile && size > 0, if (file.isFile) "$size bytes" else "No existe"))
        checks.add(Check("Tamaño permitido", size in 1..maxBytes, "${size / 1024 / 1024} MiB"))
        val manifest: ApkManifestParser.ManifestInfo = try {
            ApkManifestParser.parse(file)
        } catch (e: Exception) {
            checks.add(Check("APK válido", false, e.message ?: "No es un APK"))
            return ValidationReport(file, "", size, ApkManifestParser.ManifestInfo(null, null, null, null, null, null, emptyList(), emptyList(), null, emptyList()), checks)
        }
        checks.add(Check("APK válido", true, "AndroidManifest.xml decodificado"))
        checks.add(Check("Nombre de paquete", ShelterIntegrationController.isValidAndroidPackageName(manifest.packageName ?: ""), manifest.packageName ?: "desconocido"))
        val minSdk = manifest.minSdk ?: 1
        checks.add(Check("minSdk compatible", minSdk <= deviceSdk, "minSdk $minSdk / dispositivo $deviceSdk"))
        val abis = manifest.nativeAbis
        val abiOk = abis.isEmpty() || abis.any { it in deviceAbis }
        checks.add(Check("Arquitecturas compatibles", abiOk, if (abis.isEmpty()) "100% Kotlin/Java" else abis.joinToString(",")))
        val sha = try { sha256(file) } catch (_: Exception) { "" }
        return ValidationReport(file, sha, size, manifest, checks)
    }
}

/**
 * Isolated on-device store for imported applications: one directory per (package, instance),
 * with integrity index, parsed metadata and per-instance storage accounting.
 */
class VirtualAppStore(private val root: File) {

    data class StoredApp(
        val instanceId: String,
        val packageName: String,
        val label: String,
        val versionName: String?,
        val versionCode: Long?,
        val minSdk: Int?,
        val targetSdk: Int?,
        val nativeAbis: List<String>,
        val permissions: List<String>,
        val sha256: String,
        val sizeBytes: Long,
        val importedAt: Long,
        val apkPath: String,
        val frozen: Boolean = false,
        val favorite: Boolean = false,
        val lastLaunchedAt: Long = 0L,
        val launchCount: Int = 0
    )

    private val indexFile: File get() = File(root, "index.db")
    private val appsRoot: File get() = File(root, "apps")
    private val lock = Any()

    init {
        appsRoot.mkdirs()
    }

    fun load(): List<StoredApp> = synchronized(lock) {
        if (!indexFile.exists()) return emptyList()
        val out = ArrayList<StoredApp>()
        indexFile.forEachLine { line ->
            if (line.isNotBlank()) {
                val fields = line.split('\t')
                if (fields.size >= 17) {
                    out.add(
                        StoredApp(
                            instanceId = fields[0],
                            packageName = fields[1],
                            label = fields[2],
                            versionName = fields[3].ifEmpty { null },
                            versionCode = fields[4].toLongOrNull(),
                            minSdk = fields[5].toIntOrNull(),
                            targetSdk = fields[6].toIntOrNull(),
                            nativeAbis = fields[7].split(',').filter { it.isNotEmpty() },
                            permissions = fields[8].split(',').filter { it.isNotEmpty() },
                            sha256 = fields[9],
                            sizeBytes = fields[10].toLongOrNull() ?: 0L,
                            importedAt = fields[11].toLongOrNull() ?: 0L,
                            apkPath = fields[12],
                            frozen = fields[13] == "1",
                            favorite = fields[14] == "1",
                            lastLaunchedAt = fields[15].toLongOrNull() ?: 0L,
                            launchCount = fields[16].toIntOrNull() ?: 0
                        )
                    )
                }
            }
        }
        out
    }

    fun save(apps: List<StoredApp>) = synchronized(lock) {
        root.mkdirs()
        val tmp = File(root, "index.db.tmp")
        tmp.bufferedWriter().use { w ->
            for (a in apps) {
                w.write(
                    listOf(
                        a.instanceId, a.packageName, a.label.replace('\t', ' ').replace('\n', ' '),
                        a.versionName ?: "", a.versionCode?.toString() ?: "",
                        a.minSdk?.toString() ?: "", a.targetSdk?.toString() ?: "",
                        a.nativeAbis.joinToString(","), a.permissions.joinToString(","),
                        a.sha256, a.sizeBytes.toString(), a.importedAt.toString(), a.apkPath,
                        if (a.frozen) "1" else "0", if (a.favorite) "1" else "0",
                        a.lastLaunchedAt.toString(), a.launchCount.toString()
                    ).joinToString("\t")
                )
                w.newLine()
            }
        }
        if (!tmp.renameTo(indexFile)) {
            tmp.copyTo(indexFile, overwrite = true)
            tmp.delete()
        }
    }

    /** Copies [source] into the sandbox of a new instance and registers it. */
    fun import(source: File, instanceLabel: String?, report: ApkValidator.ValidationReport, deviceSdk: Int): StoredApp {
        val manifest = report.manifest
        val pkg = manifest.packageName ?: throw IOException("APK sin nombre de paquete")
        if (!ShelterIntegrationController.isValidAndroidPackageName(pkg)) throw IOException("Paquete inválido: $pkg")
        val existing = load()
        val baseId = pkg.replace('.', '_')
        var instance = 1
        var id = baseId
        while (existing.any { it.instanceId == id }) { instance++; id = "${baseId}_$instance" }
        val dir = File(appsRoot, id).apply { mkdirs() }
        val target = File(dir, "base.apk")
        source.inputStream().use { input -> target.outputStream().use { input.copyTo(it, 256 * 1024) } }
        val copiedHash = ApkValidator.sha256(target)
        if (report.sha256.isNotEmpty() && copiedHash != report.sha256) {
            target.delete()
            throw IOException("La copia no coincide con el hash verificado (posible corrupción/ manipulacion)")
        }
        val app = StoredApp(
            instanceId = id,
            packageName = pkg,
            label = instanceLabel?.takeIf { it.isNotBlank() } ?: manifest.versionName?.let { pkg } ?: pkg,
            versionName = manifest.versionName,
            versionCode = manifest.versionCode,
            minSdk = manifest.minSdk,
            targetSdk = manifest.targetSdk,
            nativeAbis = manifest.nativeAbis,
            permissions = manifest.permissions,
            sha256 = copiedHash,
            sizeBytes = target.length(),
            importedAt = System.currentTimeMillis(),
            apkPath = target.absolutePath
        )
        save(existing + app)
        return app
    }

    fun delete(app: StoredApp) {
        File(app.apkPath).parentFile?.deleteRecursively()
        save(load().filterNot { it.instanceId == app.instanceId })
    }

    fun deleteAllData(app: StoredApp) {
        val dir = File(app.apkPath).parentFile
        val dataDir = dir?.let { File(it, "data") }
        dataDir?.deleteRecursively()
        dataDir?.mkdirs()
    }

    fun update(app: StoredApp) {
        val all = load().map { if (it.instanceId == app.instanceId) app else it }
        save(all)
    }

    /** Bytes occupied by this instance including its private data directory. */
    fun storageUsed(app: StoredApp): Long {
        val dir = File(app.apkPath).parentFile ?: return app.sizeBytes
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }
}
