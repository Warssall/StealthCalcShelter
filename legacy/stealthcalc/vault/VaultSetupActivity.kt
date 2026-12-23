/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package es.arena.stealthcalc.vault

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import es.arena.stealthcalc.security.DiscreetAccessGate
import es.arena.stealthcalc.security.VaultSessionManager
import es.arena.stealthcalc.shelter.WorkProfileInspector

/**
 * First-time provisioning or passcode rotation screen for the Private Environment.
 *
 * Security controls:
 * - `FLAG_SECURE` prevents screenshots, screen recording, and Recents thumbnails.
 * - `android:exported="false"` and `android:excludeFromRecents="true"` in AndroidManifest.xml.
 * - Cannot be opened once provisioned unless an active unlocked session exists (rotation mode).
 */
class VaultSetupActivity : Activity() {

    private lateinit var accessGate: DiscreetAccessGate
    private var isRotationMode: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )
        super.onCreate(savedInstanceState)

        accessGate = DiscreetAccessGate(applicationContext)
        isRotationMode = intent.getBooleanExtra(EXTRA_ROTATE_MODE, false)

        // Strict access control: block unauthenticated access if already provisioned
        if (accessGate.isVaultProvisioned() && (!isRotationMode || !VaultSessionManager.isUnlocked())) {
            finish()
            return
        }

        buildUi()
    }

    private fun buildUi() {
        val report = WorkProfileInspector.inspect(this)
        val pad = dp(20)

        val rootScroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#10151C"))
            isFillViewport = true
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, dp(28), pad, pad)
        }

        val titleView = TextView(this).apply {
            text = if (isRotationMode) {
                "Cambiar secuencia secreta"
            } else {
                "Configuración del Entorno Privado"
            }
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            typeface = Typeface.DEFAULT_BOLD
        }
        container.addView(titleView)

        val subtitleView = TextView(this).apply {
            text = if (isRotationMode) {
                "Introduzca una nueva secuencia numérica (mínimo 6 dígitos). La clave maestra envolverá la clave de cifrado sin perder sus datos."
            } else {
                "Defina su secuencia numérica secreta (mínimo 6 dígitos, opcionalmente un punto decimal). " +
                    "Al escribirla en la calculadora y pulsar '=', se abrirá el entorno cifrado sin dejar rastro en el historial.\n\n" +
                    "Una vez guardada, la secuencia inicial 0.0000 quedará desactivada permanentemente."
            }
            setTextColor(Color.parseColor("#B0BEC5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(10), 0, dp(16))
        }
        container.addView(subtitleView)

        // Isolation status banner
        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(
                if (report.isRunningInsideIsolatedProfile) "#13332A" else "#2B2415",
                if (report.isRunningInsideIsolatedProfile) "#26A69A" else "#FFB300"
            )
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val statusTitle = TextView(this).apply {
            text = if (report.isRunningInsideIsolatedProfile) {
                "Estado OS: Aislado en Android Work Profile (UID ${report.linuxUid}, Perfil ${report.derivedUserId})"
            } else {
                "Estado OS: Ejecución en Perfil Personal (UID ${report.linuxUid}, Perfil 0)"
            }
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        }
        val statusDetail = TextView(this).apply {
            text = if (report.isRunningInsideIsolatedProfile) {
                "Sus datos están confinados en ${report.privateDataDir} con claves FBE y AndroidKeyStore independientes del perfil personal."
            } else {
                "El cifrado AES-256-GCM + AndroidKeyStore está activo localmente. Para máximo aislamiento de red/almacenamiento/contactos a nivel kernel, instale o clone esta calculadora dentro del perfil de trabajo gestionado por Shelter."
            }
            setTextColor(Color.parseColor("#CFD8DC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, dp(4), 0, 0)
        }
        statusCard.addView(statusTitle)
        statusCard.addView(statusDetail)
        container.addView(statusCard)

        val codeInput = buildSecretInput("Nueva secuencia (ej. 849201 o 31.4159)")
        val confirmInput = buildSecretInput("Confirmar secuencia")

        val lpInput = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16) }
        container.addView(codeInput, lpInput)
        container.addView(confirmInput, lpInput)

        val errorView = TextView(this).apply {
            setTextColor(Color.parseColor("#FF8A80"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, dp(10), 0, 0)
        }
        container.addView(errorView)

        val saveBtn = Button(this).apply {
            text = if (isRotationMode) "Actualizar secuencia" else "Activar entorno cifrado"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = roundedBg("#00838F", "#00ACC1")
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener {
                val first = codeInput.text?.toString().orEmpty().trim()
                val second = confirmInput.text?.toString().orEmpty().trim()
                if (first != second) {
                    errorView.text = "Las secuencias no coinciden."
                    return@setOnClickListener
                }
                try {
                    if (isRotationMode) {
                        accessGate.rotateCode(first)
                        codeInput.setText("")
                        confirmInput.setText("")
                        Toast.makeText(
                            this@VaultSetupActivity,
                            "Secuencia actualizada correctamente.",
                            Toast.LENGTH_SHORT
                        ).show()
                        setResult(RESULT_OK)
                        finish()
                    } else {
                        accessGate.provisionInitialCode(first)
                        codeInput.setText("")
                        confirmInput.setText("")
                        startActivity(Intent(this@VaultSetupActivity, PrivateVaultActivity::class.java))
                        finish()
                    }
                } catch (e: Exception) {
                    errorView.text = e.message ?: "No se pudo guardar la secuencia."
                }
            }
        }

        val cancelBtn = Button(this).apply {
            text = "Cancelar"
            isAllCaps = false
            setTextColor(Color.parseColor("#B0BEC5"))
            background = roundedBg("#1C242E", "#37474F")
            setOnClickListener { finish() }
        }

        val btnParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(18) }
        container.addView(saveBtn, btnParams)
        container.addView(
            cancelBtn,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        )

        rootScroll.addView(container)
        setContentView(rootScroll)
    }

    private fun buildSecretInput(hintText: String): EditText {
        return EditText(this).apply {
            hint = hintText
            setHintTextColor(Color.parseColor("#78909C"))
            setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_NUMBER or
                InputType.TYPE_NUMBER_FLAG_DECIMAL or
                InputType.TYPE_NUMBER_VARIATION_PASSWORD
            background = roundedBg("#1A222C", "#455A64")
            setPadding(dp(14), dp(12), dp(14), dp(12))
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
        }
    }

    private fun roundedBg(fillHex: String, strokeHex: String): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(10).toFloat()
            setColor(Color.parseColor(fillHex))
            setStroke(dp(1), Color.parseColor(strokeHex))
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
        const val EXTRA_ROTATE_MODE = "rotate_mode"
    }
}
