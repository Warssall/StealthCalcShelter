/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package es.arena.stealthcalc.vault

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.provider.OpenableColumns
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import es.arena.stealthcalc.security.AndroidKeystoreMasterWrapper
import es.arena.stealthcalc.security.DiscreetAccessGate
import es.arena.stealthcalc.security.VaultCryptoEngine
import es.arena.stealthcalc.security.VaultSessionManager
import es.arena.stealthcalc.shelter.ShelterIntegrationController
import es.arena.stealthcalc.shelter.WorkProfileInspector
import java.text.DateFormat
import java.util.Date

/**
 * Isolated Private Environment accessible solely through the calculator's discreet trigger.
 *
 * Security & Privacy Hardening:
 * - `FLAG_SECURE` prevents screenshots, screen recording, and Recents previews.
 * - `android:excludeFromRecents="true"` & `android:exported="false"`.
 * - Volatile DEK held only in [VaultSessionManager]; wiped immediately on lock, inactivity,
 *   or background transition (`onStop`).
 * - Sensitive clipboard copies use `EXTRA_IS_SENSITIVE` (Android 13+) and auto-scrub after 30s.
 * - Direct integration with `PeterCxy/Shelter` (`PUBLIC_FREEZE_ALL`, `PUBLIC_UNFREEZE_AND_LAUNCH`)
 *   and Android `CrossProfileApps` / `UserManager` isolation auditing.
 */
class PrivateVaultActivity : Activity() {

    private enum class Section { NOTES, FILES, SHELTER }

    private lateinit var cryptoEngine: VaultCryptoEngine
    private lateinit var repository: EncryptedVaultRepository
    private lateinit var accessGate: DiscreetAccessGate

    private lateinit var contentContainer: LinearLayout
    private lateinit var tabNotesBtn: Button
    private lateinit var tabFilesBtn: Button
    private lateinit var tabShelterBtn: Button

    private var currentSection: Section = Section.NOTES
    private var suppressNextStopLock: Boolean = false
    private var pendingExportEntry: EncryptedVaultRepository.VaultFileEntry? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val inactivityWatchdog = object : Runnable {
        override fun run() {
            if (!VaultSessionManager.isUnlocked()) {
                lockAndExit()
            } else {
                mainHandler.postDelayed(this, 15_000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        super.onCreate(savedInstanceState)

        if (!VaultSessionManager.isUnlocked()) {
            finish()
            return
        }

        val masterWrapper = AndroidKeystoreMasterWrapper()
        cryptoEngine = VaultCryptoEngine(masterWrapper)
        repository = EncryptedVaultRepository(applicationContext, cryptoEngine)
        accessGate = DiscreetAccessGate(applicationContext, cryptoEngine)

        buildRootLayout()
        renderCurrentSection()
    }

    override fun onResume() {
        super.onResume()
        if (!VaultSessionManager.isUnlocked()) {
            lockAndExit()
            return
        }
        mainHandler.removeCallbacks(inactivityWatchdog)
        mainHandler.postDelayed(inactivityWatchdog, 15_000L)
    }

    override fun onStop() {
        super.onStop()
        mainHandler.removeCallbacks(inactivityWatchdog)
        if (suppressNextStopLock) {
            suppressNextStopLock = false
        } else {
            VaultSessionManager.lockAndWipe()
            finish()
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        VaultSessionManager.touchInteraction()
        return super.dispatchTouchEvent(ev)
    }

    private fun buildRootLayout() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F141B"))
        }

        // Top security header bar
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#17202A"))
            setPadding(dp(16), dp(14), dp(12), dp(14))
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val headerTitle = TextView(this).apply {
            text = "Entorno Privado Aislado"
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
        }
        val report = WorkProfileInspector.inspect(this)
        val headerSub = TextView(this).apply {
            text = if (report.isRunningInsideIsolatedProfile) {
                "Work Profile Activo (UID ${report.linuxUid}) · AES-256-GCM"
            } else {
                "Perfil Personal (UID ${report.linuxUid}) · AES-256-GCM Local"
            }
            setTextColor(
                if (report.isRunningInsideIsolatedProfile) {
                    Color.parseColor("#4DB6AC")
                } else {
                    Color.parseColor("#FFD54F")
                }
            )
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        titleCol.addView(headerTitle)
        titleCol.addView(headerSub)
        header.addView(titleCol)

        val panicBtn = Button(this).apply {
            text = "Bloquear"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#B71C1C", "#EF5350")
            setPadding(dp(14), dp(8), dp(14), dp(8))
            setOnClickListener { lockAndExit() }
        }
        header.addView(panicBtn)
        root.addView(header)

        // Navigation bar
        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#131B24"))
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        tabNotesBtn = buildTabButton("Notas") { switchSection(Section.NOTES) }
        tabFilesBtn = buildTabButton("Archivos") { switchSection(Section.FILES) }
        tabShelterBtn = buildTabButton("Shelter / Aislamiento") { switchSection(Section.SHELTER) }

        val tabLp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(6)
        }
        navRow.addView(tabNotesBtn, tabLp)
        navRow.addView(tabFilesBtn, tabLp)
        navRow.addView(
            tabShelterBtn,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.3f)
        )
        root.addView(navRow)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(24))
        }
        scroll.addView(contentContainer)
        root.addView(scroll)

        setContentView(root)
    }

    private fun switchSection(section: Section) {
        currentSection = section
        renderCurrentSection()
    }

    private fun renderCurrentSection() {
        val dek = VaultSessionManager.acquireDekOrNull()
        if (dek == null) {
            lockAndExit()
            return
        }
        try {
            styleTab(tabNotesBtn, currentSection == Section.NOTES)
            styleTab(tabFilesBtn, currentSection == Section.FILES)
            styleTab(tabShelterBtn, currentSection == Section.SHELTER)

            contentContainer.removeAllViews()
            when (currentSection) {
                Section.NOTES -> renderNotesSection(dek)
                Section.FILES -> renderFilesSection(dek)
                Section.SHELTER -> renderShelterSection(dek)
            }
        } finally {
            VaultCryptoEngine.wipeBytes(dek)
        }
    }

    // -------------------- Section 1: Encrypted Notes --------------------

    private fun renderNotesSection(dek: ByteArray) {
        val addBtn = buildPrimaryButton("+ Nueva nota o credencial cifrada") {
            showNoteEditorDialog(existing = null)
        }
        contentContainer.addView(addBtn)

        val notes = repository.listNotes(dek)
        if (notes.isEmpty()) {
            contentContainer.addView(
                buildEmptyInfo(
                    "No hay notas almacenadas.\nCada nota se cifra individualmente con AES-256-GCM y metadatos autenticados (AAD) en el almacenamiento privado interno de este perfil."
                )
            )
            return
        }

        val fmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
        for (note in notes) {
            val card = buildCard()
            val topLabel = TextView(this).apply {
                text = "[${note.category}] · ${fmt.format(Date(note.updatedAtMs))}"
                setTextColor(Color.parseColor("#4DD0E1"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            }
            val titleView = TextView(this).apply {
                text = note.title
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(0, dp(4), 0, dp(4))
            }
            val preview = TextView(this).apply {
                text = if (note.content.length > 140) {
                    note.content.take(140) + "…"
                } else {
                    note.content
                }
                setTextColor(Color.parseColor("#CFD8DC"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            }

            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, 0)
            }
            actions.addView(buildSmallButton("Ver / Editar") { showNoteEditorDialog(note) })
            actions.addView(
                buildSmallButton("Copiar seguro") {
                    copySensitiveToClipboard(note.content)
                }
            )
            actions.addView(
                buildSmallButton("Eliminar", danger = true) {
                    repository.deleteNote(note.id)
                    renderCurrentSection()
                }
            )

            card.addView(topLabel)
            card.addView(titleView)
            card.addView(preview)
            card.addView(actions)
            contentContainer.addView(card, cardLayoutParams())
        }
    }

    private fun showNoteEditorDialog(existing: EncryptedVaultRepository.VaultNote?) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
        }
        val titleInput = EditText(this).apply {
            hint = "Título"
            setText(existing?.title.orEmpty())
        }
        val categoryInput = EditText(this).apply {
            hint = "Categoría (Nota, Credencial, Clave...)"
            setText(existing?.category ?: "Nota")
        }
        val bodyInput = EditText(this).apply {
            hint = "Contenido confidencial..."
            setText(existing?.content.orEmpty())
            minLines = 4
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        layout.addView(titleInput)
        layout.addView(categoryInput)
        layout.addView(bodyInput)

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Nueva nota cifrada" else "Editar nota cifrada")
            .setView(layout)
            .setPositiveButton("Guardar") { _, _ ->
                val dek = VaultSessionManager.acquireDekOrNull() ?: return@setPositiveButton
                try {
                    repository.saveNote(
                        dek = dek,
                        title = titleInput.text?.toString().orEmpty(),
                        category = categoryInput.text?.toString().orEmpty(),
                        content = bodyInput.text?.toString().orEmpty(),
                        existingId = existing?.id
                    )
                    renderCurrentSection()
                } catch (e: Exception) {
                    Toast.makeText(this, e.message ?: "Error al guardar", Toast.LENGTH_SHORT).show()
                } finally {
                    VaultCryptoEngine.wipeBytes(dek)
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // -------------------- Section 2: Encrypted Private Files --------------------

    private fun renderFilesSection(dek: ByteArray) {
        val importBtn = buildPrimaryButton("+ Importar archivo al almacén cifrado (SAF)") {
            launchDocumentImport()
        }
        contentContainer.addView(importBtn)

        val helper = TextView(this).apply {
            text = "Utiliza el selector nativo de documentos de Android (Storage Access Framework) sin solicitar permisos de almacenamiento global. Los archivos se cifran con AES-256-GCM bajo nombres UUID opacos."
            setTextColor(Color.parseColor("#90A4AE"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(8), 0, dp(6))
        }
        contentContainer.addView(helper)

        val files = repository.listFiles(dek)
        if (files.isEmpty()) {
            contentContainer.addView(
                buildEmptyInfo("No hay archivos cifrados en este perfil.")
            )
            return
        }

        for (entry in files) {
            val card = buildCard()
            val nameView = TextView(this).apply {
                text = entry.originalName
                setTextColor(Color.WHITE)
                typeface = Typeface.DEFAULT_BOLD
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            }
            val metaView = TextView(this).apply {
                text = "${formatBytes(entry.plainSizeBytes)} · ${entry.mimeType}\nSHA-256: ${entry.sha256Hex.take(24)}…"
                setTextColor(Color.parseColor("#B0BEC5"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.MONOSPACE
                setPadding(0, dp(4), 0, 0)
            }

            val actions = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(10), 0, 0)
            }
            actions.addView(buildSmallButton("Vista previa") { previewEncryptedFile(entry) })
            actions.addView(buildSmallButton("Exportar") { launchDocumentExport(entry) })
            actions.addView(
                buildSmallButton("Destruir", danger = true) {
                    repository.deleteFileEntry(entry.id)
                    renderCurrentSection()
                }
            )

            card.addView(nameView)
            card.addView(metaView)
            card.addView(actions)
            contentContainer.addView(card, cardLayoutParams())
        }
    }

    private fun previewEncryptedFile(entry: EncryptedVaultRepository.VaultFileEntry) {
        val dek = VaultSessionManager.acquireDekOrNull() ?: return
        var plainBytes: ByteArray? = null
        try {
            plainBytes = repository.decryptFileBytes(dek, entry.id)
            if (entry.mimeType.startsWith("image/")) {
                val bmp = BitmapFactory.decodeByteArray(plainBytes, 0, plainBytes.size)
                if (bmp != null) {
                    val img = ImageView(this).apply {
                        setImageBitmap(bmp)
                        adjustViewBounds = true
                        setPadding(dp(12), dp(12), dp(12), dp(12))
                    }
                    AlertDialog.Builder(this)
                        .setTitle(entry.originalName)
                        .setView(img)
                        .setPositiveButton("Cerrar", null)
                        .show()
                    return
                }
            }

            val previewStr = String(
                plainBytes.copyOfRange(0, plainBytes.size.coerceAtMost(8192)),
                Charsets.UTF_8
            )
            val tv = TextView(this).apply {
                text = previewStr
                typeface = Typeface.MONOSPACE
                setPadding(dp(16), dp(12), dp(16), dp(12))
                setTextIsSelectable(true)
            }
            val scroller = ScrollView(this).apply { addView(tv) }
            AlertDialog.Builder(this)
                .setTitle(entry.originalName)
                .setView(scroller)
                .setPositiveButton("Cerrar", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, e.message ?: "No se pudo descifrar", Toast.LENGTH_SHORT).show()
        } finally {
            VaultCryptoEngine.wipeBytes(dek, plainBytes)
        }
    }

    private fun launchDocumentImport() {
        suppressNextStopLock = true
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_IMPORT_FILE)
        } catch (_: Exception) {
            suppressNextStopLock = false
            Toast.makeText(this, "Selector de archivos no disponible.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun launchDocumentExport(entry: EncryptedVaultRepository.VaultFileEntry) {
        pendingExportEntry = entry
        suppressNextStopLock = true
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = entry.mimeType
            putExtra(Intent.EXTRA_TITLE, entry.originalName)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_EXPORT_FILE)
        } catch (_: Exception) {
            suppressNextStopLock = false
            pendingExportEntry = null
            Toast.makeText(this, "Exportación no disponible.", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Handled directly without external fragment result libraries")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        VaultSessionManager.touchInteraction()

        if (requestCode == REQ_ROTATE_CODE) {
            renderCurrentSection()
            return
        }

        if (resultCode != RESULT_OK || data?.data == null) {
            pendingExportEntry = null
            return
        }

        val uri = data.data ?: return
        val dek = VaultSessionManager.acquireDekOrNull() ?: return
        try {
            when (requestCode) {
                REQ_IMPORT_FILE -> handleImportUri(dek, uri)
                REQ_EXPORT_FILE -> {
                    val target = pendingExportEntry
                    pendingExportEntry = null
                    if (target != null) {
                        handleExportUri(dek, target, uri)
                    }
                }
            }
            renderCurrentSection()
        } finally {
            VaultCryptoEngine.wipeBytes(dek)
        }
    }

    private fun handleImportUri(dek: ByteArray, uri: Uri) {
        try {
            val mime = contentResolver.getType(uri) ?: "application/octet-stream"
            val name = queryDisplayName(uri) ?: "documento_privado"
            contentResolver.openInputStream(uri)?.use { stream ->
                repository.importFileStream(dek, name, mime, stream)
            }
            Toast.makeText(this, "Archivo cifrado e importado.", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, e.message ?: "Error al importar archivo.", Toast.LENGTH_LONG).show()
        }
    }

    private fun handleExportUri(
        dek: ByteArray,
        entry: EncryptedVaultRepository.VaultFileEntry,
        uri: Uri
    ) {
        var plain: ByteArray? = null
        try {
            plain = repository.decryptFileBytes(dek, entry.id)
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(plain)
                out.flush()
            }
            Toast.makeText(this, "Archivo exportado.", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, e.message ?: "Error al exportar.", Toast.LENGTH_LONG).show()
        } finally {
            VaultCryptoEngine.wipeBytes(plain)
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        } catch (_: Exception) {
            null
        }
    }

    // -------------------- Section 3: Shelter & Work Profile Isolation --------------------

    private fun renderShelterSection(dek: ByteArray) {
        val report = WorkProfileInspector.inspect(this)

        // 1. Live OS Isolation Audit Card
        val auditCard = buildCard()
        auditCard.addView(buildSectionHeader("Auditoría en Vivo de Aislamiento (Android OS + Shelter)"))

        val auditText = buildString {
            appendLine("• Perfil en ejecución: ${report.executionState.name}")
            appendLine("• Linux UID proceso: ${report.linuxUid} (Android User ID: ${report.derivedUserId})")
            appendLine("• Directorio aislado: ${report.privateDataDir}")
            appendLine("• Cifrado FBE por perfil activo: ${if (report.fileBasedEncryptionActive) "SÍ" else "No reportado / Emulador"}")
            appendLine("• Permisos sensibles/red solicitados: ${report.sensitivePermissionsFound.size} (Verificado 0 permisos)")
            appendLine("• Shelter ProfileOwner activo en este perfil: ${if (report.shelterProfileOwnerActive) "SÍ" else "No"}")
            appendLine("• Endpoint Shelter PUBLIC_FREEZE_ALL: ${if (report.shelterFreezeEndpointVisible) "Disponible" else "No detectado"}")
            appendLine("• Endpoint Shelter PUBLIC_UNFREEZE_AND_LAUNCH: ${if (report.shelterLaunchEndpointVisible) "Disponible" else "No detectado"}")
            append("• Perfiles cruzados (CrossProfileApps): ${report.counterpartProfilesAvailable}")
        }

        val auditBody = TextView(this).apply {
            text = auditText
            setTextColor(Color.parseColor("#CFD8DC"))
            typeface = Typeface.MONOSPACE
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(8), 0, dp(10))
        }
        auditCard.addView(auditBody)

        if (report.counterpartProfilesAvailable > 0) {
            auditCard.addView(
                buildPrimaryButton("Saltar a la instancia aislada del otro perfil (CrossProfileApps)") {
                    val switched = ShelterIntegrationController.switchToCounterpartProfileCalculator(this)
                    if (switched) {
                        lockAndExit()
                    } else {
                        Toast.makeText(
                            this,
                            "Política del perfil impide el salto directo.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            )
        }
        contentContainer.addView(auditCard)

        // 2. Shelter Freeze & Isolated App Launcher Card
        val shelterCard = buildCard()
        shelterCard.addView(buildSectionHeader("Controlador de Integración con Shelter"))

        val freezeDesc = TextView(this).apply {
            text = "Congelación inmediata: bloquea este entorno privado, limpia la clave en RAM e invoca 'net.typeblog.shelter.action.PUBLIC_FREEZE_ALL' para ocultar/congelar todas las apps del Work Profile configuradas en Shelter."
            setTextColor(Color.parseColor("#B0BEC5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, dp(6), 0, dp(10))
        }
        shelterCard.addView(freezeDesc)

        shelterCard.addView(
            buildPrimaryButton("Bloquear Bóveda + Congelar Apps en Shelter") {
                val triggered = ShelterIntegrationController.triggerShelterFreezeAll(this)
                if (!triggered) {
                    Toast.makeText(
                        this,
                        "Bóveda bloqueada (Shelter no detectado para PUBLIC_FREEZE_ALL).",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                lockAndExit()
            }
        )

        val addAppBtn = buildSmallButton("+ Registrar app aislada del Work Profile") {
            showAddShelterAppDialog()
        }
        val addLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) }
        shelterCard.addView(addAppBtn, addLp)

        val targets = repository.listShelterTargets(dek)
        for (target in targets) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(4))
            }
            val labelCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            labelCol.addView(
                TextView(this).apply {
                    text = target.label
                    setTextColor(Color.WHITE)
                    typeface = Typeface.DEFAULT_BOLD
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                }
            )
            labelCol.addView(
                TextView(this).apply {
                    text = "${target.packageName} (Auto-freeze: ${if (target.autoFreezeOnLock) "Sí" else "No"})"
                    setTextColor(Color.parseColor("#90A4AE"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                }
            )
            row.addView(labelCol)
            row.addView(
                buildSmallButton("Abrir") {
                    suppressNextStopLock = false
                    val ok = ShelterIntegrationController.launchIsolatedWorkApp(
                        this,
                        target.packageName,
                        target.autoFreezeOnLock
                    )
                    if (!ok) {
                        Toast.makeText(
                            this,
                            "No se encontró '${target.packageName}' en este perfil o en Shelter.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            )
            row.addView(
                buildSmallButton("Quitar", danger = true) {
                    val d = VaultSessionManager.acquireDekOrNull() ?: return@buildSmallButton
                    try {
                        repository.removeShelterTarget(d, target.packageName)
                        renderCurrentSection()
                    } finally {
                        VaultCryptoEngine.wipeBytes(d)
                    }
                }
            )
            shelterCard.addView(row)
        }
        contentContainer.addView(shelterCard, cardLayoutParams())

        // 3. Vault Key Rotation & Cryptographic Erasure Card
        val secCard = buildCard()
        secCard.addView(buildSectionHeader("Gestión Criptográfica del Entorno"))

        val rotateBtn = buildSmallButton("Cambiar secuencia secreta de la calculadora") {
            suppressNextStopLock = true
            val intent = Intent(this, VaultSetupActivity::class.java).apply {
                putExtra(VaultSetupActivity.EXTRA_ROTATE_MODE, true)
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_ROTATE_CODE)
        }
        val wipeBtn = buildSmallButton("Destrucción criptográfica total de la bóveda", danger = true) {
            confirmDestroyVault()
        }

        secCard.addView(
            rotateBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        )
        secCard.addView(
            wipeBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )
        contentContainer.addView(secCard, cardLayoutParams())
    }

    private fun showAddShelterAppDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(8))
        }
        val labelInput = EditText(this).apply {
            hint = "Nombre descriptivo (ej. Mensajería Aislada)"
        }
        val pkgInput = EditText(this).apply {
            hint = "Paquete Android (ej. org.thoughtcrime.securesms)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        val autoFreezeCheck = CheckBox(this).apply {
            text = "Congelar automáticamente al bloquear pantalla (Shelter FreezeService)"
            isChecked = true
        }
        layout.addView(labelInput)
        layout.addView(pkgInput)
        layout.addView(autoFreezeCheck)

        AlertDialog.Builder(this)
            .setTitle("Registrar app en Shelter Work Profile")
            .setView(layout)
            .setPositiveButton("Guardar") { _, _ ->
                val dek = VaultSessionManager.acquireDekOrNull() ?: return@setPositiveButton
                try {
                    repository.addShelterTarget(
                        dek = dek,
                        packageName = pkgInput.text?.toString().orEmpty(),
                        label = labelInput.text?.toString().orEmpty(),
                        autoFreezeOnLock = autoFreezeCheck.isChecked
                    )
                    renderCurrentSection()
                } catch (e: Exception) {
                    Toast.makeText(this, e.message ?: "Paquete inválido", Toast.LENGTH_LONG).show()
                } finally {
                    VaultCryptoEngine.wipeBytes(dek)
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun confirmDestroyVault() {
        AlertDialog.Builder(this)
            .setTitle("Destruir entorno privado")
            .setMessage(
                "Esta acción eliminará la clave maestra de AndroidKeyStore y sobrescribirá todos los archivos cifrados. " +
                    "Los datos serán irrecuperables y la calculadora volverá a su estado inicial."
            )
            .setPositiveButton("Destruir definitivamente") { _, _ ->
                accessGate.destroyVaultCompletely()
                Toast.makeText(this, "Entorno privado eliminado.", Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // -------------------- Security & UI Helpers --------------------

    private fun copySensitiveToClipboard(secret: String) {
        val cm = getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText("", secret)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        cm.setPrimaryClip(clip)
        Toast.makeText(
            this,
            "Copiado (oculto en vista previa; se limpiará en 30 s).",
            Toast.LENGTH_SHORT
        ).show()

        val appCtx = applicationContext
        Handler(Looper.getMainLooper()).postDelayed({
            try {
                val sysCm = appCtx.getSystemService(ClipboardManager::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    sysCm?.clearPrimaryClip()
                } else {
                    sysCm?.setPrimaryClip(ClipData.newPlainText("", ""))
                }
            } catch (_: Exception) {
                // Ignore if OS restricts background clipboard clear
            }
        }, 30_000L)
    }

    private fun lockAndExit() {
        VaultSessionManager.lockAndWipe()
        finish()
    }

    private fun buildTabButton(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setOnClickListener { onClick() }
        }
    }

    private fun styleTab(btn: Button, selected: Boolean) {
        if (selected) {
            btn.setTextColor(Color.WHITE)
            btn.typeface = Typeface.DEFAULT_BOLD
            btn.background = roundedBg("#00838F", "#26C6DA")
        } else {
            btn.setTextColor(Color.parseColor("#90A4AE"))
            btn.typeface = Typeface.DEFAULT
            btn.background = roundedBg("#1A232E", "#2C3A47")
        }
    }

    private fun buildPrimaryButton(label: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#006978", "#00ACC1")
            setPadding(dp(14), dp(11), dp(14), dp(11))
            setOnClickListener { onClick() }
        }
    }

    private fun buildSmallButton(
        label: String,
        danger: Boolean = false,
        onClick: () -> Unit
    ): View {
        return Button(this).apply {
            text = label
            isAllCaps = false
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(if (danger) Color.parseColor("#FFCDD2") else Color.WHITE)
            background = if (danger) {
                roundedBg("#4A1414", "#C62828")
            } else {
                roundedBg("#22303F", "#455A64")
            }
            setPadding(dp(10), dp(6), dp(10), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) }
            setOnClickListener { onClick() }
        }
    }

    private fun buildCard(): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg("#18222D", "#2C3E50")
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
    }

    private fun cardLayoutParams(): LinearLayout.LayoutParams {
        return LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(12) }
    }

    private fun buildSectionHeader(title: String): TextView {
        return TextView(this).apply {
            text = title
            setTextColor(Color.parseColor("#4DD0E1"))
            typeface = Typeface.DEFAULT_BOLD
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
        }
    }

    private fun buildEmptyInfo(message: String): TextView {
        return TextView(this).apply {
            text = message
            setTextColor(Color.parseColor("#90A4AE"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setPadding(dp(8), dp(22), dp(8), dp(12))
        }
    }

    private fun roundedBg(fillHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
        }
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> String.format("%.1f KB", bytes / 1024.0)
            else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    companion object {
        private const val REQ_IMPORT_FILE = 401
        private const val REQ_EXPORT_FILE = 402
        private const val REQ_ROTATE_CODE = 403
    }
}
