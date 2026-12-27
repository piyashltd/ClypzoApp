package com.clypzo.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Brand palette tokens. [Theme.kt] already defines the full Material 3
 * schemes (and ClypzoAccent/ClypzoAccent2); these named values mirror the
 * dark scheme so new screens/components can reference intent-named colors
 * without hard-coding hex, while MaterialTheme.colorScheme stays the
 * source of truth at runtime.
 */
val ClypzoPrimary = Color(0xFF00C853)
val ClypzoOnPrimary = Color(0xFF003314)
val ClypzoPrimaryContainer = Color(0xFF005C2E)
val ClypzoOnPrimaryContainer = Color(0xFFB9F6CA)
val ClypzoSecondary = Color(0xFF9AA4B2)
val ClypzoTertiary = Color(0xFF7ADBC8)
val ClypzoBackground = Color(0xFF0D0F14)
val ClypzoOnBackground = Color(0xFFFFFFFF)
val ClypzoSurface = Color(0xFF151922)
val ClypzoSurfaceVariant = Color(0xFF3F484B)
val ClypzoOnSurface = Color(0xFFFFFFFF)
val ClypzoOnSurfaceVariant = Color(0xFF9AA4B2)
val ClypzoOutline = Color(0xFF899396)
val ClypzoError = Color(0xFFFFB4AB)
val ClypzoScrim = Color(0xFF000000)
