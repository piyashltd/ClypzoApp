package com.clypzo.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import android.app.ActivityManager
import android.content.Context
import android.os.Build
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.clypzo.app.data.ContentSummary
import com.clypzo.app.data.ContinueEntry
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** TMDB posters can be requested smaller; other URLs pass through unchanged. */
fun posterUrl(url: String, size: String = "w342"): String {
    if (!url.contains("image.tmdb.org")) return url
    return url.replace(Regex("/t/p/(w\\d+|original)/"), "/t/p/$size/")
}

// ---------------------------------------------------------------------------
// Shimmer skeletons (replace spinners everywhere in catalog/home/search)
// ---------------------------------------------------------------------------

/**
 * Reusable shimmer placeholder: a tonal box with a highlight band sweeping
 * across it. Size/shape come from [modifier]/[shape], so it can stand in for
 * a poster, a hero backdrop, or a text line.
 *
 * On TV the colours are theme-aware and dark-first: in the dark theme the
 * base is a deep teal-tinted surface tone (not the mid-grey surfaceVariant,
 * which flashed light against the near-black background) and the sweeping
 * band is only slightly lighter, so loading never looks like a light flash
 * on a big screen. In the light theme the tones stay soft and close to the
 * background. Phone colours are unchanged.
 */
@Composable
fun ShimmerBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
) {
    val isTv = LocalIsTv.current
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "shimmerProgress",
    )
    var size by remember { mutableStateOf(IntSize.Zero) }
    val scheme = MaterialTheme.colorScheme
    val darkTheme = scheme.background.luminance() < 0.5f
    val base: Color
    val highlight: Color
    if (isTv && darkTheme) {
        // Deep grey-teal base, restrained teal-tinted sweep.
        base = lerp(scheme.surfaceContainer, scheme.primary, 0.05f)
        highlight = lerp(scheme.surfaceContainerHighest, scheme.primary, 0.12f)
    } else if (isTv) {
        base = lerp(scheme.surfaceContainerHigh, scheme.primary, 0.04f)
        highlight = lerp(scheme.surfaceContainerLow, scheme.primary, 0.03f)
    } else if (darkTheme) {
        base = scheme.surfaceContainerHigh
        highlight = scheme.surfaceContainerHighest
    } else {
        base = scheme.surfaceVariant
        highlight = scheme.surfaceContainerLow
    }
    val width = size.width.toFloat().takeIf { it > 0f } ?: 600f
    val startX = -width + progress * 2f * width
    val brush = if (isTv) {
        // Narrow highlight band: most of the box stays at the dark base
        // tone instead of half the box lighting up as the band passes.
        Brush.linearGradient(
            colorStops = arrayOf(
                0f to base,
                0.42f to base,
                0.5f to highlight,
                0.58f to base,
                1f to base,
            ),
            start = Offset(startX, 0f),
            end = Offset(startX + width, width * 0.35f),
        )
    } else {
        Brush.linearGradient(
            colors = listOf(base, highlight, base),
            start = Offset(startX, 0f),
            end = Offset(startX + width, width * 0.35f),
        )
    }
    Box(
        modifier = modifier
            .clip(shape)
            .onSizeChanged { size = it }
            .background(brush),
    )
}

/** Poster-shaped skeleton: 2:3 artwork plus title/meta lines. */
@Composable
fun PosterSkeleton(modifier: Modifier = Modifier) {
    val isTv = LocalIsTv.current
    Column(modifier = modifier) {
        ShimmerBox(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f),
            shape = RoundedCornerShape(if (isTv) 14.dp else 12.dp),
        )
        Spacer(Modifier.height(if (isTv) 8.dp else 6.dp))
        ShimmerBox(
            Modifier.fillMaxWidth(0.85f).height(if (isTv) 16.dp else 14.dp),
            shape = RoundedCornerShape(6.dp),
        )
        Spacer(Modifier.height(if (isTv) 6.dp else 4.dp))
        ShimmerBox(
            Modifier.fillMaxWidth(0.55f).height(if (isTv) 14.dp else 12.dp),
            shape = RoundedCornerShape(6.dp),
        )
    }
}

@Composable
private fun RowSkeleton(titleWidth: Dp) {
    val isTv = LocalIsTv.current
    Column {
        ShimmerBox(
            Modifier
                .padding(
                    horizontal = if (isTv) TvContentPaddingH else 16.dp,
                    vertical = if (isTv) 12.dp else 8.dp,
                )
                .width(titleWidth)
                .height(if (isTv) 24.dp else 20.dp),
            shape = RoundedCornerShape(6.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(
                horizontal = if (isTv) TvContentPaddingH else 16.dp,
                vertical = if (isTv) 16.dp else 0.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 20.dp else 12.dp),
            userScrollEnabled = false,
        ) {
            items(4) {
                PosterSkeleton(Modifier.width(if (isTv) 148.dp else 118.dp))
            }
        }
        Spacer(Modifier.height(if (isTv) 20.dp else 16.dp))
    }
}

/** Home-shaped loading placeholder: hero slider + content rows. */
@Composable
fun HomeLoadingSkeleton() {
    val isTv = LocalIsTv.current
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    LazyColumn(Modifier.fillMaxSize(), userScrollEnabled = false) {
        item {
            Spacer(Modifier.height(if (isTv) 24.dp else 12.dp))
            ShimmerBox(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = if (isTv) TvContentPaddingH else 16.dp
                    )
                    .then(
                        if (isTv) {
                            Modifier.height(tvHeroHeight(screenHeightDp))
                        } else {
                            Modifier.aspectRatio(16f / 9f)
                        }
                    ),
                shape = RoundedCornerShape(20.dp),
            )
            Spacer(Modifier.height(if (isTv) 28.dp else 14.dp))
            if (!isTv) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    // Centered dot placeholders matching the hero indicator.
                    Spacer(Modifier.weight(1f))
                    repeat(5) {
                        ShimmerBox(Modifier.size(8.dp), shape = CircleShape)
                    }
                    Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        item { RowSkeleton(140.dp) }
        item { RowSkeleton(160.dp) }
        item { RowSkeleton(110.dp) }
    }
}

/** Catalog/search-shaped loading placeholder: poster grid. */
@Composable
fun GridLoadingSkeleton() {
    val isTv = LocalIsTv.current
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = if (isTv) 148.dp else 110.dp),
        contentPadding = if (isTv) {
            PaddingValues(horizontal = TvContentPaddingH, vertical = 16.dp)
        } else {
            PaddingValues(16.dp)
        },
        horizontalArrangement = Arrangement.spacedBy(if (isTv) 20.dp else 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (isTv) 24.dp else 16.dp),
        userScrollEnabled = false,
        modifier = Modifier.fillMaxSize(),
    ) {
        items(12) { PosterSkeleton() }
    }
}

/**
 * Generic loading placeholder (detail screen): poster + text lines, then a
 * poster row. Kept under the old name so existing callers get shimmer too.
 */
@Composable
fun LoadingState() {
    val isTv = LocalIsTv.current
    Column(
        Modifier.fillMaxSize().padding(if (isTv) 24.dp else 16.dp)
    ) {
        Row {
            ShimmerBox(
                Modifier.width(if (isTv) 160.dp else 120.dp).aspectRatio(2f / 3f),
                shape = RoundedCornerShape(if (isTv) 14.dp else 12.dp),
            )
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                ShimmerBox(
                    Modifier.fillMaxWidth(0.9f).height(22.dp),
                    shape = RoundedCornerShape(6.dp),
                )
                Spacer(Modifier.height(10.dp))
                ShimmerBox(
                    Modifier.fillMaxWidth(0.6f).height(14.dp),
                    shape = RoundedCornerShape(6.dp),
                )
                Spacer(Modifier.height(8.dp))
                ShimmerBox(
                    Modifier.fillMaxWidth(0.75f).height(14.dp),
                    shape = RoundedCornerShape(6.dp),
                )
                Spacer(Modifier.height(20.dp))
                ShimmerBox(
                    Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp),
                )
            }
        }
        Spacer(Modifier.height(24.dp))
        repeat(3) {
            ShimmerBox(
                Modifier.fillMaxWidth(if (it == 2) 0.7f else 1f).height(14.dp),
                shape = RoundedCornerShape(6.dp),
            )
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(16.dp))
        RowSkeleton(140.dp)
    }
}

// ---------------------------------------------------------------------------
// Cards & rows
// ---------------------------------------------------------------------------

/**
 * Poster card. On TV it is the single D-pad focus target for the title
 * (YouTube-style): the artwork gets the white+teal border and the whole
 * card scales up slightly above its neighbours.
 *
 * Jitter rule (v2.3 fix): focus changes ONLY transform scale, border
 * alpha and text colour. Title/meta font size, weight and the star icon
 * size are identical focused or not, and the title/meta rows reserve a
 * fixed height — v2.3 grew the fonts on focus, reflowing the card (and
 * re-triggering scroll reveal) on every D-pad move. The scale is a short
 * tween, not an underdamped spring, so there is no overshoot wobble.
 * [requestTvInitialFocus] is for the first poster of a catalog grid;
 * [onTvFocusChanged] lets the caller stop requesting once focus has
 * landed; [tvUpFocusTarget] makes ▲ from this card go straight to that
 * target (first home row -> hero Watch). Phone rendering and touch
 * behaviour are unchanged.
 */
@Composable
fun PosterCard(
    item: ContentSummary,
    modifier: Modifier = Modifier,
    requestTvInitialFocus: Boolean = false,
    onTvFocusChanged: ((Boolean) -> Unit)? = null,
    tvUpFocusTarget: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    var tvFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = when {
            pressed -> 0.96f
            tvFocused -> 1.06f
            else -> 1f
        },
        animationSpec = if (isTv) {
            tween(durationMillis = 180, easing = FastOutSlowInEasing)
        } else {
            spring(dampingRatio = 0.6f, stiffness = 400f)
        },
        label = "posterPressScale",
    )
    Column(
        modifier = modifier
            .then(
                if (isTv) Modifier.zIndex(if (tvFocused) 1f else 0f)
                else Modifier
            )
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                // Flat card: no corner shadow/elevation, focus is the ring.
                shadowElevation = 0f
            }
            .tvBringIntoViewOnFocus()
            .tvFocusUpTo(tvUpFocusTarget)
            .onFocusChanged { state ->
                val nowFocused = isTv && (state.isFocused || state.hasFocus)
                if (nowFocused != tvFocused) {
                    tvFocused = nowFocused
                    onTvFocusChanged?.invoke(nowFocused)
                }
            }
            .tvInitialFocus(enabled = requestTvInitialFocus)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(if (isTv) 14.dp else 12.dp))
                .background(
                    // Dark tonal placeholder on TV: no light-grey flash
                    // behind a poster that is still loading.
                    if (isTv) MaterialTheme.colorScheme.surfaceContainer
                    else MaterialTheme.colorScheme.surfaceVariant
                )
                .tvFocusBorder(
                    focused = tvFocused,
                    cornerRadius = 14.dp,
                    ringWidth = 3.5.dp,
                    emphasized = true,
                ),
        ) {
            AsyncImage(
                model = posterUrl(item.poster),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            if (item.languages.isNotEmpty()) {
                Text(
                    text = item.languages.first().take(2).uppercase(Locale.US),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.9f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(if (isTv) 8.dp else 6.dp))
        Text(
            text = item.title,
            style = if (isTv) {
                // Fixed size focused or not: growing the font on focus
                // reflowed the card and shook the row (v2.3).
                MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 17.sp,
                    lineHeight = 24.sp,
                )
            } else {
                MaterialTheme.typography.bodyMedium
            },
            fontWeight = FontWeight.SemiBold,
            color = if (tvFocused) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (isTv) Modifier.height(24.dp) else Modifier,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = if (isTv) Modifier.height(20.dp) else Modifier,
        ) {
            if (item.rating > 0) {
                Icon(
                    AppIcons.Star,
                    contentDescription = null,
                    tint = Color(0xFFFFC107),
                    modifier = Modifier.size(if (isTv) 16.dp else 14.dp),
                )
                Spacer(Modifier.width(if (isTv) 3.dp else 2.dp))
                Text(
                    String.format(Locale.US, "%.1f", item.rating),
                    style = if (isTv) {
                        MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                        )
                    } else {
                        MaterialTheme.typography.bodySmall
                    },
                    color = if (tvFocused) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                listOf(item.year, item.quality).filter { it.isNotBlank() }
                    .joinToString(" · "),
                style = if (isTv) {
                    MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                    )
                } else {
                    MaterialTheme.typography.bodySmall
                },
                color = if (tvFocused) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun ContentRow(
    title: String,
    items: List<ContentSummary>,
    onItem: (ContentSummary) -> Unit,
    tvUpFocusTarget: FocusRequester? = null,
) {
    if (items.isEmpty()) return
    val isTv = LocalIsTv.current
    Column {
        Text(
            title,
            style = if (isTv) {
                MaterialTheme.typography.headlineSmall
            } else {
                MaterialTheme.typography.titleMedium
            },
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(
                horizontal = if (isTv) TvContentPaddingH else 16.dp,
                vertical = if (isTv) 4.dp else 8.dp,
            ),
        )
        LazyRow(
            // TV: focusRestorer remembers this row's last focused poster,
            // so ▲▼ between rows returns to the same column instead of
            // resetting to the first poster or losing focus. Vertical
            // padding (16dp) is more than the focused card's 1.05 scale
            // overhang, so the border/scale is never clipped and the row
            // height never changes with focus.
            modifier = Modifier.tvFocusRestorer(),
            contentPadding = PaddingValues(
                horizontal = if (isTv) TvContentPaddingH else 16.dp,
                vertical = if (isTv) 16.dp else 0.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(
                if (isTv) 20.dp else 12.dp
            ),
        ) {
            items(items, key = { it.type + "/" + it.id }) { item ->
                PosterCard(
                    item = item,
                    modifier = Modifier.width(if (isTv) 148.dp else 118.dp),
                    tvUpFocusTarget = tvUpFocusTarget,
                ) { onItem(item) }
            }
        }
        Spacer(Modifier.height(if (isTv) 24.dp else 16.dp))
    }
}

/**
 * Continue Watching row (website-style): 16:9 artwork with a centred
 * play icon, progress bar along the bottom edge, and episode + time
 * left under the title. Flat card (no shadow/elevation); TV focus is
 * the thick accent ring + slight scale. OK/tap resumes playback.
 */
@Composable
fun ContinueWatchingRow(
    entries: List<ContinueEntry>,
    onResume: (ContinueEntry) -> Unit,
    tvUpFocusTarget: FocusRequester? = null,
) {
    if (entries.isEmpty()) return
    val isTv = LocalIsTv.current
    Column {
        Text(
            "Continue Watching",
            style = if (isTv) {
                MaterialTheme.typography.headlineSmall
            } else {
                MaterialTheme.typography.titleMedium
            },
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(
                horizontal = if (isTv) TvContentPaddingH else 16.dp,
                vertical = if (isTv) 4.dp else 8.dp,
            ),
        )
        LazyRow(
            modifier = Modifier.tvFocusRestorer(),
            contentPadding = PaddingValues(
                horizontal = if (isTv) TvContentPaddingH else 16.dp,
                vertical = if (isTv) 16.dp else 0.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 20.dp else 12.dp),
        ) {
            items(entries, key = { it.summary.type + "/" + it.summary.id }) { entry ->
                ContinueWatchingCard(
                    entry = entry,
                    modifier = Modifier.width(if (isTv) 300.dp else 220.dp),
                    tvUpFocusTarget = tvUpFocusTarget,
                ) { onResume(entry) }
            }
        }
        Spacer(Modifier.height(if (isTv) 24.dp else 16.dp))
    }
}

@Composable
private fun ContinueWatchingCard(
    entry: ContinueEntry,
    modifier: Modifier = Modifier,
    tvUpFocusTarget: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val item = entry.summary
    var tvFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (tvFocused) 1.05f else 1f,
        animationSpec = tween(durationMillis = 180, easing = FastOutSlowInEasing),
        label = "continueWatchingScale",
    )
    Column(
        modifier = modifier
            .then(if (isTv) Modifier.zIndex(if (tvFocused) 1f else 0f) else Modifier)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                shadowElevation = 0f
            }
            .tvBringIntoViewOnFocus()
            .tvFocusUpTo(tvUpFocusTarget)
            .onFocusChanged { state ->
                tvFocused = isTv && (state.isFocused || state.hasFocus)
            }
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(if (isTv) 14.dp else 12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .tvFocusBorder(
                    focused = tvFocused,
                    cornerRadius = 14.dp,
                    ringWidth = 3.5.dp,
                    emphasized = true,
                ),
        ) {
            AsyncImage(
                model = posterUrl(item.backdrop.ifBlank { item.poster }, "w500"),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.18f))
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(if (isTv) 58.dp else 46.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
            ) {
                Icon(
                    AppIcons.PlayArrow,
                    contentDescription = "Resume",
                    tint = Color.White,
                    modifier = Modifier.size(if (isTv) 34.dp else 28.dp),
                )
            }
            // Progress along the bottom edge, website-style.
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(if (isTv) 5.dp else 4.dp)
                    .background(Color.White.copy(alpha = 0.28f))
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(entry.fraction)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
        Spacer(Modifier.height(if (isTv) 8.dp else 6.dp))
        Text(
            item.title,
            style = if (isTv) {
                MaterialTheme.typography.bodyLarge.copy(fontSize = 17.sp, lineHeight = 24.sp)
            } else {
                MaterialTheme.typography.bodyMedium
            },
            fontWeight = FontWeight.SemiBold,
            color = if (tvFocused) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (isTv) Modifier.height(24.dp) else Modifier,
        )
        val episodeLabel = if (entry.season != null && entry.episode != null) {
            "S${entry.season} E${entry.episode}"
        } else {
            ""
        }
        val remainingLabel = formatRemaining(entry.remainingMs)
        Text(
            listOf(episodeLabel, remainingLabel).filter { it.isNotBlank() }
                .joinToString(" · "),
            style = if (isTv) {
                MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp)
            } else {
                MaterialTheme.typography.bodySmall
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = if (isTv) Modifier.height(20.dp) else Modifier,
        )
    }
}

private fun formatRemaining(remainingMs: Long): String {
    if (remainingMs <= 0L) return ""
    val totalMinutes = (remainingMs / 60_000L).toInt()
    return when {
        totalMinutes >= 60 -> "${totalMinutes / 60}h ${totalMinutes % 60}m left"
        totalMinutes >= 1 -> "${totalMinutes}m left"
        else -> "Less than a minute left"
    }
}

// ---------------------------------------------------------------------------
// Hero slider (latest updated titles)
// ---------------------------------------------------------------------------

private const val HERO_AUTO_SLIDE_MS = 4000L
private const val TV_HERO_AUTO_SLIDE_MS = 5000L

/**
 * TV hero height: 44% of the viewport height, never derived from width.
 * v2.3 used a 21:9 aspect ratio inside a content area narrowed by the
 * 232dp rail + double overscan padding, which made the hero ~68% of the
 * viewport tall on real TVs — one ▼ to a poster scrolled it entirely
 * off-screen (and disposed it), so it looked missing. At 44% the hero
 * and the first row title/cards share the first viewport, and ▲ from
 * the first row brings the whole hero back.
 */
internal fun tvHeroHeight(screenHeightDp: Int): Dp =
    (screenHeightDp * 0.44f).dp.coerceIn(200.dp, 400.dp)

private fun typeLabel(type: String): String = when (type) {
    "movies" -> "Movie"
    "series" -> "TV Series"
    "anime" -> "Anime"
    "drama" -> "Drama"
    else -> type.replaceFirstChar { it.uppercase(Locale.US) }
}

/**
 * Auto-sliding hero for the latest titles, advancing every 4s. The active
 * dot stretches into a progress bar that fills over the same 4s.
 *
 * Phone: swipeable [HorizontalPager] over a [Crossfade] backdrop (slow
 * Ken-Burns zoom while a slide is up), looping seamlessly via a virtual
 * page count; tapping a dot jumps to that slide, the timer restarts
 * whenever a swipe settles, and an in-progress drag is never interrupted.
 *
 * TV: [TvHeroSlider] — no pager. Backdrop, gradient, chip, title and meta
 * crossfade together as one slide, and the next slide is only shown once
 * its backdrop has actually loaded, so the picture can never belong to a
 * different title than the text (the old pager moved the title to the next
 * page while the backdrop still showed the settled page). The Watch button
 * is a single persistent focus target outside the crossfade, so D-pad
 * focus survives auto-advance; it takes initial focus on Home
 * ([requestInitialFocus]).
 */

/** Android 7 / low-RAM devices (many old TVs): preload fewer, smaller
 *  hero backdrops so first paint does not compete with image decoding. */
private fun isLowEndDevice(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return true
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    return am?.isLowRamDevice == true
}

@Composable
fun HeroSlider(
    items: List<ContentSummary>,
    onItem: (ContentSummary) -> Unit,
    modifier: Modifier = Modifier,
    requestInitialFocus: Boolean = true,
    // TV only: lets Home point the first row's ▲ at the hero Watch
    // button, and learn when initial focus has landed (one-shot memory).
    tvWatchFocusRequester: FocusRequester? = null,
    onTvWatchFocusLanded: (() -> Unit)? = null,
) {
    if (items.isEmpty()) return
    val isTv = LocalIsTv.current
    if (isTv) {
        TvHeroSlider(
            items = items,
            onItem = onItem,
            modifier = modifier,
            requestInitialFocus = requestInitialFocus,
            watchFocusRequester = tvWatchFocusRequester,
            onWatchFocusLanded = onTvWatchFocusLanded,
        )
        return
    }
    val scope = rememberCoroutineScope()
    // Start deep into a virtual range so swiping/auto-advance loop forever
    // in both directions without a visible rewind from last back to first.
    val pagerState = rememberPagerState(
        initialPage = items.size * 1000,
        pageCount = { Int.MAX_VALUE },
    )
    val currentIndex = pagerState.settledPage % items.size
    val currentItem = items[currentIndex]

    // Preload every hero backdrop so crossfades never flash a blank box.
    val context = LocalContext.current
    val lowEnd = remember(context) { isLowEndDevice(context) }
    LaunchedEffect(items) {
        val loader = Coil.imageLoader(context)
        // Low-end: only the first two slides; the rest load on demand.
        (if (lowEnd) items.take(2) else items).forEach { item ->
            loader.enqueue(
                ImageRequest.Builder(context)
                    .data(posterUrl(item.backdrop.ifBlank { item.poster }, if (lowEnd) "w500" else "w780"))
                    .build()
            )
        }
    }

    // 4s progress + auto-advance, restarted on every settled page change
    // (auto-advance or user swipe alike).
    val progress = remember { Animatable(0f) }
    LaunchedEffect(pagerState.settledPage, items.size) {
        progress.snapTo(0f)
        if (items.size <= 1) return@LaunchedEffect
        launch {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = HERO_AUTO_SLIDE_MS.toInt(),
                    easing = LinearEasing,
                ),
            )
        }
        delay(HERO_AUTO_SLIDE_MS)
        if (pagerState.isScrollInProgress) {
            // User grabbed the pager mid-countdown: wait for the drag to
            // settle, then run a fresh full interval before advancing.
            snapshotFlow { pagerState.isScrollInProgress }.first { !it }
            progress.snapTo(0f)
            launch {
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        durationMillis = HERO_AUTO_SLIDE_MS.toInt(),
                        easing = LinearEasing,
                    ),
                )
            }
            delay(HERO_AUTO_SLIDE_MS)
        }
        pagerState.animateScrollToPage(pagerState.currentPage + 1)
    }

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                // TV: a wide cinematic hero (bigger type below) instead of
                // a 16:9 box that would fill most of the screen height.
                .aspectRatio(if (isTv) 21f / 9f else 16f / 9f)
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Crossfade(
                targetState = currentItem,
                animationSpec = tween(durationMillis = 650),
                label = "heroBackdrop",
                modifier = Modifier.fillMaxSize(),
            ) { item ->
                AsyncImage(
                    model = posterUrl(item.backdrop.ifBlank { item.poster }, if (lowEnd) "w500" else "w780"),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val zoom = 1.06f - 0.06f * progress.value
                            scaleX = zoom
                            scaleY = zoom
                        },
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.35f),
                            0.4f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.88f),
                        )
                    ),
            )
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                userScrollEnabled = items.size > 1,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val item = items[page % items.size]
                HeroSlide(item) { onItem(item) }
            }
        }

        if (items.size > 1) {
            Spacer(Modifier.height(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                items.forEachIndexed { index, _ ->
                    val active = index == currentIndex
                    val dotWidth by animateDpAsState(
                        targetValue = if (active) 28.dp else 8.dp,
                        animationSpec = tween(durationMillis = 300),
                        label = "heroDotWidth",
                    )
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .height(24.dp)
                            // Dots are touch-only; on TV they would add
                            // pointless D-pad stops between hero and rows.
                            .tvSkipFocus()
                            .clickable {
                                scope.launch {
                                    pagerState.animateScrollToPage(
                                        pagerState.settledPage + (index - currentIndex)
                                    )
                                }
                            },
                    ) {
                        Box(
                            modifier = Modifier
                                .width(dotWidth)
                                .height(8.dp)
                                .clip(CircleShape)
                                .background(
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f)
                                ),
                        ) {
                            if (active) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .fillMaxWidth(
                                            progress.value.coerceIn(0f, 1f)
                                        )
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One hero slide's foreground: type chip, title, meta, Watch button. */
@Composable
private fun HeroSlide(item: ContentSummary, onClick: () -> Unit) {
    val isTv = LocalIsTv.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            // Ring shows whether the slide itself or its Watch button
            // holds D-pad focus (hasFocus covers the button).
            .tvFocusRing(cornerRadius = 20.dp, focusedScale = 1.015f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
    ) {
        Text(
            text = listOf(typeLabel(item.type), item.quality)
                .filter { it.isNotBlank() }.joinToString(" · "),
            style = if (isTv) {
                MaterialTheme.typography.labelLarge
            } else {
                MaterialTheme.typography.labelMedium
            },
            color = Color.White,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(if (isTv) 20.dp else 14.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.45f))
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(if (isTv) 28.dp else 16.dp),
        ) {
            Text(
                item.title,
                style = if (isTv) {
                    MaterialTheme.typography.headlineMedium
                } else {
                    MaterialTheme.typography.titleLarge
                },
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.rating > 0) {
                    Icon(
                        AppIcons.Star,
                        contentDescription = null,
                        tint = Color(0xFFFFC107),
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(3.dp))
                    Text(
                        String.format(Locale.US, "%.1f", item.rating),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    listOf(
                        item.year,
                        item.genres.take(2).joinToString(", "),
                        item.status,
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(10.dp))
            Button(
                onClick = onClick,
                modifier = Modifier.height(if (isTv) 52.dp else 40.dp),
                contentPadding = PaddingValues(horizontal = 18.dp),
            ) {
                Icon(
                    AppIcons.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text("Watch Now", fontWeight = FontWeight.Bold)
            }
        }
    }
}

/**
 * TV hero: one slide at a time, crossfaded as a whole, 44% of the
 * viewport tall (see [tvHeroHeight]) so the first poster row is already
 * peeking below it and one ▼ never scrolls the hero fully away.
 *
 * The displayed slide only changes after the next backdrop (or its poster
 * fallback) has finished loading, and backdrop + gradient + chip + title
 * + meta live inside the same [Crossfade], so picture and text always
 * belong to the same title. The hero is never blank: a cinematic gradient
 * is always underneath, a failed backdrop falls back to the poster, and
 * if that fails too the gradient + title + Watch remain.
 *
 * Focus: the Watch button is the hero's only D-pad target. It sits
 * outside the crossfade, so auto-advance never destroys the focused
 * element, and the backdrop area itself is skipped by focus traversal.
 * Initial focus is deterministic: Home asks for it only until it has
 * landed once (one-shot memory there), the rail does not race it, and
 * the retry window here covers a slow first composition. Focusing Watch
 * from the first row (explicit ▲ target wired by Home) scrolls the
 * whole hero back into view via the top-inset reveal.
 */
@Composable
private fun TvHeroSlider(
    items: List<ContentSummary>,
    onItem: (ContentSummary) -> Unit,
    modifier: Modifier = Modifier,
    requestInitialFocus: Boolean = true,
    watchFocusRequester: FocusRequester? = null,
    onWatchFocusLanded: (() -> Unit)? = null,
) {
    // Stable identity for the slide set: callers rebuild the list (and the
    // items) on recomposition, so state is keyed by type/id, not identity.
    val heroKey = remember(items) {
        items.joinToString("|") { it.type + "/" + it.id }
    }
    var displayedIndex by remember(heroKey) { mutableIntStateOf(0) }
    val displayedItem = items[displayedIndex.coerceIn(0, items.lastIndex)]
    val context = LocalContext.current
    val imageLoader = remember(context) { Coil.imageLoader(context) }
    val progress = remember(heroKey) { Animatable(0f) }
    var watchFocused by remember(heroKey) { mutableStateOf(false) }
    val ownWatchRequester = remember { FocusRequester() }
    val watchRequester = watchFocusRequester ?: ownWatchRequester
    val heroHeight = tvHeroHeight(LocalConfiguration.current.screenHeightDp)

    // Deterministic initial focus: keep asking until Watch actually holds
    // focus (covers skeleton -> content swap and slow first layout), then
    // stop forever and tell Home so it never asks again this session.
    LaunchedEffect(requestInitialFocus, heroKey) {
        if (!requestInitialFocus) return@LaunchedEffect
        repeat(30) {
            if (watchFocused) return@LaunchedEffect
            runCatching { watchRequester.requestFocus() }
            delay(80L)
        }
    }
    LaunchedEffect(watchFocused) {
        if (watchFocused) onWatchFocusLanded?.invoke()
    }

    // Warm the cache for every backdrop (and poster fallback) up front.
    // Low-end/Android 7 TVs: first two only — the advance logic already
    // loads the next backdrop on demand before switching.
    LaunchedEffect(heroKey) {
        (if (isLowEndDevice(context)) items.take(2) else items).forEach { item ->
            imageLoader.enqueue(
                ImageRequest.Builder(context)
                    .data(posterUrl(item.backdrop.ifBlank { item.poster }, "w780"))
                    .build()
            )
            if (item.poster.isNotBlank() && item.poster != item.backdrop) {
                imageLoader.enqueue(
                    ImageRequest.Builder(context)
                        .data(posterUrl(item.poster, "w500"))
                        .build()
                )
            }
        }
    }

    // 5s per slide, then advance only once the next backdrop (or poster
    // fallback) is loaded; until then the current slide stays up whole.
    LaunchedEffect(displayedIndex, heroKey) {
        progress.snapTo(0f)
        if (items.size <= 1) return@LaunchedEffect
        launch {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = TV_HERO_AUTO_SLIDE_MS.toInt(),
                    easing = LinearEasing,
                ),
            )
        }
        delay(TV_HERO_AUTO_SLIDE_MS)
        val nextIndex = (displayedIndex + 1) % items.size
        val nextItem = items[nextIndex]
        val candidateUrls = listOf(
            posterUrl(nextItem.backdrop.ifBlank { nextItem.poster }, "w780"),
            posterUrl(nextItem.poster, "w500"),
        ).filter { it.isNotBlank() }.distinct()
        var attempts = 0
        while (true) {
            attempts++
            var loaded = candidateUrls.isEmpty()
            for (url in candidateUrls) {
                val ok = withTimeoutOrNull(2500L) {
                    try {
                        imageLoader.execute(
                            ImageRequest.Builder(context)
                                .data(url)
                                .crossfade(false)
                                .build()
                        ) is SuccessResult
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                } ?: false
                if (ok) {
                    loaded = true
                    break
                }
            }
            if (loaded || attempts >= 3) {
                displayedIndex = nextIndex
                break
            }
            delay(900L)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = TvContentPaddingH)
            .height(heroHeight)
            .clip(RoundedCornerShape(20.dp))
            // Cinematic gradient under everything: the hero reads as a
            // designed panel even before/without artwork, never blank.
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.colorScheme.surfaceContainerLow,
                        MaterialTheme.colorScheme.surfaceContainerLowest,
                    ),
                    start = Offset.Zero,
                    end = Offset(1600f, 900f),
                )
            )
            // Backdrop taps still open the title, but the area itself
            // is not a D-pad stop — only the Watch button is.
            .tvSkipFocus()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onItem(displayedItem) },
    ) {
        Crossfade(
            targetState = displayedItem,
            animationSpec = tween(durationMillis = 650),
            label = "tvHeroSlide",
            modifier = Modifier.fillMaxSize(),
        ) { item ->
            TvHeroSlide(item) { progress.value }
        }
        Button(
            onClick = { onItem(displayedItem) },
            colors = ButtonDefaults.buttonColors(
                containerColor = if (watchFocused) Color.White
                else MaterialTheme.colorScheme.primary,
                contentColor = if (watchFocused) Color.Black
                else MaterialTheme.colorScheme.onPrimary,
            ),
            contentPadding = PaddingValues(horizontal = 26.dp),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 32.dp, bottom = 28.dp)
                .height(56.dp)
                .tvBringIntoViewOnFocus(topInset = heroHeight)
                .tvFocusRing(
                    cornerRadius = 28.dp,
                    focusedScale = 1.05f,
                    emphasized = true,
                    onFocusedChange = { watchFocused = it },
                )
                .focusRequester(watchRequester),
        ) {
            Icon(
                AppIcons.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "Watch Now",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        }
        if (items.size > 1) {
            // Progress dots overlay the hero's bottom end: no extra
            // layout height pushing the first row down.
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 32.dp, bottom = 36.dp),
            ) {
                items.forEachIndexed { index, _ ->
                    val active = index == displayedIndex
                    val dotWidth by animateDpAsState(
                        targetValue = if (active) 30.dp else 8.dp,
                        animationSpec = tween(durationMillis = 300),
                        label = "tvHeroDotWidth",
                    )
                    Box(
                        modifier = Modifier
                            .width(dotWidth)
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.30f))
                            // Touch/mouse only; not a D-pad stop.
                            .tvSkipFocus()
                            .clickable { displayedIndex = index },
                    ) {
                        if (active) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(
                                        progress.value.coerceIn(0f, 1f)
                                    )
                                    .clip(CircleShape)
                                    .background(
                                        MaterialTheme.colorScheme.primary
                                    ),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * One TV hero slide as a single crossfade unit: backdrop (slow Ken-Burns
 * zoom, transform only), poster fallback if the backdrop fails,
 * readability gradients, type chip, title and meta. The Watch button is
 * deliberately not here — it persists across slides.
 */
@Composable
private fun TvHeroSlide(item: ContentSummary, progress: () -> Float) {
    val context = LocalContext.current
    val backdropUrl = posterUrl(item.backdrop.ifBlank { item.poster }, "w780")
    var backdropFailed by remember(item.type, item.id) {
        mutableStateOf(backdropUrl.isBlank())
    }
    var posterFailed by remember(item.type, item.id) {
        mutableStateOf(item.poster.isBlank())
    }
    Box(modifier = Modifier.fillMaxSize()) {
        if (!backdropFailed) {
            AsyncImage(
                model = remember(item.type, item.id, backdropUrl) {
                    ImageRequest.Builder(context)
                        .data(backdropUrl)
                        .crossfade(false)
                        .build()
                },
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                onError = { backdropFailed = true },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val zoom = 1.06f - 0.06f * progress()
                        scaleX = zoom
                        scaleY = zoom
                    },
            )
        } else if (!posterFailed) {
            // Backdrop missing/failed: poster artwork anchored to the
            // end over the gradient, title still on the start side.
            AsyncImage(
                model = remember(item.type, item.id, item.poster) {
                    ImageRequest.Builder(context)
                        .data(posterUrl(item.poster, "w500"))
                        .crossfade(false)
                        .build()
                },
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                onError = { posterFailed = true },
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .aspectRatio(2f / 3f),
            )
        }
        // Left gradient keeps the title readable over bright artwork;
        // bottom gradient grounds the meta line and Watch button.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to Color.Black.copy(alpha = 0.72f),
                        0.55f to Color.Black.copy(alpha = 0.28f),
                        1f to Color.Transparent,
                    )
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.30f),
                        0.35f to Color.Transparent,
                        0.62f to Color.Black.copy(alpha = 0.35f),
                        1f to Color.Black.copy(alpha = 0.92f),
                    )
                ),
        )
        Text(
            text = listOf(typeLabel(item.type), item.quality)
                .filter { it.isNotBlank() }.joinToString(" · "),
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(24.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.5f))
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.68f)
                // Bottom space reserved for the persistent Watch button
                // (28dp margin + 56dp height + gap).
                .padding(start = 32.dp, end = 32.dp, bottom = 100.dp),
        ) {
            Text(
                item.title,
                style = MaterialTheme.typography.displaySmall,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.rating > 0) {
                    Icon(
                        AppIcons.Star,
                        contentDescription = null,
                        tint = Color(0xFFFFC107),
                        modifier = Modifier.size(19.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        String.format(Locale.US, "%.1f", item.rating),
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    listOf(
                        item.year,
                        item.genres.take(2).joinToString(", "),
                        item.status,
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Single-title hero (kept for existing callers; renders via [HeroSlider]). */
@Composable
fun HeroBanner(item: ContentSummary, onClick: () -> Unit) {
    HeroSlider(items = listOf(item), onItem = { onClick() })
}

// ---------------------------------------------------------------------------
// Error / empty states
// ---------------------------------------------------------------------------

@Composable
fun ErrorState(message: String, onRetry: () -> Unit) {
    val isTv = LocalIsTv.current
    Box(
        Modifier.fillMaxSize().padding(if (isTv) 32.dp else 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                message,
                style = if (isTv) {
                    MaterialTheme.typography.titleLarge
                } else {
                    MaterialTheme.typography.bodyLarge
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(if (isTv) 20.dp else 12.dp))
            Button(
                onClick = onRetry,
                modifier = Modifier
                    .then(
                        if (isTv) Modifier.height(56.dp) else Modifier
                    )
                    .tvFocusRing(
                        cornerRadius = 28.dp,
                        focusedScale = 1.08f,
                        emphasized = true,
                    )
                    // On TV the retry button is the only action here;
                    // focus it so OK works without hunting.
                    .tvInitialFocus(),
                contentPadding = if (isTv) {
                    PaddingValues(horizontal = 24.dp)
                } else {
                    ButtonDefaults.ContentPadding
                },
            ) {
                Icon(AppIcons.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    "Retry",
                    style = if (isTv) {
                        MaterialTheme.typography.titleMedium
                    } else {
                        MaterialTheme.typography.labelLarge
                    },
                    fontWeight = if (isTv) FontWeight.Bold
                    else FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
fun EmptyState(message: String) {
    val isTv = LocalIsTv.current
    Box(
        Modifier.fillMaxSize().padding(if (isTv) 32.dp else 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            message,
            style = if (isTv) {
                MaterialTheme.typography.titleLarge
            } else {
                MaterialTheme.typography.bodyLarge
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
