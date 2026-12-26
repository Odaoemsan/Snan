package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.model.PrivacyAuditEntry
import com.example.core.model.SystemStatus
import com.example.core.model.UserPreferences
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.DamascusAmber
import com.example.ui.theme.DeepCyanContainer
import com.example.ui.theme.DeepEmeraldContainer
import com.example.ui.theme.GlassCardSurface
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.MintEmerald
import com.example.ui.theme.SubtleBorder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun PrivacyScreen(
    prefs: UserPreferences,
    status: SystemStatus,
    auditLog: List<PrivacyAuditEntry>,
    onToggleOfflineOnly: (Boolean) -> Unit,
    onToggleMic: (Boolean) -> Unit,
    onToggleWakeWord: (Boolean) -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onToggleFgs: (Boolean) -> Unit,
    onToggleTts: (Boolean) -> Unit,
    onPitchChange: (Float) -> Unit,
    onRateChange: (Float) -> Unit,
    onTestVoice: () -> Unit,
    onRequestMicPermission: () -> Unit,
    onRequestNotifPermission: () -> Unit,
    onRequestContactsPermission: () -> Unit,
    onRequestIgnoreBatteryOpt: () -> Unit,
    onOpenWriteSettings: () -> Unit,
    onOpenDndSettings: () -> Unit,
    onOpenVoiceInputSettings: () -> Unit,
    onOpenNotifListenerSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onShowCapabilities: () -> Unit,
    onClearAllData: () -> Unit,
    modifier: Modifier = Modifier
) {
    val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Master Privacy Controls
        item {
            SectionHeader("ضوابط الخصوصية والميكروفون", Icons.Rounded.Security, MintEmerald)
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = GlassCardSurface,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    PrivacyToggleRow(
                        title = "الميكروفون الرئيسي",
                        subtitle = if (prefs.micEnabled) "مسموح للتطبيق باستخدام المايك عند الطلب" else "مغلق تماماً — لا يوجد أي تسجيل صوتي",
                        checked = prefs.micEnabled,
                        onCheckedChange = onToggleMic,
                        tag = "master_mic_switch"
                    )
                    PrivacyToggleRow(
                        title = "وضع عدم الاتصال الصارم (Offline-Only)",
                        subtitle = "يمنع إرسال أي سؤال إلى Gemini AI السحابي",
                        checked = prefs.offlineOnlyMode,
                        onCheckedChange = onToggleOfflineOnly,
                        tag = "offline_only_switch"
                    )
                    PrivacyToggleRow(
                        title = "الاستماع لكلمة النداء «يا سنان»",
                        subtitle = "يستمع بالخلفية ولا ينفّذ إلا ما يبدأ بـ «يا سنان»",
                        checked = prefs.wakeWordEnabled,
                        onCheckedChange = onToggleWakeWord,
                        tag = "wake_word_switch"
                    )
                    PrivacyToggleRow(
                        title = "خدمة الخلفية والشاشة المقفلة",
                        subtitle = if (status.foregroundServiceRunning) "نشطة مع WakeLock وإشعار عام على شاشة القفل" else "متوقفة حالياً",
                        checked = prefs.foregroundServiceEnabled || status.foregroundServiceRunning,
                        onCheckedChange = onToggleFgs,
                        tag = "fgs_switch"
                    )
                }
            }
        }

        // 2. Female Syrian Voice & TTS Tuning
        item {
            SectionHeader("الصوت العربي السوري (TTS)", Icons.Rounded.RecordVoiceOver, AuroraViolet)
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = GlassCardSurface,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrivacyToggleRow(
                        title = "الرد الصوتي التلقائي",
                        subtitle = status.activeVoiceLabel,
                        checked = prefs.ttsEnabled,
                        onCheckedChange = onToggleTts,
                        tag = "tts_enabled_switch"
                    )
                    Text(
                        text = "طبقة الصوت (أنثوي أكثر ← أعلى): ${String.format(Locale.US, "%.2f", prefs.ttsPitch)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = prefs.ttsPitch,
                        onValueChange = onPitchChange,
                        valueRange = 0.8f..1.35f
                    )
                    Text(
                        text = "سرعة النطق: ${String.format(Locale.US, "%.2f", prefs.ttsRate)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = prefs.ttsRate,
                        onValueChange = onRateChange,
                        valueRange = 0.8f..1.3f
                    )
                    FilledTonalButton(
                        onClick = onTestVoice,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("اختبار صوت سنان باللهجة السورية")
                    }
                }
            }
        }

        // 3. Full Permissions Setup Matrix
        item {
            SectionHeader("لوحة تفعيل الصلاحيات الكاملة (9)", Icons.Rounded.Settings, LuminousCyan)
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = GlassCardSurface,
                border = BorderStroke(1.dp, LuminousCyan.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PermissionRow("الميكروفون (RECORD_AUDIO)", status.micPermissionGranted, "منح الإذن", onRequestMicPermission)
                    PermissionRow("إشعارات القفل والخدمة (POST_NOTIFICATIONS)", status.notificationsPermissionGranted, "منح الإذن", onRequestNotifPermission)
                    PermissionRow("جهات الاتصال (READ_CONTACTS)", status.contactsPermissionGranted, "منح الإذن", onRequestContactsPermission)
                    PermissionRow("تجاهل تحسين البطارية (للخلفية والشاشة مقفلة)", status.batteryOptIgnored, "سماح", onRequestIgnoreBatteryOpt)
                    PermissionRow("تعديل إعدادات النظام (للتحكم بالسطوع)", status.writeSettingsGranted, "تفعيل", onOpenWriteSettings)
                    PermissionRow("سياسة عدم الإزعاج (للصامت الكامل)", status.dndPolicyGranted, "تفعيل", onOpenDndSettings)
                    PermissionRow("الظهور فوق التطبيقات (لفتحها من الخلفية)", status.overlayGranted, "تفعيل", onOpenOverlaySettings)
                    PermissionRow("قراءة الإشعارات (NotificationListener)", status.notificationListenerEnabled, "فتح الإعدادات", onOpenNotifListenerSettings)
                    PermissionRow("التحكم الكامل بالشاشة (AccessibilityService)", status.accessibilityEnabled, "فتح الإعدادات", onOpenAccessibilitySettings)
                    OutlinedButton(
                        onClick = onOpenVoiceInputSettings,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Text("إعدادات المساعد الصوتي الافتراضي في أندرويد")
                    }
                }
            }
        }

        // 4. Platform Limits & Transparency button
        item {
            FilledTonalButton(
                onClick = onShowCapabilities,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
            ) {
                Icon(Icons.Rounded.Info, contentDescription = null, tint = DamascusAmber)
                Spacer(Modifier.width(8.dp))
                Text("عرض قدرات التطبيق وقيود نظام أندرويد بصراحة")
            }
        }

        // 5. Local Privacy Audit Log
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                SectionHeader("سجل الخصوصية المحلي", Icons.Rounded.History, DamascusAmber)
                TextButton(
                    onClick = onClearAllData,
                    colors = ButtonDefaults.textButtonColors(contentColor = CrimsonLive)
                ) {
                    Icon(Icons.Rounded.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("مسح الكل")
                }
            }
        }

        if (auditLog.isEmpty()) {
            item {
                Text(
                    "لا توجد عمليات مسجلة بعد.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(auditLog.take(20), key = { it.id }) { entry ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = GlassCardSurface,
                    border = BorderStroke(1.dp, if (entry.isCloudCall) AuroraViolet.copy(alpha = 0.4f) else SubtleBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.category, style = MaterialTheme.typography.labelLarge)
                            Text(
                                entry.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = if (entry.isCloudCall) DeepCyanContainer else DeepEmeraldContainer
                            ) {
                                Text(
                                    text = if (entry.isCloudCall) "سحابي" else "محلي",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (entry.isCloudCall) LuminousCyan else MintEmerald,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = timeFormat.format(Date(entry.timestamp)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun PrivacyToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    tag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun PermissionRow(
    title: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (granted) MintEmerald else DamascusAmber,
                modifier = Modifier.size(18.dp)
            )
            Text(title, style = MaterialTheme.typography.bodySmall)
        }
        if (granted) {
            Text("ممنوح", style = MaterialTheme.typography.labelMedium, color = MintEmerald)
        } else {
            OutlinedButton(
                onClick = onAction,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(actionLabel, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
