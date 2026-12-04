/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package es.arena.stealthcalc.core.shelter

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.CrossProfileApps
import android.os.Build

/**
 * Clean room integration controller for `PeterCxy/Shelter` (`net.typeblog.shelter`) and Android's
 * standard `CrossProfileApps` API.
 *
 * Architectural & Licensing Note:
 * Shelter is licensed under GPL-3.0-only and runs as an independent Profile Owner app.
 * No Shelter source code is copied into this project. Instead, this controller interacts strictly
 * via Android's standard IPC Intent contracts that Shelter explicitly exposes in
 * `DummyActivity.ACTIONS_ALLOWED_WITHOUT_SIGNATURE` (`PUBLIC_FREEZE_ALL` and
 * `PUBLIC_UNFREEZE_AND_LAUNCH`) and Android's native `CrossProfileApps` SDK API.
 */
object ShelterIntegrationController {

    const val SHELTER_PACKAGE_NAME = "net.typeblog.shelter"

    /**
     * Public Shelter action allowed without internal HMAC signature.
     * Registered by Shelter with `FLAG_PARENT_CAN_ACCESS_MANAGED` so invoking it from the
     * Personal Profile forwards `FREEZE_ALL_IN_LIST` to Shelter's Work Profile ProfileOwner,
     * immediately hiding (`setApplicationHidden(..., true)`) all auto-freeze Work Profile apps.
     */
    const val ACTION_PUBLIC_FREEZE_ALL = "net.typeblog.shelter.action.PUBLIC_FREEZE_ALL"

    /**
     * Public Shelter action allowed without internal HMAC signature inside the Work Profile.
     * Unfreezes [EXTRA_PACKAGE_NAME], launches its main activity, and if [EXTRA_SHOULD_FREEZE]
     * is `true`, registers it in Shelter's `FreezeService` to auto-freeze on screen lock.
     */
    const val ACTION_PUBLIC_UNFREEZE_AND_LAUNCH =
        "net.typeblog.shelter.action.PUBLIC_UNFREEZE_AND_LAUNCH"

    const val EXTRA_PACKAGE_NAME = "packageName"
    const val EXTRA_SHOULD_FREEZE = "shouldFreeze"

    private val ANDROID_PACKAGE_REGEX =
        Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$")

    fun isValidAndroidPackageName(candidate: String): Boolean {
        val trimmed = candidate.trim()
        if (trimmed.length !in 3..128) return false
        return ANDROID_PACKAGE_REGEX.matches(trimmed)
    }

    fun buildFreezeAllIntent(): Intent {
        return Intent(ACTION_PUBLIC_FREEZE_ALL).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    @Throws(IllegalArgumentException::class)
    fun buildUnfreezeAndLaunchIntent(
        targetPackageName: String,
        autoFreezeOnScreenLock: Boolean = true
    ): Intent {
        val cleanPkg = targetPackageName.trim()
        require(isValidAndroidPackageName(cleanPkg)) {
            "Nombre de paquete Android inválido: '$targetPackageName'"
        }
        return Intent(ACTION_PUBLIC_UNFREEZE_AND_LAUNCH).apply {
            setPackage(SHELTER_PACKAGE_NAME)
            addCategory(Intent.CATEGORY_DEFAULT)
            putExtra(EXTRA_PACKAGE_NAME, cleanPkg)
            putExtra(EXTRA_SHOULD_FREEZE, autoFreezeOnScreenLock)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /**
     * Invokes Shelter's `PUBLIC_FREEZE_ALL` action to immediately suspend/hide all configured
     * Work Profile apps. Returns `true` if Shelter handled the intent.
     */
    fun triggerShelterFreezeAll(context: Context): Boolean {
        return try {
            context.startActivity(buildFreezeAllIntent())
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    /**
     * Unfreezes and launches an isolated app inside Shelter's Work Profile (or falls back to
     * direct launch inside the current profile if Shelter is not managing that package).
     */
    fun launchIsolatedWorkApp(
        context: Context,
        targetPackageName: String,
        autoFreezeOnScreenLock: Boolean = true
    ): Boolean {
        val cleanPkg = targetPackageName.trim()
        if (!isValidAndroidPackageName(cleanPkg)) return false

        // Primary path: Shelter PUBLIC_UNFREEZE_AND_LAUNCH inside Work Profile
        try {
            val shelterIntent = buildUnfreezeAndLaunchIntent(cleanPkg, autoFreezeOnScreenLock)
            context.startActivity(shelterIntent)
            return true
        } catch (_: ActivityNotFoundException) {
            // Fallback: if app is already unfrozen in current profile
        } catch (_: SecurityException) {
            // Fallback
        }

        return try {
            val directLaunch = context.packageManager.getLaunchIntentForPackage(cleanPkg)
                ?: return false
            directLaunch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(directLaunch)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun calculatorComponent(activity: Activity): ComponentName {
        val pkg = activity.packageName
        return ComponentName(pkg, "$pkg.ui.CalculatorActivity")
    }

    /**
     * Uses Android's official `CrossProfileApps` API (API 28+) to switch from the Personal Profile
     * Calculator instance directly into the isolated Work Profile Calculator instance (or vice versa)
     * when the same signed APK is installed in both profiles.
     */
    fun switchToCounterpartProfileCalculator(activity: Activity): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
        return try {
            val crossProfileApps = activity.getSystemService(CrossProfileApps::class.java)
                ?: return false
            val targets = crossProfileApps.targetUserProfiles
            if (targets.isEmpty()) return false
            val component = calculatorComponent(activity)
            crossProfileApps.startMainActivity(component, targets.first())
            true
        } catch (_: Exception) {
            false
        }
    }
}
