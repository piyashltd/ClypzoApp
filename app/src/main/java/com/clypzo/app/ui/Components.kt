package com.clypzo.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.Coil
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.clypzo.app.data.ContentSummary
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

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
 */
@Composable
fun ShimmerBox(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(12.dp),
) {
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
    val base = MaterialTheme.colorScheme.surfaceVariant
    val highlight = MaterialTheme.colorScheme.surfaceContainerHighest
    val width = size.width.toFloat().coerceAtLeast(1f)
    val startX = -width + progress * 2f * width
    Box(
        modifier = modifier
            .clip(shape)
            .onSizeChanged { size = it }
            .background(
                Brush.linearGradient(
                    colors = listOf(base, highlight, base),
                    start = Offset(startX, 0f),
                    end = Offset(startX + width, width * 0.35f),
                )
            ),
    )
}

/** Poster-shaped skeleton: 2:3 artwork plus title/meta lines. */
@Composable
fun PosterSkeleton(modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        ShimmerBox(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f),
            shape = RoundedCornerShape(12.dp),
        )
        Spacer(Modifier.height(6.dp))
        ShimmerBox(
            Modifier.fillMaxWidth(0.85f).height(14.dp),
            shape = RoundedCornerShape(6.dp),
        )
        Spacer(Modifier.height(4.dp))
        ShimmerBox(
            Modifier.fillMaxWidth(0.55f).height(12.dp),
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
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .width(titleWidth)
                .height(20.dp),
            shape = RoundedCornerShape(6.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(
                horizontal = 16.dp,
                vertical = if (isTv) 8.dp else 0.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 12.dp),
            userScrollEnabled = false,
        ) {
            items(4) {
                PosterSkeleton(Modifier.width(if (isTv) 148.dp else 118.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** Home-shaped loading placeholder: hero slider + content rows. */
@Composable
fun HomeLoadingSkeleton() {
    val isTv = LocalIsTv.current
    LazyColumn(Modifier.fillMaxSize(), userScrollEnabled = false) {
        item {
            Spacer(Modifier.height(12.dp))
            ShimmerBox(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .aspectRatio(if (isTv) 21f / 9f else 16f / 9f),
                shape = RoundedCornerShape(20.dp),
            )
            Spacer(Modifier.height(14.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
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
        columns = GridCells.Adaptive(minSize = if (isTv) 132.dp else 110.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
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
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row {
            ShimmerBox(
                Modifier.width(if (isTv) 140.dp else 120.dp).aspectRatio(2f / 3f),
                shape = RoundedCornerShape(12.dp),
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

@Composable
fun PosterCard(
    item: ContentSummary,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val isTv = LocalIsTv.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 400f),
        label = "posterPressScale",
    )
    Column(
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .tvFocusRing(cornerRadius = 12.dp, focusedScale = 1.06f)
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
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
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
        Spacer(Modifier.height(6.dp))
        Text(
            text = item.title,
            style = if (isTv) {
                MaterialTheme.typography.bodyLarge
            } else {
                MaterialTheme.typography.bodyMedium
            },
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (item.rating > 0) {
                Icon(
                    AppIcons.Star,
                    contentDescription = null,
                    tint = Color(0xFFFFC107),
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(2.dp))
                Text(
                    String.format(Locale.US, "%.1f", item.rating),
                    style = if (isTv) {
                        MaterialTheme.typography.bodyMedium
                    } else {
                        MaterialTheme.typography.bodySmall
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                listOf(item.year, item.quality).filter { it.isNotBlank() }
                    .joinToString(" · "),
                style = if (isTv) {
                    MaterialTheme.typography.bodyMedium
                } else {
                    MaterialTheme.typography.bodySmall
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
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
) {
    if (items.isEmpty()) return
    val isTv = LocalIsTv.current
    Column {
        Text(
            title,
            style = if (isTv) {
                MaterialTheme.typography.titleLarge
            } else {
                MaterialTheme.typography.titleMedium
            },
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyRow(
            // Vertical padding on TV so the focused card's ring/scale is
            // not clipped by the row bounds.
            contentPadding = PaddingValues(
                horizontal = 16.dp,
                vertical = if (isTv) 10.dp else 0.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(if (isTv) 16.dp else 12.dp),
        ) {
            items(items, key = { it.type + "/" + it.id }) { item ->
                PosterCard(
                    item,
                    Modifier.width(if (isTv) 148.dp else 118.dp),
                ) { onItem(item) }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

// ---------------------------------------------------------------------------
// Hero slider (latest updated titles)
// ---------------------------------------------------------------------------

private const val HERO_AUTO_SLIDE_MS = 4000L

private fun typeLabel(type: String): String = when (type) {
    "movies" -> "Movie"
    "series" -> "TV Series"
    "anime" -> "Anime"
    "drama" -> "Drama"
    else -> type.replaceFirstChar { it.uppercase(Locale.US) }
}

/**
 * Auto-sliding hero for the latest titles. Swipeable [HorizontalPager] over a
 * [Crossfade] backdrop (slow Ken-Burns zoom while a slide is up), advancing
 * every 4s and looping seamlessly via a virtual page count. The active dot
 * stretches into a progress bar that fills over the same 4s; tapping a dot
 * jumps to that slide. The timer restarts whenever a swipe settles, and an
 * in-progress drag is never interrupted.
 */
@Composable
fun HeroSlider(
    items: List<ContentSummary>,
    onItem: (ContentSummary) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    val isTv = LocalIsTv.current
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
    LaunchedEffect(items) {
        val loader = Coil.imageLoader(context)
        items.forEach { item ->
            loader.enqueue(
                ImageRequest.Builder(context)
                    .data(posterUrl(item.backdrop.ifBlank { item.poster }, "w780"))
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
                    model = posterUrl(item.backdrop.ifBlank { item.poster }, "w780"),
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
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                message,
                style = if (isTv) {
                    MaterialTheme.typography.titleMedium
                } else {
                    MaterialTheme.typography.bodyLarge
                },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onRetry,
                modifier = Modifier.tvFocusRing(
                    cornerRadius = 28.dp,
                    focusedScale = 1.06f,
                ),
            ) {
                Icon(AppIcons.Refresh, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Retry")
            }
        }
    }
}

@Composable
fun EmptyState(message: String) {
    val isTv = LocalIsTv.current
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Text(
            message,
            style = if (isTv) {
                MaterialTheme.typography.titleMedium
            } else {
                MaterialTheme.typography.bodyLarge
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
