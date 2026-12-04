/*
 * Copyright (C) 2026 StealthCalcShelter Contributors
 * SPDX-License-Identifier: Apache-2.0
 */

package es.arena.stealthcalc.core.shelter

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.content.pm.CrossProfileApps
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.os.UserManager

/**
 * Inspects the genuine OS-level isolation guarantees provided by Android Work Profile
 * (`UserManager`, `DevicePolicyManager`, `CrossProfileApps`, Linux UID sandbox) and
 * `PeterCxy/Shelter` (`net.typeblog.shelter`), using strictly unprivileged public Android SDK APIs.
 */
object WorkProfileInspector {

    /**
     * Standard Android multi-user UID offset (`UserHandle.PER_USER_RANGE`).
     * User 0 (Personal) -> UIDs 10000..19999; User 10 (Work Profile) -> UIDs 1010000..1019999.
     */
    const val ANDROID_PER_USER_UID_RANGE = 100_000

    private val SENSITIVE_PERMISSIONS_WATCHLIST = setOf(
        "android.permission.INTERNET",
        "android.permission.ACCESS_NETWORK_STATE",
        "android.permission.ACCESS_WIFI_STATE",
        "android.permission.READ_EXTERNAL_STORAGE",
        "android.permission.WRITE_EXTERNAL_STORAGE",
        "android.permission.MANAGE_EXTERNAL_STORAGE",
        "android.permission.READ_MEDIA_IMAGES",
        "android.permission.READ_MEDIA_VIDEO",
        "android.permission.READ_MEDIA_AUDIO",
        "android.permission.READ_CONTACTS",
        "android.permission.WRITE_CONTACTS",
        "android.permission.CAMERA",
        "android.permission.RECORD_AUDIO",
        "android.permission.ACCESS_FINE_LOCATION",
        "android.permission.ACCESS_COARSE_LOCATION",
        "android.permission.QUERY_ALL_PACKAGES"
    )

    enum class ProfileExecutionState {
        /** Verified Managed Work Profile via UserManager.isManagedProfile() or Profile Owner */
        WORK_PROFILE_VERIFIED,
        /** Secondary Android User/Profile (UID >= 100000) on API < 30 */
        SECONDARY_OR_WORK_USER_UID,
        /** Primary Personal Profile (User 0) */
        PERSONAL_PRIMARY_PROFILE
    }

    data class IsolationReport(
        val executionState: ProfileExecutionState,
        val linuxUid: Int,
        val derivedUserId: Int,
        val privateDataDir: String,
        val isUserUnlocked: Boolean,
        val fileBasedEncryptionActive: Boolean,
        val shelterFreezeEndpointVisible: Boolean,
        val shelterLaunchEndpointVisible: Boolean,
        val shelterProfileOwnerActive: Boolean,
        val counterpartProfilesAvailable: Int,
        val requestedPermissions: List<String>,
        val sensitivePermissionsFound: List<String>
    ) {
        val isRunningInsideIsolatedProfile: Boolean
            get() = executionState == ProfileExecutionState.WORK_PROFILE_VERIFIED ||
                executionState == ProfileExecutionState.SECONDARY_OR_WORK_USER_UID

        val zeroSensitivePermissionsVerified: Boolean
            get() = sensitivePermissionsFound.isEmpty()
    }

    fun inspect(context: Context): IsolationReport {
        val uid = Process.myUid()
        val userId = computeAndroidUserId(uid)
        val userManager = context.getSystemService(UserManager::class.java)
        val dpm = context.getSystemService(DevicePolicyManager::class.java)

        val shelterIsProfileOwner = try {
            dpm?.isProfileOwnerApp(ShelterIntegrationController.SHELTER_PACKAGE_NAME) == true
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }

        val isManagedApi30 = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                userManager?.isManagedProfile == true
            } catch (_: Exception) {
                false
            }
        } else {
            false
        }

        val executionState = when {
            isManagedApi30 || shelterIsProfileOwner -> ProfileExecutionState.WORK_PROFILE_VERIFIED
            userId > 0 -> ProfileExecutionState.SECONDARY_OR_WORK_USER_UID
            else -> ProfileExecutionState.PERSONAL_PRIMARY_PROFILE
        }

        val encryptionStatus = try {
            dpm?.storageEncryptionStatus ?: DevicePolicyManager.ENCRYPTION_STATUS_UNSUPPORTED
        } catch (_: Exception) {
            DevicePolicyManager.ENCRYPTION_STATUS_UNSUPPORTED
        }
        val fbeActive = encryptionStatus == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE_PER_USER ||
            encryptionStatus == DevicePolicyManager.ENCRYPTION_STATUS_ACTIVE

        val counterpartCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                val crossProfileApps = context.getSystemService(CrossProfileApps::class.java)
                crossProfileApps?.targetUserProfiles?.size ?: 0
            } catch (_: Exception) {
                0
            }
        } else {
            0
        }

        val pm = context.packageManager
        val freezeResolves = canResolveIntent(
            pm,
            Intent(ShelterIntegrationController.ACTION_PUBLIC_FREEZE_ALL)
        )
        val launchResolves = canResolveIntent(
            pm,
            Intent(ShelterIntegrationController.ACTION_PUBLIC_UNFREEZE_AND_LAUNCH)
        )

        val requestedPerms = readRequestedPermissions(pm, context.packageName)
        val sensitiveFound = requestedPerms.filter { it in SENSITIVE_PERMISSIONS_WATCHLIST }

        return IsolationReport(
            executionState = executionState,
            linuxUid = uid,
            derivedUserId = userId,
            privateDataDir = context.dataDir?.absolutePath ?: context.filesDir.absolutePath,
            isUserUnlocked = userManager?.isUserUnlocked ?: true,
            fileBasedEncryptionActive = fbeActive,
            shelterFreezeEndpointVisible = freezeResolves,
            shelterLaunchEndpointVisible = launchResolves,
            shelterProfileOwnerActive = shelterIsProfileOwner,
            counterpartProfilesAvailable = counterpartCount,
            requestedPermissions = requestedPerms,
            sensitivePermissionsFound = sensitiveFound
        )
    }

    fun computeAndroidUserId(linuxUid: Int): Int {
        if (linuxUid < 0) return 0
        return linuxUid / ANDROID_PER_USER_UID_RANGE
    }

    private fun canResolveIntent(pm: PackageManager, intent: Intent): Boolean {
        return try {
            val matches = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
            matches.isNotEmpty()
        } catch (_: Exception) {
            false
        }
    }

    private fun readRequestedPermissions(pm: PackageManager, packageName: String): List<String> {
        return try {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong())
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
            }
            pkgInfo.requestedPermissions?.toList() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }
}
