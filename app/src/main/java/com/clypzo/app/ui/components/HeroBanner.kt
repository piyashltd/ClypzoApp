package com.clypzo.app.ui.components

import androidx.compose.runtime.Composable
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.ui.HeroSlider

/** Prompt Phase 4 auto-scrolling hero, backed by the existing slider. */
@Composable
fun HeroBanner(items: List<ContentSummary>, onItem: (ContentSummary) -> Unit) =
    HeroSlider(items = items, onItem = onItem)
