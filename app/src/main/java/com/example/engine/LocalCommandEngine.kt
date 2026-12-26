package com.example.engine

import android.accessibilityservice.AccessibilityService
import android.media.AudioManager
import com.example.core.model.PendingActionType
import com.example.core.model.PendingConfirmation
import com.example.device.ContactWorkflowManager
import com.example.device.DeviceControlManager
import com.example.services.AccessibilityBridge
import com.example.services.NotificationStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface LocalCommandResult {
    data class Handled(
        val replyAr: String,
        val auditCategory: String,
        val auditDetail: String,
        val isDeviceAction: Boolean = true
    ) : LocalCommandResult

    data class NeedsConfirmation(
        val confirmation: PendingConfirmation,
        val replyAr: String
    ) : LocalCommandResult

    data class SaveNote(
        val noteContent: String,
        val replyAr: String
    ) : LocalCommandResult

    data object DisableMic : LocalCommandResult
    data object EnableOfflineMode : LocalCommandResult
    data object ShowNotesRequest : LocalCommandResult
    data object NotHandled : LocalCommandResult
}

/**
 * Offline-first Syrian + MSA Arabic command parser.
 * Executes deterministic device, note, privacy, contact, notification, and accessibility
 * workflows locally without requiring internet or cloud LLM calls.
 */
class LocalCommandEngine(
    private val deviceControl: DeviceControlManager,
    private val contactWorkflow: ContactWorkflowManager
) {

    /** Privacy switches only. Unlike [tryHandle] this never touches the device. */
    fun tryPrivacyCommand(rawInput: String): LocalCommandResult? {
        val norm = normalize(rawInput.trim())
        return when {
            norm.contains("طفي الميكروفون") || norm.contains("اقفل الميكروفون") || norm.contains("وقف المايك") ->
                LocalCommandResult.DisableMic
            norm.contains("وضع عدم الاتصال") || norm.contains("فعل الاوفلاين") || norm.contains("بدون انترنت") ->
                LocalCommandResult.EnableOfflineMode
            else -> null
        }
    }

    fun tryHandle(rawInput: String): LocalCommandResult {
        val text = rawInput.trim()
        val norm = normalize(text)

        // 1. Friendly Syrian greetings (instant offline warmth)
        if (norm in setOf("مرحبا", "اهلين", "اهلا", "سلام", "السلام عليكم", "هاي", "هلا", "كيفك", "شلونك", "يا سنان")) {
            val reply = when {
                norm.contains("كيفك") || norm.contains("شلونك") ->
                    "أهلين وسهلين! أنا تمام الحمد لله، أنت كيفك؟ شو بتأمر هلأ؟"
                norm.contains("سلام") ->
                    "وعليكم السلام ورحمة الله! يا أهلاً، كيف فيني ساعدك اليوم؟"
                else ->
                    "أهلين وسهلين! معك سنان، تفضل شو بدك نعمل؟"
            }
            return LocalCommandResult.Handled(reply, "تحية محلية", text, isDeviceAction = false)
        }

        // 2. Time & Date
        if (norm.contains("الساعه") || norm.contains("كم الوقت") || norm.contains("قديش الوقت")) {
            val timeStr = SimpleDateFormat("hh:mm a", Locale.forLanguageTag("ar-SY")).format(Date())
            return LocalCommandResult.Handled(
                replyAr = "الساعة هلأ $timeStr.",
                auditCategory = "الوقت المحلي",
                auditDetail = "قراءة الوقت الحالي",
                isDeviceAction = false
            )
        }
        if (norm.contains("التاريخ") || norm.contains("شو اليوم") || norm.contains("تاريخ اليوم")) {
            val dateStr = SimpleDateFormat("EEEE، d MMMM yyyy", Locale.forLanguageTag("ar-SY")).format(Date())
            return LocalCommandResult.Handled(
                replyAr = "اليوم $dateStr.",
                auditCategory = "التاريخ المحلي",
                auditDetail = "قراءة التاريخ الحالي",
                isDeviceAction = false
            )
        }

        // 3. Battery status
        if (norm.contains("بطاريه") || norm.contains("البطاريه") || norm.contains("الشحن")) {
            val info = deviceControl.getBatteryInfo()
            val chargingNote = if (info.isCharging) " والجهاز عم يشحن هلأ" else ""
            return LocalCommandResult.Handled(
                replyAr = "البطارية عندك ${info.percent} بالمية$chargingNote.",
                auditCategory = "حالة الجهاز",
                auditDetail = "قراءة البطارية: ${info.percent}%"
            )
        }

        // 4. Privacy & Mic controls
        if (norm.contains("طفي الميكروفون") || norm.contains("اقفل الميكروفون") || norm.contains("وقف المايك")) {
            return LocalCommandResult.DisableMic
        }
        if (norm.contains("وضع عدم الاتصال") || norm.contains("فعل الاوفلاين") || norm.contains("بدون انترنت")) {
            return LocalCommandResult.EnableOfflineMode
        }

        // 5. Flashlight
        if (norm.contains("فلاش") || norm.contains("الكشاف") || norm.contains("الضو")) {
            val turnOff = norm.contains("طفي") || norm.contains("اطف") || norm.contains("سكر")
            val res = deviceControl.setFlashlight(!turnOff)
            return LocalCommandResult.Handled(
                replyAr = res.getOrElse { it.message ?: "ما قدرت أتحكم بالفلاش." },
                auditCategory = "تحكم بالفلاش",
                auditDetail = if (turnOff) "إطفاء الفلاش" else "تشغيل الفلاش"
            )
        }

        // 6. Volume controls
        if (norm.contains("ارفع الصوت") || norm.contains("علي الصوت") || norm.contains("زود الصوت")) {
            val reply = deviceControl.adjustVolume(AudioManager.ADJUST_RAISE)
            return LocalCommandResult.Handled(reply, "تحكم بالصوت", "رفع الصوت")
        }
        if (norm.contains("خفض الصوت") || norm.contains("وطي الصوت") || norm.contains("نقص الصوت")) {
            val reply = deviceControl.adjustVolume(AudioManager.ADJUST_LOWER)
            return LocalCommandResult.Handled(reply, "تحكم بالصوت", "خفض الصوت")
        }
        if (norm.contains("كتم الصوت") || norm.contains("اكتم") || norm.contains("صامت")) {
            val reply = deviceControl.adjustVolume(AudioManager.ADJUST_MUTE)
            return LocalCommandResult.Handled(reply, "تحكم بالصوت", "كتم الصوت")
        }

        // 7. System Settings Panels (respecting Android 10+ restrictions honestly)
        if (norm.contains("واي فاي") || norm.contains("النت") || norm.contains("wifi")) {
            deviceControl.openWifiPanel()
            return LocalCommandResult.Handled(
                replyAr = "أندرويد ما بيسمحلي طفي أو شغّل الواي فاي بصمت، ففتحتلك لوحة الاتصال الرسمية لتختار بسرعة.",
                auditCategory = "إعدادات الاتصال",
                auditDetail = "فتح لوحة الواي فاي"
            )
        }
        if (norm.contains("بلوتوث") || norm.contains("bluetooth")) {
            deviceControl.openBluetoothSettings()
            return LocalCommandResult.Handled(
                replyAr = "فتحتلك إعدادات البلوتوث مباشرة.",
                auditCategory = "إعدادات الاتصال",
                auditDetail = "فتح إعدادات البلوتوث"
            )
        }

        // 8. Alarm (simple hour extraction)
        if (norm.contains("منبه") || norm.contains("صحيني")) {
            val hourMatch = Regex("(\\d{1,2})(?:[:،](\\d{1,2}))?").find(text)
            val hour = hourMatch?.groupValues?.get(1)?.toIntOrNull() ?: 7
            val minute = hourMatch?.groupValues?.get(2)?.toIntOrNull() ?: 0
            val ok = deviceControl.setAlarm(hour, minute)
            return LocalCommandResult.Handled(
                replyAr = if (ok) "تكرم عينك، جهّزتلك منبه الساعة $hour:${minute.toString().padStart(2, '0')}."
                else "ما قدرت أفتح تطبيق المنبه على جهازك.",
                auditCategory = "منبه",
                auditDetail = "ضبط منبه $hour:$minute"
            )
        }

        // 9. Notes & Reminders (stored in local Room DB)
        val notePrefixes = listOf("تذكر ان", "تذكري ان", "سجل ملاحظه", "سجلي ملاحظه", "اكتب ملاحظه", "ملاحظه")
        for (prefix in notePrefixes) {
            if (norm.startsWith(prefix)) {
                val content = text.substringAfter(" ").trim()
                    .removePrefix("إني ")
                    .removePrefix("اني ")
                    .removePrefix("أن ")
                    .removePrefix("ان ")
                    .removePrefix("ملاحظة ")
                    .removePrefix("ملاحظه ")
                    .trim()
                if (content.isNotBlank()) {
                    return LocalCommandResult.SaveNote(
                        noteContent = content,
                        replyAr = "من عيوني، حفظتلك الملاحظة محلياً: «$content»."
                    )
                }
            }
        }
        if (norm.contains("شو ملاحظاتي") || norm.contains("اعرض الملاحظات") || norm.contains("قراءة الملاحظات")) {
            return LocalCommandResult.ShowNotesRequest
        }

        // 10. Notifications reading (explicit NotificationListenerService)
        if (norm.contains("اشعار") || norm.contains("الاشعارات") || norm.contains("شو اجاني")) {
            if (!NotificationStore.isListenerConnected.value) {
                return LocalCommandResult.Handled(
                    replyAr = "خدمة قراءة الإشعارات لسا مو مفعّلة. فيكي تفوت على تبويب الخصوصية وتفعّلي إذن الإشعارات بأيدك.",
                    auditCategory = "الإشعارات",
                    auditDetail = "محاولة قراءة بدون إذن",
                    isDeviceAction = false
                )
            }
            val list = NotificationStore.notifications.value
            val reply = if (list.isEmpty()) {
                "ما في إشعارات جديدة هلأ."
            } else {
                val top = list.take(3).joinToString(separator = " — ") {
                    "من ${it.appName}: ${it.title} ${it.text.take(60)}"
                }
                "عندك ${list.size} إشعار. آخرهم: $top"
            }
            return LocalCommandResult.Handled(reply, "قراءة الإشعارات", "قراءة ${list.size} إشعار")
        }

        // 11. Accessibility actions (user-authorized only)
        if (norm.contains("اقرا الشاشه") || norm.contains("شو على الشاشه")) {
            if (!AccessibilityBridge.isConnected.value) {
                return LocalCommandResult.Handled(
                    replyAr = "خدمة إمكانية الوصول مو مفعّلة. إذا بدك سنان تقرأ الشاشة، فعّليها يدوياً من إعدادات الخصوصية.",
                    auditCategory = "إمكانية الوصول",
                    auditDetail = "الخدمة غير مفعلة",
                    isDeviceAction = false
                )
            }
            val summary = AccessibilityBridge.readVisibleScreenSummary().orEmpty()
            return LocalCommandResult.Handled(
                replyAr = "هاد يلي ظاهر على الشاشة: $summary",
                auditCategory = "إمكانية الوصول",
                auditDetail = "قراءة الشاشة بأمر المستخدم"
            )
        }
        if (norm.contains("ارجع لورا") || norm == "رجوع") {
            val ok = AccessibilityBridge.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            return LocalCommandResult.Handled(
                replyAr = if (ok) "رجعتلك خطوة لورا." else "تحتاج تفعيل خدمة إمكانية الوصول لتنفيذ زر الرجوع.",
                auditCategory = "إمكانية الوصول",
                auditDetail = "تنفيذ زر الرجوع"
            )
        }
        if (norm.contains("الشاشه الرئيسيه") || norm.contains("روح للرئيسيه")) {
            val ok = AccessibilityBridge.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            return LocalCommandResult.Handled(
                replyAr = if (ok) "رجعتلك للشاشة الرئيسية." else "تحتاج تفعيل خدمة إمكانية الوصول لتنفيذ زر الرئيسية.",
                auditCategory = "إمكانية الوصول",
                auditDetail = "الانتقال للرئيسية"
            )
        }

        // 12. Contact call & messaging workflows (ALWAYS require confirmation!)
        if (norm.startsWith("اتصل ب") || norm.startsWith("دق ل")) {
            val targetName = text
                .removePrefix("اتصل بـ")
                .removePrefix("اتصل ب")
                .removePrefix("دق لـ")
                .removePrefix("دق ل")
                .trim()
            return buildContactConfirmation(targetName, PendingActionType.CALL, "")
        }

        if (norm.startsWith("ابعت رساله") || norm.startsWith("ارسل رساله") || norm.startsWith("راسل")) {
            val isWhatsapp = norm.contains("واتساب") || norm.contains("واتس")
            val after = text.substringAfter("لـ", "").ifBlank { text.substringAfter("ل", "") }.trim()
            val parts = after.split(":", "قله", "قلها", "قول", "بـ", limit = 2)
            val targetName = parts.firstOrNull()?.replace("واتساب", "")?.replace("واتس", "")?.trim().orEmpty()
            val body = parts.getOrNull(1)?.trim().orEmpty()
            return buildContactConfirmation(
                targetName = targetName,
                type = if (isWhatsapp) PendingActionType.WHATSAPP else PendingActionType.SMS,
                body = body
            )
        }

        // 13. Launch app
        if (norm.startsWith("افتح ") || norm.startsWith("شغل ")) {
            val appQuery = text.substringAfter(" ").trim()
            val res = deviceControl.launchAppByKeyword(appQuery)
            return LocalCommandResult.Handled(
                replyAr = res.getOrElse { it.message ?: "ما قدرت أفتح التطبيق." },
                auditCategory = "تشغيل تطبيق",
                auditDetail = appQuery
            )
        }

        return LocalCommandResult.NotHandled
    }

    private fun buildContactConfirmation(
        targetName: String,
        type: PendingActionType,
        body: String
    ): LocalCommandResult {
        if (!contactWorkflow.hasContactsPermission()) {
            return LocalCommandResult.Handled(
                replyAr = "لازم تعطيني إذن جهات الاتصال أولاً لحتى أقدر دوّر على «$targetName».",
                auditCategory = "جهات الاتصال",
                auditDetail = "إذن جهات الاتصال غير ممنوح",
                isDeviceAction = false
            )
        }
        val matches = contactWorkflow.searchContacts(targetName)
        val first = matches.firstOrNull()
        if (first == null) {
            return LocalCommandResult.Handled(
                replyAr = "ما لقيت رقم محفوظ باسم «$targetName». جربي تتأكدي من الاسم أو ابحثي من تبويب التحكم.",
                auditCategory = "جهات الاتصال",
                auditDetail = "لم يتم العثور على: $targetName",
                isDeviceAction = false
            )
        }
        val confirmation = PendingConfirmation(
            type = type,
            contactName = first.displayName,
            phoneNumber = first.phoneNumber,
            messageBody = body
        )
        return LocalCommandResult.NeedsConfirmation(
            confirmation = confirmation,
            replyAr = "لقيت ${first.displayName}. أكّديلي قبل ما نفّذ ${type.labelAr}."
        )
    }

    private fun normalize(input: String): String {
        return input
            .lowercase()
            .replace(Regex("[ًٌٍَُِّْ]"), "")
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ى', 'ي')
            .replace('ة', 'ه')
            .replace("ـ", "")
            .replace(Regex("[؟!,.]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
