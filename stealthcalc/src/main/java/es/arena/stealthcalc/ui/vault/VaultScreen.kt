/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Private environment ("vault").  Tabs:
 *   • Apps      — virtualised instances imported from APK (SAF), SHA-256 verified, launchable
 *   • Notas     — encrypted notes stored through EncryptedVaultRepository
 *   • Archivos  — encrypted opaque blobs (no filenames leak to disk)
 *   • Shelter   — integration with Shelter / Work Profile (official intents only)
 *   • Info      — isolation diagnostics, session state, wipe controls
 *
 * The screen never holds the DEK: each repository call borrows it from VaultSessionManager for
 * the shortest possible window and wipes its copy afterwards.
 */
package es.arena.stealthcalc.ui.vault

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import es.arena.stealthcalc.core.security.DiscreetAccessGate
import es.arena.stealthcalc.core.security.VaultCryptoEngine
import es.arena.stealthcalc.core.security.VaultSessionManager
import es.arena.stealthcalc.core.shelter.ShelterIntegrationController
import es.arena.stealthcalc.core.shelter.WorkProfileInspector
import es.arena.stealthcalc.core.vault.EncryptedVaultRepository
import es.arena.stealthcalc.design.AppColors
import es.arena.stealthcalc.design.Haptics
import es.arena.stealthcalc.design.Type
import es.arena.stealthcalc.design.withAlpha
import es.arena.stealthcalc.ui.widgets.GlassCard
import es.arena.stealthcalc.ui.widgets.IconKind
import es.arena.stealthcalc.ui.widgets.IconView
import es.arena.stealthcalc.virtual.ApkManifestParser
import es.arena.stealthcalc.virtual.ApkValidator
import es.arena.stealthcalc.virtual.VirtualAppStore
import java.io.File

@SuppressLint("ViewConstructor")
class VaultScreen(
    context: Context,
    private val palette: AppColors,
    private val hapticsEnabled: Boolean,
    private val cryptoEngine: VaultCryptoEngine,
    private val onClose: () -> Unit,
    private val onImportApk: (Activity) -> Unit,
    private val onImportFile: (Activity) -> Unit,
    private val onAnnounce: (String) -> Unit,
    private val onLock: () -> Unit,
) : FrameLayout(context) {

    private val repository = EncryptedVaultRepository(context.applicationContext, cryptoEngine)
    private val virtualStore = VirtualAppStore(File(context.filesDir, "virtual_apps"))
    private val content = LinearLayout(context)
    private val scroll = ScrollView(context)
    private val tabsRow = LinearLayout(context)
    private var selected = 0

    private val tabDefs = listOf(
        Tab("Apps", IconKind.APPS, ::buildAppsTab),
        Tab("Notas", IconKind.EDIT, ::buildNotesTab),
        Tab("Archivos", IconKind.FOLDER, ::buildFilesTab),
        Tab("Shelter", IconKind.SHIELD, ::buildShelterTab),
        Tab("Info", IconKind.INFO, ::buildInfoTab)
    )

    private inner class Tab(val label: String, val icon: IconKind, val builder: (LinearLayout) -> Unit)

    init {
        setBackgroundColor(palette.background)
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(14f), px(12f), px(14f), 0)
        }
        addView(root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(IconView(context, IconKind.SHIELD_CHECK).apply { tint = palette.accent },
            LinearLayout.LayoutParams(px(22f), px(22f)).apply { marginEnd = px(8f) })
        val titles = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(TextView(context).apply {
            text = "Bóveda privada"
            setTextColor(palette.textPrimary)
            textSize = 22f
            typeface = Type.display()
        })
        titles.addView(TextView(context).apply {
            text = "Cifrado AES-256-GCM · Keystore"
            setTextColor(palette.textTertiary)
            textSize = 10.5f
        })
        header.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(roundIcon(IconKind.LOCK, "Bloquear ahora") { onLock() })
        header.addView(roundIcon(IconKind.CLOSE, "Cerrar") { onClose() })
        root.addView(header)

        val scrollTabs = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        tabsRow.orientation = LinearLayout.HORIZONTAL
        scrollTabs.addView(tabsRow)
        root.addView(scrollTabs, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = px(10f)
        })

        scroll.isFillViewport = true
        scroll.clipToPadding = false
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(0, px(8f), 0, px(28f))
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))

        renderTabs()
        renderContent()
    }

    // ---------------------------------------------------------------- tab chrome

    private fun renderTabs() {
        tabsRow.removeAllViews()
        val d = resources.displayMetrics.density
        tabDefs.forEachIndexed { index, tab ->
            val selected = index == this.selected
            val chip = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    cornerRadius = 999f
                    setColor(if (selected) withAlpha(palette.accent, 0.16f) else withAlpha(palette.textPrimary, if (palette.dark) 0.05f else 0.035f))
                    if (selected) setStroke((1.2f * d).toInt().coerceAtLeast(1), withAlpha(palette.accent, 0.5f))
                }
                setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
                isClickable = true
                setOnClickListener {
                    this@VaultScreen.selected = index
                    renderTabs()
                    renderContent()
                    Haptics.soft(this, hapticsEnabled)
                }
            }
            chip.addView(IconView(context, tab.icon).apply {
                tint = if (selected) palette.accent else palette.textTertiary
            }, LinearLayout.LayoutParams((15 * d).toInt(), (15 * d).toInt()).apply { marginEnd = (6 * d).toInt() })
            chip.addView(TextView(context).apply {
                text = tab.label
                setTextColor(if (selected) palette.accent else palette.textSecondary)
                textSize = 12.5f
                typeface = Type.title()
            })
            tabsRow.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (8 * d).toInt() })
        }
    }

    private fun renderContent() {
        content.removeAllViews()
        tabDefs[selected].builder(content)
        scroll.scrollTo(0, 0)
    }

    private inline fun <T> withDek(block: (ByteArray) -> T): T? {
        val dek = VaultSessionManager.acquireDekOrNull() ?: run {
            onAnnounce("Sesión privada expirada")
            onLock()
            return null
        }
        return try {
            block(dek)
        } finally {
            VaultCryptoEngine.wipeBytes(dek)
        }
    }

    // ---------------------------------------------------------------- apps

    private fun buildAppsTab(parent: LinearLayout) {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val apps = virtualStore.load()

        val summary = GlassCard(context, radiusDp = 18f).apply {
            setCardColors(palette)
            setPadding(px(16f), px(14f), px(16f), px(14f))
        }
        val summaryRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val summaryTexts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        summaryTexts.addView(TextView(context).apply {
            text = "${apps.size} aplicación(es) aislada(s)"
            setTextColor(palette.textPrimary)
            textSize = 16f
            typeface = Type.title()
        })
        summaryTexts.addView(TextView(context).apply {
            text = if (apps.isEmpty()) {
                "Importa un APK para crear una instancia aislada con almacenamiento propio."
            } else {
                "Cada instancia tiene su propio almacenamiento, permisos y copias."
            }
            setTextColor(palette.textTertiary)
            textSize = 11.5f
        })
        summaryRow.addView(summaryTexts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        summary.addView(summaryRow)
        parent.addView(summary)

        parent.addView(primaryButton("Importar APK", IconKind.DOWNLOAD) {
            val activity = context as? Activity
            if (activity != null) onImportApk(activity) else onAnnounce("No disponible fuera de una actividad")
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(48f)).apply { topMargin = px(10f) })

        if (apps.isNotEmpty()) {
            parent.addView(sectionLabel("Instancias"))
            for (app in apps) {
                parent.addView(appRow(app))
            }
            parent.addView(secondaryButton("Exportar lista (diagnóstico)") {
                val text = apps.joinToString("\n") { "${it.label} · ${it.packageName} · ${it.versionName} · ${it.sha256.take(16)}…" }
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("apps", text))
                onAnnounce("Lista copiada")
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(44f)).apply { topMargin = px(8f) })
        }
        parent.addView(hint(
            "Las APK se validan (SHA-256, manifiesto, ABI, SDK) antes de ejecutarse. " +
                "La ejecución aislada utiliza el perfil de trabajo oficial del sistema (Shelter/OEM); " +
                "no se aplican hooks ni se modifican otras aplicaciones."
        ))
    }

    private fun appRow(app: VirtualAppStore.StoredApp): View {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val card = GlassCard(context, radiusDp = 16f).apply {
            setCardColors(palette)
            setPadding(px(12f), px(10f), px(10f), px(10f))
        }
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val avatar = TextView(context).apply {
            text = app.label.take(1).uppercase()
            gravity = Gravity.CENTER
            setTextColor(palette.onAccent)
            textSize = 18f
            typeface = Type.title()
            background = GradientDrawable().apply {
                cornerRadius = 12 * d
                setColor(withAlpha(palette.accent, 0.85f))
            }
        }
        row.addView(avatar, LinearLayout.LayoutParams(px(40f), px(40f)).apply { marginEnd = px(10f) })
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(context).apply {
            text = app.label
            setTextColor(palette.textPrimary)
            textSize = 14.5f
            typeface = Type.title()
            maxLines = 1
        })
        texts.addView(TextView(context).apply {
            text = "v${app.versionName ?: "?"} · SDK ${app.minSdk ?: "?"} · ${formatBytes(app.sizeBytes)}"
            setTextColor(palette.textTertiary)
            textSize = 11f
            typeface = Type.mono()
        })
        texts.addView(TextView(context).apply {
            text = if (app.frozen) "Congelada" else "Lista"
            setTextColor(if (app.frozen) palette.warning else palette.success)
            textSize = 10.5f
            typeface = Type.title()
        })
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(iconInk(if (app.frozen) IconKind.PLAY else IconKind.FREEZE, if (app.frozen) "Descongelar" else "Congelar") {
            val frozen = !app.frozen
            virtualStore.update(app.copy(frozen = frozen))
            renderContent()
            Haptics.soft(this, hapticsEnabled)
        })
        row.addView(iconInk(IconKind.FOLDER, "Datos") {
            showAppDetail(app)
        })
        row.addView(iconInk(IconKind.DELETE, "Eliminar") {
            confirmDestructive(
                title = "¿Borrar datos de ${app.label}?",
                message = "Se eliminará el almacenamiento privado de esta instancia. La copia del APK se conserva."
            ) {
                virtualStore.deleteAllData(app)
                renderContent()
                onAnnounce("Datos de la instancia eliminados")
            }
        })
        card.addView(row)
        card.setOnClickListener { showAppDetail(app) }
        return card.also {
            it.layoutParams = LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = px(6f)
            }
        }
    }

    private fun showAppDetail(app: VirtualAppStore.StoredApp) {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val builder = android.app.AlertDialog.Builder(context)
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20f), px(12f), px(20f), px(4f))
        }
        fun line(label: String, value: String) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, px(6f), 0, px(6f))
            }
            row.addView(TextView(context).apply {
                text = label
                setTextColor(palette.textTertiary)
                textSize = 10.5f
                typeface = Type.title()
            })
            row.addView(TextView(context).apply {
                text = value
                setTextColor(palette.textPrimary)
                textSize = 12.5f
                typeface = Type.mono()
            })
            body.addView(row)
        }
        line("Paquete", app.packageName)
        line("Instancia", app.instanceId)
        line("Versión", "${app.versionName ?: "?"} (${app.versionCode ?: "?"})")
        line("SDK", "min ${app.minSdk ?: "?"} · target ${app.targetSdk ?: "?"}")
        line("ABIs", app.nativeAbis.joinToString(", ").ifEmpty { "universal / Java" })
        line("SHA-256", app.sha256)
        line("Almacenamiento", "${formatBytes(virtualStore.storageUsed(app))} (base APK ${formatBytes(app.sizeBytes)})")
        line("Permisos solicitados", app.permissions.joinToString("\n").ifEmpty { "ninguno declarado" })
        val scrollView = ScrollView(context).apply { addView(body) }
        builder.setTitle(app.label)
            .setView(scrollView)
            .setPositiveButton(if (app.frozen) "Descongelar" else "Congelar") { _, _ ->
                virtualStore.update(app.copy(frozen = !app.frozen))
                renderContent()
            }
            .setNeutralButton("Lanzar") { _, _ ->
                val launched = ShelterIntegrationController.launchIsolatedWorkApp(
                    context, app.packageName, autoFreezeOnScreenLock = false
                )
                onAnnounce(if (launched) "Lanzando ${app.label}" else "No se pudo lanzar: instala Shelter o el perfil de trabajo")
            }
            .setNegativeButton("Cerrar", null)
            .show()
    }

    // ---------------------------------------------------------------- notes

    private fun buildNotesTab(parent: LinearLayout) {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val notes = withDek { repository.listNotes(it) } ?: emptyList()

        parent.addView(primaryButton("Nueva nota", IconKind.ADD) {
            showNoteEditor(null)
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(48f)))
        if (notes.isEmpty()) {
            parent.addView(emptyState("Sin notas", "Las notas se cifran antes de tocar el disco."))
            return
        }
        parent.addView(sectionLabel("${notes.size} nota(s)"))
        for (note in notes) {
            val card = GlassCard(context, radiusDp = 16f).apply {
                setCardColors(palette)
                setPadding(px(14f), px(10f), px(12f), px(10f))
                isClickable = true
                setOnClickListener { showNoteEditor(note) }
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(context).apply {
                text = note.title
                setTextColor(palette.textPrimary)
                textSize = 14f
                typeface = Type.title()
                maxLines = 1
            })
            texts.addView(TextView(context).apply {
                text = note.content.take(80).replace('\n', ' ')
                setTextColor(palette.textSecondary)
                textSize = 12f
                maxLines = 2
            })
            texts.addView(TextView(context).apply {
                text = "${note.category} · ${java.text.SimpleDateFormat("dd/MM/yy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(note.updatedAtMs))}"
                setTextColor(palette.textTertiary)
                textSize = 10.5f
            })
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(iconInk(IconKind.DELETE, "Eliminar") {
                confirmDestructive(
                    title = "¿Eliminar «${note.title}»?",
                    message = "La nota se sobrescribirá y borrará de forma permanente."
                ) {
                    withDek { repository.deleteNote(note.id) }
                    renderContent()
                    onAnnounce("Nota eliminada")
                }
            })
            card.addView(row)
            parent.addView(card, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = px(6f)
            })
        }
    }

    private fun showNoteEditor(existing: EncryptedVaultRepository.VaultNote?) {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val body = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(20f), px(8f), px(20f), px(4f))
        }
        val title = EditText(context).apply {
            hint = "Título"
            setText(existing?.title ?: "")
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textTertiary)
            background = GradientDrawable().apply {
                cornerRadius = 12 * d
                setColor(withAlpha(palette.textPrimary, 0.05f))
            }
            setPadding(px(10f), px(8f), px(10f), px(8f))
        }
        val category = EditText(context).apply {
            hint = "Categoría"
            setText(existing?.category ?: "General")
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textTertiary)
            background = GradientDrawable().apply {
                cornerRadius = 12 * d
                setColor(withAlpha(palette.textPrimary, 0.05f))
            }
            setPadding(px(10f), px(8f), px(10f), px(8f))
        }
        val contentEditor = EditText(context).apply {
            hint = "Contenido cifrado…"
            setText(existing?.content ?: "")
            setTextColor(palette.textPrimary)
            setHintTextColor(palette.textTertiary)
            minLines = 6
            gravity = Gravity.TOP
            background = GradientDrawable().apply {
                cornerRadius = 12 * d
                setColor(withAlpha(palette.textPrimary, 0.05f))
            }
            setPadding(px(10f), px(8f), px(10f), px(8f))
        }
        body.addView(title, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(6f) })
        body.addView(category, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = px(6f) })
        body.addView(ScrollView(context).apply { addView(contentEditor) },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(200f)))
        android.app.AlertDialog.Builder(context)
            .setTitle(if (existing == null) "Nueva nota" else "Editar nota")
            .setView(body)
            .setPositiveButton("Guardar") { _, _ ->
                val ok = withDek {
                    repository.saveNote(
                        it,
                        title.text.toString(),
                        category.text.toString(),
                        contentEditor.text.toString(),
                        existing?.id
                    )
                }
                if (ok != null) {
                    renderContent()
                    onAnnounce("Nota guardada")
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------------------------------------------------------------- files

    private fun buildFilesTab(parent: LinearLayout) {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val entries = withDek { repository.listFiles(it) } ?: emptyList()
        parent.addView(primaryButton("Importar archivo cifrado", IconKind.DOWNLOAD) {
            val activity = context as? Activity
            if (activity != null) onImportFile(activity) else onAnnounce("No disponible fuera de una actividad")
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(48f)))
        if (entries.isEmpty()) {
            parent.addView(emptyState("Sin archivos", "Los archivos se guardan cifrados con un nombre opaco."))
            return
        }
        parent.addView(sectionLabel("${entries.size} archivo(s)"))
        for (entry in entries) {
            val card = GlassCard(context, radiusDp = 16f).apply {
                setCardColors(palette)
                setPadding(px(14f), px(10f), px(10f), px(10f))
            }
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(IconView(context, IconKind.FOLDER).apply { tint = palette.accent },
                LinearLayout.LayoutParams(px(20f), px(20f)).apply { marginEnd = px(10f) })
            val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(context).apply {
                text = entry.originalName
                setTextColor(palette.textPrimary)
                textSize = 13.5f
                typeface = Type.title()
                maxLines = 1
            })
            texts.addView(TextView(context).apply {
                text = "${formatBytes(entry.plainSizeBytes)} · ${entry.mimeType}"
                setTextColor(palette.textTertiary)
                textSize = 11f
                typeface = Type.mono()
            })
            texts.addView(TextView(context).apply {
                text = "SHA-256 ${entry.sha256Hex.take(20)}…"
                setTextColor(palette.textTertiary)
                textSize = 10f
                typeface = Type.mono()
            })
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(iconInk(IconKind.DELETE, "Eliminar") {
                confirmDestructive(
                    title = "¿Eliminar «${entry.originalName}»?",
                    message = "El archivo cifrado se sobrescribirá y borrará de forma permanente."
                ) {
                    withDek { repository.deleteFileEntry(entry.id) }
                    renderContent()
                    onAnnounce("Archivo eliminado")
                }
            })
            card.addView(row)
            parent.addView(card, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = px(6f)
            })
        }
    }

    /** Called by the hosting activity after the SAF picker returns bytes. */
    fun importApkFromUri(uri: Uri) {
        val cacheFile = File(context.cacheDir, "import_${System.currentTimeMillis()}.apk")
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                cacheFile.outputStream().use { output -> input.copyTo(output, 256 * 1024) }
            } ?: run {
                onAnnounce("No se pudo leer el archivo")
                return
            }
            val sdk = android.os.Build.VERSION.SDK_INT
            val abis = android.os.Build.SUPPORTED_ABIS.toList()
            val report = ApkValidator.validate(cacheFile, sdk, abis)
            val label = displayName(uri)?.removeSuffix(".apk")
            if (report.manifest.packageName == null) {
                onAnnounce("APK no válida: falta AndroidManifest")
                return
            }
            if (report.manifest.minSdk != null && report.manifest.minSdk!! > sdk) {
                onAnnounce("Incompatible: requiere Android ${report.manifest.minSdk}")
                return
            }
            val app = virtualStore.import(cacheFile, label, report, sdk)
            onAnnounce("Importada: ${app.label}")
            renderContent()
        } catch (e: Exception) {
            onAnnounce("Error al importar: ${e.message}")
        } finally {
            runCatching { cacheFile.delete() }
        }
    }

    fun importFileIntoVault(uri: Uri) {
        val name = displayName(uri) ?: "archivo_${System.currentTimeMillis()}"
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        try {
            val ok = withDek { dek ->
                context.contentResolver.openInputStream(uri)?.use { input ->
                    repository.importFileStream(dek, name, mime, input)
                }
            }
            if (ok != null) {
                onAnnounce("Archivo cifrado: $name")
                renderContent()
            } else {
                onAnnounce("No se pudo leer el archivo")
            }
        } catch (e: Exception) {
            onAnnounce("Error al cifrar: ${e.message}")
        }
    }

    private fun displayName(uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }

    /**
     * Confirms a destructive action before executing it.  Deletions in the private environment are
     * permanent (shredded), so they must never run on a single accidental tap.
     */
    private fun confirmDestructive(title: String, message: String, action: () -> Unit) {
        android.app.AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Eliminar") { _, _ ->
                action()
                Haptics.confirm(this, hapticsEnabled)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------------------------------------------------------------- shelter

    private fun buildShelterTab(parent: LinearLayout) {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val inspector = WorkProfileInspector
        val report: WorkProfileInspector.IsolationReport? = try {
            WorkProfileInspector.inspect(context)
        } catch (e: Exception) {
            null
        }

        val installCard = GlassCard(context, radiusDp = 18f).apply {
            setCardColors(palette)
            setPadding(px(16f), px(14f), px(16f), px(14f))
        }
        val info = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        info.addView(TextView(context).apply {
            text = "Aislamiento por perfil de trabajo"
            setTextColor(palette.textPrimary)
            textSize = 16f
            typeface = Type.title()
        })
        info.addView(TextView(context).apply {
            text = "La ejecución de aplicaciones aisladas se delega en el perfil de trabajo del sistema " +
                "(Shelter o equivalente del fabricante) mediante intents públicos. No se usan hooks, " +
                "root ni modificaciones de otras apps."
            setTextColor(palette.textTertiary)
            textSize = 11.5f
            setPadding(0, px(4f), 0, 0)
        })
        installCard.addView(info)
        parent.addView(installCard)

        if (report != null) {
            parent.addView(sectionLabel("Estado del entorno"))
            val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            fun stat(label: String, value: String, positive: Boolean) {
                val row = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, px(6f), 0, px(6f))
                }
                row.addView(TextView(context).apply {
                    text = label
                    setTextColor(palette.textSecondary)
                    textSize = 12.5f
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row.addView(TextView(context).apply {
                    text = value
                    setTextColor(if (positive) palette.success else palette.warning)
                    textSize = 12f
                    typeface = Type.mono()
                })
                grid.addView(row)
            }
            stat("Estado de ejecución", report.executionState.name, report.isRunningInsideIsolatedProfile)
            stat("UID / usuario", "${report.linuxUid} / ${report.derivedUserId}", true)
            stat("Cifrado por archivos", if (report.fileBasedEncryptionActive) "activo" else "no detectado", report.fileBasedEncryptionActive)
            stat("Shelter instalado", if (report.shelterFreezeEndpointVisible) "sí" else "no", report.shelterFreezeEndpointVisible)
            stat("Perfiles contraparte", report.counterpartProfilesAvailable.toString(), report.counterpartProfilesAvailable > 0)
            stat("Permisos sensibles", if (report.sensitivePermissionsFound.isEmpty()) "ninguno" else report.sensitivePermissionsFound.joinToString(), report.sensitivePermissionsFound.isEmpty())
            parent.addView(grid)
        }
        parent.addView(primaryButton("Congelar todas las apps de Shelter", IconKind.FREEZE) {
            val ok = ShelterIntegrationController.triggerShelterFreezeAll(context)
            onAnnounce(if (ok) "Shelter: congelando apps" else "Shelter no está instalado")
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(48f)).apply { topMargin = px(10f) })
        parent.addView(hint(
            "El congelado real ocurre en el perfil de trabajo. Esta app solo envía la orden oficial " +
                "(net.typeblog.shelter.action.PUBLIC_FREEZE_ALL)."
        ))
    }

    // ---------------------------------------------------------------- info

    private fun buildInfoTab(parent: LinearLayout) {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val report = try { WorkProfileInspector.inspect(context) } catch (_: Exception) { null }
        parent.addView(sectionLabel("Sesión"))
        fun line(label: String, value: String) {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, px(5f), 0, px(5f))
            }
            row.addView(TextView(context).apply {
                text = label
                setTextColor(palette.textSecondary)
                textSize = 12.5f
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(context).apply {
                text = value
                setTextColor(palette.textPrimary)
                textSize = 12f
                typeface = Type.mono()
            })
            parent.addView(row)
        }
        line("Bóveda provisionada", if (DiscreetAccessGate(context, cryptoEngine).isVaultProvisioned()) "sí" else "no")
        line("Sesión activa", if (VaultSessionManager.isUnlocked()) "sí" else "no")
        line("Almacenamiento de instancias", formatBytes(File(context.filesDir, "virtual_apps").walkTopDown().filter { it.isFile }.sumOf { it.length() }))
        if (report != null) {
            line("Directorio privado", report.privateDataDir.takeLast(40))
            line("Perfil aislado", if (report.isRunningInsideIsolatedProfile) "sí" else "no")
        }
        parent.addView(secondaryButton("Cerrar sesión y bloquear") { onLock() },
            LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(46f)).apply { topMargin = px(10f) })
        parent.addView(destructiveButton("Destruir bóveda (borrado criptográfico)") {
            confirmDestructive()
        }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, px(46f)).apply { topMargin = px(6f) })
        parent.addView(hint(
            "Destruir la bóveda elimina la clave maestra del AndroidKeyStore y sobrescribe todos " +
                "los archivos cifrados. Esta acción es irreversible."
        ))
    }

    private fun confirmDestructive() {
        android.app.AlertDialog.Builder(context)
            .setTitle("¿Destruir la bóveda?")
            .setMessage("Se borrarán de forma criptográfica todas las notas, archivos e instancias. No se puede deshacer.")
            .setPositiveButton("Destruir") { _, _ ->
                try {
                    DiscreetAccessGate(context, cryptoEngine).destroyVaultCompletely()
                    File(context.filesDir, "virtual_apps").deleteRecursively()
                    onAnnounce("Bóveda destruida")
                    onLock()
                } catch (e: Exception) {
                    onAnnounce("Error: ${e.message}")
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // ---------------------------------------------------------------- primitives

    private fun sectionLabel(text: String): TextView {
        val d = resources.displayMetrics.density
        return TextView(context).apply {
            this.text = text.uppercase()
            setTextColor(palette.textTertiary)
            textSize = 10.5f
            letterSpacing = 0.12f
            typeface = Type.title()
            setPadding((2 * d).toInt(), (14 * d).toInt(), 0, (6 * d).toInt())
        }
    }

    private fun hint(text: String): TextView {
        val d = resources.displayMetrics.density
        return TextView(context).apply {
            this.text = text
            setTextColor(palette.textTertiary)
            textSize = 10.5f
            setPadding((2 * d).toInt(), (10 * d).toInt(), (2 * d).toInt(), 0)
        }
    }

    private fun emptyState(title: String, subtitle: String): View {
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(px(20f), px(40f), px(20f), px(20f))
        }
        column.addView(TextView(context).apply {
            text = title
            setTextColor(palette.textSecondary)
            textSize = 15f
            typeface = Type.title()
            gravity = Gravity.CENTER
        })
        column.addView(TextView(context).apply {
            text = subtitle
            setTextColor(palette.textTertiary)
            textSize = 11.5f
            gravity = Gravity.CENTER
            setPadding(0, px(6f), 0, 0)
        })
        return column
    }

    private fun primaryButton(text: String, icon: IconKind, action: () -> Unit): View {
        val d = resources.displayMetrics.density
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                cornerRadius = 16 * d
                setColor(palette.accent)
            }
            isClickable = true
            setOnClickListener { action(); Haptics.soft(this, hapticsEnabled) }
        }
        row.addView(IconView(context, icon).apply { tint = palette.onAccent },
            LinearLayout.LayoutParams((17 * d).toInt(), (17 * d).toInt()).apply { marginEnd = (8 * d).toInt() })
        row.addView(TextView(context).apply {
            this.text = text
            setTextColor(palette.onAccent)
            textSize = 14f
            typeface = Type.title()
        })
        return row
    }

    private fun secondaryButton(text: String, action: () -> Unit): View {
        val d = resources.displayMetrics.density
        return TextView(context).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextColor(palette.accent)
            textSize = 13.5f
            typeface = Type.title()
            background = GradientDrawable().apply {
                cornerRadius = 14 * d
                setColor(withAlpha(palette.accent, 0.10f))
                setStroke((1 * d).toInt().coerceAtLeast(1), withAlpha(palette.accent, 0.30f))
            }
            isClickable = true
            setOnClickListener { action(); Haptics.soft(this, hapticsEnabled) }
        }
    }

    private fun destructiveButton(text: String, action: () -> Unit): View {
        val d = resources.displayMetrics.density
        return TextView(context).apply {
            this.text = text
            gravity = Gravity.CENTER
            setTextColor(palette.danger)
            textSize = 13.5f
            typeface = Type.title()
            background = GradientDrawable().apply {
                cornerRadius = 14 * d
                setColor(withAlpha(palette.danger, 0.10f))
                setStroke((1 * d).toInt().coerceAtLeast(1), withAlpha(palette.danger, 0.30f))
            }
            isClickable = true
            setOnClickListener { action() }
        }
    }

    private fun iconInk(kind: IconKind, description: String, action: () -> Unit): View {
        val d = resources.displayMetrics.density
        val size = (34 * d).toInt()
        val box = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(size, size)
            isClickable = true
            contentDescription = description
            setOnClickListener { action(); Haptics.soft(this, hapticsEnabled) }
        }
        box.addView(IconView(context, kind).apply { tint = palette.textSecondary },
            FrameLayout.LayoutParams((16 * d).toInt(), (16 * d).toInt(), Gravity.CENTER))
        return box
    }

    private fun roundIcon(kind: IconKind, description: String, action: () -> Unit): View {
        val d = resources.displayMetrics.density
        val size = (38 * d).toInt()
        val box = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(size, size).apply { marginStart = (6 * d).toInt() }
            isClickable = true
            contentDescription = description
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(withAlpha(palette.textPrimary, if (palette.dark) 0.06f else 0.04f))
            }
            setOnClickListener { action(); Haptics.soft(this, hapticsEnabled) }
        }
        box.addView(IconView(context, kind).apply { tint = palette.textSecondary },
            FrameLayout.LayoutParams((16 * d).toInt(), (16 * d).toInt(), Gravity.CENTER))
        return box
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return "%.1f KB".format(java.util.Locale.US, kb)
        val mb = kb / 1024.0
        if (mb < 1024) return "%.1f MB".format(java.util.Locale.US, mb)
        return "%.2f GB".format(java.util.Locale.US, mb / 1024.0)
    }
}
