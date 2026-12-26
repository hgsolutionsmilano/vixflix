package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.remote.MediaItem
import com.example.data.remote.TmdbGenreMap
import com.example.ui.theme.NetflixBlack
import com.example.ui.theme.NetflixCardSurface
import com.example.ui.theme.NetflixDarkSurface
import com.example.ui.theme.NetflixGold
import com.example.ui.theme.NetflixLightGray
import com.example.ui.theme.NetflixMatchGreen
import com.example.ui.theme.NetflixMutedGray
import com.example.ui.theme.NetflixRed
import com.example.ui.theme.NetflixWhite
import java.util.Locale
import kotlinx.coroutines.launch

/**
 * Risolve l'immagine orizzontale w780 per le card dello slider Hero (riutilizzando la stessa
 * configurazione cache TMDB di Continua a guardare), con fallback alla locandina se assente.
 */
internal fun resolveHeroSliderCardImageUrl(item: MediaItem): String? {
    val cleanBackdrop = item.backdropPath?.trim()?.takeIf { it.isNotBlank() }
    if (cleanBackdrop != null) {
        return if (cleanBackdrop.startsWith("http://") || cleanBackdrop.startsWith("https://")) {
            cleanBackdrop
        } else {
            val normalized = if (cleanBackdrop.startsWith("/")) cleanBackdrop else "/$cleanBackdrop"
            "https://image.tmdb.org/t/p/w780$normalized"
        }
    }
    return item.posterUrl
}

/**
 * Hero cinematografico senza pulsanti sovrapposti, con sfondo dinamico del titolo in evidenza
 * e slider orizzontale navigabile con D-Pad e tocco che apre direttamente il dettaglio.
 */
@Composable
fun NetflixHeroBanner(
    items: List<MediaItem>,
    onOpenDetails: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    sliderKey: String = "hero_default",
    entryFocusRequester: FocusRequester? = null,
    navRailFocusRequester: FocusRequester? = null,
    topBarFocusRequester: FocusRequester? = null,
    firstRowFocusRequester: FocusRequester? = null,
    onUpKey: (() -> Boolean)? = null,
    onDownKey: (() -> Boolean)? = null,
    onItemFocused: ((FocusRequester) -> Unit)? = null,
    onItemLongClick: ((MediaItem) -> Unit)? = null,
    isTvLayout: Boolean = false
) {
    val safeItems = remember(items) {
        items.filter { it.title.isNotBlank() }.distinctBy { it.uniqueKey }
    }
    if (safeItems.isEmpty()) return

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var lastFocusedIndex by rememberSaveable(sliderKey) {
        mutableIntStateOf(0)
    }
    var selectedIndex by rememberSaveable(sliderKey) {
        mutableIntStateOf(0)
    }

    val clampedActiveIndex = selectedIndex.coerceIn(0, safeItems.lastIndex)
    val featuredItem = safeItems[clampedActiveIndex]
    val featuredGenres = remember(featuredItem.genreIds) {
        TmdbGenreMap.namesFor(featuredItem.genreIds).take(3)
    }
    val featuredVote = remember(featuredItem.voteAverage) {
        if (featuredItem.voteAverage > 0.0) {
            String.format(Locale.US, "%.1f", featuredItem.voteAverage)
        } else {
            null
        }
    }

    val cardFocusRequesters = remember(sliderKey, safeItems) {
        List(safeItems.size) { FocusRequester() }
    }

    val targetFocusIdx by remember(listState, safeItems.size) {
        derivedStateOf {
            val maxIdx = (safeItems.size - 1).coerceAtLeast(0)
            val firstVisibleIdx = listState.firstVisibleItemIndex.coerceIn(0, maxIdx)
            val rememberedIdx = lastFocusedIndex.coerceIn(0, maxIdx)
            val visibleItems = listState.layoutInfo.visibleItemsInfo
            if (visibleItems.isEmpty() || visibleItems.any { it.index == rememberedIdx }) {
                rememberedIdx
            } else {
                firstVisibleIdx
            }
        }
    }

    val moveToSliderCard: (Int) -> Boolean = { targetIdx ->
        if (targetIdx !in safeItems.indices) {
            true
        } else {
            val targetRequester = cardFocusRequesters[targetIdx]
            if (targetRequester.safeRequestFocus()) {
                true
            } else {
                coroutineScope.launch {
                    runCatching { listState.scrollToItem(targetIdx) }
                    for (attempt in 1..6) {
                        withFrameNanos { }
                        if (targetRequester.safeRequestFocus()) break
                    }
                }
                true
            }
        }
    }

    val handleHeroVerticalKey: (androidx.compose.ui.input.key.KeyEvent) -> Boolean = { keyEvent ->
        if (keyEvent.type == KeyEventType.KeyDown) {
            when (keyEvent.key) {
                Key.DirectionDown -> {
                    val moved = (onDownKey?.invoke() == true) || firstRowFocusRequester.safeRequestFocus()
                    if (!moved && onDownKey == null && firstRowFocusRequester == null) true else moved
                }
                Key.DirectionUp -> {
                    val moved = (onUpKey?.invoke() == true) || topBarFocusRequester.safeRequestFocus()
                    if (!moved) true else true
                }
                else -> false
            }
        } else {
            false
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .testTag("hero_banner_card")
    ) {
        val isLargeWideScreen = isTvLayout && maxWidth >= 1300.dp
        val isTabletLandscape = !isTvLayout && maxWidth >= 840.dp
        val heroHeight: Dp = when {
            isLargeWideScreen -> 416.dp
            isTvLayout -> 356.dp
            isTabletLandscape -> 408.dp
            else -> 432.dp
        }
        val cardWidth: Dp = when {
            isLargeWideScreen -> 240.dp
            isTvLayout -> 216.dp
            isTabletLandscape -> 208.dp
            else -> 192.dp
        }
        val cardHeight: Dp = (cardWidth * 9f) / 16f
        val rowStartPadding = when {
            isTvLayout -> 32.dp
            isTabletLandscape -> 28.dp
            else -> 20.dp
        }
        val rowEndPadding = when {
            isTvLayout -> 36.dp
            isTabletLandscape -> 28.dp
            else -> 20.dp
        }
        val showMultiItemControls = safeItems.size > 1

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(heroHeight)
                .background(NetflixBlack)
        ) {
            // 1. Sfondo cinematografico del titolo selezionato nello slider
            AsyncImage(
                model = rememberSizedImageRequest(
                    url = featuredItem.backdropUrl ?: featuredItem.posterUrl,
                    widthDp = 960.dp,
                    heightDp = heroHeight,
                    crossfadeMs = 150
                ),
                contentDescription = featuredItem.title,
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("hero_spotlight_backdrop")
            )

            // 2. Sfumatura laterale sinistra discreta per leggibilità titoli e sinossi senza oscurare la scena
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.horizontalGradient(
                            0.0f to NetflixBlack.copy(alpha = 0.84f),
                            0.44f to NetflixBlack.copy(alpha = 0.48f),
                            0.74f to NetflixBlack.copy(alpha = 0.12f),
                            1.0f to Color.Transparent
                        )
                    )
            )

            // 3. Vignettatura verticale cinematografica con transizione morbida verso il fondo nero
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to NetflixBlack.copy(alpha = 0.48f),
                            0.24f to Color.Transparent,
                            0.48f to NetflixBlack.copy(alpha = 0.28f),
                            0.72f to NetflixBlack.copy(alpha = 0.72f),
                            1.0f to NetflixBlack
                        )
                    )
            )

            // 4. Informazioni essenziali del titolo in evidenza + Slider orizzontale integrato (ZERO pulsanti)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.Bottom
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = rowStartPadding, end = rowEndPadding)
                        .widthIn(
                            max = when {
                                isTvLayout -> 740.dp
                                isTabletLandscape -> 640.dp
                                else -> 560.dp
                            }
                        )
                        .testTag("hero_spotlight_info"),
                    verticalArrangement = Arrangement.spacedBy(if (isTvLayout) 4.dp else 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(13.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(NetflixRed)
                        )
                        Text(
                            text = if (featuredItem.isSeries) "SERIE TV" else "FILM",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.4.sp,
                            color = NetflixWhite.copy(alpha = 0.92f)
                        )
                        Text(
                            text = "•",
                            style = MaterialTheme.typography.labelMedium,
                            color = NetflixMutedGray
                        )
                        Text(
                            text = "${featuredItem.matchPercentage}% Compatibile",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = NetflixMatchGreen
                        )
                        if (featuredItem.releaseYear.isNotBlank()) {
                            Text(
                                text = "•  ${featuredItem.releaseYear}",
                                style = MaterialTheme.typography.labelMedium,
                                color = NetflixWhite.copy(alpha = 0.88f)
                            )
                        }
                        if (featuredVote != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Text(
                                    text = "•",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = NetflixMutedGray
                                )
                                Icon(
                                    imageVector = Icons.Default.Star,
                                    contentDescription = null,
                                    tint = NetflixGold,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = featuredVote,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = NetflixWhite.copy(alpha = 0.92f)
                                )
                            }
                        }
                    }

                    Text(
                        text = featuredItem.title,
                        style = (if (isLargeWideScreen) {
                            MaterialTheme.typography.headlineLarge.copy(fontSize = 32.sp, lineHeight = 36.sp)
                        } else if (isTvLayout) {
                            MaterialTheme.typography.headlineLarge.copy(fontSize = 27.sp, lineHeight = 31.sp)
                        } else {
                            MaterialTheme.typography.headlineMedium.copy(fontSize = 24.sp, lineHeight = 28.sp)
                        }).copy(
                            fontWeight = FontWeight.ExtraBold,
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.72f),
                                offset = Offset(0f, 2f),
                                blurRadius = 8f
                            )
                        ),
                        color = NetflixWhite,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("hero_spotlight_title")
                    )

                    val genresLine = remember(featuredGenres) {
                        featuredGenres.joinToString("  •  ")
                    }
                    if (genresLine.isNotBlank()) {
                        Text(
                            text = genresLine,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            color = NetflixWhite.copy(alpha = 0.82f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("hero_spotlight_genres")
                        )
                    }
                    val overviewText = remember(featuredItem.overview) {
                        featuredItem.overview.trim()
                    }
                    if (overviewText.isNotBlank()) {
                        Text(
                            text = overviewText,
                            style = MaterialTheme.typography.bodySmall.copy(
                                shadow = Shadow(
                                    color = Color.Black.copy(alpha = 0.65f),
                                    offset = Offset(0f, 1f),
                                    blurRadius = 4f
                                )
                            ),
                            color = NetflixLightGray.copy(alpha = 0.90f),
                            maxLines = if (isLargeWideScreen || isTabletLandscape) 2 else 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("hero_spotlight_overview")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(if (isTvLayout) 8.dp else 10.dp))

                if (showMultiItemControls) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = rowStartPadding, end = rowEndPadding),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "In evidenza",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = NetflixLightGray.copy(alpha = 0.88f)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.testTag("hero_slider_indicator")
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                safeItems.forEachIndexed { dotIndex, _ ->
                                    val isCurrent = dotIndex == clampedActiveIndex
                                    Box(
                                        modifier = Modifier
                                            .height(4.dp)
                                            .width(if (isCurrent) 16.dp else 5.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(
                                                if (isCurrent) NetflixRed else NetflixWhite.copy(alpha = 0.30f)
                                            )
                                    )
                                }
                            }
                            Text(
                                text = "${clampedActiveIndex + 1}/${safeItems.size}",
                                style = MaterialTheme.typography.labelSmall,
                                color = NetflixLightGray
                            )
                        }
                    }
                }

                @OptIn(ExperimentalFoundationApi::class)
                val rowBringIntoViewSpec = if (isTvLayout) {
                    rememberTvHorizontalBringIntoViewSpec(
                        startMargin = rowStartPadding,
                        endMargin = rowEndPadding,
                        trailingScaleAllowance = 14.dp
                    )
                } else {
                    LocalBringIntoViewSpec.current
                }

                @OptIn(ExperimentalFoundationApi::class)
                CompositionLocalProvider(LocalBringIntoViewSpec provides rowBringIntoViewSpec) {
                    LazyRow(
                        state = listState,
                        contentPadding = PaddingValues(
                            start = rowStartPadding,
                            end = rowEndPadding,
                            top = if (showMultiItemControls) 8.dp else 10.dp,
                            bottom = 14.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(if (isTvLayout) 14.dp else 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusGroup()
                            .testTag("hero_slider_row")
                    ) {
                        itemsIndexed(
                            items = safeItems,
                            key = { _, item -> "hero_slide_${item.uniqueKey}" },
                            contentType = { _, _ -> "hero_slider_card" }
                        ) { index, item ->
                            val itemFocusRequester = cardFocusRequesters[index]
                            HeroSliderCard(
                                item = item,
                                itemIndex = index,
                                listState = listState,
                                cardWidth = cardWidth,
                                cardHeight = cardHeight,
                                isSelected = index == clampedActiveIndex,
                                onOpenDetails = {
                                    lastFocusedIndex = index
                                    selectedIndex = index
                                    onItemFocused?.invoke(itemFocusRequester)
                                    onOpenDetails(item)
                                },
                                onLongClick = onItemLongClick?.let { handler ->
                                    {
                                        lastFocusedIndex = index
                                        selectedIndex = index
                                        onItemFocused?.invoke(itemFocusRequester)
                                        handler(item)
                                    }
                                },
                                onFocused = {
                                    lastFocusedIndex = index
                                    selectedIndex = index
                                    onItemFocused?.invoke(itemFocusRequester)
                                },
                                modifier = Modifier
                                    .safeFocusRequester(itemFocusRequester)
                                    .then(
                                        if (index == targetFocusIdx && entryFocusRequester != null) {
                                            Modifier.safeFocusRequester(entryFocusRequester)
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .onPreviewKeyEvent { keyEvent ->
                                        if (keyEvent.type == KeyEventType.KeyDown) {
                                            when (keyEvent.key) {
                                                Key.DirectionLeft -> {
                                                    if (index == 0) {
                                                        navRailFocusRequester?.safeRequestFocus() ?: true
                                                    } else {
                                                        moveToSliderCard(index - 1)
                                                    }
                                                }
                                                Key.DirectionRight -> {
                                                    if (index >= safeItems.lastIndex) {
                                                        true
                                                    } else {
                                                        moveToSliderCard(index + 1)
                                                    }
                                                }
                                                else -> handleHeroVerticalKey(keyEvent)
                                            }
                                        } else {
                                            false
                                        }
                                    }
                                    .focusProperties {
                                        if (index == 0) {
                                            navRailFocusRequester.takeIfAttached()?.let { left = it }
                                        } else {
                                            cardFocusRequesters.getOrNull(index - 1)?.takeIfAttached()?.let { left = it }
                                        }
                                        if (index < safeItems.lastIndex) {
                                            cardFocusRequesters.getOrNull(index + 1)?.takeIfAttached()?.let { right = it }
                                        }
                                        topBarFocusRequester.takeIfAttached()?.let { up = it }
                                        firstRowFocusRequester.takeIfAttached()?.let { down = it }
                                    }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroSliderCard(
    item: MediaItem,
    itemIndex: Int,
    listState: LazyListState,
    cardWidth: Dp,
    cardHeight: Dp,
    isSelected: Boolean,
    onOpenDetails: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onFocused: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val cardShape = RoundedCornerShape(10.dp)
    val cardImageUrl = remember(item.uniqueKey, item.backdropPath, item.posterPath) {
        resolveHeroSliderCardImageUrl(item)
    }

    Card(
        shape = cardShape,
        colors = CardDefaults.cardColors(containerColor = NetflixCardSurface),
        border = when {
            isFocused -> BorderStroke(2.5.dp, NetflixWhite)
            isSelected -> BorderStroke(1.2.dp, NetflixWhite.copy(alpha = 0.42f))
            else -> BorderStroke(1.dp, NetflixWhite.copy(alpha = 0.14f))
        },
        modifier = modifier
            .width(cardWidth)
            .aspectRatio(16f / 9f)
            .animatedPosterShowcase(
                itemIndex = itemIndex,
                listState = listState,
                isFocused = isFocused,
                shape = cardShape,
                focusedScale = 1.06f,
                focusTag = "hero_slider_card_${item.uniqueKey}",
                onFocusedChanged = { focused ->
                    isFocused = focused
                    if (focused) onFocused()
                },
                onLongClick = onLongClick,
                onQuickPlay = null,
                onClick = onOpenDetails
            )
            .testTag("hero_slider_card_${item.uniqueKey}")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            AsyncImage(
                model = rememberSizedImageRequest(
                    url = cardImageUrl,
                    widthDp = cardWidth,
                    heightDp = cardHeight,
                    crossfadeMs = 100
                ),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
                modifier = Modifier.fillMaxSize()
            )

            // Scrim inferiore elegante per garantire contrasto del titolo
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to NetflixBlack.copy(alpha = 0.15f),
                            0.40f to Color.Transparent,
                            0.68f to NetflixBlack.copy(alpha = 0.56f),
                            1.0f to NetflixBlack.copy(alpha = if (isFocused) 0.88f else 0.92f)
                        )
                    )
            )

            // Indicazione discreta della tipologia (FILM / SERIE TV)
            Surface(
                color = NetflixBlack.copy(alpha = 0.78f),
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
            ) {
                Text(
                    text = if (item.isSeries) "SERIE TV" else "FILM",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (item.isSeries) NetflixRed else NetflixWhite.copy(alpha = 0.92f),
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }

            // Titolo leggibile nella parte inferiore della card
            Column(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isFocused || isSelected) FontWeight.ExtraBold else FontWeight.Bold,
                    color = NetflixWhite,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                )
                if (isFocused) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(NetflixRed)
                    )
                }
            }
        }
    }
}
