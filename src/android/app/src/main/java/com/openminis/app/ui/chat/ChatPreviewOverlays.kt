package com.openminis.app.ui.chat

import androidx.compose.runtime.Composable

/**
 * [T-chat-preview-overlays-split] The three screen-level overlays that hang
 * off the chat Scaffold's CompositionLocalProvider tail — the fullscreen
 * image gallery, the fullscreen video player, and the Add-to-Home-Screen
 * sheet for a PWA attachment. Extracted verbatim from ChatScreen.kt when
 * that file crossed the architecture ceiling; they are leaf hosts driven
 * entirely by their parameters, so the move is a pure cut-and-paste.
 *
 * Hosting note (kept from the original comments): these sit at screen level
 * so they outlive the chips / rows that triggered them — a source row can
 * scroll out of composition while the overlay is up.
 */
@Composable
internal fun ChatPreviewOverlays(
    previewImageGallery: Pair<List<com.openminis.app.ui.components.ImageGalleryItem>, Int>?,
    onDismissImageGallery: () -> Unit,
    previewVideoFile: java.io.File?,
    onDismissVideo: () -> Unit,
    webAppSheetTarget: InputAttachment?,
    onDismissWebAppSheet: () -> Unit,
    sessionId: String,
) {
    // Fullscreen image gallery — tapped image link from chat markdown or
    // composer chip. Pager-backed so multi-image messages support iOS-
    // style swipe between images. Single-image case is a 1-item list.
    previewImageGallery?.let { (items, startIdx) ->
        com.openminis.app.ui.components.ImageGalleryViewer(
            items = items,
            startIndex = startIdx,
            onDismiss = onDismissImageGallery,
        )
    }

    // Fullscreen video player — tapped video link (mp4/mov/m4v/…) from chat
    // markdown. Reuses the same dialog player as the markdown-rendered
    // ![](minis://...) syntax so behaviour is consistent regardless of how
    // the LLM emitted the reference.
    previewVideoFile?.let { file ->
        com.openminis.app.ui.media.MinisFullscreenVideoPlayer(
            file = file,
            onDismiss = onDismissVideo,
        )
    }

    // T-pwa-2: Add-to-Home-Screen sheet, hosted at screen level so it can
    // outlive the chip that triggered it (the chip Box may scroll out of
    // composition while the sheet is up).
    webAppSheetTarget?.let { target ->
        com.openminis.app.webapp.AddToHomeSheet(
            source = com.openminis.app.webapp.WebAppSource.ChatAttachment(
                uri = target.uri,
                fileName = target.fileName,
                sessionId = sessionId,
                sessionTitle = null,
            ),
            onDismiss = onDismissWebAppSheet,
        )
    }
}