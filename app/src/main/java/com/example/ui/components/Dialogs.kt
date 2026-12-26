package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.model.CapabilityStatus
import com.example.core.model.PendingActionType
import com.example.core.model.PendingConfirmation
import com.example.core.model.SANAN_CAPABILITIES_MATRIX
import com.example.ui.theme.DamascusAmber
import com.example.ui.theme.DeepAmberContainer
import com.example.ui.theme.DeepCyanContainer
import com.example.ui.theme.DeepEmeraldContainer
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.MintEmerald
import com.example.ui.theme.SubtleBorder

@Composable
fun ContactConfirmationDialog(
    pending: PendingConfirmation,
    onConfirm: (editedMessage: String) -> Unit,
    onCancel: () -> Unit
) {
    var messageDraft by remember(pending) { mutableStateOf(pending.messageBody) }

    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        icon = {
            Icon(
                imageVector = if (pending.type == PendingActionType.CALL) Icons.Rounded.Call else Icons.AutoMirrored.Rounded.Send,
                contentDescription = pending.type.labelAr,
                tint = DamascusAmber,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = "تأكيد ${pending.type.labelAr}",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, SubtleBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Person,
                            contentDescription = null,
                            tint = LuminousCyan
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = pending.contactName,
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = pending.phoneNumber,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (pending.type != PendingActionType.CALL) {
                    OutlinedTextField(
                        value = messageDraft,
                        onValueChange = { messageDraft = it },
                        label = { Text("نص الرسالة (يمكنك تعديله)") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("confirm_message_input"),
                        minLines = 2,
                        maxLines = 4
                    )
                }

                Text(
                    text = "لن يتم الإرسال أو الاتصال بصمت؛ سيُفتح التطبيق الرسمي لإتمام الخطوة بأمان.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(messageDraft) },
                colors = ButtonDefaults.buttonColors(containerColor = LuminousCyan),
                modifier = Modifier.testTag("confirm_contact_action_button")
            ) {
                Text("تأكيد ومتابعة")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.testTag("cancel_contact_action_button")
            ) {
                Text("إلغاء")
            }
        }
    )
}

@Composable
fun PlatformCapabilitiesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Shield,
                contentDescription = "قدرات وقيود أندرويد",
                tint = LuminousCyan,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = "ماذا يفعل SANAN AI وقيود النظام",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SANAN_CAPABILITIES_MATRIX.forEach { item ->
                    val (bg, tint, icon) = when (item.status) {
                        CapabilityStatus.NATIVE_FULL -> Triple(DeepEmeraldContainer, MintEmerald, Icons.Rounded.CheckCircle)
                        CapabilityStatus.PERMISSION_GATED -> Triple(DeepCyanContainer, LuminousCyan, Icons.Rounded.Lock)
                        CapabilityStatus.PLATFORM_LIMITED -> Triple(DeepAmberContainer, DamascusAmber, Icons.Rounded.Info)
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f))
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                                Text(item.titleAr, style = MaterialTheme.typography.titleSmall)
                            }
                            Spacer(Modifier.height(4.dp))
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = bg
                            ) {
                                Text(
                                    text = item.status.labelAr,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tint,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = item.descriptionAr,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("فهمت", color = LuminousCyan)
            }
        }
    )
}
