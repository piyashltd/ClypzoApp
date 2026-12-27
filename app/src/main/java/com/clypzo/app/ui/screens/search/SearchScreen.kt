package com.clypzo.app.ui.screens.search

import androidx.compose.runtime.Composable
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.ui.SearchScreen as ExistingSearchScreen

@Composable
fun SearchScreen(onItem: (ContentSummary) -> Unit) =
    ExistingSearchScreen(onItem = onItem)
