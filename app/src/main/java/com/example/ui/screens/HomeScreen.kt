package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.OfflineBolt
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.core.model.AssistantPhase
import com.example.core.model.ChatMessage
import com.example.core.model.GeminiConnectionState
import com.example.core.model.MessageSender
import com.example.core.model.ProcessingSource
import com.example.ui.components.SananOrb
import com.example.ui.theme.AuroraViolet
import com.example.ui.theme.CrimsonLive
import com.example.ui.theme.DamascusAmber
import com.example.ui.theme.DeepCyanContainer
import com.example.ui.theme.DeepVioletContainer
import com.example.ui.theme.ElevatedGlass
import com.example.ui.theme.GlassCardSurface
import com.example.ui.theme.LuminousCyan
import com.example.ui.theme.MintEmerald
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.SubtleBorder

private val QUICK_PROMPTS = listOf(
    "شغلي الفلاش وارفع الصوت عالنص",
    "وطّي السطوع وخليه صامت",
    "احكيلي نكتة شامية حلوة",
    "شو مكتوب عالشاشة هلأ؟",
    "تذكر اشتري خبز وحط منبه 7ص",
    "دورلي بجوجل عن أفضل قهوة"
)

@Composable
fun HomeScreen(
    phase: AssistantPhase,
    rmsLevel: Float,
    partialTranscript: String,
    messages: List<ChatMessage>,
    micEnabled: Boolean,
    geminiState: GeminiConnectionState,
    continuousConversation: Boolean,
    onOrbClick: () -> Unit,
    onWakeWordTest: () -> Unit,
    onTestGemini: () -> Unit,
    onToggleContinuous: () -> Unit,
    onSendText: (String) -> Unit,
    onStopSpeaking: () -> Unit,
    modifier: Modifier = Modifier
) {
    var inputText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Futuristic Ambient Voice Orb Hero Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(228.dp)
                .background(
                    brush = Brush.verticalGradient(
                        listOf(GlassCardSurface, ObsidianVoid)
                    ),
                    shape = RoundedCornerShape(28.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            val previewPainter = if (LocalInspectionMode.current) {
                painterResource(R.drawable.img_sanan_ambient_banner_1798306813858)
            } else null

            Surface(
                shape = RoundedCornerShape(28.dp),
                color = Color.Transparent,
                border = BorderStroke(1.dp, SubtleBorder.copy(alpha = 0.8f)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    AsyncImage(
                        model = R.drawable.img_sanan_ambient_banner_1798306813858,
                        contentDescription = null,
                        placeholder = previewPainter,
                        error = previewPainter,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .alpha(0.32f)
                    )
                    // Dark gradient vignette for text contrast
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.radialGradient(
                                    listOf(
                                        ObsidianVoid.copy(alpha = 0.25f),
                                        ObsidianVoid.copy(alpha = 0.82f)
                                    )
                                )
                            )
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = 10.dp, horizontal = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        SananOrb(
                            phase = phase,
                            rmsLevel = rmsLevel,
                            onClick = onOrbClick,
                            size = 132.dp
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = if (partialTranscript.isNotBlank()) partialTranscript else phase.labelAr,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center,
                            maxLines = 1
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val (geminiLabel, geminiColor) = when (geminiState) {
                                GeminiConnectionState.Idle -> "فحص Gemini" to AuroraViolet
                                GeminiConnectionState.Checking -> "جاري الفحص..." to LuminousCyan
                                is GeminiConnectionState.Connected -> "Gemini متصل (${geminiState.latencyMs}ms)" to MintEmerald
                                is GeminiConnectionState.OfflineBlocked -> "وضع محلي" to DamascusAmber
                                is GeminiConnectionState.Error -> "إعادة فحص Gemini" to CrimsonLive
                            }
                            AssistChip(
                                onClick = onTestGemini,
                                label = { Text(geminiLabel, style = MaterialTheme.typography.labelSmall) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = ElevatedGlass.copy(alpha = 0.88f),
                                    labelColor = geminiColor,
                                    leadingIconContentColor = geminiColor
                                ),
                                border = BorderStroke(1.dp, geminiColor.copy(alpha = 0.55f)),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("test_gemini_chip")
                            )
                            AssistChip(
                                onClick = onToggleContinuous,
                                label = {
                                    Text(
                                        if (continuousConversation) "حوار متواصل: شغّال" else "حوار متواصل",
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        Icons.Rounded.RecordVoiceOver,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                },
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = if (continuousConversation) DeepCyanContainer else ElevatedGlass.copy(alpha = 0.85f),
                                    labelColor = if (continuousConversation) LuminousCyan else DamascusAmber,
                                    leadingIconContentColor = if (continuousConversation) LuminousCyan else DamascusAmber
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    (if (continuousConversation) LuminousCyan else DamascusAmber).copy(alpha = 0.5f)
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("continuous_conversation_chip")
                            )
                            if (phase == AssistantPhase.SPEAKING) {
                                AssistChip(
                                    onClick = onStopSpeaking,
                                    label = { Text("إيقاف الصوت", style = MaterialTheme.typography.labelSmall) },
                                    leadingIcon = {
                                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(15.dp))
                                    },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = ElevatedGlass,
                                        labelColor = CrimsonLive,
                                        leadingIconContentColor = CrimsonLive
                                    ),
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            } else {
                                AssistChip(
                                    onClick = onWakeWordTest,
                                    label = { Text("«يا سنان»", style = MaterialTheme.typography.labelSmall) },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = ElevatedGlass.copy(alpha = 0.8f),
                                        labelColor = MaterialTheme.colorScheme.onSurface
                                    ),
                                    border = BorderStroke(1.dp, SubtleBorder),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("wake_word_test_chip")
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Quick Syrian command chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            QUICK_PROMPTS.forEach { prompt ->
                AssistChip(
                    onClick = { onSendText(prompt) },
                    label = { Text(prompt, style = MaterialTheme.typography.labelMedium) },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = GlassCardSurface,
                        labelColor = MaterialTheme.colorScheme.onSurface
                    ),
                    border = BorderStroke(1.dp, SubtleBorder),
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        // Conversation Stream
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(messages, key = { it.id }) { message ->
                ChatBubble(message = message)
            }
        }

        // Bottom Arabic Text & Voice Input Bar
        Surface(
            color = GlassCardSurface,
            tonalElevation = 4.dp,
            border = BorderStroke(1.dp, SubtleBorder),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { inputText = it },
                    placeholder = {
                        Text(
                            "احكي أو اكتبي طلبك لسنان...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    singleLine = false,
                    maxLines = 3,
                    shape = RoundedCornerShape(20.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = LuminousCyan,
                        unfocusedBorderColor = SubtleBorder,
                        focusedContainerColor = ObsidianVoid.copy(alpha = 0.6f),
                        unfocusedContainerColor = ObsidianVoid.copy(alpha = 0.45f)
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(
                        onSend = {
                            if (inputText.isNotBlank()) {
                                onSendText(inputText)
                                inputText = ""
                            }
                        }
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("chat_input_field")
                )

                IconButton(
                    onClick = {
                        if (inputText.isNotBlank()) {
                            onSendText(inputText)
                            inputText = ""
                        } else {
                            onOrbClick()
                        }
                    },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = if (inputText.isNotBlank()) LuminousCyan else if (micEnabled) DeepVioletContainer else ElevatedGlass,
                        contentColor = if (inputText.isNotBlank()) ObsidianVoid else if (micEnabled) AuroraViolet else MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("send_or_mic_button")
                ) {
                    Icon(
                        imageVector = if (inputText.isNotBlank()) Icons.AutoMirrored.Rounded.Send else Icons.Rounded.Mic,
                        contentDescription = if (inputText.isNotBlank()) "إرسال" else "تحدث صوتياً"
                    )
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(message: ChatMessage) {
    val isUser = message.sender == MessageSender.USER
    val alignment = if (isUser) Alignment.CenterStart else Alignment.CenterEnd

    val bubbleColor = when {
        isUser -> DeepCyanContainer.copy(alpha = 0.85f)
        message.source == ProcessingSource.ERROR -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
        else -> GlassCardSurface
    }
    val borderColor = when {
        isUser -> LuminousCyan.copy(alpha = 0.45f)
        message.source == ProcessingSource.CLOUD_GEMINI -> AuroraViolet.copy(alpha = 0.45f)
        message.source == ProcessingSource.DEVICE_ACTION -> DamascusAmber.copy(alpha = 0.45f)
        message.source == ProcessingSource.ERROR -> CrimsonLive.copy(alpha = 0.5f)
        else -> SubtleBorder
    }

    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = alignment
    ) {
        Surface(
            color = bubbleColor,
            border = BorderStroke(1.dp, borderColor),
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (isUser) 6.dp else 20.dp,
                bottomEnd = if (isUser) 20.dp else 6.dp
            ),
            modifier = Modifier.widthIn(max = 310.dp)
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = message.text,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (!isUser) {
                    Spacer(Modifier.height(6.dp))
                    val (badgeIcon, badgeColor) = when (message.source) {
                        ProcessingSource.LOCAL_OFFLINE -> Icons.Rounded.OfflineBolt to MintEmerald
                        ProcessingSource.CLOUD_GEMINI -> Icons.Rounded.AutoAwesome to AuroraViolet
                        ProcessingSource.DEVICE_ACTION -> Icons.Rounded.TouchApp to DamascusAmber
                        ProcessingSource.ERROR -> Icons.Rounded.CloudDone to CrimsonLive
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = badgeIcon,
                            contentDescription = null,
                            tint = badgeColor,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = message.source.labelAr,
                            style = MaterialTheme.typography.labelSmall,
                            color = badgeColor
                        )
                    }
                }
            }
        }
    }
}
