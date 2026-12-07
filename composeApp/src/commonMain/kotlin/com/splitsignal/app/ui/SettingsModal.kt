package com.splitsignal.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * Clean Linear-inspired Settings dialog strictly focused on functional storage
 * and P2P file transfer preferences, aligned with the app-wide monochrome/Linear obsidian aesthetic.
 */
@Composable
fun SettingsModal(
    defaultSaveDir: String,
    autoSaveFiles: Boolean,
    canPickDirectory: Boolean,
    onChangeSaveDir: () -> Unit,
    onToggleAutoSave: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val backdropInteraction = remember { MutableInteractionSource() }
    val cardInteraction = remember { MutableInteractionSource() }
    val modalScale = remember { Animatable(0.94f) }
    val modalAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            modalScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 450f),
            )
        }
        launch {
            modalAlpha.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 160),
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SplitSignalColors.BgCanvas.copy(alpha = 0.88f))
            .clickable(
                interactionSource = backdropInteraction,
                indication = null,
                onClick = onClose,
            )
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = modalScale.value
                    scaleY = modalScale.value
                    alpha = modalAlpha.value
                }
                .clip(RoundedCornerShape(14.dp))
                .background(SplitSignalColors.SurfaceCard)
                .background(SplitSignalColors.CardTopRimBrush)
                .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(14.dp))
                .clickable(
                    interactionSource = cardInteraction,
                    indication = null,
                    onClick = {},
                )
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(SplitSignalColors.SurfaceTile)
                            .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(9.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = SplitSignalColors.TextPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = "PREFERENCES",
                            style = MaterialTheme.typography.labelSmall.copy(
                                letterSpacing = 0.8.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = SplitSignalColors.TextSecondary,
                        )
                        Text(
                            text = "Settings",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = SplitSignalColors.TextPrimary,
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(SplitSignalColors.SurfaceTile)
                        .border(1.dp, SplitSignalColors.BorderSubtle, CircleShape)
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(role = Role.Button, onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close settings",
                        tint = SplitSignalColors.TextSecondary,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }

            // Section Header: STORAGE & DOWNLOADS
            Text(
                text = "STORAGE & DOWNLOADS",
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 0.6.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = SplitSignalColors.TextMuted,
            )

            // Inner Settings Card / Tiles
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SplitSignalColors.SurfaceTile)
                    .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(10.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Save Folder Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SplitSignalColors.SurfaceCard)
                                .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = "Save Folder",
                                tint = SplitSignalColors.TextSecondary,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Save Folder",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = SplitSignalColors.TextPrimary,
                            )
                            Text(
                                text = defaultSaveDir.ifBlank { "~/Downloads/SplitSignal" },
                                style = LinearTextStyles.TabularLabel.copy(
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Normal,
                                ),
                                color = SplitSignalColors.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    TactileTile(
                        onClick = onChangeSaveDir,
                        enabled = canPickDirectory,
                        backgroundColor = if (canPickDirectory) {
                            SplitSignalColors.SurfaceCard
                        } else {
                            SplitSignalColors.BgCanvas
                        },
                        restingBorderColor = SplitSignalColors.BorderSubtle,
                        cornerRadius = 8.dp,
                    ) {
                        Text(
                            text = "Change",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = if (canPickDirectory) {
                                SplitSignalColors.TextPrimary
                            } else {
                                SplitSignalColors.TextMuted
                            },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }

                HorizontalDivider(color = SplitSignalColors.BorderSubtle, thickness = 1.dp)

                // Auto-Save Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(SplitSignalColors.SurfaceCard)
                                .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Save,
                                contentDescription = "Auto-Save",
                                tint = SplitSignalColors.TextSecondary,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Auto-Save Received Files",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = SplitSignalColors.TextPrimary,
                            )
                            Text(
                                text = "Save incoming LAN files automatically",
                                style = MaterialTheme.typography.bodySmall,
                                color = SplitSignalColors.TextSecondary,
                            )
                        }
                    }

                    Switch(
                        checked = autoSaveFiles,
                        onCheckedChange = onToggleAutoSave,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = SplitSignalColors.BgCanvas,
                            checkedTrackColor = SplitSignalColors.TextPrimary,
                            uncheckedThumbColor = SplitSignalColors.TextMuted,
                            uncheckedTrackColor = SplitSignalColors.SurfaceCard,
                            uncheckedBorderColor = SplitSignalColors.BorderSubtle,
                        ),
                    )
                }
            }
        }
    }
}
