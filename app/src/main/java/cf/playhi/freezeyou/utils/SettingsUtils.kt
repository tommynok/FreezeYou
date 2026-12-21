package cf.playhi.freezeyou.utils

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Build
import android.provider.Settings
import cf.playhi.freezeyou.R
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_DHIZUKU_HIDE
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_LEGACY_AUTO
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_MROOT_DPM
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_MROOT_PROFILE_OWNER
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_PORTER_SYSTEM_APP_ENABLE_DISABLE
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_PORTER_SYSTEM_APP_ENABLE_DISABLE_UNTIL_USED
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_PORTER_SYSTEM_APP_ENABLE_DISABLE_USER
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_ROOT_DISABLE_ENABLE
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_ROOT_UNHIDE_HIDE
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_SHIZUKU_SYSTEM_APP_ENABLE_DISABLE
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_SHIZUKU_SYSTEM_APP_ENABLE_DISABLE_UNTIL_USED
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_SHIZUKU_SYSTEM_APP_ENABLE_DISABLE_USER
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_SYSTEM_APP_ENABLE_DISABLE
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_SYSTEM_APP_ENABLE_DISABLE_UNTIL_USED
import cf.playhi.freezeyou.fuf.FUFSinglePackage.Companion.API_FREEZEYOU_SYSTEM_APP_ENABLE_DISABLE_USER
import cf.playhi.freezeyou.service.ScreenLockOneKeyFreezeService
import cf.playhi.freezeyou.storage.key.*
import cf.playhi.freezeyou.storage.key.DefaultMultiProcessMMKVStorageBooleanKeys.*
import cf.playhi.freezeyou.storage.key.DefaultMultiProcessMMKVStorageStringKeys.*
import cf.playhi.freezeyou.storage.mmkv.DefaultMultiProcessMMKVStorage
import cf.playhi.freezeyou.storage.key.DefaultSharedPreferenceStorageBooleanKeys.enableInstallPkgFunc
import cf.playhi.freezeyou.storage.key.DefaultSharedPreferenceStorageStringKeys.mainActivityPattern
import cf.playhi.freezeyou.storage.key.DefaultSharedPreferenceStorageStringKeys.organizationName
import cf.playhi.freezeyou.utils.FUFUtils.checkAndEnableShizukuMultiProcessSupport
import cf.playhi.freezeyou.utils.ToastUtils.showToast
import rikka.shizuku.Shizuku

object SettingsUtils {

    /**
     * What a tap on an application shortcut does.
     *
     * The single-choice key answers as soon as the installation holds a choice. The two legacy
     * booleans speak only for an installation that never made one, and nothing writes them any
     * more: consulting them beside the choice, the way the screens used to each do in their own
     * store, is how the settings screen and the first-run setup ended up showing opposite answers
     * to the same question while the shortcut did a third thing.
     *
     * Read from storage rather than through `getValue()` — an unset key there returns the default,
     * and "no choice stored yet" has to stay distinguishable from "the user chose to be asked".
     */
    @JvmStatic
    fun resolveShortcutClickAction(): String {
        val stored = DefaultMultiProcessMMKVStorage().getString(shortcutClickAction.name, null)
        if (!stored.isNullOrEmpty()) return stored
        if (shortcutAutoFUF.getValue()) return "toggle"
        if (openAndUFImmediately.getValue()) return "open_and_uf"
        return checkNotNull(shortcutClickAction.defaultValue())
    }

    /**
     * Show toast, check availability, sync to MMKV, etc.
     *
     * `isRestoreMode` applies a backup with only the organization-name failure toast
     * suppressed. Permission requests, settings screens, root probes and the mode
     * selection toasts still run: a restore must behave exactly like a manual toggle,
     * because a silent restore left Shizuku mode enabled with no grant and freezing
     * broken, and the mode toasts are the same feedback a manual selection gives.
     */
    @JvmStatic
    @JvmOverloads
    fun checkPreferenceData(
        context: Context, activity: Activity,
        sharedPreferences: SharedPreferences?, key: String?,
        isRestoreMode: Boolean = false
    ) {
        if (key == null || sharedPreferences == null) return

        val abstractKey = convertToAbstractKey(key) ?: return

        syncMMKVDataToMMKVWhenSharedPreferenceDataChanged(context, sharedPreferences, abstractKey)

        when (abstractKey) {
            onekeyFreezeWhenLockScreen -> {
                if (onekeyFreezeWhenLockScreen.getValue()) {
                    ServiceUtils.startService(
                        context,
                        Intent(context, ScreenLockOneKeyFreezeService::class.java)
                    )
                } else {
                    context.stopService(Intent(context, ScreenLockOneKeyFreezeService::class.java))
                }
            }
            freezeOnceQuit,
            avoidFreezeForegroundApplications,
            tryToAvoidUpdateWhenUsing -> {
                if (abstractKey.getValue() as Boolean
                    && !AccessibilityUtils.isAccessibilitySettingsOn(context)
                ) {
                    showToast(activity, R.string.needActiveAccessibilityService)
                    AccessibilityUtils.openAccessibilitySettings(context)
                }
            }
            organizationName ->
                // Although we checked `isProfileOwnerApp` and `isDeviceOwnerApp`,
                // we still get exceptions on some OPPT devices.
                try {
                    DevicePolicyManagerUtils.checkAndSetOrganizationName(
                        context,
                        sharedPreferences.getString(key, null)
                    )
                } catch (e: Exception) {
                    e.printStackTrace()
                    if (!isRestoreMode) showToast(context, R.string.failed)
                }
            avoidFreezeNotifyingApplications -> {
                if (Build.VERSION.SDK_INT >= 21) {
                    val enabledNotificationListeners = Settings.Secure.getString(
                        context.contentResolver, "enabled_notification_listeners"
                    )
                    if (enabledNotificationListeners != null
                        && !enabledNotificationListeners.contains("cf." + "playhi." + "freezeyou")
                    ) {
                        try {
                            activity.startActivity(
                                Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                            )
                        } catch (e: Exception) {
                            showToast(activity, R.string.failed)
                        }
                    }
                }
            }
            enableInstallPkgFunc ->
                if (sharedPreferences.getBoolean(key, enableInstallPkgFunc.defaultValue())) {
                    context.packageManager.setComponentEnabledSetting(
                        ComponentName(context, "cf.playhi.freezeyou.InstallPackagesActivity"),
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                        PackageManager.DONT_KILL_APP
                    )
                } else {
                    context.packageManager.setComponentEnabledSetting(
                        ComponentName(context, "cf.playhi.freezeyou.InstallPackagesActivity"),
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                }
            selectFUFMode -> {
                when (selectFUFMode.getValue()?.toIntOrNull()) {
                    API_FREEZEYOU_MROOT_DPM ->
                        if (!DevicePolicyManagerUtils.isDeviceOwner(context)) {
                            showToast(context, R.string.noMRootPermission)
                        }
                    API_FREEZEYOU_MROOT_PROFILE_OWNER ->
                        if (!DevicePolicyManagerUtils.isProfileOwner(context)) {
                            showToast(context, R.string.isNotProfileOwner)
                        }
                    API_FREEZEYOU_ROOT_DISABLE_ENABLE,
                    API_FREEZEYOU_ROOT_UNHIDE_HIDE ->
                        if (!FUFUtils.checkRootPermission()) {
                            showToast(context, R.string.noRootPermission)
                        }
                    @Suppress("DEPRECATION")
                    API_FREEZEYOU_LEGACY_AUTO ->
                        if (!(FUFUtils.checkRootPermission()
                                    || DevicePolicyManagerUtils.isDeviceOwner(context))
                        ) {
                            showToast(context, R.string.insufficientPermission)
                        }
                    API_FREEZEYOU_SYSTEM_APP_ENABLE_DISABLE_UNTIL_USED,
                    API_FREEZEYOU_SYSTEM_APP_ENABLE_DISABLE_USER,
                    API_FREEZEYOU_SYSTEM_APP_ENABLE_DISABLE ->
                        if (!FUFUtils.isSystemApp(context) ||
                            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CHANGE_COMPONENT_ENABLED_STATE) != PackageManager.PERMISSION_GRANTED
                        ) {
                            showToast(context, R.string.insufficientPermission)
                        }
                    API_FREEZEYOU_SHIZUKU_SYSTEM_APP_ENABLE_DISABLE_UNTIL_USED,
                    API_FREEZEYOU_SHIZUKU_SYSTEM_APP_ENABLE_DISABLE_USER,
                    API_FREEZEYOU_SHIZUKU_SYSTEM_APP_ENABLE_DISABLE ->
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                            showToast(context, context.getString(R.string.sysVerLow))
                        } else {
                            try {
                                if (Shizuku.isPreV11()) {
                                    showToast(context, R.string.shizukuVersionIsTooLow)
                                } else if (Shizuku.checkSelfPermission() != PERMISSION_GRANTED) {
                                    if (Shizuku.shouldShowRequestPermissionRationale()) {
                                        showToast(context, R.string.insufficientPermission)
                                    } else {
                                        val listener = object : Shizuku.OnRequestPermissionResultListener {
                                            override fun onRequestPermissionResult(
                                                requestCode: Int, grantResult: Int
                                            ) {
                                                Shizuku.removeRequestPermissionResultListener(this)
                                                if (grantResult == PERMISSION_GRANTED) {
                                                    checkAndEnableShizukuMultiProcessSupport(
                                                        context.applicationContext
                                                    )
                                                }
                                            }
                                        }
                                        Shizuku.addRequestPermissionResultListener(listener)
                                        try {
                                            Shizuku.requestPermission(0)
                                        } catch (e: Exception) {
                                            Shizuku.removeRequestPermissionResultListener(listener)
                                            throw e
                                        }
                                    }
                                } else {
                                    checkAndEnableShizukuMultiProcessSupport(context)
                                }
                            } catch (e: Exception) {
                                e.printStackTrace()
                                showToast(context, R.string.shizukuIsNotInstalledOrOtherExceptions)
                            }
                        }
                    API_FREEZEYOU_PORTER_SYSTEM_APP_ENABLE_DISABLE_UNTIL_USED,
                    API_FREEZEYOU_PORTER_SYSTEM_APP_ENABLE_DISABLE_USER,
                    API_FREEZEYOU_PORTER_SYSTEM_APP_ENABLE_DISABLE ->
                        if (Build.VERSION.SDK_INT < 24) {
                            showToast(context, context.getString(R.string.sysVerLow))
                        } else {
                            // Asynchronous: Porter's permission dialog suspends until the user
                            // answers, and blocking this thread that long would ANR.
                            PorterShellUtils.requestPermissionAsync(context) { result ->
                                when (result) {
                                    PorterShellUtils.PERMISSION_RESULT_GRANTED ->
                                        PorterShellUtils.init(context)
                                    PorterShellUtils.PERMISSION_RESULT_NOT_INSTALLED ->
                                        showToast(context, R.string.porterIsNotInstalled)
                                    PorterShellUtils.PERMISSION_RESULT_NOT_CONNECTED ->
                                        showToast(context, R.string.porterIsNotRunning)
                                    PorterShellUtils.PERMISSION_RESULT_INCOMPATIBLE ->
                                        showToast(context, R.string.porterVersionIncompatible)
                                    PorterShellUtils.PERMISSION_RESULT_DENIED,
                                    PorterShellUtils.PERMISSION_RESULT_PERMANENTLY_DENIED ->
                                        showToast(context, R.string.insufficientPermission)
                                    else ->
                                        showToast(context, R.string.porterIsNotInstalledOrOtherExceptions)
                                }
                            }
                        }
                    API_FREEZEYOU_DHIZUKU_HIDE ->
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                            showToast(context, context.getString(R.string.sysVerLow))
                        } else {
                            when (DhizukuDevicePolicy.status(context, refresh = true)) {
                                DhizukuDevicePolicy.Status.NOT_AVAILABLE ->
                                    showToast(context, R.string.dhizukuNotInstalledOrNotActivated)
                                DhizukuDevicePolicy.Status.PERMISSION_REQUIRED -> {
                                    showToast(context, R.string.dhizukuPermissionNotGranted)
                                    DhizukuDevicePolicy.requestPermission(context)
                                }
                                DhizukuDevicePolicy.Status.READY -> Unit
                            }
                        }
                    else -> showToast(context, R.string.unknown)
                }
            }
        }
    }

    private fun syncMMKVDataToMMKVWhenSharedPreferenceDataChanged(
        context: Context,
        sharedPreferences: SharedPreferences,
        key: AbstractKey<*>
    ) {
        when (key) {
            is DefaultMultiProcessMMKVStorageBooleanKeys -> {
                key.run {
                    setValue(context, sharedPreferences.getBoolean(key.name, key.defaultValue()))
                    sync()
                }
            }
            is DefaultMultiProcessMMKVStorageStringKeys -> {
                key.run {
                    setValue(context, sharedPreferences.getString(key.name, key.defaultValue()))
                    sync()
                }
            }
        }
    }

    fun changeIconEntryComponentState(context: Context, newValue: Boolean, cls: String) {
        if (newValue) {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, cls),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
        } else {
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, cls),
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP
            )
        }
        showToast(context, R.string.ciFinishedToast)
    }

    private fun convertToAbstractKey(key: String): AbstractKey<*>? {
        try {
            return DefaultMultiProcessMMKVStorageBooleanKeys.valueOf(key)
        } catch (_: IllegalArgumentException) {
        }

        try {
            return DefaultSharedPreferenceStorageBooleanKeys.valueOf(key)
        } catch (_: IllegalArgumentException) {
        }

        try {
            return DefaultMultiProcessMMKVStorageStringKeys.valueOf(key)
        } catch (_: IllegalArgumentException) {
        }

        try {
            return DefaultSharedPreferenceStorageStringKeys.valueOf(key)
        } catch (_: IllegalArgumentException) {
        }

        return null
    }
}