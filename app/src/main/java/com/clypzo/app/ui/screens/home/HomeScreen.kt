package com.clypzo.app.ui.screens.home

import androidx.compose.runtime.Composable
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.ContinueEntry
import com.clypzo.app.ui.HomeScreen as ExistingHomeScreen

@Composable
fun HomeScreen(
    onItem: (ContentSummary) -> Unit,
    onContinue: (ContinueEntry) -> Unit = { onItem(it.summary) },
) = ExistingHomeScreen(onItem = onItem, onContinue = onContinue)
