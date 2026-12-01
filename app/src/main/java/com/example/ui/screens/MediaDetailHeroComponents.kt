package com.example.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SmartDisplay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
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
import com.example.data.local.WatchProgressEntity
import com.example.data.remote.MediaDetails
import com.example.data.remote.MediaItem
import com.example.ui.components.formatSecondsToMmSs
import com.example.ui.components.rememberOptimizedImageRequest
import com.example.ui.components.safeFocusRequester
import com.example.ui.components.safeRequestFocus
import com.example.ui.components.takeIfAttached
import com.example.ui.components.tvFocusableControl
import com.example.ui.theme.NetflixBlack
import com.example.ui.theme.NetflixCardSurface
import com.example.ui.theme.NetflixElevatedSurface
import com.example.ui.theme.NetflixGold
import com.example.ui.theme.NetflixLightGray
import com.example.ui.theme.NetflixMatchGreen
import com.example.ui.theme.NetflixMutedGray
import com.example.ui.theme.NetflixRed
import com.example.ui.theme.NetflixWhite
import java.util.Locale

/**
 * Risolve l'immagine orizzontale per la Hero Section della schermata dettaglio:
 * 1) Prioritariamente la stessa immagine orizzontale usata in Continua a guardare (`w780`), se disponibile;
 * 2) Altrimenti la backdrop orizzontale TMDB ad alta risoluzione (`w1280`);
 * 3) Solo come ultimo fallback, la locandina se non esiste alcuna immagine orizzontale.
 */
internal fun resolveDetailHeroBackdropUrl(
    mediaItem: MediaItem,
    savedProgress: WatchProgressEntity?
): String? {
    val cwBackdrop = savedProgress?.backdropPath?.trim()?.takeIf { it.isNotBlank() }
    if (cwBackdrop != null) {
        return if (cwBackdrop.startsWith("http://") || cwBackdrop.startsWith("https://")) {
            cwBackdrop
        } else {
            val normalized = if (cwBackdrop.startsWith("/")) cwBackdrop else "/$cwBackdrop"
            "https://image.tmdb.org/t/p/w780$normalized"
        }
    }
    val itemBackdrop = mediaItem.backdropPath?.trim()?.takeIf { it.isNotBlank() }
    if (itemBackdrop != null) {
        return if (itemBackdrop.startsWith("http://") || itemBackdrop.startsWith("https://")) {
            itemBackdrop
        } else {
            val normalized = if (itemBackdrop.startsWith("/")) itemBackdrop else "/$itemBackdrop"
            "https://image.tmdb.org/t/p/w1280$normalized"
        }
    }
    return mediaItem.posterUrl
}

internal fun formatDetailRuntime(runtimeMinutes: Int): String {
    if (runtimeMinutes <= 0) return ""
    if (runtimeMinutes < 60) return "$runtimeMinutes min"
    val hours = runtimeMinutes / 60
    val mins = runtimeMinutes % 60
    return if (mins == 0) "${hours}h" else "${hours}h ${mins}m"
}

@Composable
internal fun MediaDetailTvHeroStage(
    currentItem: MediaItem,
    details: MediaDetails?,
    savedProgress: WatchProgressEntity?,
    isInWatchlist: Boolean,
    viewportWidth: Dp,
    viewportHeight: Dp,
    hasBelowFoldContent: Boolean,
    playFocusRequester: FocusRequester,
    episodesFocusRequester: FocusRequester,
    trailerFocusRequester: FocusRequester,
    watchlistFocusRequester: FocusRequester,
    restartFocusRequester: FocusRequester,
    topReturnTarget: FocusRequester,
    downTargetFromActions: FocusRequester?,
    onDownKeyFromActions: (KeyEvent) -> Boolean,
    onPlayFocusChange: (Boolean) -> Unit,
    onTrailerFocusChange: (Boolean) -> Unit,
    onSecondaryFocusChange: (Boolean) -> Unit,
    onPlayMain: (restartFromZero: Boolean) -> Unit,
    onOpenEpisodes: () -> Unit,
    onOpenTrailer: () -> Unit,
    onToggleWatchlist: () -> Unit
) {
    val hasResumeProgress = savedProgress != null && savedProgress.startSeconds > 0L
    val heroImageUrl = remember(
        currentItem.uniqueKey,
        currentItem.backdropPath,
        currentItem.posterPath,
        savedProgress?.backdropPath
    ) {
        resolveDetailHeroBackdropUrl(currentItem, savedProgress)
    }

    val isCompactHeight = viewportHeight < 600.dp
    val horizontalMargin = (viewportWidth * 0.048f).coerceIn(28.dp, 56.dp)
    val bottomPadding = when {
        hasBelowFoldContent && isCompactHeight -> 38.dp
        hasBelowFoldContent -> 54.dp
        isCompactHeight -> 26.dp
        else -> 40.dp
    }
    val infoBlockMaxWidth = (viewportWidth * 0.64f).coerceIn(440.dp, 720.dp)
    val titleFontSize = when {
        viewportHeight < 580.dp -> 30.sp
        viewportWidth >= 1400.dp -> 40.sp
        else -> 35.sp
    }
    val titleLineHeight = when {
        viewportHeight < 580.dp -> 34.sp
        viewportWidth >= 1400.dp -> 45.sp
        else -> 40.sp
    }
    val imageRequestWidth = viewportWidth.coerceAtMost(1280.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(viewportHeight)
            .background(NetflixBlack)
            .testTag("detail_tv_hero_stage")
    ) {
        // 1. Immagine cinematografica orizzontale estesa a tutta larghezza (protagonista)
        AsyncImage(
            model = rememberOptimizedImageRequest(
                url = heroImageUrl,
                widthDp = imageRequestWidth,
                heightDp = viewportHeight,
                allowRgb565 = true,
                crossfadeMs = 150
            ),
            contentDescription = currentItem.title,
            contentScale = ContentScale.Crop,
            alignment = Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .testTag("detail_hero_backdrop_image")
        )

        // 2. Gradiente laterale discreto a sinistra per il blocco testo (lascia luminosa la parte destra)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0.0f to NetflixBlack.copy(alpha = 0.84f),
                        0.34f to NetflixBlack.copy(alpha = 0.56f),
                        0.58f to NetflixBlack.copy(alpha = 0.16f),
                        0.80f to Color.Transparent
                    )
                )
        )

        // 3. Gradiente progressivo inferiore e leggerissima sfumatura superiore per i controlli
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to NetflixBlack.copy(alpha = 0.42f),
                        0.16f to Color.Transparent,
                        0.46f to Color.Transparent,
                        0.68f to NetflixBlack.copy(alpha = 0.44f),
                        0.86f to NetflixBlack.copy(alpha = 0.86f),
                        1.0f to NetflixBlack
                    )
                )
        )

        // 4. Informazioni e barra azioni organizzate nella parte inferiore sinistra della Hero
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start = horizontalMargin,
                    end = horizontalMargin,
                    top = 64.dp,
                    bottom = bottomPadding
                )
                .widthIn(max = infoBlockMaxWidth)
                .testTag("detail_hero_info_panel"),
            verticalArrangement = Arrangement.spacedBy(if (isCompactHeight) 8.dp else 10.dp)
        ) {
            // Badge categoria discreto + eventuale tagline breve
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height(14.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(NetflixRed)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (currentItem.isSeries) "SERIE TV" else "FILM",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.6.sp,
                        color = NetflixWhite.copy(alpha = 0.92f)
                    )
                }

                if (!details?.tagline.isNullOrBlank()) {
                    Text(
                        text = "•  ${details?.tagline}",
                        style = MaterialTheme.typography.bodySmall,
                        color = NetflixLightGray.copy(alpha = 0.9f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Titolo principale bilanciato e ad alto contrasto
            Text(
                text = currentItem.title,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontSize = titleFontSize,
                    lineHeight = titleLineHeight,
                    fontWeight = FontWeight.ExtraBold,
                    shadow = Shadow(
                        color = Color.Black.copy(alpha = 0.72f),
                        offset = Offset(0f, 2f),
                        blurRadius = 10f
                    )
                ),
                color = NetflixWhite,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("detail_hero_title")
            )

            // Metadati compatti: Compatibilità / Anno / Valutazione TMDB / Durata o Stagioni / Generi
            DetailMetadataLine(
                currentItem = currentItem,
                details = details,
                modifier = Modifier.testTag("detail_hero_metadata")
            )

            // Trama controllata per lettura televisiva
            if (currentItem.overview.isNotBlank()) {
                Text(
                    text = currentItem.overview,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = if (isCompactHeight) 13.5.sp else 14.5.sp,
                        lineHeight = if (isCompactHeight) 19.sp else 21.sp,
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.65f),
                            offset = Offset(0f, 1f),
                            blurRadius = 6f
                        )
                    ),
                    color = NetflixWhite.copy(alpha = 0.90f),
                    maxLines = if (isCompactHeight) 2 else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("detail_short_overview")
                )
            }

            // Indicatore di ripresa discreto se presente progresso salvato
            if (savedProgress != null && savedProgress.startSeconds > 0L) {
                DetailResumeProgressStrip(
                    savedProgress = savedProgress,
                    modifier = Modifier.widthIn(max = 380.dp)
                )
            }

            Spacer(modifier = Modifier.height(2.dp))

            // Barra pulsanti azioni stile Netflix
            DetailHeroActionBar(
                isSeries = currentItem.isSeries,
                hasResumeProgress = hasResumeProgress,
                savedProgress = savedProgress,
                isInWatchlist = isInWatchlist,
                playFocusRequester = playFocusRequester,
                episodesFocusRequester = episodesFocusRequester,
                trailerFocusRequester = trailerFocusRequester,
                watchlistFocusRequester = watchlistFocusRequester,
                restartFocusRequester = restartFocusRequester,
                topReturnTarget = topReturnTarget,
                downTargetFromActions = downTargetFromActions,
                onDownKeyFromActions = onDownKeyFromActions,
                onPlayFocusChange = onPlayFocusChange,
                onTrailerFocusChange = onTrailerFocusChange,
                onSecondaryFocusChange = onSecondaryFocusChange,
                onPlayMain = onPlayMain,
                onOpenEpisodes = onOpenEpisodes,
                onOpenTrailer = onOpenTrailer,
                onToggleWatchlist = onToggleWatchlist
            )
        }

        // 5. Indicatore discreto in basso per accedere alle sezioni inferiori con D-Pad Giù
        if (hasBelowFoldContent) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
                    .testTag("detail_dpad_down_hint")
            ) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = NetflixLightGray.copy(alpha = 0.82f),
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (currentItem.isSeries) {
                        "Scorri per Episodi, Cast e Correlati"
                    } else {
                        "Scorri per Cast e Titoli correlati"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = NetflixLightGray.copy(alpha = 0.82f)
                )
            }
        }
    }
}

@Composable
internal fun MediaDetailMobileHeroSection(
    currentItem: MediaItem,
    details: MediaDetails?,
    savedProgress: WatchProgressEntity?,
    isInWatchlist: Boolean,
    playFocusRequester: FocusRequester,
    episodesFocusRequester: FocusRequester,
    trailerFocusRequester: FocusRequester,
    watchlistFocusRequester: FocusRequester,
    restartFocusRequester: FocusRequester,
    topReturnTarget: FocusRequester,
    downTargetFromActions: FocusRequester?,
    onDownKeyFromActions: (KeyEvent) -> Boolean,
    onPlayFocusChange: (Boolean) -> Unit,
    onTrailerFocusChange: (Boolean) -> Unit,
    onSecondaryFocusChange: (Boolean) -> Unit,
    onPlayMain: (restartFromZero: Boolean) -> Unit,
    onOpenEpisodes: () -> Unit,
    onOpenTrailer: () -> Unit,
    onToggleWatchlist: () -> Unit
) {
    val hasResumeProgress = savedProgress != null && savedProgress.startSeconds > 0L
    val heroImageUrl = remember(
        currentItem.uniqueKey,
        currentItem.backdropPath,
        currentItem.posterPath,
        savedProgress?.backdropPath
    ) {
        resolveDetailHeroBackdropUrl(currentItem, savedProgress)
    }
    var isOverviewExpanded by remember(currentItem.uniqueKey) { mutableStateOf(false) }
    var canExpandOverview by remember(currentItem.uniqueKey) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(NetflixBlack)
            .testTag("detail_mobile_hero_section")
    ) {
        // Hero orizzontale 16:9 a tutta larghezza con gradiente inferiore progressivo
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .heightIn(min = 210.dp, max = 300.dp)
        ) {
            AsyncImage(
                model = rememberOptimizedImageRequest(
                    url = heroImageUrl,
                    widthDp = 640.dp,
                    heightDp = 360.dp,
                    allowRgb565 = true,
                    crossfadeMs = 150
                ),
                contentDescription = currentItem.title,
                contentScale = ContentScale.Crop,
                alignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("detail_hero_backdrop_image")
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to NetflixBlack.copy(alpha = 0.45f),
                            0.25f to Color.Transparent,
                            0.65f to NetflixBlack.copy(alpha = 0.42f),
                            1.0f to NetflixBlack
                        )
                    )
            )

            Box(
                modifier = Modifier
                    .size(56.dp)
                    .align(Alignment.Center)
                    .focusProperties { canFocus = false }
                    .clip(CircleShape)
                    .background(NetflixBlack.copy(alpha = 0.62f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onPlayMain(false) }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "Avvia Streaming",
                    tint = NetflixWhite,
                    modifier = Modifier.size(34.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .testTag("detail_hero_info_panel"),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(13.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(NetflixRed)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (currentItem.isSeries) "SERIE TV" else "FILM",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 1.4.sp,
                    color = NetflixLightGray
                )
            }

            Text(
                text = currentItem.title,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.ExtraBold
                ),
                color = NetflixWhite,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("detail_hero_title")
            )

            DetailMetadataLine(
                currentItem = currentItem,
                details = details,
                modifier = Modifier.testTag("detail_hero_metadata")
            )

            if (savedProgress != null && savedProgress.startSeconds > 0L) {
                DetailResumeProgressStrip(
                    savedProgress = savedProgress,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Pulsante principale Play/Riprendi a piena larghezza su mobile + azioni secondarie sotto
            NetflixHeroActionButton(
                icon = Icons.Default.PlayArrow,
                label = buildPrimaryPlayLabel(
                    isSeries = currentItem.isSeries,
                    hasResumeProgress = hasResumeProgress,
                    savedProgress = savedProgress
                ),
                contentDescription = buildPrimaryPlayContentDescription(currentItem.isSeries, savedProgress),
                isPrimary = true,
                focusRequester = playFocusRequester,
                upFocusRequester = topReturnTarget,
                downFocusRequester = if (currentItem.isSeries) episodesFocusRequester else trailerFocusRequester,
                rightFocusRequester = if (currentItem.isSeries) episodesFocusRequester else trailerFocusRequester,
                onFocusChange = onPlayFocusChange,
                testTag = "detail_play_button",
                modifier = Modifier.fillMaxWidth(),
                onClick = { onPlayMain(false) }
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (currentItem.isSeries) {
                    NetflixHeroActionButton(
                        icon = Icons.AutoMirrored.Filled.List,
                        label = "Episodi",
                        contentDescription = "Visualizza episodi",
                        isPrimary = false,
                        focusRequester = episodesFocusRequester,
                        upFocusRequester = playFocusRequester,
                        downFocusRequester = downTargetFromActions,
                        leftFocusRequester = playFocusRequester,
                        rightFocusRequester = watchlistFocusRequester,
                        onDownKey = onDownKeyFromActions,
                        onFocusChange = onSecondaryFocusChange,
                        testTag = "detail_episodes_button",
                        onClick = onOpenEpisodes
                    )
                }

                if (!currentItem.isSeries) {
                    NetflixHeroActionButton(
                        icon = Icons.Default.SmartDisplay,
                        label = "Trailer",
                        contentDescription = "Guarda Trailer su YouTube",
                        isPrimary = false,
                        focusRequester = trailerFocusRequester,
                        upFocusRequester = playFocusRequester,
                        downFocusRequester = downTargetFromActions,
                        leftFocusRequester = playFocusRequester,
                        rightFocusRequester = watchlistFocusRequester,
                        onDownKey = onDownKeyFromActions,
                        onFocusChange = onTrailerFocusChange,
                        testTag = "detail_watch_trailer_button",
                        onClick = onOpenTrailer
                    )
                }

                NetflixHeroActionButton(
                    icon = if (isInWatchlist) Icons.Default.Check else Icons.Default.Add,
                    label = if (isInWatchlist) "Nei preferiti" else "Preferiti",
                    contentDescription = if (isInWatchlist) "Rimuovi dai Preferiti" else "Aggiungi ai Preferiti",
                    isPrimary = false,
                    isActive = isInWatchlist,
                    focusRequester = watchlistFocusRequester,
                    upFocusRequester = playFocusRequester,
                    downFocusRequester = downTargetFromActions,
                    leftFocusRequester = if (currentItem.isSeries) episodesFocusRequester else trailerFocusRequester,
                    rightFocusRequester = when {
                        currentItem.isSeries -> trailerFocusRequester
                        hasResumeProgress -> restartFocusRequester
                        else -> null
                    },
                    onDownKey = onDownKeyFromActions,
                    onFocusChange = onSecondaryFocusChange,
                    testTag = "detail_watchlist_button",
                    onClick = onToggleWatchlist
                )

                if (currentItem.isSeries) {
                    NetflixHeroActionButton(
                        icon = Icons.Default.SmartDisplay,
                        label = "Trailer",
                        contentDescription = "Guarda Trailer su YouTube",
                        isPrimary = false,
                        focusRequester = trailerFocusRequester,
                        upFocusRequester = playFocusRequester,
                        downFocusRequester = downTargetFromActions,
                        leftFocusRequester = watchlistFocusRequester,
                        rightFocusRequester = if (hasResumeProgress) restartFocusRequester else null,
                        onDownKey = onDownKeyFromActions,
                        onFocusChange = onTrailerFocusChange,
                        testTag = "detail_watch_trailer_button",
                        onClick = onOpenTrailer
                    )
                }

                if (hasResumeProgress) {
                    NetflixHeroActionButton(
                        icon = Icons.Default.Replay,
                        label = "Dall'inizio",
                        contentDescription = "Riproduci dall'inizio",
                        isPrimary = false,
                        focusRequester = restartFocusRequester,
                        upFocusRequester = playFocusRequester,
                        downFocusRequester = downTargetFromActions,
                        leftFocusRequester = if (currentItem.isSeries) trailerFocusRequester else watchlistFocusRequester,
                        onDownKey = onDownKeyFromActions,
                        onFocusChange = onSecondaryFocusChange,
                        testTag = "detail_restart_button",
                        onClick = { onPlayMain(true) }
                    )
                }
            }

            if (currentItem.overview.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = currentItem.overview,
                        style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                        color = NetflixWhite.copy(alpha = 0.90f),
                        maxLines = if (isOverviewExpanded) Int.MAX_VALUE else 3,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = { layoutResult ->
                            if (!isOverviewExpanded) {
                                canExpandOverview = layoutResult.hasVisualOverflow
                            }
                        },
                        modifier = Modifier.testTag("detail_short_overview")
                    )
                    if (canExpandOverview || isOverviewExpanded) {
                        Text(
                            text = if (isOverviewExpanded) "Mostra meno" else "Mostra tutto",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = NetflixLightGray,
                            modifier = Modifier
                                .clickable { isOverviewExpanded = !isOverviewExpanded }
                                .padding(vertical = 2.dp)
                                .testTag("detail_overview_expand_toggle")
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailMetadataLine(
    currentItem: MediaItem,
    details: MediaDetails?,
    modifier: Modifier = Modifier
) {
    val genresLabel = remember(details?.genres) {
        details?.genres?.take(3)?.joinToString(" · ")
    }
    val formattedVote = remember(currentItem.voteAverage) {
        if (currentItem.voteAverage > 0.0) {
            String.format(Locale.US, "%.1f", currentItem.voteAverage)
        } else {
            null
        }
    }
    val seasonsLabel = remember(currentItem.isSeries, details?.numberOfSeasons, details?.seasons) {
        if (!currentItem.isSeries) {
            null
        } else {
            val count = details?.numberOfSeasons?.takeIf { it > 0 }
                ?: details?.seasons?.size?.takeIf { it > 0 }
                ?: 0
            when {
                count == 1 -> "1 Stagione"
                count > 1 -> "$count Stagioni"
                else -> null
            }
        }
    }
    val runtimeLabel = remember(currentItem.isSeries, details?.runtimeMinutes) {
        if (currentItem.isSeries) {
            null
        } else {
            details?.runtimeMinutes?.takeIf { it > 0 }?.let { formatDetailRuntime(it) }
        }
    }

    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "${currentItem.matchPercentage}% Compatibile",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = NetflixMatchGreen,
            modifier = Modifier.align(Alignment.CenterVertically)
        )

        if (currentItem.releaseYear.isNotBlank()) {
            MetadataDotSeparator(modifier = Modifier.align(Alignment.CenterVertically))
            Text(
                text = currentItem.releaseYear,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = NetflixWhite.copy(alpha = 0.88f),
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        }

        if (formattedVote != null) {
            MetadataDotSeparator(modifier = Modifier.align(Alignment.CenterVertically))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.align(Alignment.CenterVertically)
            ) {
                Icon(
                    imageVector = Icons.Default.Star,
                    contentDescription = "Valutazione TMDB",
                    tint = NetflixGold,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = formattedVote,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = NetflixWhite.copy(alpha = 0.92f)
                )
            }
        }

        if (runtimeLabel != null) {
            MetadataDotSeparator(modifier = Modifier.align(Alignment.CenterVertically))
            Text(
                text = runtimeLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = NetflixWhite.copy(alpha = 0.88f),
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        } else if (seasonsLabel != null) {
            MetadataDotSeparator(modifier = Modifier.align(Alignment.CenterVertically))
            Text(
                text = seasonsLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Medium,
                color = NetflixWhite.copy(alpha = 0.88f),
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        }

        if (!genresLabel.isNullOrBlank()) {
            MetadataDotSeparator(modifier = Modifier.align(Alignment.CenterVertically))
            Text(
                text = genresLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Normal,
                color = NetflixLightGray,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        }

        Surface(
            color = NetflixElevatedSurface.copy(alpha = 0.72f),
            shape = RoundedCornerShape(4.dp),
            border = BorderStroke(1.dp, NetflixWhite.copy(alpha = 0.16f)),
            modifier = Modifier.align(Alignment.CenterVertically)
        ) {
            Text(
                text = "HD",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = NetflixWhite.copy(alpha = 0.92f),
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun MetadataDotSeparator(modifier: Modifier = Modifier) {
    Text(
        text = "•",
        style = MaterialTheme.typography.labelLarge,
        color = NetflixMutedGray,
        modifier = modifier
    )
}

@Composable
private fun DetailResumeProgressStrip(
    savedProgress: WatchProgressEntity,
    modifier: Modifier = Modifier
) {
    val epPrefix = if (savedProgress.seasonNumber != null && savedProgress.episodeNumber != null) {
        "S${savedProgress.seasonNumber}:E${savedProgress.episodeNumber} · "
    } else {
        ""
    }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${epPrefix}Riprendi da ${formatSecondsToMmSs(savedProgress.startSeconds)}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = NetflixWhite.copy(alpha = 0.92f)
            )
            val remainingMin = savedProgress.remainingMinutes
            if (remainingMin > 0) {
                Text(
                    text = "${remainingMin} min rimanenti",
                    style = MaterialTheme.typography.labelSmall,
                    color = NetflixLightGray
                )
            }
        }
        LinearProgressIndicator(
            progress = { savedProgress.progressFraction },
            color = NetflixRed,
            trackColor = NetflixWhite.copy(alpha = 0.22f),
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
        )
    }
}

@Composable
private fun DetailHeroActionBar(
    isSeries: Boolean,
    hasResumeProgress: Boolean,
    savedProgress: WatchProgressEntity?,
    isInWatchlist: Boolean,
    playFocusRequester: FocusRequester,
    episodesFocusRequester: FocusRequester,
    trailerFocusRequester: FocusRequester,
    watchlistFocusRequester: FocusRequester,
    restartFocusRequester: FocusRequester,
    topReturnTarget: FocusRequester,
    downTargetFromActions: FocusRequester?,
    onDownKeyFromActions: (KeyEvent) -> Boolean,
    onPlayFocusChange: (Boolean) -> Unit,
    onTrailerFocusChange: (Boolean) -> Unit,
    onSecondaryFocusChange: (Boolean) -> Unit,
    onPlayMain: (restartFromZero: Boolean) -> Unit,
    onOpenEpisodes: () -> Unit,
    onOpenTrailer: () -> Unit,
    onToggleWatchlist: () -> Unit
) {
    val primaryLabel = buildPrimaryPlayLabel(
        isSeries = isSeries,
        hasResumeProgress = hasResumeProgress,
        savedProgress = savedProgress
    )
    val primaryContentDesc = buildPrimaryPlayContentDescription(isSeries, savedProgress)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .focusGroup(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSeries) {
            // Serie TV: 1. Riproduci/Riprendi -> 2. Episodi -> 3. Preferiti -> 4. Trailer -> (5. Dall'inizio)
            NetflixHeroActionButton(
                icon = Icons.Default.PlayArrow,
                label = primaryLabel,
                contentDescription = primaryContentDesc,
                isPrimary = true,
                focusRequester = playFocusRequester,
                upFocusRequester = topReturnTarget,
                downFocusRequester = downTargetFromActions,
                leftFocusRequester = null,
                rightFocusRequester = episodesFocusRequester,
                lockHorizontalRow = true,
                onDownKey = onDownKeyFromActions,
                onFocusChange = onPlayFocusChange,
                testTag = "detail_play_button",
                onClick = { onPlayMain(false) }
            )

            NetflixHeroActionButton(
                icon = Icons.AutoMirrored.Filled.List,
                label = "Episodi",
                contentDescription = "Visualizza episodi",
                isPrimary = false,
                focusRequester = episodesFocusRequester,
                upFocusRequester = topReturnTarget,
                downFocusRequester = downTargetFromActions,
                leftFocusRequester = playFocusRequester,
                rightFocusRequester = watchlistFocusRequester,
                lockHorizontalRow = true,
                onDownKey = onDownKeyFromActions,
                onFocusChange = onSecondaryFocusChange,
                testTag = "detail_episodes_button",
                onClick = onOpenEpisodes
            )

            NetflixHeroActionButton(
                icon = if (isInWatchlist) Icons.Default.Check else Icons.Default.Add,
                label = if (isInWatchlist) "Nei preferiti" else "Preferiti",
                contentDescription = if (isInWatchlist) "Rimuovi dai Preferiti" else "Aggiungi ai Preferiti",
                isPrimary = false,
                isActive = isInWatchlist,
                focusRequester = watchlistFocusRequester,
                upFocusRequester = topReturnTarget,
                downFocusRequester = downTargetFromActions,
                leftFocusRequester = episodesFocusRequester,
                rightFocusRequester = trailerFocusRequester,
                lockHorizontalRow = true,
                onDownKey = onDownKeyFromActions,
                onFocusChange = onSecondaryFocusChange,
                testTag = "detail_watchlist_button",
                onClick = onToggleWatchlist
            )

            NetflixHeroActionButton(
                icon = Icons.Default.SmartDisplay,
                label = "Trailer",
                contentDescription = "Guarda Trailer su YouTube",
                isPrimary = false,
                focusRequester = trailerFocusRequester,
                upFocusRequester = topReturnTarget,
                downFocusRequester = downTargetFromActions,
                leftFocusRequester = watchlistFocusRequester,
                rightFocusRequester = if (hasResumeProgress) restartFocusRequester else null,
                lockHorizontalRow = true,
                onDownKey = onDownKeyFromActions,
                onFocusChange = onTrailerFocusChange,
                testTag = "detail_watch_trailer_button",
                onClick = onOpenTrailer
            )

            if (hasResumeProgress) {
                NetflixHeroActionButton(
                    icon = Icons.Default.Replay,
                    label = "Dall'inizio",
                    contentDescription = "Riproduci dall'inizio",
                    isPrimary = false,
                    focusRequester = restartFocusRequester,
                    upFocusRequester = topReturnTarget,
                    downFocusRequester = downTargetFromActions,
                    leftFocusRequester = trailerFocusRequester,
                    rightFocusRequester = null,
                    lockHorizontalRow = true,
                    onDownKey = onDownKeyFromActions,
                    onFocusChange = onSecondaryFocusChange,
                    testTag = "detail_restart_button",
                    onClick = { onPlayMain(true) }
                )
            }
        } else {
            // Film: 1. Riproduci/Riprendi -> 2. Trailer -> 3. Preferiti -> (4. Dall'inizio)
            NetflixHeroActionButton(
                icon = Icons.Default.PlayArrow,
                label = primaryLabel,
                contentDescription = primaryContentDesc,
                isPrimary = true,
                focusRequester = playFocusRequester,
                upFocusRequester = topReturnTarget,
                downFocusRequester = downTargetFromActions,
                leftFocusRequester = null,
                rightFocusRequester = trailerFocusRequester,
                lockHorizontalRow = true,
                onDownKey = onDownKeyFromActions,
                onFocusChange = onPlayFocusChange,
                testTag = "detail_play_button",
                onClick = { onPlayMain(false) }
            )

            NetflixHeroActionButton(
                icon = Icons.Default.SmartDisplay,
                label = "Trailer",
                contentDescription = "Guarda Trailer su YouTube",
                isPrimary = false,
                focusRequester = trailerFocusRequester,
                upFocusRequester = topReturnTarget,
                downFocusRequester = downTargetFromActions,
                leftFocusRequester = playFocusRequester,
                rightFocusRequester = watchlistFocusRequester,
                lockHorizontalRow = true,
                onDownKey = onDownKeyFromActions,
                onFocusChange = onTrailerFocusChange,
                testTag = "detail_watch_trailer_button",
                onClick = onOpenTrailer
            )

            NetflixHeroActionButton(
                icon = if (isInWatchlist) Icons.Default.Check else Icons.Default.Add,
                label = if (isInWatchlist) "Nei preferiti" else "Preferiti",
                contentDescription = if (isInWatchlist) "Rimuovi dai Preferiti" else "Aggiungi ai Preferiti",
                isPrimary = false,
                isActive = isInWatchlist,
                focusRequester = watchlistFocusRequester,
                upFocusRequester = topReturnTarget,
                downFocusRequester = downTargetFromActions,
                leftFocusRequester = trailerFocusRequester,
                rightFocusRequester = if (hasResumeProgress) restartFocusRequester else null,
                lockHorizontalRow = true,
                onDownKey = onDownKeyFromActions,
                onFocusChange = onSecondaryFocusChange,
                testTag = "detail_watchlist_button",
                onClick = onToggleWatchlist
            )

            if (hasResumeProgress) {
                NetflixHeroActionButton(
                    icon = Icons.Default.Replay,
                    label = "Dall'inizio",
                    contentDescription = "Riproduci dall'inizio",
                    isPrimary = false,
                    focusRequester = restartFocusRequester,
                    upFocusRequester = topReturnTarget,
                    downFocusRequester = downTargetFromActions,
                    leftFocusRequester = watchlistFocusRequester,
                    rightFocusRequester = null,
                    lockHorizontalRow = true,
                    onDownKey = onDownKeyFromActions,
                    onFocusChange = onSecondaryFocusChange,
                    testTag = "detail_restart_button",
                    onClick = { onPlayMain(true) }
                )
            }
        }
    }
}

private fun buildPrimaryPlayLabel(
    isSeries: Boolean,
    hasResumeProgress: Boolean,
    savedProgress: WatchProgressEntity?
): String {
    return if (hasResumeProgress && savedProgress != null) {
        if (isSeries && savedProgress.seasonNumber != null && savedProgress.episodeNumber != null) {
            "Riprendi S${savedProgress.seasonNumber}:E${savedProgress.episodeNumber}"
        } else {
            "Riprendi"
        }
    } else {
        "Riproduci"
    }
}

private fun buildPrimaryPlayContentDescription(
    isSeries: Boolean,
    savedProgress: WatchProgressEntity?
): String {
    return if (savedProgress != null && savedProgress.startSeconds > 0L) {
        val epPrefix = if (savedProgress.seasonNumber != null && savedProgress.episodeNumber != null) {
            "S${savedProgress.seasonNumber}:E${savedProgress.episodeNumber} "
        } else {
            ""
        }
        "Riprendi ${epPrefix}da ${savedProgress.startMinutes} min"
    } else if (isSeries) {
        "Riproduci S1:E1"
    } else {
        "Riproduci Ora"
    }
}

@Composable
internal fun NetflixHeroActionButton(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    isPrimary: Boolean,
    isActive: Boolean = false,
    focusRequester: FocusRequester? = null,
    upFocusRequester: FocusRequester? = null,
    downFocusRequester: FocusRequester? = null,
    leftFocusRequester: FocusRequester? = null,
    rightFocusRequester: FocusRequester? = null,
    lockHorizontalRow: Boolean = false,
    onDownKey: ((KeyEvent) -> Boolean)? = null,
    onFocusChange: ((Boolean) -> Unit)? = null,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    var isFocused by remember { mutableStateOf(false) }
    val buttonShape = RoundedCornerShape(6.dp)

    val containerColor by animateColorAsState(
        targetValue = when {
            isPrimary -> NetflixWhite
            isActive -> NetflixMatchGreen.copy(alpha = 0.22f)
            isFocused -> Color(0xFF343440).copy(alpha = 0.96f)
            else -> NetflixCardSurface.copy(alpha = 0.86f)
        },
        animationSpec = tween(durationMillis = 110, easing = LinearOutSlowInEasing),
        label = "detailActionBg"
    )
    val contentColor = when {
        isPrimary -> NetflixBlack
        isActive -> NetflixMatchGreen
        else -> NetflixWhite
    }
    val unfocusedBorder = when {
        isPrimary -> Color.Transparent
        isActive -> NetflixMatchGreen.copy(alpha = 0.65f)
        else -> NetflixWhite.copy(alpha = 0.18f)
    }
    val focusedBorder = if (isPrimary) NetflixRed else NetflixWhite

    Surface(
        color = containerColor,
        shape = buttonShape,
        border = if (unfocusedBorder != Color.Transparent) BorderStroke(1.dp, unfocusedBorder) else null,
        modifier = modifier
            .heightIn(min = 48.dp)
            .safeFocusRequester(focusRequester)
            .onPreviewKeyEvent { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown) {
                    when (keyEvent.key) {
                        Key.DirectionUp -> upFocusRequester.safeRequestFocus()
                        Key.DirectionDown -> {
                            if (onDownKey != null) {
                                onDownKey.invoke(keyEvent)
                            } else {
                                downFocusRequester?.safeRequestFocus() ?: true
                            }
                        }
                        Key.DirectionLeft -> {
                            if (leftFocusRequester != null) {
                                leftFocusRequester.safeRequestFocus()
                            } else {
                                lockHorizontalRow
                            }
                        }
                        Key.DirectionRight -> {
                            if (rightFocusRequester != null) {
                                rightFocusRequester.safeRequestFocus()
                            } else {
                                lockHorizontalRow
                            }
                        }
                        else -> false
                    }
                } else {
                    false
                }
            }
            .focusProperties {
                upFocusRequester.takeIfAttached()?.let { up = it }
                if (onDownKey == null) {
                    downFocusRequester.takeIfAttached()?.let { down = it }
                }
                leftFocusRequester.takeIfAttached()?.let { left = it }
                rightFocusRequester.takeIfAttached()?.let { right = it }
            }
            .tvFocusableControl(
                shape = buttonShape,
                focusedScale = 1.05f,
                focusedBorderColor = focusedBorder,
                unfocusedBorderColor = Color.Transparent,
                borderWidth = 2.5.dp,
                focusTag = testTag,
                onFocusChange = { focused ->
                    isFocused = focused
                    onFocusChange?.invoke(focused)
                },
                onClick = onClick
            )
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(
                PaddingValues(
                    horizontal = if (isPrimary) 22.dp else 16.dp,
                    vertical = 11.dp
                )
            )
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = contentColor,
                modifier = Modifier.size(if (isPrimary) 24.dp else 20.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isPrimary || isFocused) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
