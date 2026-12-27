package com.clypzo.app.ui.screens.detail

import androidx.compose.runtime.Composable
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.ContinueEntry
import com.clypzo.app.ui.DetailScreen as ExistingDetailScreen
import com.clypzo.app.ui.PlayRequest

@Composable
fun DetailScreen(
    summary: ContentSummary,
    initialResume: ContinueEntry? = null,
    onBack: () -> Unit,
    onPlay: (PlayRequest) -> Unit,
    onItem: (ContentSummary) -> Unit,
    onOpenDownloads: () -> Unit = {},
) = ExistingDetailScreen(summary, initialResume, onBack, onPlay, onItem, onOpenDownloads)
