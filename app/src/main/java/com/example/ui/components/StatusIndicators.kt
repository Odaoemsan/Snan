package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.core.model.AssistantPhase
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.DamascusAmber
import com.example.ui.theme.DeepCrimsonContainer
import com.example.ui.theme.DeepEmeraldContainer
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.MintEmerald
import com.example.ui.theme.SubtleBorder

/**
 * Persistent header status bar displaying live microphone indicator, offline/cloud mode,
 * and quick access to the honest platform capabilities sheet.
 */
@Composable
fun SananTopStatusBar(
    phase: AssistantPhase,
    micEnabled: Boolean,
    offlineOnlyMode: Boolean,
    isOnline: Boolean,
    onMicPillClick: () -> Unit,
    onInfoClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dotColor by animateColorAsState(
        targetValue = when {
            !micEnabled -> MaterialTheme.colorScheme.outline
            phase == AssistantPhase.LISTENING -> CrimsonLive
            phase == AssistantPhase.WAKE_STANDBY -> DamascusAmber
            phase == AssistantPhase.SPEAKING -> MintEmerald
            else -> LuminousCyan
        },
        label = "mic_dot"
    )

    val pillText = when {
        !micEnabled -> "المايك مطفأ"
        phase == AssistantPhase.LISTENING -> "ميكروفون نشط"
        phase == AssistantPhase.WAKE_STANDBY -> "بانتظار يا سنان"
        else -> "المايك جاهز"
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Brand Wordmark
        ColumnBrandTitle()

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Mode badge (Offline-first / Cloud)
            Surface(
                shape = RoundedCornerShape(50),
                color = if (offlineOnlyMode || !isOnline) DeepEmeraldContainer else MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(
                    1.dp,
                    if (offlineOnlyMode || !isOnline) MintEmerald.copy(alpha = 0.5f) else SubtleBorder
                ),
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .clickable(onClick = onInfoClick)
                    .testTag("mode_status_badge")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (offlineOnlyMode || !isOnline) Icons.Rounded.CloudOff else Icons.Rounded.CloudDone,
                        contentDescription = "حالة الاتصال",
                        tint = if (offlineOnlyMode || !isOnline) MintEmerald else LuminousCyan,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = if (offlineOnlyMode) "محلي فقط" else if (isOnline) "هجين" else "أوفلاين",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (offlineOnlyMode || !isOnline) MintEmerald else MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Live Microphone Indicator Pill (minimum 48.dp touch target)
            Surface(
                shape = RoundedCornerShape(50),
                color = if (phase == AssistantPhase.LISTENING) DeepCrimsonContainer else MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, dotColor.copy(alpha = 0.65f)),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onMicPillClick)
                    .testTag("live_mic_indicator")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = if (micEnabled) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                        contentDescription = pillText,
                        tint = dotColor,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = pillText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnBrandTitle() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = Icons.Rounded.VerifiedUser,
            contentDescription = "SANAN AI",
            tint = LuminousCyan,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "SANAN AI",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
    }
}
