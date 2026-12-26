package com.example.ui.screens

import android.media.AudioManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeMute
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FlashlightOff
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.ScreenSearchDesktop
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.model.ContactMatch
import com.example.core.model.LaunchableApp
import com.example.core.model.NoteItem
import com.example.core.model.NotificationSummary
import com.example.core.model.PendingActionType
import com.example.core.model.SystemStatus
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.DamascusAmber
import com.example.ui.theme.DeepAmberContainer
import com.example.ui.theme.DeepCyanContainer
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.GlassCardSurface
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.MintEmerald
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SubtleBorder

@Composable
fun ControlsScreen(
    status: SystemStatus,
    apps: List<LaunchableApp>,
    notifications: List<NotificationSummary>,
    contacts: List<ContactMatch>,
    notes: List<NoteItem>,
    lastForegroundPackage: String,
    onToggleFlashlight: () -> Unit,
    onAdjustVolume: (Int) -> Unit,
    onSetBrightness: (Int) -> Unit,
    onSetRingerMode: (Int) -> Unit,
    onOpenWifiPanel: () -> Unit,
    onOpenBluetooth: () -> Unit,
    onSetQuickAlarm: (Int, Int) -> Unit,
    onLaunchApp: (LaunchableApp) -> Unit,
    onRequestContactsPermission: () -> Unit,
    onSearchContacts: (String) -> Unit,
    onRequestContactAction: (ContactMatch, PendingActionType) -> Unit,
    onReadNotifications: () -> Unit,
    onClearNotifications: () -> Unit,
    onOpenNotifListenerSettings: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onReadScreen: () -> Unit,
    onAccessibilityBack: () -> Unit,
    onAccessibilityHome: () -> Unit,
    onLockScreen: () -> Unit,
    onTakeScreenshot: () -> Unit,
    onAddNote: (String) -> Unit,
    onToggleNote: (NoteItem) -> Unit,
    onDeleteNote: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    var contactQuery by remember { mutableStateOf("") }
    var newNoteText by remember { mutableStateOf("") }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. System Quick Controls
        item {
            SectionHeader("التحكم السريع بالجهاز", Icons.Rounded.FlashlightOn, LuminousCyan)
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickControlTile(
                    title = if (status.flashlightOn) "إطفاء الفلاش" else "تشغيل الفلاش",
                    subtitle = if (status.hasFlashlight) (if (status.flashlightOn) "مضاء الآن" else "متاح محلياً") else "غير متاح",
                    icon = if (status.flashlightOn) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff,
                    accent = if (status.flashlightOn) DamascusAmber else LuminousCyan,
                    onClick = onToggleFlashlight,
                    modifier = Modifier.weight(1f).testTag("toggle_flashlight_button")
                )
                QuickControlTile(
                    title = "البطارية",
                    subtitle = "${status.batteryPercent}%${if (status.isCharging) " • يشحن" else ""}",
                    icon = Icons.Rounded.BatteryChargingFull,
                    accent = MintEmerald,
                    onClick = {},
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = GlassCardSurface,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "صوت الوسائط (${status.volumePercent}%)",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Row {
                        IconButton(onClick = { onAdjustVolume(AudioManager.ADJUST_LOWER) }) {
                            Icon(Icons.AutoMirrored.Rounded.VolumeDown, contentDescription = "خفض الصوت", tint = LuminousCyan)
                        }
                        IconButton(onClick = { onAdjustVolume(AudioManager.ADJUST_MUTE) }) {
                            Icon(Icons.AutoMirrored.Rounded.VolumeMute, contentDescription = "كتم الصوت", tint = DamascusAmber)
                        }
                        IconButton(onClick = { onAdjustVolume(AudioManager.ADJUST_RAISE) }) {
                            Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "رفع الصوت", tint = LuminousCyan)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = GlassCardSurface,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "سطوع الشاشة (${status.brightnessPercent}%) • يتطلب إذن تعديل الإعدادات",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = status.brightnessPercent.toFloat().coerceIn(5f, 100f),
                        onValueChange = { onSetBrightness(it.toInt()) },
                        valueRange = 5f..100f
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onSetRingerMode(AudioManager.RINGER_MODE_NORMAL) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("رنين", style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(
                            onClick = { onSetRingerMode(AudioManager.RINGER_MODE_VIBRATE) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("هزاز", style = MaterialTheme.typography.labelSmall) }
                        OutlinedButton(
                            onClick = { onSetRingerMode(AudioManager.RINGER_MODE_SILENT) },
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        ) { Text("صامت", style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenWifiPanel,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("الواي فاي", style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = onOpenBluetooth,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("البلوتوث", style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = { onSetQuickAlarm(7, 0) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Alarm, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("منبه 7ص", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // 2. Installed Apps Launcher
        item {
            SectionHeader("تشغيل التطبيقات المثبتة", Icons.Rounded.Apps, AuroraViolet)
            Spacer(Modifier.height(10.dp))
            if (apps.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = GlassCardSurface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "لم يُعثر على تطبيقات خارجية إضافية على هذا الجهاز.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    apps.take(12).forEach { app ->
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = GlassCardSurface,
                            border = BorderStroke(1.dp, SubtleBorder),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clickable { onLaunchApp(app) }
                        ) {
                            Text(
                                text = app.label,
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            )
                        }
                    }
                }
            }
        }

        // 3. Notifications Reader
        item {
            SectionHeader("قراءة الإشعارات", Icons.Rounded.NotificationsActive, DamascusAmber)
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = GlassCardSurface,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!status.notificationListenerEnabled) {
                        Text(
                            text = "لأسباب الخصوصية، يجب منح إذن الوصول للإشعارات يدوياً من إعدادات النظام.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onOpenNotifListenerSettings,
                            colors = ButtonDefaults.buttonColors(containerColor = DamascusAmber),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("تفعيل قراءة الإشعارات", color = ObsidianVoid)
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "الإشعارات النشطة بالذاكرة: ${notifications.size}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MintEmerald
                            )
                            Row {
                                TextButton(onClick = onReadNotifications) {
                                    Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("اقرئيها")
                                }
                                TextButton(onClick = onClearNotifications) {
                                    Text("مسح", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        if (notifications.isEmpty()) {
                            Text(
                                "لا توجد إشعارات جديدة حالياً.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            notifications.take(4).forEach { notif ->
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = ElevatedGlass,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        Text(
                                            text = "${notif.appName} • ${notif.title}",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = LuminousCyan
                                        )
                                        if (notif.text.isNotBlank()) {
                                            Text(
                                                text = notif.text,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 4. Contacts Lookup & Confirmed Messaging/Calls
        item {
            SectionHeader("جهات الاتصال والرسائل المؤكدة", Icons.Rounded.PersonSearch, LuminousCyan)
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = GlassCardSurface,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!status.contactsPermissionGranted) {
                        Text(
                            text = "يتطلب البحث إذن جهات الاتصال. كل مكالمة أو رسالة تمر عبر شاشة تأكيد قبل الإرسال.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onRequestContactsPermission,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("منح إذن جهات الاتصال")
                        }
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = contactQuery,
                                onValueChange = {
                                    contactQuery = it
                                    onSearchContacts(it)
                                },
                                placeholder = { Text("ابحثي باسم جهة الاتصال...") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        contacts.forEach { contact ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = ElevatedGlass,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(contact.displayName, style = MaterialTheme.typography.titleSmall)
                                        Text(
                                            contact.phoneNumber,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Row {
                                        IconButton(onClick = { onRequestContactAction(contact, PendingActionType.CALL) }) {
                                            Icon(Icons.Rounded.Call, contentDescription = "اتصال مؤكد", tint = MintEmerald)
                                        }
                                        IconButton(onClick = { onRequestContactAction(contact, PendingActionType.SMS) }) {
                                            Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "رسالة نصية مؤكدة", tint = LuminousCyan)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Accessibility On-Demand Screen Interaction
        item {
            SectionHeader("إمكانية الوصول (بأمر المستخدم)", Icons.Rounded.AccessibilityNew, AuroraViolet)
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = GlassCardSurface,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (!status.accessibilityEnabled) {
                        Text(
                            text = "لتنفيذ قراءة الشاشة أو أزرار التنقل الصوتية، يمكنك تفعيل «سنان للتحكم الذكي بالشاشة» يدوياً.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = onOpenAccessibilitySettings,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("فتح إعدادات إمكانية الوصول")
                        }
                    } else {
                        Text(
                            text = "الخدمة مفعّلة • آخر تطبيق: ${lastForegroundPackage.ifBlank { "النظام" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MintEmerald
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = onReadScreen, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                Icon(Icons.Rounded.ScreenSearchDesktop, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("اقرأ الشاشة", style = MaterialTheme.typography.labelSmall)
                            }
                            FilledTonalButton(onClick = onAccessibilityBack, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("رجوع", style = MaterialTheme.typography.labelSmall)
                            }
                            FilledTonalButton(onClick = onAccessibilityHome, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                Icon(Icons.Rounded.Home, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("الرئيسية", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onTakeScreenshot, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                Text("لقطة شاشة", style = MaterialTheme.typography.labelSmall)
                            }
                            OutlinedButton(onClick = onLockScreen, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                Text("قفل الشاشة", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }

        // 6. Offline Local Notes (Room DB)
        item {
            SectionHeader("الملاحظات المحلية (Room • بدون إنترنت)", Icons.Rounded.Add, MintEmerald)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = newNoteText,
                    onValueChange = { newNoteText = it },
                    placeholder = { Text("أضيفي ملاحظة أو تذكير محلي...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        if (newNoteText.isNotBlank()) {
                            onAddNote(newNoteText)
                            newNoteText = ""
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("حفظ")
                }
            }
        }

        items(notes, key = { it.id }) { note ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = GlassCardSurface,
                border = BorderStroke(1.dp, SubtleBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = note.isDone,
                        onCheckedChange = { onToggleNote(note) }
                    )
                    Text(
                        text = note.content,
                        style = MaterialTheme.typography.bodyMedium,
                        textDecoration = if (note.isDone) TextDecoration.LineThrough else TextDecoration.None,
                        color = if (note.isDone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onDeleteNote(note.id) }) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = "حذف الملاحظة",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
internal fun SectionHeader(title: String, icon: ImageVector, tint: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Text(text = title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
    }
}

@Composable
private fun QuickControlTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = GlassCardSurface,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.45f)),
        modifier = modifier
            .heightIn(min = 84.dp)
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(imageVector = icon, contentDescription = title, tint = accent, modifier = Modifier.size(24.dp))
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
