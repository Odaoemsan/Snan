package com.example.device

import android.app.NotificationManager
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import com.example.core.model.LaunchableApp

data class BatteryInfo(val percent: Int, val isCharging: Boolean)

/**
 * Full-capability native Android device control & Play-Policy-compliant intent manager.
 */
class DeviceControlManager(private val context: Context) {

    private val audioManager: AudioManager? =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val cameraManager: CameraManager? =
        context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    private val notificationManager: NotificationManager? =
        context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager

    private val powerManager: PowerManager? =
        context.getSystemService(Context.POWER_SERVICE) as? PowerManager

    private var flashlightOn: Boolean = false

    private val cameraIdWithFlash: String? by lazy {
        runCatching {
            cameraManager?.cameraIdList?.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val facingBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                facingBack && hasFlash
            }
        }.getOrNull()
    }

    val hasFlashlight: Boolean
        get() = cameraIdWithFlash != null

    fun isFlashlightOn(): Boolean = flashlightOn

    // Special permission checks
    fun isIgnoringBatteryOptimizations(): Boolean {
        return powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
    }

    fun requestIgnoreBatteryOptimizations(): Boolean {
        return runCatching {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrElse {
            openSettingsScreen(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        }
    }

    fun canWriteSettings(): Boolean = Settings.System.canWrite(context)

    fun openWriteSettingsScreen(): Boolean {
        return runCatching {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun hasDndPolicyAccess(): Boolean {
        return notificationManager?.isNotificationPolicyAccessGranted ?: false
    }

    fun openDndPolicySettings(): Boolean {
        return openSettingsScreen(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
    }

    fun openVoiceInputSettings(): Boolean {
        return openSettingsScreen(Settings.ACTION_VOICE_INPUT_SETTINGS)
    }

    // Flashlight
    fun setFlashlight(enabled: Boolean): Result<String> {
        val id = cameraIdWithFlash ?: return Result.failure(
            IllegalStateException("جهازك ما فيه فلاش خلفي متاح للتحكم.")
        )
        return runCatching {
            cameraManager?.setTorchMode(id, enabled)
            flashlightOn = enabled
            if (enabled) "تكرم عينك، شغّلتلك الفلاش." else "تمام، طفيت الفلاش."
        }
    }

    fun toggleFlashlight(): Result<String> = setFlashlight(!flashlightOn)

    // Volume & Ringer
    fun adjustVolume(direction: Int): String {
        val am = audioManager ?: return "ما قدرت أوصل للتحكم بالصوت."
        am.adjustStreamVolume(
            AudioManager.STREAM_MUSIC,
            direction,
            AudioManager.FLAG_SHOW_UI
        )
        val pct = getVolumePercent()
        return when (direction) {
            AudioManager.ADJUST_RAISE -> "رفعتلك الصوت، هلأ صار تقريباً $pct بالمية."
            AudioManager.ADJUST_LOWER -> "خفّضتلك الصوت، هلأ صار تقريباً $pct بالمية."
            AudioManager.ADJUST_MUTE -> "تمام، كتمتلك صوت الوسائط."
            AudioManager.ADJUST_UNMUTE -> "رجّعتلك صوت الوسائط."
            else -> "عدّلت مستوى الصوت."
        }
    }

    fun setVolumePercent(percent: Int): String {
        val am = audioManager ?: return "ما قدرت أوصل للتحكم بالصوت."
        val clamped = percent.coerceIn(0, 100)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val target = ((clamped / 100f) * max).toInt()
        am.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
        return "ظبطتلك صوت الوسائط عالـ $clamped بالمية."
    }

    fun setRingerMode(mode: Int): Result<String> {
        val am = audioManager ?: return Result.failure(IllegalStateException("تعذر الوصول للصوت."))
        if (mode == AudioManager.RINGER_MODE_SILENT && !hasDndPolicyAccess()) {
            openDndPolicySettings()
            return Result.failure(
                IllegalStateException("لتحويل الجهاز إلى صامت بالكامل، فعّلي إذن عدم الإزعاج لسنان بالصفحة يلي فتحتها.")
            )
        }
        return runCatching {
            am.ringerMode = mode
            when (mode) {
                AudioManager.RINGER_MODE_SILENT -> "حطيتلك الموبايل عالصامت تماماً."
                AudioManager.RINGER_MODE_VIBRATE -> "خلّيتلك الموبايل هزاز."
                else -> "رجّعتلك صوت الرنين طبيعي."
            }
        }
    }

    fun getRingerModeLabel(): String {
        return when (audioManager?.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> "صامت"
            AudioManager.RINGER_MODE_VIBRATE -> "هزاز"
            else -> "عادي"
        }
    }

    fun getVolumePercent(): Int {
        val am = audioManager ?: return 0
        val current = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return ((current.toFloat() / max.toFloat()) * 100f).toInt()
    }

    // Brightness (requires WRITE_SETTINGS)
    fun getBrightnessPercent(): Int {
        return runCatching {
            val raw = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
            ((raw / 255f) * 100f).toInt().coerceIn(0, 100)
        }.getOrDefault(50)
    }

    fun setBrightnessPercent(percent: Int): Result<String> {
        if (!canWriteSettings()) {
            openWriteSettingsScreen()
            return Result.failure(
                IllegalStateException("للتحكم بسطوع الشاشة، امنحي إذن تعديل إعدادات النظام لسنان بالصفحة يلي فتحتها.")
            )
        }
        val clamped = percent.coerceIn(5, 100)
        val value = ((clamped / 100f) * 255f).toInt().coerceIn(10, 255)
        return runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.SCREEN_BRIGHTNESS,
                value
            )
            "ظبطتلك سطوع الشاشة عالـ $clamped بالمية."
        }
    }

    // Battery & Connectivity
    fun getBatteryInfo(): BatteryInfo {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) (level * 100 / scale) else 0
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        return BatteryInfo(percent, charging)
    }

    fun isOnline(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    // App launching & Web Search
    fun getQuickLaunchApps(): List<LaunchableApp> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return runCatching {
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
            resolved
                .map {
                    LaunchableApp(
                        label = it.loadLabel(pm).toString(),
                        packageName = it.activityInfo.packageName
                    )
                }
                .filterNot { it.packageName == context.packageName }
                .distinctBy { it.packageName }
                .sortedBy { it.label }
                .take(18)
        }.getOrDefault(emptyList())
    }

    fun launchAppByPackage(packageName: String, label: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun launchAppByKeyword(keyword: String): Result<String> {
        val lower = keyword.lowercase().trim()
        val aliasPackages = mapOf(
            listOf("واتساب", "واتس", "whatsapp") to "com.whatsapp",
            listOf("تيليجرام", "تلغرام", "telegram") to "org.telegram.messenger",
            listOf("يوتيوب", "youtube") to "com.google.android.youtube",
            listOf("خرائط", "خريطة", "maps") to "com.google.android.apps.maps",
            listOf("كروم", "متصفح", "chrome") to "com.android.chrome"
        )

        if (lower.contains("كاميرا") || lower.contains("camera")) return openCamera()
        if (lower.contains("إعدادات") || lower.contains("اعدادات") || lower.contains("settings")) {
            return if (openSettingsScreen(Settings.ACTION_SETTINGS)) {
                Result.success("فتحتلك إعدادات الجهاز.")
            } else Result.failure(IllegalStateException("ما قدرت أفتح الإعدادات."))
        }

        aliasPackages.entries.firstOrNull { entry -> entry.key.any { lower.contains(it) } }?.let { entry ->
            if (launchAppByPackage(entry.value, keyword)) {
                return Result.success("من عيوني، فتحتلك التطبيق هلأ.")
            }
        }

        val installed = getQuickLaunchApps()
        val match = installed.firstOrNull {
            it.label.lowercase().contains(lower) || lower.contains(it.label.lowercase())
        }
        return if (match != null && launchAppByPackage(match.packageName, match.label)) {
            Result.success("تمام، عم افتحلك ${match.label}.")
        } else {
            Result.failure(IllegalStateException("ما لقيت تطبيق باسم «$keyword» مثبت على جهازك."))
        }
    }

    fun openCamera(): Result<String> {
        return runCatching {
            context.startActivity(
                Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            "تكرم عينك، فتحتلك الكاميرا."
        }
    }

    fun webSearch(query: String): Boolean {
        val clean = query.trim()
        if (clean.isBlank()) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_WEB_SEARCH).apply {
                putExtra(SearchManager.QUERY, clean)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrElse {
            runCatching {
                val url = Uri.parse("https://www.google.com/search?q=${Uri.encode(clean)}")
                context.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                true
            }.getOrDefault(false)
        }
    }

    fun openSettingsScreen(action: String): Boolean {
        return runCatching {
            val intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun openWifiPanel(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            openSettingsScreen(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
                || openSettingsScreen(Settings.ACTION_WIFI_SETTINGS)
        } else {
            openSettingsScreen(Settings.ACTION_WIFI_SETTINGS)
        }
    }

    fun openOverlaySettings(): Boolean = runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }.isSuccess
    fun openBluetoothSettings(): Boolean = openSettingsScreen(Settings.ACTION_BLUETOOTH_SETTINGS)
    fun openAccessibilitySettings(): Boolean = openSettingsScreen(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    fun openNotificationListenerSettings(): Boolean = openSettingsScreen(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)

    fun openAppDetailsSettings(): Boolean {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun setAlarm(hour: Int, minute: Int, label: String = "منبه سنان"): Boolean {
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    fun setTimer(seconds: Int, label: String = "مؤقت سنان"): Boolean {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceAtLeast(10))
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}
