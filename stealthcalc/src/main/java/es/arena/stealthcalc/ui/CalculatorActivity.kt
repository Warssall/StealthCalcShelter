/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 *
 * Single-activity shell.  Hosts the calculator, the private vault, history, tools, settings and
 * the app lock, and is the only component that talks to the SAF pickers.  Everything happens in
 * process: no services, no broadcasts that leak content, and FLAG_SECURE is applied while the
 * vault is open so that recent-apps thumbnails never expose private data.
 */
package es.arena.stealthcalc.ui

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import es.arena.stealthcalc.calculator.CalculatorSettings
import es.arena.stealthcalc.calculator.HistoryRepository
import es.arena.stealthcalc.core.security.AndroidKeystoreMasterWrapper
import es.arena.stealthcalc.core.security.LazyKeystoreWrapper
import es.arena.stealthcalc.core.security.AppLockManager
import es.arena.stealthcalc.core.security.DiscreetAccessGate
import es.arena.stealthcalc.core.security.VaultCryptoEngine
import es.arena.stealthcalc.core.security.VaultSessionManager
import es.arena.stealthcalc.design.AppColors
import es.arena.stealthcalc.design.Haptics
import es.arena.stealthcalc.design.Type
import es.arena.stealthcalc.design.withAlpha
import es.arena.stealthcalc.ui.security.GateScreen
import es.arena.stealthcalc.ui.security.LockScreen
import es.arena.stealthcalc.ui.settings.SettingsScreen
import es.arena.stealthcalc.ui.theme.ThemePreferences
import es.arena.stealthcalc.ui.tools.ToolsSheet
import es.arena.stealthcalc.ui.vault.VaultScreen
import es.arena.stealthcalc.ui.widgets.IconKind
import es.arena.stealthcalc.ui.widgets.IconView

class CalculatorActivity : Activity() {

    private lateinit var themePreferences: ThemePreferences
    private lateinit var settings: CalculatorSettings
    private lateinit var gate: DiscreetAccessGate
    private lateinit var cryptoEngine: VaultCryptoEngine
    private lateinit var lockManager: AppLockManager
    private lateinit var history: HistoryRepository

    private lateinit var root: FrameLayout
    private var calculatorScreen: CalculatorScreen? = null
    private var overlay: View? = null
    private var vaultScreen: VaultScreen? = null
    private var lockScreen: LockScreen? = null
    private var palette: AppColors? = null
    private var vaultOpen = false
    private val degraded = StringBuilder()

    /**
     * Request code of a SAF picker that is currently on screen.  While it is active the vault and
     * the crypto session must stay alive (otherwise [onActivityResult] would find the vault already
     * closed and every import would silently fail); any other background path keeps the strict
     * close-and-wipe policy.
     */
    private var pendingImportRequest: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        registerSystemBackCallback()
        try {
            // Lightweight configuration first: these cannot fail without a usable context.
            themePreferences = ThemePreferences(this)
            settings = CalculatorSettings(this)

            // Nothing below is allowed to abort startup: if the keystore, the database or the
            // vault gate misbehave on a given device, the calculator must still open.
            cryptoEngine = try {
                VaultCryptoEngine(AndroidKeystoreMasterWrapper())
            } catch (t: Throwable) {
                recordDegraded("keystore", t)
                VaultCryptoEngine(LazyKeystoreWrapper())
            }
            gate = try {
                DiscreetAccessGate(this, cryptoEngine)
            } catch (t: Throwable) {
                recordDegraded("gate", t)
                DiscreetAccessGate(this, cryptoEngine, { System.currentTimeMillis() })
            }
            lockManager = try {
                AppLockManager(this)
            } catch (t: Throwable) {
                recordDegraded("lock", t)
                AppLockManager(this)
            }
            history = try {
                HistoryRepository(this).also { runCatching { it.importLegacyIfNeeded() } }
            } catch (t: Throwable) {
                recordDegraded("history", t)
                HistoryRepository(this)
            }

            applySystemBarColors()
            root = FrameLayout(this)
            setContentView(root)
            buildCalculator()
            maybeShowLock()
        } catch (t: Throwable) {
            // Blocking-dialog crash reporting is useless ("se ha cerrado"): draw the failure.
            showStartupFailure(t)
        }
    }

    private fun recordDegraded(subsystem: String, t: Throwable) {
        degraded.append(subsystem).append(": ").append(t::class.java.name)
            .append(": ").append(t.message ?: "sin detalle").append('\n')
    }

    /**
     * Renders the exception (+ the degraded-subsystem log) on screen instead of letting the process
     * die.  The user can read it, screenshot it and report it verbatim.
     */
    private fun showStartupFailure(t: Throwable) {
        try {
            val sw = java.io.StringWriter()
            t.printStackTrace(java.io.PrintWriter(sw))
            val text = buildString {
                append("No se pudo iniciar StealthCalc\n\n")
                if (degraded.isNotEmpty()) append("Subsistemas degradados:\n").append(degraded).append('\n')
                append(sw.toString().take(3000))
            }
            val scroll = android.widget.ScrollView(this)
            scroll.setBackgroundColor(0xFF101318.toInt())
            val label = TextView(this)
            label.text = text
            label.setTextColor(0xFFF2F4FA.toInt())
            label.textSize = 11f
            label.typeface = Type.mono()
            label.setPadding(32, 64, 32, 64)
            label.setTextIsSelectable(true)
            scroll.addView(label)
            setContentView(scroll)
        } catch (_: Throwable) {
            // Even the reporter failed: nothing left to do but let the process die.
            throw t
        }
    }

    // ------------------------------------------------------------ theme

    private fun currentColors(): AppColors {
        val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return themePreferences.resolveColors(night)
    }

    private fun applySystemBarColors() {
        val colors = currentColors()
        window.statusBarColor = colors.background
        window.navigationBarColor = colors.background
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            window.decorView.systemUiVisibility = if (colors.dark) {
                0
            } else {
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            }
        }
    }

    private fun rebuildForTheme() {
        val reopenVault = vaultOpen
        vaultOpen = false
        root.removeAllViews()
        calculatorScreen = null
        overlay = null
        vaultScreen = null
        lockScreen = null
        applySystemBarColors()
        buildCalculator()
        if (reopenVault) openVault()
    }

    // ------------------------------------------------------------ calculator

    private fun buildCalculator() {
        val colors = currentColors()
        palette = colors
        val screen = try {
            CalculatorScreen(
                context = this,
                palette = colors,
                settings = settings,
                history = history,
                onOpenDrawer = { showDrawer() },
                onOpenHistory = { showHistory() },
                onOpenTools = { showTools() },
                onAnnounce = { announce(it) }
            )
        } catch (t: Throwable) {
            // The shell must stay alive so the failure is readable instead of a silent close.
            recordDegraded("calculator-ui", t)
            showStartupFailure(t)
            return
        }
        screen.setVaultTrigger { raw -> handleVaultTrigger(raw) }
        calculatorScreen = screen
        root.addView(screen, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
    }

    /**
     * Called synchronously from the presenter after a successful evaluation. Returning true means
     * the expression was the secret sequence and must not be stored in history.
     */
    private fun handleVaultTrigger(raw: String): Boolean {
        val outcome = gate.evaluateEqualsTrigger(raw)
        return when (outcome) {
            is DiscreetAccessGate.GateOutcome.Ignore -> false
            is DiscreetAccessGate.GateOutcome.OpenFirstTimeSetup -> {
                hideKeyboard()
                showGate()
                true
            }
            is DiscreetAccessGate.GateOutcome.UnlockedVault -> {
                hideKeyboard()
                openVault()
                true
            }
        }
    }

    // ------------------------------------------------------------ overlays

    private fun showOverlay(view: View, secure: Boolean = false) {
        dismissOverlay()
        overlay = view
        root.addView(view, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(160).start()
        if (secure) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun dismissOverlay() {
        val current = overlay ?: return
        overlay = null
        current.animate().alpha(0f).setDuration(120).withEndAction {
            root.removeView(current)
        }.start()
        if (!vaultOpen) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun showHistory() {
        val colors = palette ?: currentColors()
        val panel = HistoryPanel(
            context = this,
            palette = colors,
            history = history,
            hapticsEnabled = settings.hapticsEnabled,
            onRestoreExpression = { expression ->
                calculatorScreen?.setExpression(expression)
                hideKeyboard()
            },
            onClose = { dismissOverlay() },
            onAnnounce = { announce(it) }
        )
        showOverlay(panel)
    }

    private fun showTools() {
        val colors = palette ?: currentColors()
        val tools = ToolsSheet(
            context = this,
            palette = colors,
            hapticsEnabled = settings.hapticsEnabled,
            angleUnit = { settings.angleUnit },
            onInsert = { text -> calculatorScreen?.setExpression(text) },
            onClose = { dismissOverlay() },
            onAnnounce = { announce(it) }
        )
        showOverlay(tools)
    }

    private fun showSettings() {
        val colors = palette ?: currentColors()
        val settingsScreen = SettingsScreen(
            context = this,
            palette = colors,
            settings = settings,
            themePreferences = themePreferences,
            lockManager = lockManager,
            gate = gate,
            hapticsEnabled = settings.hapticsEnabled,
            onClose = { dismissOverlay() },
            onAnnounce = { announce(it) },
            onThemeChanged = { rebuildForTheme() }
        )
        showOverlay(settingsScreen)
    }

    private fun showGate() {
        val colors = palette ?: currentColors()
        val gateScreen = GateScreen(
            context = this,
            palette = colors,
            gate = gate,
            hapticsEnabled = settings.hapticsEnabled,
            onProvisioned = {
                dismissOverlay()
                openVault()
            },
            onClose = { dismissOverlay() },
            onAnnounce = { announce(it) }
        )
        showOverlay(gateScreen, secure = true)
    }

    private fun openVault() {
        if (!VaultSessionManager.isUnlocked()) {
            announce("Sesión privada expirada: introduce la secuencia de nuevo")
            return
        }
        val colors = palette ?: currentColors()
        dismissOverlay()
        val screen = VaultScreen(
            context = this,
            palette = colors,
            hapticsEnabled = settings.hapticsEnabled,
            cryptoEngine = cryptoEngine,
            onClose = { closeVault() },
            onImportApk = { startApkPicker(it) },
            onImportFile = { startFilePicker(it) },
            onAnnounce = { announce(it) },
            onLock = {
                closeVault()
                lockVaultNow()
            }
        )
        vaultScreen = screen
        vaultOpen = true
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        root.addView(screen, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
        screen.alpha = 0f
        screen.animate().alpha(1f).setDuration(180).start()
    }

    private fun closeVault() {
        val screen = vaultScreen ?: return
        vaultScreen = null
        vaultOpen = false
        root.removeView(screen)
        if (lockScreen == null) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        VaultSessionManager.touchInteraction()
    }

    private fun lockVaultNow() {
        VaultSessionManager.lockAndWipe()
        lockManager.lockNow()
        announce("Bóveda bloqueada")
        calculatorScreen?.clearDisplay()
    }

    // ------------------------------------------------------------ drawer

    private fun showDrawer() {
        val colors = palette ?: currentColors()
        val d = resources.displayMetrics.density
        fun px(dp: Float) = (dp * d).toInt()
        val drawer = FrameLayout(this).apply { setBackgroundColor(withAlpha(android.graphics.Color.BLACK, 0.55f)) }
        drawer.setOnClickListener { dismissOverlay() }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(colors.surface, colors.background))
            setPadding(px(16f), px(28f), px(16f), px(20f))
        }
        panel.addView(TextView(this).apply {
            text = "StealthCalc"
            setTextColor(colors.textPrimary)
            textSize = 24f
            typeface = Type.display()
        })
        panel.addView(TextView(this).apply {
            text = "Calculadora · bóveda privada · Shelter"
            setTextColor(colors.textTertiary)
            textSize = 11f
            setPadding(0, 0, 0, px(18f))
        })

        fun entry(icon: IconKind, title: String, subtitle: String, action: () -> Unit) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(px(10f), px(12f), px(10f), px(12f))
                background = GradientDrawable().apply {
                    cornerRadius = 14 * d
                    setColor(withAlpha(colors.textPrimary, if (colors.dark) 0.05f else 0.03f))
                }
                isClickable = true
                setOnClickListener {
                    dismissOverlay()
                    action()
                    Haptics.soft(this, settings.hapticsEnabled)
                }
            }
            row.addView(IconView(this, icon).apply { tint = colors.accent },
                LinearLayout.LayoutParams(px(20f), px(20f)).apply { marginEnd = px(12f) })
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(TextView(this).apply {
                text = title
                setTextColor(colors.textPrimary)
                textSize = 14f
                typeface = Type.title()
            })
            texts.addView(TextView(this).apply {
                text = subtitle
                setTextColor(colors.textTertiary)
                textSize = 10.5f
            })
            row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            panel.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = px(6f)
            })
        }

        entry(IconKind.CALCULATOR, "Calculadora", "Modo estándar y científico") {
            dismissOverlay()
        }
        entry(IconKind.HISTORY, "Historial", "Operaciones guardadas, búsqueda y fijadas") {
            showHistory()
        }
        entry(IconKind.GRID, "Herramientas", "Gráficas, unidades, matrices, ecuaciones") {
            showTools()
        }
        entry(IconKind.SHIELD, "Bóveda privada", if (gate.isVaultProvisioned()) "Introduce la secuencia secreta" else "Sin configurar") {
            if (gate.isVaultProvisioned()) {
                announce("Introduce tu secuencia secreta y pulsa =")
            } else {
                showGate()
            }
        }
        entry(IconKind.SETTINGS, "Ajustes", "Apariencia, seguridad y bóveda") {
            showSettings()
        }

        panel.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        panel.addView(TextView(this).apply {
            text = "Sin red · sin anuncios · sin telemetría\nDatos cifrados en el dispositivo"
            setTextColor(colors.textTertiary)
            textSize = 10f
            setPadding(px(6f), px(12f), 0, 0)
        })

        val panelWidth = (resources.displayMetrics.widthPixels * 0.80f).toInt().coerceAtMost(px(340f))
        drawer.addView(panel, FrameLayout.LayoutParams(panelWidth, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.START))
        showOverlay(drawer)
        panel.translationX = -panelWidth.toFloat()
        panel.animate().translationX(0f).setDuration(220).start()
    }

    // ------------------------------------------------------------ lock

    private fun maybeShowLock() {
        if (lockManager.shouldLockOnForeground()) {
            showLockScreen()
        }
    }

    private fun showLockScreen() {
        if (lockScreen != null) return
        // Nothing private may stay on screen (or in the Recents thumbnail) behind the lock screen.
        dismissOverlay()
        if (vaultOpen) closeVault()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val colors = palette ?: currentColors()
        val screen = LockScreen(
            context = this,
            palette = colors,
            lockManager = lockManager,
            hapticsEnabled = settings.hapticsEnabled,
            onUnlocked = {
                root.removeView(lockScreen)
                lockScreen = null
                if (!vaultOpen) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                announce("Desbloqueado")
            },
            onBiometricRequested = { requestBiometrics() }
        )
        lockScreen = screen
        root.addView(screen, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
        ))
    }

    private fun requestBiometrics() {
        lockManager.authenticateWithBiometrics(
            activityContext = this,
            title = "Desbloquear StealthCalc",
            subtitle = "Confirma tu identidad",
            onSuccess = {
                val screen = lockScreen
                if (screen != null) {
                    lockScreen = null
                    root.removeView(screen)
                    if (!vaultOpen) window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    announce("Desbloqueado")
                }
            },
            onFailure = { reason -> lockScreen?.notifyBiometricFailed(reason) }
        )
    }

    // ------------------------------------------------------------ lifecycle

    override fun onResume() {
        super.onResume()
        if (pendingImportRequest != null) {
            // The picker was abandoned (HOME pressed over SAF, task switched…): no result is
            // coming.  Secure default: re-lock the private environment.
            pendingImportRequest = null
            if (vaultOpen) {
                closeVault()
                VaultSessionManager.lockAndWipe()
                announce("Bóveda bloqueada")
            }
        }
        if (lockScreen == null && lockManager.shouldLockOnForeground()) {
            showLockScreen()
        }
    }

    override fun onStop() {
        super.onStop()
        if (pendingImportRequest != null && vaultOpen) {
            // The SAF picker is a system screen, not the user leaving the app: keep the session
            // alive so the picked document can be imported on return.  FLAG_SECURE (already set
            // by the vault) keeps the Recents thumbnail protected meanwhile.
            return
        }
        lockManager.onEnterBackground()
        if (isFinishing) {
            VaultSessionManager.lockAndWipe()
        }
        // Leaving the app always hides private content: the Recents thumbnail would otherwise show
        // the vault (FLAG_SECURE is a best-effort mitigation, not a guarantee on every OEM).
        if (vaultOpen) closeVault()
    }

    override fun onDestroy() {
        super.onDestroy()
        history.close()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applySystemBarColors()
    }

    // ------------------------------------------------------------ back navigation

    /**
     * Shared dispatch for legacy [onBackPressed] (Android 12L and below) and the system
     * [android.window.OnBackInvokedCallback] (Android 13+).
     *
     * The manifest sets android:enableOnBackInvokedCallback="true", which makes the system ignore
     * onBackPressed on Android 13+ unless a callback is registered — without this, back would have
     * finished the activity while the vault or an overlay was open instead of closing it.
     *
     * @return true when the event was consumed by the app.
     */
    private fun handleBack(): Boolean = when {
        vaultOpen -> {
            closeVault()
            true
        }
        lockScreen != null -> true // The lock screen cannot be dismissed with back.
        overlay != null -> {
            dismissOverlay()
            true
        }
        else -> {
            val calc = calculatorScreen
            if (calc != null && calc.presenter.text.isNotEmpty()) {
                calc.presenter.clear()
                true
            } else {
                false
            }
        }
    }

    private fun registerSystemBackCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        try {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT
            ) {
                if (!handleBack()) {
                    finish()
                }
            }
        } catch (_: Throwable) {
            // A missing/locked-down dispatcher degrades to the legacy path.
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!handleBack()) {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    // ------------------------------------------------------------ SAF

    private fun startApkPicker(activity: Activity) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/vnd.android.package-archive"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(Intent.EXTRA_MIME_TYPES, arrayOf(
                    "application/vnd.android.package-archive",
                    "application/octet-stream"
                ))
            }
        }
        pendingImportRequest = REQUEST_APK
        try {
            activity.startActivityForResult(intent, REQUEST_APK)
        } catch (e: Exception) {
            pendingImportRequest = null
            announce("No hay un explorador de archivos disponible")
        }
    }

    private fun startFilePicker(activity: Activity) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        pendingImportRequest = REQUEST_FILE
        try {
            activity.startActivityForResult(intent, REQUEST_FILE)
        } catch (e: Exception) {
            pendingImportRequest = null
            announce("No hay un explorador de archivos disponible")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        // Delivered before onResume, so the import can proceed with the session kept alive.
        pendingImportRequest = null
        if (resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        when (requestCode) {
            REQUEST_APK -> vaultScreen?.importApkFromUri(uri) ?: announce("Abre la bóveda de nuevo")
            REQUEST_FILE -> vaultScreen?.importFileIntoVault(uri) ?: announce("Abre la bóveda de nuevo")
        }
    }

    // ------------------------------------------------------------ helpers

    private fun announce(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        calculatorScreen?.showTransientMessage(message)
    }

    private fun hideKeyboard() {
        val imm = getSystemService(android.view.inputmethod.InputMethodManager::class.java)
        imm?.hideSoftInputFromWindow(root.windowToken, 0)
    }

    private fun CalculatorScreen.clearDisplay() {
        presenter.clear()
    }

    companion object {
        private const val REQUEST_APK = 1101
        private const val REQUEST_FILE = 1102
    }
}
