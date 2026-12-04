package com.example.assistant

import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private const val TAG = "DeviceActionExecutor"

data class LiveDeviceSnapshot(
    val formattedTime: String,
    val formattedDate: String,
    val batteryPercent: Int?,
    val isCharging: Boolean
) {
    fun toPromptContext(): String {
        val batteryInfo = if (batteryPercent != null) {
            "$batteryPercent%${if (isCharging) " (charging)" else ""}"
        } else {
            "unknown"
        }
        return "Current local device time: $formattedTime, date: $formattedDate, battery: $batteryInfo."
    }
}

interface DeviceActionRunner {
    fun captureSnapshot(): LiveDeviceSnapshot
    fun execute(action: DeviceAction): DeviceActionResult
}

class AndroidDeviceActionExecutor(
    context: Context
) : DeviceActionRunner {

    private val appContext = context.applicationContext

    override fun captureSnapshot(): LiveDeviceSnapshot {
        val now = Date()
        val timeFmt = SimpleDateFormat("hh:mm a (HH:mm)", Locale.ENGLISH)
        val dateFmt = SimpleDateFormat("EEEE, dd MMMM yyyy", Locale.ENGLISH)

        val batteryIntent = try {
            appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (_: Exception) {
            null
        }
        val level = batteryIntent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = batteryIntent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) ((level * 100f) / scale).roundToInt() else null
        val status = batteryIntent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        return LiveDeviceSnapshot(
            formattedTime = timeFmt.format(now),
            formattedDate = dateFmt.format(now),
            batteryPercent = percent,
            isCharging = charging
        )
    }

    override fun execute(action: DeviceAction): DeviceActionResult = when (action.type) {
        DeviceActionType.NONE -> DeviceActionResult(executed = false, succeeded = true, summary = "")
        DeviceActionType.OPEN_APP -> openKnownApp(action.target)
        DeviceActionType.TOGGLE_FLASHLIGHT -> toggleFlashlight(action.enabled ?: true)
        DeviceActionType.SET_VOLUME -> adjustVolume(action)
        DeviceActionType.BATTERY_STATUS -> readBatteryStatus()
        DeviceActionType.DEVICE_TIME_DATE -> readTimeAndDate()
        DeviceActionType.SET_ALARM -> setAlarm(action)
        DeviceActionType.SET_TIMER -> setTimer(action)
        DeviceActionType.DIAL_NUMBER -> openDialer(action.target)
        DeviceActionType.SEND_SMS -> openSmsComposer(action.target, action.message)
        DeviceActionType.WHATSAPP_MESSAGE -> openWhatsAppMessage(action.target, action.message)
        DeviceActionType.OPEN_CAMERA -> openCamera(action.target)
        DeviceActionType.WEB_SEARCH -> openWebSearch(action.target ?: action.message)
        DeviceActionType.OPEN_URL -> openWebUrl(action.target)
        DeviceActionType.NAVIGATE_MAPS -> openMapsNavigation(action.target ?: action.message)
        DeviceActionType.MEDIA_SEARCH -> openMediaSearch(action.target ?: action.message)
        DeviceActionType.OPEN_SETTINGS -> openSettingsSection(action.target)
        DeviceActionType.SEND_EMAIL -> openEmailComposer(action.target, action.message)
        DeviceActionType.SHARE_TEXT -> openShareSheet(action.message ?: action.target)
    }

    private fun openKnownApp(rawName: String?): DeviceActionResult {
        val query = rawName?.trim().orEmpty()
        if (query.isEmpty()) {
            return DeviceActionResult(true, false, "OPEN APP • App name missing")
        }
        val key = query.lowercase(Locale.ENGLISH)

        // Special system shortcuts that work even without specific OEM package names
        when {
            key in setOf("settings", "setting", "सेटिंग", "सेटिंग्स") -> return openSettingsSection("general")
            key in setOf("camera", "कैमरा") -> return openCamera(null)
            key in setOf("phone", "dialer", "call", "फ़ोन", "फोन") -> {
                return launchActivity(Intent(Intent.ACTION_DIAL), "OPEN APP • Phone")
            }
            key in setOf("messages", "sms", "message", "मैसेज") -> {
                val intent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_APP_MESSAGING) }
                return launchActivity(intent, "OPEN APP • Messages")
            }
            key in setOf("calculator", "calc", "कैलकुलेटर") -> {
                val intent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_APP_CALCULATOR) }
                if (tryStartActivity(intent)) return DeviceActionResult(true, true, "OPEN APP • Calculator")
            }
            key in setOf("calendar", "कैलेंडर") -> {
                val intent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_APP_CALENDAR) }
                if (tryStartActivity(intent)) return DeviceActionResult(true, true, "OPEN APP • Calendar")
            }
            key in setOf("clock", "alarm", "अलार्म", "घड़ी") -> {
                val intent = Intent(AlarmClock.ACTION_SHOW_ALARMS)
                if (tryStartActivity(intent)) return DeviceActionResult(true, true, "OPEN APP • Clock")
            }
            key in setOf("browser", "chrome", "क्रोम") -> {
                val chromeIntent = appContext.packageManager.getLaunchIntentForPackage("com.android.chrome")
                if (chromeIntent != null && tryStartActivity(chromeIntent)) {
                    return DeviceActionResult(true, true, "OPEN APP • Chrome")
                }
                val browserIntent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_APP_BROWSER) }
                return launchActivity(browserIntent, "OPEN APP • Browser")
            }
            key in setOf("gallery", "photos", "गैलरी", "फोटो") -> {
                val photos = appContext.packageManager.getLaunchIntentForPackage("com.google.android.apps.photos")
                if (photos != null && tryStartActivity(photos)) {
                    return DeviceActionResult(true, true, "OPEN APP • Photos")
                }
                val gallery = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_APP_GALLERY) }
                return launchActivity(gallery, "OPEN APP • Gallery")
            }
        }

        val candidatePackages = KNOWN_APP_PACKAGES.entries
            .firstOrNull { (aliases, _) -> aliases.any { key.contains(it) } }
            ?.value
            .orEmpty()

        for (pkg in candidatePackages) {
            val launchIntent = appContext.packageManager.getLaunchIntentForPackage(pkg)
            if (launchIntent != null && tryStartActivity(launchIntent)) {
                return DeviceActionResult(true, true, "OPEN APP • ${query.replaceFirstChar { it.uppercase() }}")
            }
        }

        return DeviceActionResult(
            executed = true,
            succeeded = false,
            summary = "OPEN APP • \"$query\" not installed"
        )
    }

    private fun toggleFlashlight(enable: Boolean): DeviceActionResult {
        return try {
            val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return DeviceActionResult(true, false, "FLASHLIGHT • Unavailable")
            val torchCameraId = cameraManager.cameraIdList.firstOrNull { id ->
                val chars = cameraManager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val facingBack = chars.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                hasFlash && facingBack
            } ?: cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }

            if (torchCameraId == null) {
                DeviceActionResult(true, false, "FLASHLIGHT • No flash hardware found")
            } else {
                cameraManager.setTorchMode(torchCameraId, enable)
                DeviceActionResult(
                    executed = true,
                    succeeded = true,
                    summary = if (enable) "FLASHLIGHT • Turned ON" else "FLASHLIGHT • Turned OFF"
                )
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to toggle flashlight: ${e.message}")
            DeviceActionResult(true, false, "FLASHLIGHT • Hardware busy or unsupported")
        }
    }

    private fun adjustVolume(action: DeviceAction): DeviceActionResult {
        return try {
            val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return DeviceActionResult(true, false, "VOLUME • Audio service unavailable")
            val stream = when (action.target?.lowercase(Locale.ENGLISH)) {
                "ring", "ringer", "ringtone", "call" -> AudioManager.STREAM_RING
                "alarm" -> AudioManager.STREAM_ALARM
                else -> AudioManager.STREAM_MUSIC
            }
            val maxVol = audio.getStreamMaxVolume(stream).coerceAtLeast(1)
            val flags = AudioManager.FLAG_SHOW_UI

            val targetPct = action.level
            when {
                targetPct != null -> {
                    val clampedPct = targetPct.coerceIn(0, 100)
                    val index = ((clampedPct / 100f) * maxVol).roundToInt().coerceIn(0, maxVol)
                    audio.setStreamVolume(stream, index, flags)
                    DeviceActionResult(true, true, "VOLUME • Set to $clampedPct%")
                }
                action.target?.lowercase(Locale.ENGLISH) in setOf("mute", "silent", "quiet") -> {
                    audio.setStreamVolume(stream, 0, flags)
                    DeviceActionResult(true, true, "VOLUME • Muted")
                }
                action.enabled == true -> {
                    val step = (maxVol / 5).coerceAtLeast(1)
                    val next = (audio.getStreamVolume(stream) + step).coerceAtMost(maxVol)
                    audio.setStreamVolume(stream, next, flags)
                    val pct = ((next * 100f) / maxVol).roundToInt()
                    DeviceActionResult(true, true, "VOLUME • Raised to $pct%")
                }
                action.enabled == false -> {
                    val step = (maxVol / 5).coerceAtLeast(1)
                    val next = (audio.getStreamVolume(stream) - step).coerceAtLeast(0)
                    audio.setStreamVolume(stream, next, flags)
                    val pct = ((next * 100f) / maxVol).roundToInt()
                    DeviceActionResult(true, true, "VOLUME • Lowered to $pct%")
                }
                else -> {
                    audio.adjustStreamVolume(stream, AudioManager.ADJUST_SAME, flags)
                    val pct = ((audio.getStreamVolume(stream) * 100f) / maxVol).roundToInt()
                    DeviceActionResult(true, true, "VOLUME • Current $pct%")
                }
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Volume adjustment restricted by DND: ${e.message}")
            DeviceActionResult(true, false, "VOLUME • Blocked by Do Not Disturb")
        } catch (e: Exception) {
            Log.w(TAG, "Volume error: ${e.message}")
            DeviceActionResult(true, false, "VOLUME • Could not change volume")
        }
    }

    private fun readBatteryStatus(): DeviceActionResult {
        val snap = captureSnapshot()
        val pct = snap.batteryPercent
        return if (pct != null) {
            val state = if (snap.isCharging) "Charging" else "On battery"
            DeviceActionResult(
                executed = true,
                succeeded = true,
                summary = "BATTERY • $pct% ($state)",
                liveDetail = "$pct% ($state)"
            )
        } else {
            DeviceActionResult(true, false, "BATTERY • Status unavailable")
        }
    }

    private fun readTimeAndDate(): DeviceActionResult {
        val snap = captureSnapshot()
        return DeviceActionResult(
            executed = true,
            succeeded = true,
            summary = "TIME • ${snap.formattedTime}",
            liveDetail = "${snap.formattedTime}, ${snap.formattedDate}"
        )
    }

    private fun setAlarm(action: DeviceAction): DeviceActionResult {
        val hour = action.hour?.coerceIn(0, 23)
        val minute = (action.minute ?: 0).coerceIn(0, 59)
        if (hour == null) {
            return launchActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS), "ALARM • Opened clock")
        }
        val label = action.message?.takeIf { it.isNotBlank() } ?: "Ultron Alarm"
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        val timeFormatted = String.format(Locale.ENGLISH, "%02d:%02d", hour, minute)
        return launchActivity(intent, "ALARM • Set for $timeFormatted")
    }

    private fun setTimer(action: DeviceAction): DeviceActionResult {
        val seconds = action.durationSeconds?.coerceIn(1, 86_400)
        if (seconds == null) {
            return launchActivity(Intent(AlarmClock.ACTION_SHOW_TIMERS), "TIMER • Opened clock")
        }
        val label = action.message?.takeIf { it.isNotBlank() } ?: "Ultron Timer"
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds)
            putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        val pretty = when {
            seconds % 3600 == 0 -> "${seconds / 3600}h"
            seconds % 60 == 0 -> "${seconds / 60}m"
            seconds > 60 -> "${seconds / 60}m ${seconds % 60}s"
            else -> "${seconds}s"
        }
        return launchActivity(intent, "TIMER • $pretty started")
    }

    private fun openDialer(rawNumber: String?): DeviceActionResult {
        val number = AssistantResponseParser.sanitizePhoneNumber(rawNumber)
        val uri = if (number.isNotEmpty()) Uri.parse("tel:$number") else Uri.parse("tel:")
        val label = if (number.isNotEmpty()) "DIALER • Ready to call $number" else "DIALER • Opened phone"
        return launchActivity(Intent(Intent.ACTION_DIAL, uri), label)
    }

    private fun openSmsComposer(rawNumber: String?, body: String?): DeviceActionResult {
        val number = AssistantResponseParser.sanitizePhoneNumber(rawNumber)
        val uri = Uri.parse("smsto:${Uri.encode(number)}")
        val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
            if (!body.isNullOrBlank()) {
                putExtra("sms_body", body)
            }
        }
        val label = if (number.isNotEmpty()) "SMS • Draft ready for $number" else "SMS • Draft opened"
        return launchActivity(intent, label)
    }

    private fun openWhatsAppMessage(rawTarget: String?, body: String?): DeviceActionResult {
        val digits = AssistantResponseParser.sanitizePhoneNumber(rawTarget).removePrefix("+")
        val text = body?.trim().orEmpty()
        if (digits.length >= 7) {
            val encodedText = Uri.encode(text)
            val url = if (encodedText.isNotEmpty()) {
                "https://wa.me/$digits?text=$encodedText"
            } else {
                "https://wa.me/$digits"
            }
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            return launchActivity(intent, "WHATSAPP • Chat ready")
        }
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            setPackage("com.whatsapp")
        }
        if (text.isNotEmpty() && tryStartActivity(sendIntent)) {
            return DeviceActionResult(true, true, "WHATSAPP • Draft ready to pick contact")
        }
        val launchWa = appContext.packageManager.getLaunchIntentForPackage("com.whatsapp")
        if (launchWa != null && tryStartActivity(launchWa)) {
            return DeviceActionResult(true, true, "WHATSAPP • Opened")
        }
        return DeviceActionResult(true, false, "WHATSAPP • Not installed")
    }

    private fun openCamera(mode: String?): DeviceActionResult {
        val action = if (mode?.contains("video", ignoreCase = true) == true) {
            MediaStore.INTENT_ACTION_VIDEO_CAMERA
        } else {
            MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
        }
        return launchActivity(Intent(action), "CAMERA • Opened")
    }

    private fun openWebSearch(query: String?): DeviceActionResult {
        val q = query?.trim().orEmpty()
        if (q.isEmpty()) return DeviceActionResult(true, false, "WEB SEARCH • Query missing")
        val webSearch = Intent(Intent.ACTION_WEB_SEARCH).apply {
            putExtra(SearchManager.QUERY, q)
        }
        if (tryStartActivity(webSearch)) {
            return DeviceActionResult(true, true, "WEB SEARCH • \"$q\"")
        }
        val browserFallback = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.google.com/search?q=${Uri.encode(q)}")
        )
        return launchActivity(browserFallback, "WEB SEARCH • \"$q\"")
    }

    private fun openWebUrl(rawUrl: String?): DeviceActionResult {
        val safeUrl = AssistantResponseParser.normalizeSafeWebUrl(rawUrl)
            ?: return DeviceActionResult(true, false, "BROWSER • Blocked or invalid URL")
        return launchActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)), "BROWSER • Opening link")
    }

    private fun openMapsNavigation(destination: String?): DeviceActionResult {
        val dest = destination?.trim().orEmpty()
        if (dest.isEmpty()) {
            return openKnownApp("maps")
        }
        val navIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("geo:0,0?q=${Uri.encode(dest)}")
        )
        return launchActivity(navIntent, "MAPS • $dest")
    }

    private fun openMediaSearch(query: String?): DeviceActionResult {
        val q = query?.trim().orEmpty()
        if (q.isEmpty()) return DeviceActionResult(true, false, "MEDIA • Search query missing")
        val ytUrl = Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(q)}")
        val ytIntent = Intent(Intent.ACTION_VIEW, ytUrl).apply {
            setPackage("com.google.android.youtube")
        }
        if (tryStartActivity(ytIntent)) {
            return DeviceActionResult(true, true, "MEDIA • Searching \"$q\"")
        }
        return launchActivity(Intent(Intent.ACTION_VIEW, ytUrl), "MEDIA • Searching \"$q\"")
    }

    private fun openSettingsSection(rawSection: String?): DeviceActionResult {
        val key = rawSection?.trim()?.lowercase(Locale.ENGLISH).orEmpty()
        val (intentAction, label) = when {
            key.contains("wifi") || key.contains("wi-fi") || key.contains("internet") -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    Settings.Panel.ACTION_INTERNET_CONNECTIVITY to "Wi-Fi & Internet"
                } else {
                    Settings.ACTION_WIFI_SETTINGS to "Wi-Fi"
                }
            }
            key.contains("bluetooth") -> Settings.ACTION_BLUETOOTH_SETTINGS to "Bluetooth"
            key.contains("display") || key.contains("brightness") -> Settings.ACTION_DISPLAY_SETTINGS to "Display"
            key.contains("sound") || key.contains("volume") -> Settings.ACTION_SOUND_SETTINGS to "Sound"
            key.contains("battery") -> Settings.ACTION_BATTERY_SAVER_SETTINGS to "Battery"
            key.contains("location") || key.contains("gps") -> Settings.ACTION_LOCATION_SOURCE_SETTINGS to "Location"
            key.contains("airplane") || key.contains("flight") -> Settings.ACTION_AIRPLANE_MODE_SETTINGS to "Airplane Mode"
            key.contains("app") -> Settings.ACTION_APPLICATION_SETTINGS to "Apps"
            key.contains("assistant") || key.contains("voice") -> Settings.ACTION_VOICE_INPUT_SETTINGS to "Default Assistant"
            else -> Settings.ACTION_SETTINGS to "Settings"
        }
        val primary = Intent(intentAction)
        if (tryStartActivity(primary)) {
            return DeviceActionResult(true, true, "SETTINGS • $label")
        }
        return launchActivity(Intent(Settings.ACTION_SETTINGS), "SETTINGS • Opened")
    }

    private fun openEmailComposer(recipient: String?, message: String?): DeviceActionResult {
        val to = recipient?.trim().orEmpty()
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(to)}")).apply {
            if (!message.isNullOrBlank()) {
                putExtra(Intent.EXTRA_TEXT, message)
            }
        }
        return launchActivity(intent, "EMAIL • Draft opened")
    }

    private fun openShareSheet(text: String?): DeviceActionResult {
        val payload = text?.trim().orEmpty()
        if (payload.isEmpty()) return DeviceActionResult(true, false, "SHARE • Nothing to share")
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, payload)
        }
        val chooser = Intent.createChooser(send, "Share via Ultron")
        return launchActivity(chooser, "SHARE • Sheet opened")
    }

    private fun launchActivity(intent: Intent, successSummary: String): DeviceActionResult {
        return if (tryStartActivity(intent)) {
            DeviceActionResult(executed = true, succeeded = true, summary = successSummary)
        } else {
            DeviceActionResult(executed = true, succeeded = false, summary = "$successSummary (no compatible app)")
        }
    }

    private fun tryStartActivity(intent: Intent): Boolean {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No activity found for intent ${intent.action}: ${e.message}")
            false
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException starting intent ${intent.action}: ${e.message}")
            false
        } catch (e: Exception) {
            Log.w(TAG, "Failed to start intent ${intent.action}: ${e.message}")
            false
        }
    }

    companion object {
        private val KNOWN_APP_PACKAGES: Map<List<String>, List<String>> = mapOf(
            listOf("whatsapp", "whats app", "व्हाट्सएप", "व्हाट्सऐप", "वाट्सएप") to listOf("com.whatsapp", "com.whatsapp.w4b"),
            listOf("youtube", "you tube", "यूट्यूब") to listOf("com.google.android.youtube"),
            listOf("instagram", "insta", "इंस्टाग्राम") to listOf("com.instagram.android"),
            listOf("spotify", "स्पॉटिफाई") to listOf("com.spotify.music"),
            listOf("gmail", "email", "mail", "जीमेल") to listOf("com.google.android.gm"),
            listOf("maps", "google map", "map", "मैप्स") to listOf("com.google.android.apps.maps"),
            listOf("telegram", "टेलीग्राम") to listOf("org.telegram.messenger"),
            listOf("play store", "playstore", "प्ले स्टोर") to listOf("com.android.vending"),
            listOf("files", "file manager", "फाइल्स") to listOf("com.google.android.apps.nbu.files"),
            listOf("twitter", "x") to listOf("com.twitter.android"),
            listOf("facebook", "fb", "फेसबुक") to listOf("com.facebook.katana"),
            listOf("clock", "alarm", "अलार्म") to listOf("com.google.android.deskclock"),
            listOf("calculator", "कैलकुलेटर") to listOf("com.google.android.calculator"),
            listOf("calendar", "कैलेंडर") to listOf("com.google.android.calendar"),
            listOf("chrome", "क्रोम") to listOf("com.android.chrome")
        )
    }
}
