package com.clypzo.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.ContinueEntry
import com.clypzo.app.ui.PosterCard as ExistingPosterCard
import com.clypzo.app.ui.ShimmerBox as ExistingShimmerBox

/** Prompt Phase 4 card surface, backed by the existing Clypzo card. */
@Composable
fun PosterCard(item: ContentSummary, onClick: () -> Unit) =
    ExistingPosterCard(item, onClick = onClick)

@Composable
fun ContinueWatchingCard(entry: ContinueEntry, onClick: () -> Unit) =
    ExistingPosterCard(entry.summary, onClick = onClick)

@Composable
fun ShimmerPlaceholder(modifier: Modifier = Modifier) =
    ExistingShimmerBox(modifier = modifier)
