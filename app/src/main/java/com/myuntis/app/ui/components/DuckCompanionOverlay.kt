package com.myuntis.app.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.myuntis.app.data.repository.DuckModelSource
import com.myuntis.app.data.repository.DuckModelStorage
import com.myuntis.app.domain.model.DuckAnimation
import com.myuntis.app.domain.model.DuckAppearanceState
import com.myuntis.app.domain.model.DuckFace
import com.myuntis.app.domain.model.DuckPreset

@Composable
fun DuckCompanionOverlay(
    modelStorage: DuckModelStorage,
    modelSource: DuckModelSource,
    appearance: DuckAppearanceState,
    selectedSkinOverride: DuckPreset?,
    selectedFaceOverride: DuckFace?,
    selectedPreviewAnimation: DuckAnimation?,
    oneShotAnimation: DuckAnimation?,
    oneShotNonce: Int,
    bubbleOpen: Boolean,
    replyText: String?,
    bottomClearance: Dp,
    onTapDuck: () -> Unit,
    onOneShotFinished: () -> Unit,
    onCloseBubble: () -> Unit,
    onSubmitCommand: (String) -> Unit,
    onSelectSkin: (DuckPreset?) -> Unit,
    onSelectFace: (DuckFace?) -> Unit,
    onSelectAnimation: (DuckAnimation?) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    var commandInput by remember { mutableStateOf("") }
    var testerExpanded by remember { mutableStateOf(false) }

    val animatedBottomClearance by animateDpAsState(
        targetValue = bottomClearance,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "duck_bottom_clearance"
    )

    BackHandler(enabled = bubbleOpen) {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        onCloseBubble()
    }

    val activeAnimOverride = oneShotAnimation ?: selectedPreviewAnimation

    Box(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            .padding(end = 2.dp, bottom = animatedBottomClearance),
        contentAlignment = Alignment.BottomEnd
    ) {
        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AnimatedVisibility(
                visible = bubbleOpen,
                enter = fadeIn() + scaleIn(initialScale = 0.9f),
                exit = fadeOut() + scaleOut(targetScale = 0.9f)
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 6.dp,
                    shadowElevation = 6.dp,
                    border = BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier
                        .padding(end = 6.dp)
                        .widthIn(min = 260.dp, max = 330.dp)
                        .testTag("duck_speech_bubble")
                        .clickable(enabled = false) {}
                ) {
                    Column(
                        modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Plüsch-Ente",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = appearance.statusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { testerExpanded = !testerExpanded },
                                modifier = Modifier.testTag("duck_bubble_tester_toggle")
                            ) {
                                Icon(
                                    imageVector = if (testerExpanded) {
                                        Icons.Outlined.ExpandLess
                                    } else {
                                        Icons.Outlined.Palette
                                    },
                                    contentDescription = "Skins und Gesichter testen",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    focusManager.clearFocus(force = true)
                                    keyboardController?.hide()
                                    onCloseBubble()
                                },
                                modifier = Modifier.testTag("duck_bubble_close")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Close,
                                    contentDescription = "Sprechblase schließen",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        AnimatedVisibility(visible = testerExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Skin",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    item {
                                        FilterChip(
                                            selected = selectedSkinOverride == null,
                                            onClick = { onSelectSkin(null) },
                                            label = { Text("Automatisch") }
                                        )
                                    }
                                    items(DuckPreset.entries) { preset ->
                                        FilterChip(
                                            selected = selectedSkinOverride == preset,
                                            onClick = { onSelectSkin(preset) },
                                            label = { Text(preset.displayLabel) }
                                        )
                                    }
                                }

                                Text(
                                    text = "Gesicht",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    item {
                                        FilterChip(
                                            selected = selectedFaceOverride == null,
                                            onClick = { onSelectFace(null) },
                                            label = { Text("Automatisch") }
                                        )
                                    }
                                    items(DuckFace.entries) { face ->
                                        FilterChip(
                                            selected = selectedFaceOverride == face,
                                            onClick = { onSelectFace(face) },
                                            label = { Text(face.displayLabel) }
                                        )
                                    }
                                }

                                Text(
                                    text = "Animation",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    item {
                                        FilterChip(
                                            selected = selectedPreviewAnimation == null && oneShotAnimation == null,
                                            onClick = { onSelectAnimation(null) },
                                            label = { Text("Auto") }
                                        )
                                    }
                                    items(DuckAnimation.entries) { anim ->
                                        FilterChip(
                                            selected = selectedPreviewAnimation == anim || oneShotAnimation == anim,
                                            onClick = { onSelectAnimation(anim) },
                                            label = { Text(anim.displayLabel) }
                                        )
                                    }
                                }
                            }
                        }

                        if (!replyText.isNullOrBlank()) {
                            Text(
                                text = replyText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(end = 6.dp)
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            OutlinedTextField(
                                value = commandInput,
                                onValueChange = { commandInput = it },
                                placeholder = {
                                    Text(
                                        "z. B. Abwesenheiten",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                                keyboardActions = KeyboardActions(
                                    onSend = {
                                        val msg = commandInput.trim()
                                        if (msg.isNotEmpty()) {
                                            commandInput = ""
                                            focusManager.clearFocus(force = true)
                                            keyboardController?.hide()
                                            onSubmitCommand(msg)
                                        }
                                    }
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("duck_command_input")
                            )
                            IconButton(
                                onClick = {
                                    val msg = commandInput.trim()
                                    if (msg.isNotEmpty()) {
                                        commandInput = ""
                                        focusManager.clearFocus(force = true)
                                        keyboardController?.hide()
                                        onSubmitCommand(msg)
                                    }
                                },
                                modifier = Modifier.testTag("duck_command_send")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.Send,
                                    contentDescription = "Befehl senden"
                                )
                            }
                        }
                    }
                }
            }

            Duck3DViewport(
                modelStorage = modelStorage,
                modelSource = modelSource,
                appearance = appearance,
                oneShotAnimation = activeAnimOverride,
                oneShotNonce = oneShotNonce,
                onOneShotFinished = onOneShotFinished,
                onTapDuck = onTapDuck,
                modifier = Modifier.size(94.dp)
            )
        }
    }
}
