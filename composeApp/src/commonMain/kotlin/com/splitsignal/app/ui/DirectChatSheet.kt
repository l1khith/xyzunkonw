package com.splitsignal.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.splitsignal.app.platform.formatChatDaySeparator
import com.splitsignal.app.platform.formatLocalTime
import com.splitsignal.core.domain.ChatMessageRecord
import com.splitsignal.core.domain.ChatSessionUiState
import com.splitsignal.core.domain.FileTransferItem
import com.splitsignal.core.domain.SyncPacket
import com.splitsignal.core.domain.TransferStatus
import com.splitsignal.core.domain.TransportConnectionState
import com.splitsignal.core.domain.formatByteSize
import kotlinx.coroutines.launch

private const val MESSAGE_GROUP_WINDOW_MS = 120_000L

private sealed interface ChatTimelineEntry {
    val key: String
    val timestampMs: Long
    val topSpacingDp: Int

    data class DateHeader(
        override val key: String,
        override val timestampMs: Long,
        val label: String,
    ) : ChatTimelineEntry {
        override val topSpacingDp: Int = 12
    }

    data class Message(
        val record: ChatMessageRecord,
        val isFirstInGroup: Boolean,
        val isLastInGroup: Boolean,
        override val topSpacingDp: Int,
    ) : ChatTimelineEntry {
        override val key: String = "msg_${record.messageId}"
        override val timestampMs: Long = record.timestampMs
    }

    data class Transfer(
        val item: FileTransferItem,
        override val topSpacingDp: Int = 10,
    ) : ChatTimelineEntry {
        override val key: String = "xfer_${item.transferId}"
        override val timestampMs: Long = item.timestampMs
    }
}

/**
 * Ruthlessly simplified Linear-minimalist chat sheet.
 * Features: text bubbles + file transfer cards. No voice, no stickers, no grids.
 */
@Composable
fun DirectChatSheet(
    sessionState: ChatSessionUiState,
    onSendMessage: (String) -> Unit,
    onTypingChanged: (Boolean) -> Unit,
    onAttachFile: () -> Unit,
    onSendGameInvite: () -> Unit = {},
    onAcceptFriendRequest: (fromUserId: String, fromName: String) -> Unit,
    onDeclineFriendRequest: (fromUserId: String) -> Unit,
    onAcceptTransfer: (transferId: String) -> Unit,
    onDeclineTransfer: (transferId: String) -> Unit,
    onCancelTransfer: (transferId: String) -> Unit,
    onOpenFile: (filePath: String, mimeType: String) -> Unit = { _, _ -> },
    onShareFile: (filePath: String, mimeType: String) -> Unit,
    loadImagePreview: (suspend (filePath: String) -> ImageBitmap?)? = null,
    onDismissError: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var draftMessage by remember { mutableStateOf("") }
    var lightboxImage by remember { mutableStateOf<Pair<FileTransferItem, ImageBitmap>?>(null) }
    val imageCache = remember { mutableMapOf<String, ImageBitmap>() }
    val cachedImageLoader: (suspend (String) -> ImageBitmap?)? = remember(loadImagePreview) {
        if (loadImagePreview == null) {
            null
        } else {
            { path ->
                imageCache[path] ?: loadImagePreview(path)?.also { bmp ->
                    if (imageCache.size >= 24) {
                        imageCache.keys.firstOrNull()?.let { imageCache.remove(it) }
                    }
                    imageCache[path] = bmp
                }
            }
        }
    }
    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val peer = sessionState.activePeer
    val offlineFriend = sessionState.activeOfflineFriend
    val isOfflineHistory = offlineFriend != null && peer == null
    val peerName = peer?.displayName ?: offlineFriend?.displayName ?: "Direct Chat"
    val peerUserId = peer?.userId ?: offlineFriend?.userId ?: "KMP-0000"
    val canInteract = peer != null
    val timeline = remember(sessionState.messages, sessionState.transfers, peerUserId) {
        buildChatTimeline(
            messages = sessionState.messages,
            transfers = sessionState.transfers.filter { it.peerUserId == peerUserId || it.peerUserId == "unknown" },
        )
    }
    val density = LocalDensity.current
    val imeBottomPx = WindowInsets.ime.getBottom(density)
    val isImeVisible = imeBottomPx > 0
    val isAtBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            if (total == 0) true
            else {
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                lastVisible >= total - 2
            }
        }
    }
    var hasSnappedInitial by remember(peerUserId) { mutableStateOf(false) }
    val showTypingBubble = !isOfflineHistory && sessionState.peerIsTyping

    LaunchedEffect(peerUserId, timeline.size) {
        if (timeline.isNotEmpty() && !hasSnappedInitial) {
            listState.scrollToItem(timeline.lastIndex)
            hasSnappedInitial = true
        }
    }

    LaunchedEffect(timeline.size, isImeVisible, showTypingBubble) {
        if (timeline.isNotEmpty() && hasSnappedInitial) {
            val lastItem = timeline.lastOrNull()
            val isOutgoingLast = when (lastItem) {
                is ChatTimelineEntry.Message -> lastItem.record.isFromSelf
                is ChatTimelineEntry.Transfer -> lastItem.item.isOutgoing
                else -> false
            }
            if (isAtBottom || isImeVisible || isOutgoingLast) {
                val targetIdx = if (showTypingBubble) timeline.size else timeline.lastIndex
                listState.animateScrollToItem(targetIdx.coerceAtLeast(0))
            }
        }
    }

    val sendDraft = {
        val trimmed = draftMessage.trim()
        if (trimmed.isNotEmpty() && peer != null) {
            onSendMessage(trimmed)
            draftMessage = ""
            onTypingChanged(false)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SplitSignalColors.BgCanvas)
                .navigationBarsPadding(),
        ) {
        // ── Top Bar ──────────────────────────────────────────────────────────
        ChatTopBar(
            peerName = peerName,
            peerUserId = peerUserId,
            isOfflineHistory = isOfflineHistory,
            connectionState = sessionState.connectionState,
            peerIsTyping = sessionState.peerIsTyping,
            canDuel = canInteract,
            onBack = onClose,
            onSendGameInvite = onSendGameInvite,
        )
        HorizontalDivider(thickness = 1.dp, color = SplitSignalColors.BorderSubtle)

        // ── Inline friend-request banners ─────────────────────────────────────
        sessionState.incomingFriendRequests.forEach { request ->
            FriendRequestBanner(
                request = request,
                onAccept = { onAcceptFriendRequest(request.fromUserId, request.fromName) },
                onDecline = { onDeclineFriendRequest(request.fromUserId) },
            )
        }

        // ── Validation error banner ───────────────────────────────────────────
        val validationError = sessionState.validationError
        if (validationError != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SplitSignalColors.AccentCrimson.copy(alpha = 0.14f))
                    .border(1.dp, SplitSignalColors.AccentCrimson.copy(alpha = 0.45f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = validationError,
                    style = MaterialTheme.typography.bodySmall,
                    color = SplitSignalColors.AccentCrimson,
                    modifier = Modifier.weight(1f),
                )
                MatiksChipButton(label = "Dismiss", accentColor = SplitSignalColors.AccentCrimson, onClick = onDismissError)
            }
        }

        // ── Message list ──────────────────────────────────────────────────────
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                if (timeline.isEmpty() && !showTypingBubble) {
                    item(key = "empty_thread") {
                        ChatEmptyState(
                            peerName = peerName,
                            isOfflineHistory = isOfflineHistory,
                            canInteract = canInteract,
                            onSendGameInvite = onSendGameInvite,
                            onAttachFile = onAttachFile,
                        )
                    }
                }
                items(timeline, key = { it.key }) { entry ->
                    Box(modifier = Modifier.padding(top = entry.topSpacingDp.dp)) {
                        when (entry) {
                            is ChatTimelineEntry.DateHeader -> DateSeparatorRow(entry.label)
                            is ChatTimelineEntry.Message -> {
                                val message = entry.record
                                if (message.isSystemEvent) {
                                    SystemEventPill(message)
                                } else {
                                    ChatBubble(
                                        message = message,
                                        isFirstInGroup = entry.isFirstInGroup,
                                        isLastInGroup = entry.isLastInGroup,
                                    )
                                }
                            }
                            is ChatTimelineEntry.Transfer -> {
                                val transfer = entry.item
                                FileTransferCard(
                                    transfer = transfer,
                                    cachedBitmap = transfer.savedPath?.let { imageCache[it] },
                                    loadImagePreview = cachedImageLoader,
                                    onAccept = { onAcceptTransfer(transfer.transferId) },
                                    onDecline = { onDeclineTransfer(transfer.transferId) },
                                    onCancel = { onCancelTransfer(transfer.transferId) },
                                    onOpenFile = onOpenFile,
                                    onShareFile = onShareFile,
                                    onPreviewImage = { item, bitmap -> lightboxImage = item to bitmap },
                                )
                            }
                        }
                    }
                }
                if (showTypingBubble) {
                    item(key = "typing_indicator") {
                        Box(modifier = Modifier.padding(top = 10.dp)) {
                            TypingIndicatorBubble()
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = !isAtBottom && timeline.isNotEmpty(),
                enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.9f),
                exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.9f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 12.dp),
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(SplitSignalColors.SurfaceTile)
                        .border(1.dp, SplitSignalColors.BorderFocus, RoundedCornerShape(999.dp))
                        .pointerHoverIcon(PointerIcon.Hand)
                        .clickable(role = Role.Button) {
                            coroutineScope.launch {
                                val target = if (showTypingBubble) timeline.size else timeline.lastIndex
                                if (target >= 0) listState.animateScrollToItem(target)
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = "Jump to latest",
                        tint = SplitSignalColors.TextPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "Latest",
                        style = MaterialTheme.typography.labelSmall,
                        color = SplitSignalColors.TextPrimary,
                    )
                }
            }
        }

        // ── Input bar ─────────────────────────────────────────────────────────
        HorizontalDivider(thickness = 1.dp, color = SplitSignalColors.BorderSubtle)
        SimpleInputBar(
            draft = draftMessage,
            enabled = canInteract,
            onDraftChange = { v ->
                draftMessage = v
                onTypingChanged(v.isNotBlank())
            },
            onAttachFile = onAttachFile,
            onSend = sendDraft,
        )
        }

        val activeLightbox = lightboxImage
        if (activeLightbox != null) {
            val (item, bitmap) = activeLightbox
            val targetPath = item.savedPath?.takeIf { it.isNotBlank() } ?: item.fileName
            ImageLightboxOverlay(
                fileName = item.fileName,
                bitmap = bitmap,
                onOpenExternal = { onOpenFile(targetPath, item.mimeType) },
                onShare = { onShareFile(targetPath, item.mimeType) },
                onDismiss = { lightboxImage = null },
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Top bar
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ChatTopBar(
    peerName: String,
    peerUserId: String,
    isOfflineHistory: Boolean,
    connectionState: TransportConnectionState,
    peerIsTyping: Boolean,
    canDuel: Boolean,
    onBack: () -> Unit,
    onSendGameInvite: () -> Unit,
) {
    val isOnline = !isOfflineHistory && connectionState == TransportConnectionState.CONNECTED
    val statusColor = if (isOnline) Color(0xFFF7F8F8) else SplitSignalColors.TextMuted
    val statusText = if (isOnline) "● Online" else "● Offline"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SplitSignalColors.BgCanvas)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TactileTile(
                onClick = onBack,
                backgroundColor = SplitSignalColors.SurfaceCard,
                restingBorderColor = SplitSignalColors.BorderSubtle,
                cornerRadius = 10.dp,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = SplitSignalColors.TextPrimary,
                    modifier = Modifier.size(18.dp),
                )
            }

            Text(
                text = "$peerName · $peerUserId",
                style = MaterialTheme.typography.titleMedium,
                color = SplitSignalColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Text(
            text = statusText,
            style = LinearTextStyles.TabularLabel.copy(fontSize = 12.sp, color = statusColor),
            modifier = Modifier.padding(end = 4.dp),
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Empty state
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun ChatEmptyState(
    peerName: String,
    isOfflineHistory: Boolean,
    canInteract: Boolean,
    onSendGameInvite: () -> Unit,
    onAttachFile: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        NodeLinkIllustration(isOffline = isOfflineHistory, modifier = Modifier.size(width = 168.dp, height = 92.dp))

        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = if (isOfflineHistory) "No saved messages with $peerName" else "Direct LAN Link Ready",
                style = MaterialTheme.typography.titleMedium,
                color = SplitSignalColors.TextPrimary,
                textAlign = TextAlign.Center,
            )
            Text(
                text = if (isOfflineHistory)
                    "Messages exchanged with $peerName on local Wi-Fi will appear here."
                else
                    "End-to-end local Wi-Fi session. Zero cloud servers.",
                style = MaterialTheme.typography.bodySmall,
                color = SplitSignalColors.TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 300.dp),
            )
        }

        if (!isOfflineHistory && canInteract) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                ActionPill(icon = Icons.Rounded.SportsEsports, label = "Send Game Invite", accent = SplitSignalColors.AccentIndigo, onClick = onSendGameInvite)
                ActionPill(icon = Icons.Rounded.AttachFile, label = "Share a File", accent = SplitSignalColors.AccentEmerald, onClick = onAttachFile)
            }
        }
    }
}

@Composable
private fun NodeLinkIllustration(isOffline: Boolean, modifier: Modifier = Modifier) {
    val primary = if (isOffline) SplitSignalColors.TextMuted else SplitSignalColors.AccentIndigo
    val peer = if (isOffline) SplitSignalColors.TextMuted else SplitSignalColors.AccentEmerald
    val link = if (isOffline) SplitSignalColors.BorderSubtle else SplitSignalColors.AccentIndigo.copy(alpha = 0.55f)
    Canvas(modifier = modifier) {
        val l = Offset(size.width * 0.22f, size.height * 0.54f)
        val t = Offset(size.width * 0.50f, size.height * 0.24f)
        val r = Offset(size.width * 0.78f, size.height * 0.54f)
        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
        drawLine(link, l, r, 1.6.dp.toPx(), StrokeCap.Round, pathEffect = dash)
        drawLine(SplitSignalColors.BorderFocus, l, t, 1.2.dp.toPx(), StrokeCap.Round)
        drawLine(SplitSignalColors.BorderFocus, t, r, 1.2.dp.toPx(), StrokeCap.Round)
        drawCircle(primary.copy(alpha = 0.14f), 20.dp.toPx(), l)
        drawCircle(primary.copy(alpha = 0.35f), 20.dp.toPx(), l, style = Stroke(1.dp.toPx()))
        drawCircle(peer.copy(alpha = 0.14f), 20.dp.toPx(), r)
        drawCircle(peer.copy(alpha = 0.35f), 20.dp.toPx(), r, style = Stroke(1.dp.toPx()))
        drawCircle(SplitSignalColors.SurfaceCard, 10.dp.toPx(), t)
        drawCircle(SplitSignalColors.BorderFocus, 10.dp.toPx(), t, style = Stroke(1.dp.toPx()))
        drawCircle(SplitSignalColors.TextSecondary, 3.dp.toPx(), t)
        drawCircle(primary, 6.dp.toPx(), l)
        drawCircle(peer, 6.dp.toPx(), r)
    }
}

@Composable
private fun ActionPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    accent: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(SplitSignalColors.SurfaceCard)
            .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(999.dp))
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = label, tint = accent, modifier = Modifier.size(15.dp))
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = SplitSignalColors.TextPrimary)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Message bubbles
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun SystemEventPill(message: ChatMessageRecord) {
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(SplitSignalColors.SurfaceCard)
                .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "[ SYSTEM ]",
                style = LinearTextStyles.TabularLabel.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                color = SplitSignalColors.TextMuted,
            )
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = SplitSignalColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

private fun buildChatTimeline(
    messages: List<ChatMessageRecord>,
    transfers: List<FileTransferItem>,
): List<ChatTimelineEntry> {
    data class RawItem(
        val timestampMs: Long,
        val msg: ChatMessageRecord? = null,
        val xfer: FileTransferItem? = null,
    )

    val sorted = buildList {
        messages.forEach { add(RawItem(timestampMs = it.timestampMs, msg = it)) }
        transfers.forEach { add(RawItem(timestampMs = it.timestampMs, xfer = it)) }
    }.sortedBy { it.timestampMs }

    val result = mutableListOf<ChatTimelineEntry>()
    var lastDayLabel = ""

    for (i in sorted.indices) {
        val current = sorted[i]
        val dayLabel = if (current.timestampMs > 0L) formatChatDaySeparator(current.timestampMs) else ""
        if (dayLabel.isNotEmpty() && dayLabel != lastDayLabel) {
            result.add(
                ChatTimelineEntry.DateHeader(
                    key = "day_${dayLabel}_${current.timestampMs}",
                    timestampMs = current.timestampMs,
                    label = dayLabel,
                ),
            )
            lastDayLabel = dayLabel
        }

        val msg = current.msg
        if (msg != null) {
            if (msg.isSystemEvent) {
                result.add(
                    ChatTimelineEntry.Message(
                        record = msg,
                        isFirstInGroup = true,
                        isLastInGroup = true,
                        topSpacingDp = 10,
                    ),
                )
            } else {
                val prevMsg = sorted.getOrNull(i - 1)?.msg?.takeIf { !it.isSystemEvent }
                val nextMsg = sorted.getOrNull(i + 1)?.msg?.takeIf { !it.isSystemEvent }
                val prevDay = prevMsg?.let { if (it.timestampMs > 0L) formatChatDaySeparator(it.timestampMs) else "" }
                val nextDay = nextMsg?.let { if (it.timestampMs > 0L) formatChatDaySeparator(it.timestampMs) else "" }

                val sameAsPrev = prevMsg != null &&
                    prevMsg.isFromSelf == msg.isFromSelf &&
                    prevDay == dayLabel &&
                    (msg.timestampMs - prevMsg.timestampMs) in 0L..MESSAGE_GROUP_WINDOW_MS

                val sameAsNext = nextMsg != null &&
                    nextMsg.isFromSelf == msg.isFromSelf &&
                    nextDay == dayLabel &&
                    (nextMsg.timestampMs - msg.timestampMs) in 0L..MESSAGE_GROUP_WINDOW_MS

                result.add(
                    ChatTimelineEntry.Message(
                        record = msg,
                        isFirstInGroup = !sameAsPrev,
                        isLastInGroup = !sameAsNext,
                        topSpacingDp = if (sameAsPrev) 2 else 10,
                    ),
                )
            }
        } else {
            val xfer = current.xfer!!
            result.add(ChatTimelineEntry.Transfer(item = xfer, topSpacingDp = 10))
        }
    }
    return result
}

@Composable
private fun DateSeparatorRow(label: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = 1.dp,
            color = SplitSignalColors.BorderSubtle,
        )
        Text(
            text = label.uppercase(),
            style = LinearTextStyles.TabularLabel.copy(
                fontSize = 10.sp,
                letterSpacing = 0.6.sp,
            ),
            color = SplitSignalColors.TextMuted,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            thickness = 1.dp,
            color = SplitSignalColors.BorderSubtle,
        )
    }
}

@Composable
private fun TypingIndicatorBubble() {
    val transition = rememberInfiniteTransition(label = "TypingDots")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "TypingPhase",
    )
    val bubbleShape = RoundedCornerShape(
        topStart = 16.dp,
        topEnd = 16.dp,
        bottomEnd = 16.dp,
        bottomStart = 5.dp,
    )
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
        Row(
            modifier = Modifier
                .clip(bubbleShape)
                .background(SplitSignalColors.SurfaceCard)
                .border(1.dp, SplitSignalColors.BorderSubtle, bubbleShape)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(3) { idx ->
                val shifted = ((phase - idx * 0.18f) + 1f) % 1f
                val pulse = if (shifted < 0.5f) shifted * 2f else (1f - shifted) * 2f
                val alpha = 0.30f + (0.65f * pulse)
                val offsetY = -2.5f * pulse
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .offset(y = offsetY.dp)
                        .clip(CircleShape)
                        .background(SplitSignalColors.TextPrimary.copy(alpha = alpha)),
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatBubble(
    message: ChatMessageRecord,
    isFirstInGroup: Boolean,
    isLastInGroup: Boolean,
) {
    val alignment = if (message.isFromSelf) Alignment.CenterEnd else Alignment.CenterStart
    val bubbleColor = if (message.isFromSelf) Color(0xFFF7F8F8) else SplitSignalColors.SurfaceCard
    val borderColor = if (message.isFromSelf) Color.Transparent else SplitSignalColors.BorderSubtle
    val textColor = if (message.isFromSelf) Color(0xFF08090A) else SplitSignalColors.TextPrimary
    val timeColor = if (message.isFromSelf) Color(0xFF5A5E66) else SplitSignalColors.TextMuted
    val formattedTime = remember(message.timestampMs) { formatLocalTime(message.timestampMs) }

    val bubbleShape = when {
        isFirstInGroup && isLastInGroup -> RoundedCornerShape(16.dp)
        message.isFromSelf && isFirstInGroup -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomEnd = 5.dp, bottomStart = 16.dp)
        message.isFromSelf && !isFirstInGroup && !isLastInGroup -> RoundedCornerShape(topStart = 16.dp, topEnd = 5.dp, bottomEnd = 5.dp, bottomStart = 16.dp)
        message.isFromSelf && isLastInGroup -> RoundedCornerShape(topStart = 16.dp, topEnd = 5.dp, bottomEnd = 16.dp, bottomStart = 16.dp)
        !message.isFromSelf && isFirstInGroup -> RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 5.dp)
        !message.isFromSelf && !isFirstInGroup && !isLastInGroup -> RoundedCornerShape(topStart = 5.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 5.dp)
        else -> RoundedCornerShape(topStart = 5.dp, topEnd = 16.dp, bottomEnd = 16.dp, bottomStart = 16.dp)
    }

    var showMenu by remember(message.messageId) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val haptic = LocalHapticFeedback.current

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = alignment) {
        Box {
            Column(
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .clip(bubbleShape)
                    .background(bubbleColor)
                    .border(1.dp, borderColor, bubbleShape)
                    .pointerInput(message.messageId) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                                    showMenu = true
                                }
                            }
                        }
                    }
                    .combinedClickable(
                        onClick = {},
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showMenu = true
                        },
                    )
                    .padding(horizontal = 13.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(text = message.text, style = MaterialTheme.typography.bodyMedium, color = textColor)
                if (isLastInGroup && formattedTime.isNotEmpty()) {
                    Text(
                        text = formattedTime,
                        style = LinearTextStyles.TabularLabel.copy(fontSize = 9.sp),
                        color = timeColor,
                        modifier = Modifier.align(Alignment.End),
                    )
                }
            }

            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false },
                containerColor = SplitSignalColors.SurfaceTile,
                border = androidx.compose.foundation.BorderStroke(1.dp, SplitSignalColors.BorderFocus),
                shape = RoundedCornerShape(12.dp),
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = "Copy Text",
                            style = MaterialTheme.typography.labelMedium,
                            color = SplitSignalColors.TextPrimary,
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = "Copy Text",
                            tint = SplitSignalColors.TextPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = {
                        clipboard.setText(AnnotatedString(message.text))
                        showMenu = false
                    },
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Friend request banner
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun FriendRequestBanner(
    request: SyncPacket.FriendRequest,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SplitSignalColors.SurfaceCard)
            .border(1.dp, SplitSignalColors.BorderSubtle)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.PersonAdd,
                contentDescription = "Friend request",
                tint = SplitSignalColors.AccentIndigo,
                modifier = Modifier.size(16.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = "${request.fromName} wants to connect",
                    style = MaterialTheme.typography.titleSmall,
                    color = SplitSignalColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = request.fromUserId,
                    style = LinearTextStyles.TabularLabel.copy(fontSize = 11.sp),
                    color = SplitSignalColors.TextSecondary,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MatiksChipButton(label = "Decline", accentColor = SplitSignalColors.TextSecondary, onClick = onDecline)
            MatiksChipButton(label = "Accept", accentColor = SplitSignalColors.AccentEmerald, onClick = onAccept)
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// File transfer card
// ─────────────────────────────────────────────────────────────────────────────

private fun isImageAttachment(fileName: String, mimeType: String): Boolean {
    if (mimeType.startsWith("image/", ignoreCase = true)) return true
    val ext = fileName.substringAfterLast('.', "").lowercase()
    return ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
}

private fun isPdfAttachment(fileName: String, mimeType: String): Boolean {
    if (mimeType.equals("application/pdf", ignoreCase = true)) return true
    return fileName.substringAfterLast('.', "").equals("pdf", ignoreCase = true)
}

@Composable
private fun FileTransferCard(
    transfer: FileTransferItem,
    cachedBitmap: ImageBitmap?,
    loadImagePreview: (suspend (filePath: String) -> ImageBitmap?)?,
    onAccept: () -> Unit,
    onDecline: () -> Unit,
    onCancel: () -> Unit,
    onOpenFile: (filePath: String, mimeType: String) -> Unit,
    onShareFile: (filePath: String, mimeType: String) -> Unit,
    onPreviewImage: (FileTransferItem, ImageBitmap) -> Unit,
) {
    val alignment = if (transfer.isOutgoing) Alignment.CenterEnd else Alignment.CenterStart
    val progress = if (transfer.fileSizeBytes > 0L) {
        (transfer.bytesTransferred.toFloat() / transfer.fileSizeBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val shareTargetPath = transfer.savedPath?.takeIf { it.isNotBlank() } ?: transfer.fileName
    val hasLocalPath = !transfer.savedPath.isNullOrBlank()
    val isImage = isImageAttachment(transfer.fileName, transfer.mimeType)
    val isPdf = isPdfAttachment(transfer.fileName, transfer.mimeType)
    val resolvedMime = when {
        transfer.mimeType.isNotBlank() && transfer.mimeType != "application/octet-stream" -> transfer.mimeType
        isPdf -> "application/pdf"
        isImage -> "image/*"
        else -> "*/*"
    }

    val canLoadImage = isImage && hasLocalPath && loadImagePreview != null &&
        (transfer.status == TransferStatus.COMPLETED || transfer.isOutgoing)
    val previewBitmap by produceState<ImageBitmap?>(
        initialValue = cachedBitmap,
        key1 = transfer.savedPath,
        key2 = canLoadImage,
    ) {
        if (value == null && canLoadImage) {
            value = loadImagePreview?.invoke(transfer.savedPath!!)
        }
    }
    val formattedTime = remember(transfer.timestampMs) { formatLocalTime(transfer.timestampMs) }

    // Edge-to-edge clean iMessage-style image bubble when image is ready
    val readyBitmap = previewBitmap
    if (readyBitmap != null && isImage && (transfer.status == TransferStatus.COMPLETED || transfer.isOutgoing)) {
        val ratio = (readyBitmap.width.toFloat() / readyBitmap.height.coerceAtLeast(1).toFloat())
            .coerceIn(0.65f, 1.85f)
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = alignment) {
            Box(
                modifier = Modifier
                    .widthIn(min = 140.dp, max = 260.dp)
                    .heightIn(min = 100.dp, max = 280.dp)
                    .aspectRatio(ratio)
                    .clip(RoundedCornerShape(16.dp))
                    .background(SplitSignalColors.SurfaceCard)
                    .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(16.dp))
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(role = Role.Image) { onPreviewImage(transfer, readyBitmap) },
            ) {
                Image(
                    bitmap = readyBitmap,
                    contentDescription = transfer.fileName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                if (formattedTime.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(8.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color(0x9908090A))
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = formattedTime,
                            style = LinearTextStyles.TabularLabel.copy(fontSize = 9.sp),
                            color = SplitSignalColors.TextPrimary,
                        )
                    }
                }
                if (transfer.status == TransferStatus.TRANSFERRING) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(3.dp),
                        color = SplitSignalColors.AccentIndigo,
                        trackColor = Color(0x6608090A),
                    )
                }
            }
        }
        return
    }

    val fileIcon = when {
        isImage -> Icons.Rounded.Image
        isPdf -> Icons.Rounded.PictureAsPdf
        transfer.fileName.substringAfterLast('.', "").lowercase() in setOf("zip", "rar", "7z", "tar", "gz") ->
            Icons.Rounded.FolderZip
        else -> Icons.Rounded.Description
    }
    val iconAccent = SplitSignalColors.TextPrimary
    val canTapCard = (transfer.status == TransferStatus.COMPLETED && hasLocalPath) || (transfer.isOutgoing && hasLocalPath)

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = alignment) {
        LinearCard(
            modifier = Modifier
                .widthIn(max = 340.dp)
                .fillMaxWidth()
                .then(
                    if (canTapCard) {
                        Modifier
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(role = Role.Button) {
                                onOpenFile(shareTargetPath, resolvedMime)
                            }
                    } else {
                        Modifier
                    }
                ),
            borderColor = when (transfer.status) {
                TransferStatus.FAILED -> SplitSignalColors.AccentCrimson.copy(alpha = 0.45f)
                else -> SplitSignalColors.BorderSubtle
            },
            contentPadding = 12.dp,
        ) {

            // File header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(SplitSignalColors.SurfaceTile)
                        .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(9.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = fileIcon,
                        contentDescription = "File",
                        tint = iconAccent,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = transfer.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        color = SplitSignalColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(formatByteSize(transfer.fileSizeBytes))
                            if (isPdf) append(" · PDF")
                            else if (isImage) append(" · IMAGE")
                            if (formattedTime.isNotEmpty()) append(" · $formattedTime")
                        },
                        style = LinearTextStyles.TabularLabel.copy(fontSize = 10.sp),
                        color = SplitSignalColors.TextMuted,
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            when (transfer.status) {
                TransferStatus.PENDING_OFFER -> {
                    if (!transfer.isOutgoing) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                MatiksChipButton(label = "Decline", accentColor = SplitSignalColors.AccentCrimson, onClick = onDecline)
                                MatiksChipButton(label = "Accept", accentColor = SplitSignalColors.AccentEmerald, onClick = onAccept)
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Waiting for peer...",
                                style = MaterialTheme.typography.bodySmall,
                                color = SplitSignalColors.TextSecondary,
                            )
                            MatiksChipButton(label = "Cancel", accentColor = SplitSignalColors.TextSecondary, onClick = onCancel)
                        }
                    }
                }
                TransferStatus.TRANSFERRING -> {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                        color = SplitSignalColors.AccentIndigo,
                        trackColor = SplitSignalColors.SurfaceTile,
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${formatByteSize(transfer.bytesTransferred)} / ${formatByteSize(transfer.fileSizeBytes)} · ${formatByteSize(transfer.speedBytesPerSec)}/s",
                            style = LinearTextStyles.TabularLabel.copy(fontSize = 11.sp),
                            color = SplitSignalColors.TextSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        MatiksChipButton(label = "Cancel", accentColor = SplitSignalColors.AccentCrimson, onClick = onCancel)
                    }
                }
                TransferStatus.COMPLETED -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = "Completed",
                            tint = SplitSignalColors.TextSecondary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = if (transfer.isOutgoing) {
                                "${formatByteSize(transfer.fileSizeBytes)} · Sent"
                            } else {
                                "${formatByteSize(transfer.fileSizeBytes)} · Saved"
                            },
                            style = LinearTextStyles.TabularLabel.copy(
                                fontSize = 11.sp,
                                color = SplitSignalColors.TextSecondary,
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        // Open chip
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(SplitSignalColors.SurfaceTile)
                                .border(1.dp, SplitSignalColors.BorderFocus, RoundedCornerShape(8.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(role = Role.Button) {
                                    val img = previewBitmap
                                    if (img != null && !isPdf) {
                                        onPreviewImage(transfer, img)
                                    } else {
                                        onOpenFile(shareTargetPath, resolvedMime)
                                    }
                                }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.OpenInNew,
                                contentDescription = "Open",
                                tint = SplitSignalColors.TextPrimary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Open",
                                style = MaterialTheme.typography.labelSmall,
                                color = SplitSignalColors.TextPrimary,
                            )
                        }
                        // Share chip
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(SplitSignalColors.SurfaceTile)
                                .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(8.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable(role = Role.Button) { onShareFile(shareTargetPath, resolvedMime) }
                                .padding(horizontal = 9.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share",
                                tint = SplitSignalColors.TextSecondary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "Share",
                                style = MaterialTheme.typography.labelSmall,
                                color = SplitSignalColors.TextPrimary,
                            )
                        }
                    }
                }
                TransferStatus.FAILED -> {
                    Text(
                        text = if (transfer.errorMessage.isNullOrBlank()) "Failed" else "Failed: ${transfer.errorMessage}",
                        style = MaterialTheme.typography.labelMedium,
                        color = SplitSignalColors.AccentCrimson,
                        maxLines = 2,
                    )
                }
                else -> {
                    Text(
                        text = transfer.status.name.lowercase().replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.labelMedium,
                        color = SplitSignalColors.TextSecondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ImageLightboxOverlay(
    fileName: String,
    bitmap: ImageBitmap,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xEB08090A))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .padding(20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = fileName,
                    style = MaterialTheme.typography.titleSmall,
                    color = SplitSignalColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MatiksChipButton(
                        label = "Open Viewer",
                        accentColor = SplitSignalColors.AccentIndigo,
                        onClick = onOpenExternal,
                    )
                    MatiksChipButton(
                        label = "Share",
                        accentColor = SplitSignalColors.TextPrimary,
                        onClick = onShare,
                    )
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(SplitSignalColors.SurfaceTile)
                            .border(1.dp, SplitSignalColors.BorderSubtle, CircleShape)
                            .pointerHoverIcon(PointerIcon.Hand)
                            .clickable(role = Role.Button, onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close preview",
                            tint = SplitSignalColors.TextPrimary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = bitmap,
                    contentDescription = fileName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp)),
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// Simple input bar: [ attach ] [ text field ] [ send ]
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun SimpleInputBar(
    draft: String,
    enabled: Boolean,
    onDraftChange: (String) -> Unit,
    onAttachFile: () -> Unit,
    onSend: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SplitSignalColors.BgCanvas)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Attach button
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(SplitSignalColors.SurfaceCard)
                .border(1.dp, SplitSignalColors.BorderSubtle, CircleShape)
                .let {
                    if (enabled) it.pointerHoverIcon(PointerIcon.Hand).clickable(role = Role.Button, onClick = onAttachFile)
                    else it
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.AttachFile,
                contentDescription = "Attach file",
                tint = if (enabled) SplitSignalColors.TextSecondary else SplitSignalColors.TextMuted,
                modifier = Modifier.size(18.dp),
            )
        }

        // Text field
        BasicTextField(
            value = draft,
            onValueChange = onDraftChange,
            enabled = enabled,
            singleLine = false,
            maxLines = 4,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = SplitSignalColors.TextPrimary),
            cursorBrush = SolidColor(SplitSignalColors.AccentIndigo),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { onSend() }),
            modifier = Modifier
                .weight(1f)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        event.key == Key.Enter &&
                        !event.isShiftPressed
                    ) {
                        if (enabled && draft.isNotBlank()) {
                            onSend()
                        }
                        true
                    } else {
                        false
                    }
                },
            decorationBox = { inner ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(SplitSignalColors.SurfaceCard)
                        .border(1.dp, SplitSignalColors.BorderSubtle, RoundedCornerShape(24.dp))
                        .padding(horizontal = 16.dp, vertical = 11.dp),
                ) {
                    if (draft.isEmpty()) {
                        Text(
                            text = if (enabled) "Type a message..." else "Connect to chat",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SplitSignalColors.TextMuted,
                        )
                    }
                    inner()
                }
            },
        )

        // Send button
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(
                    if (draft.isNotBlank() && enabled) SplitSignalColors.AccentIndigo
                    else SplitSignalColors.SurfaceCard,
                )
                .border(
                    1.dp,
                    if (draft.isNotBlank() && enabled) SplitSignalColors.AccentIndigo
                    else SplitSignalColors.BorderSubtle,
                    CircleShape,
                )
                .let {
                    if (draft.isNotBlank() && enabled) {
                        it.pointerHoverIcon(PointerIcon.Hand).clickable(role = Role.Button, onClick = onSend)
                    } else {
                        it
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.ArrowUpward,
                contentDescription = "Send",
                tint = if (draft.isNotBlank() && enabled) Color(0xFF08090A) else SplitSignalColors.TextMuted,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
