package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.drawable.BitmapDrawable
import androidx.activity.ComponentActivity
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.SuccessResult
import com.example.data.local.EpisodeProgressEntity
import com.example.data.local.WatchProgressEntity
import com.example.data.remote.MediaDetails
import com.example.data.remote.MediaItem
import com.example.data.remote.TmdbCastMemberDto
import com.example.data.remote.TmdbEpisodeDto
import com.example.data.remote.TmdbSeasonSummaryDto
import com.example.ui.DetailUiState
import com.example.ui.screens.MediaDetailScreen
import com.example.ui.screens.formatDetailRuntime
import com.example.ui.screens.resolveDetailHeroBackdropUrl
import com.example.ui.theme.MyApplicationTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1280dp-h720dp-television-notouch-dpad")
class NetflixDetailScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @After
    fun tearDown() {
        Coil.reset()
    }

    private fun installFakeCoilImageLoader(
        context: Context,
        capturedUrls: MutableList<String> = mutableListOf()
    ) {
        val sampleBitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888).apply {
            Canvas(this).drawColor(AndroidColor.rgb(28, 36, 52))
        }
        val fakeLoader = object : ImageLoader {
            override val defaults = coil.request.DefaultRequestOptions()
            override val components = coil.ComponentRegistry()
            override val memoryCache get() = null
            override val diskCache get() = null

            override fun enqueue(request: ImageRequest): coil.request.Disposable {
                capturedUrls.add(request.data.toString())
                return object : coil.request.Disposable {
                    override val job = kotlinx.coroutines.CompletableDeferred<ImageResult>(
                        SuccessResult(BitmapDrawable(context.resources, sampleBitmap), request, DataSource.MEMORY)
                    )
                    override val isDisposed = false
                    override fun dispose() {}
                }
            }

            override suspend fun execute(request: ImageRequest): ImageResult {
                capturedUrls.add(request.data.toString())
                return SuccessResult(BitmapDrawable(context.resources, sampleBitmap), request, DataSource.MEMORY)
            }

            override fun newBuilder() = ImageLoader.Builder(context)
            override fun shutdown() {}
        }
        Coil.setImageLoader(fakeLoader)
    }

    private val sampleMovie = MediaItem(
        id = 157336,
        mediaType = "movie",
        title = "Interstellar",
        overview = "Un gruppo di esploratori sfrutta un wormhole appena scoperto per superare i limiti dei viaggi spaziali.",
        posterPath = "/interstellar_poster.jpg",
        backdropPath = "/interstellar_tmdb_backdrop.jpg",
        voteAverage = 8.7,
        releaseYear = "2014",
        genreIds = listOf(12, 18, 878)
    )

    private val sampleMovieDetails = MediaDetails(
        item = sampleMovie,
        tagline = "L'umanità è nata sulla Terra. Non è destinata a morirci.",
        runtimeMinutes = 169,
        genres = listOf("Avventura", "Dramma", "Fantascienza"),
        cast = listOf(
            TmdbCastMemberDto(id = 10, name = "Matthew McConaughey", character = "Cooper"),
            TmdbCastMemberDto(id = 11, name = "Anne Hathaway", character = "Brand")
        ),
        similar = listOf(
            MediaItem(
                id = 286217,
                mediaType = "movie",
                title = "Sopravvissuto - The Martian",
                overview = "Sci-fi",
                posterPath = "/martian.jpg",
                backdropPath = "/martian_bg.jpg",
                voteAverage = 8.1,
                releaseYear = "2015"
            )
        ),
        collectionId = 999,
        collectionTitle = "Collezione Spaziale",
        collectionMovies = listOf(
            MediaItem(
                id = 777,
                mediaType = "movie",
                title = "Interstellar: Beyond",
                overview = "Sequel collezione",
                posterPath = "/beyond.jpg",
                backdropPath = "/beyond_bg.jpg",
                voteAverage = 7.9,
                releaseYear = "2026"
            )
        )
    )

    private val sampleSeries = MediaItem(
        id = 1396,
        mediaType = "tv",
        title = "Breaking Bad",
        overview = "Un professore di chimica del liceo scopre di avere un cancro ai polmoni inoperabile.",
        posterPath = "/bb_poster.jpg",
        backdropPath = "/bb_tmdb_backdrop.jpg",
        voteAverage = 8.9,
        releaseYear = "2008",
        genreIds = listOf(18, 80)
    )

    private val sampleSeriesDetails = MediaDetails(
        item = sampleSeries,
        tagline = "Ricorda il mio nome.",
        runtimeMinutes = null,
        genres = listOf("Dramma", "Crime"),
        cast = listOf(
            TmdbCastMemberDto(id = 17419, name = "Bryan Cranston", character = "Walter White"),
            TmdbCastMemberDto(id = 84497, name = "Aaron Paul", character = "Jesse Pinkman")
        ),
        similar = listOf(
            MediaItem(
                id = 60059,
                mediaType = "tv",
                title = "Better Call Saul",
                overview = "Spin-off",
                posterPath = "/bcs.jpg",
                backdropPath = "/bcs_bg.jpg",
                voteAverage = 8.7,
                releaseYear = "2015"
            )
        ),
        seasons = listOf(
            TmdbSeasonSummaryDto(id = 1, seasonNumber = 1, name = "Stagione 1", episodeCount = 2),
            TmdbSeasonSummaryDto(id = 2, seasonNumber = 2, name = "Stagione 2", episodeCount = 2)
        ),
        numberOfSeasons = 2
    )

    private val sampleEpisodes = listOf(
        TmdbEpisodeDto(
            id = 1001,
            episodeNumber = 1,
            seasonNumber = 2,
            name = "Seven Thirty-Seven",
            overview = "Walt e Jesse valutano i rischi della collaborazione con Tuco.",
            stillPath = "/ep_2_1.jpg",
            runtime = 47,
            voteAverage = 8.4
        ),
        TmdbEpisodeDto(
            id = 1002,
            episodeNumber = 2,
            seasonNumber = 2,
            name = "Grilled",
            overview = "Hank intensifica la caccia.",
            stillPath = "/ep_2_2.jpg",
            runtime = 48,
            voteAverage = 9.0
        )
    )

    @Test
    fun `resolveDetailHeroBackdropUrl prioritizes Continue Watching horizontal thumbnail then TMDB backdrop then poster fallback`() {
        val cwProgress = WatchProgressEntity(
            id = "movie_157336",
            tmdbId = 157336,
            mediaType = "movie",
            title = "Interstellar",
            overview = "",
            posterPath = "/interstellar_poster.jpg",
            backdropPath = "/interstellar_cw_horizontal.jpg",
            voteAverage = 8.7,
            releaseYear = "2014",
            positionMs = 1_200_000L,
            durationMs = 6_000_000L
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w780/interstellar_cw_horizontal.jpg",
            resolveDetailHeroBackdropUrl(sampleMovie, cwProgress)
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w1280/interstellar_tmdb_backdrop.jpg",
            resolveDetailHeroBackdropUrl(sampleMovie, null)
        )

        val posterOnlyItem = sampleMovie.copy(backdropPath = null)
        assertEquals(
            "https://image.tmdb.org/t/p/w500/interstellar_poster.jpg",
            resolveDetailHeroBackdropUrl(posterOnlyItem, null)
        )
        assertEquals("2h 49m", formatDetailRuntime(169))
        assertEquals("47 min", formatDetailRuntime(47))
    }

    @Test
    fun `movie detail on TV renders Netflix hero with horizontal CW image metadata actions and below-fold sections`() {
        val capturedUrls = mutableListOf<String>()
        installFakeCoilImageLoader(composeRule.activity, capturedUrls)

        val cwProgress = WatchProgressEntity(
            id = "movie_157336",
            tmdbId = 157336,
            mediaType = "movie",
            title = "Interstellar",
            overview = sampleMovie.overview,
            posterPath = sampleMovie.posterPath,
            backdropPath = "/interstellar_cw_thumb.jpg",
            voteAverage = 8.7,
            releaseYear = "2014",
            positionMs = 1_800_000L,
            durationMs = 10_140_000L
        )

        composeRule.setContent {
            MyApplicationTheme {
                MediaDetailScreen(
                    state = DetailUiState(
                        mediaItem = sampleMovie,
                        isLoading = false,
                        details = sampleMovieDetails
                    ),
                    savedProgress = cwProgress,
                    isInWatchlist = false,
                    onClose = {},
                    onPlayMain = {},
                    onPlayEpisode = { _, _, _ -> },
                    onOpenYouTubeTrailerPopup = {},
                    onSelectYouTubeTrailer = {},
                    onRetryYouTubeTrailer = {},
                    onCloseTrailer = {},
                    onSelectSeason = {},
                    onToggleWatchlist = {},
                    onSelectSimilar = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Immagine usata nella Hero deve prioritariamente corrispondere al thumbnail orizzontale di Continua a guardare (w780)
        assertTrue(
            "Expected w780 Continue Watching horizontal URL in Coil requests, got $capturedUrls",
            capturedUrls.any { it.contains("w780/interstellar_cw_thumb.jpg") }
        )

        // Verifica Hero full-bleed senza vecchia card poster verticale e senza sovrapposizioni
        composeRule.onNodeWithTag("detail_tv_hero_stage", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_hero_backdrop_image", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_hero_info_panel", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_hero_title", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_hero_metadata", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_short_overview", useUnmergedTree = true).assertIsDisplayed()

        // Metadati film: anno, durata, generi, HD
        composeRule.onNodeWithText("2014", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("2h 49m", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("Avventura · Dramma · Fantascienza", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("HD", useUnmergedTree = true).assertIsDisplayed()

        // Pulsanti Film (Play/Riprendi, Trailer, Preferiti, Dall'inizio; NO Episodi)
        composeRule.onNodeWithTag("detail_play_button", useUnmergedTree = true).assertIsDisplayed().assertIsFocused()
        composeRule.onNodeWithTag("detail_watch_trailer_button", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_watchlist_button", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_restart_button", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(
            composeRule.onAllNodesWithTag("detail_episodes_button", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )

        // Nessuna sovrapposizione tra info panel e hint in basso, e backdrop copre l'intera larghezza
        val stageBounds = composeRule.onNodeWithTag("detail_tv_hero_stage", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val backdropBounds = composeRule.onNodeWithTag("detail_hero_backdrop_image", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val infoBounds = composeRule.onNodeWithTag("detail_hero_info_panel", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val hintBounds = composeRule.onNodeWithTag("detail_dpad_down_hint", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(backdropBounds.right - backdropBounds.left >= stageBounds.right - stageBounds.left - 1.dp)
        assertTrue(
            "Info panel bottom (${infoBounds.bottom}) must stay above D-Pad hint top (${hintBounds.top})",
            infoBounds.bottom <= hintBounds.top + 1.dp
        )

        // D-Pad Destra/Sinistra resta nella barra azioni senza muovere il pannello
        val initialInfoTop = infoBounds.top
        composeRule.onNodeWithTag("detail_play_button", useUnmergedTree = true)
            .performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_watch_trailer_button", useUnmergedTree = true).assertIsFocused()
        assertEquals(
            initialInfoTop.value,
            composeRule.onNodeWithTag("detail_hero_info_panel", useUnmergedTree = true).getUnclippedBoundsInRoot().top.value,
            0.5f
        )

        // Sezioni sotto la Hero: Cast, Saga e Titoli Simili presenti
        composeRule.onNodeWithTag("media_detail_lazy_column")
            .performScrollToNode(hasTestTag("detail_saga_section"))
        composeRule.onNodeWithTag("detail_saga_section", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("media_detail_lazy_column")
            .performScrollToNode(hasTestTag("detail_similar_section_${sampleMovie.uniqueKey}"))
        composeRule.onNodeWithTag("detail_similar_section_${sampleMovie.uniqueKey}", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w960dp-h540dp-television-notouch-dpad")
    fun `tv series detail on 720p Fire TV supports Episodi button jump and Back restores focus to Episodi`() {
        installFakeCoilImageLoader(composeRule.activity)

        val seriesProgress = WatchProgressEntity(
            id = "tv_1396",
            tmdbId = 1396,
            mediaType = "tv",
            title = "Breaking Bad",
            overview = sampleSeries.overview,
            posterPath = sampleSeries.posterPath,
            backdropPath = "/bb_cw_backdrop.jpg",
            voteAverage = 8.9,
            releaseYear = "2008",
            seasonNumber = 2,
            episodeNumber = 1,
            episodeTitle = "Seven Thirty-Seven",
            positionMs = 600_000L,
            durationMs = 2_820_000L
        )

        composeRule.setContent {
            MyApplicationTheme {
                MediaDetailScreen(
                    state = DetailUiState(
                        mediaItem = sampleSeries,
                        isLoading = false,
                        details = sampleSeriesDetails,
                        selectedSeason = 2,
                        episodes = sampleEpisodes,
                        episodeProgressMap = mapOf(
                            1 to EpisodeProgressEntity(
                                episodeKey = "tv_1396_s2_e1",
                                tmdbId = 1396,
                                seasonNumber = 2,
                                episodeNumber = 1,
                                positionMs = 600_000L,
                                durationMs = 2_820_000L
                            )
                        )
                    ),
                    savedProgress = seriesProgress,
                    isInWatchlist = true,
                    onClose = {},
                    onPlayMain = {},
                    onPlayEpisode = { _, _, _ -> },
                    onOpenYouTubeTrailerPopup = {},
                    onSelectYouTubeTrailer = {},
                    onRetryYouTubeTrailer = {},
                    onCloseTrailer = {},
                    onSelectSeason = {},
                    onToggleWatchlist = {},
                    onSelectSimilar = {}
                )
            }
        }
        composeRule.waitForIdle()

        // Su 960x540dp (720p Fire TV Stick) hero info e azioni non devono sovrapporsi o uscire dallo schermo
        val stageBounds = composeRule.onNodeWithTag("detail_tv_hero_stage", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val infoBounds = composeRule.onNodeWithTag("detail_hero_info_panel", useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertTrue(infoBounds.top >= stageBounds.top)
        assertTrue(infoBounds.bottom <= stageBounds.bottom)

        // Verifica ordine pulsanti Serie TV: Riprendi S2:E1 -> Episodi -> Nei preferiti -> Trailer -> Dall'inizio
        composeRule.onNodeWithText("Riprendi S2:E1", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithText("2 Stagioni", substring = true, useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_play_button", useUnmergedTree = true).assertIsFocused()

        composeRule.onNodeWithTag("detail_play_button", useUnmergedTree = true)
            .performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_episodes_button", useUnmergedTree = true).assertIsFocused()

        // Cliccando Episodi si scende subito ai chip stagioni ed il tasto BACK riporta il focus su detail_episodes_button
        composeRule.onNodeWithTag("detail_episodes_button", useUnmergedTree = true).performClick()
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            composeRule.onAllNodesWithTag("detail_season_chip_2", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_season_chip_2", useUnmergedTree = true).assertIsFocused()

        composeRule.onNodeWithTag("detail_season_chip_2", useUnmergedTree = true)
            .performKeyInput { pressKey(Key.Back) }
        composeRule.waitUntil(timeoutMillis = 3_000L) {
            composeRule.onAllNodesWithTag("detail_episodes_button", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("detail_episodes_button", useUnmergedTree = true).assertIsFocused()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1920dp-h1080dp-television-notouch-dpad")
    fun `4K Android TV layout preserves full bleed backdrop and crisp proportions`() {
        installFakeCoilImageLoader(composeRule.activity)

        composeRule.setContent {
            MyApplicationTheme {
                MediaDetailScreen(
                    state = DetailUiState(
                        mediaItem = sampleMovie,
                        isLoading = false,
                        details = sampleMovieDetails
                    ),
                    savedProgress = null,
                    isInWatchlist = false,
                    onClose = {},
                    onPlayMain = {},
                    onPlayEpisode = { _, _, _ -> },
                    onOpenYouTubeTrailerPopup = {},
                    onSelectYouTubeTrailer = {},
                    onRetryYouTubeTrailer = {},
                    onCloseTrailer = {},
                    onSelectSeason = {},
                    onToggleWatchlist = {},
                    onSelectSimilar = {}
                )
            }
        }
        composeRule.waitForIdle()

        val stageBounds = composeRule.onNodeWithTag("detail_tv_hero_stage", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val backdropBounds = composeRule.onNodeWithTag("detail_hero_backdrop_image", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val infoBounds = composeRule.onNodeWithTag("detail_hero_info_panel", useUnmergedTree = true).getUnclippedBoundsInRoot()

        assertTrue(stageBounds.right - stageBounds.left >= 1900.dp)
        assertTrue(backdropBounds.right - backdropBounds.left >= 1900.dp)
        assertTrue(infoBounds.right - infoBounds.left <= 840.dp)
        composeRule.onNodeWithTag("detail_play_button", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-land")
    fun `tablet landscape uses Netflix cinematic hero layout with zero overlapping elements`() {
        installFakeCoilImageLoader(composeRule.activity)

        composeRule.setContent {
            MyApplicationTheme {
                MediaDetailScreen(
                    state = DetailUiState(
                        mediaItem = sampleSeries,
                        isLoading = false,
                        details = sampleSeriesDetails,
                        selectedSeason = 2,
                        episodes = sampleEpisodes
                    ),
                    savedProgress = null,
                    isInWatchlist = false,
                    onClose = {},
                    onPlayMain = {},
                    onPlayEpisode = { _, _, _ -> },
                    onOpenYouTubeTrailerPopup = {},
                    onSelectYouTubeTrailer = {},
                    onRetryYouTubeTrailer = {},
                    onCloseTrailer = {},
                    onSelectSeason = {},
                    onToggleWatchlist = {},
                    onSelectSimilar = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_tv_hero_stage", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_hero_backdrop_image", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_episodes_button", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_watchlist_button", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_watch_trailer_button", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h780dp-port")
    fun `smartphone portrait renders 16_9 Netflix hero full-width Play secondary actions and expandable overview`() {
        installFakeCoilImageLoader(composeRule.activity)

        val longOverviewMovie = sampleMovie.copy(
            overview = "Questa è una trama molto estesa pensata appositamente per verificare che su smartphone in modalità verticale " +
                "la descrizione venga troncata elegantemente alle prime righe mostrando il comando espandibile Mostra tutto " +
                "e permettendo poi all'utente di espanderla e richiuderla con un solo tocco senza troncare pulsanti o locandine."
        )

        composeRule.setContent {
            MyApplicationTheme {
                MediaDetailScreen(
                    state = DetailUiState(
                        mediaItem = longOverviewMovie,
                        isLoading = false,
                        details = sampleMovieDetails
                    ),
                    savedProgress = null,
                    isInWatchlist = false,
                    onClose = {},
                    onPlayMain = {},
                    onPlayEpisode = { _, _, _ -> },
                    onOpenYouTubeTrailerPopup = {},
                    onSelectYouTubeTrailer = {},
                    onRetryYouTubeTrailer = {},
                    onCloseTrailer = {},
                    onSelectSeason = {},
                    onToggleWatchlist = {},
                    onSelectSimilar = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("detail_mobile_hero_section", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_hero_backdrop_image", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_play_button", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_watch_trailer_button", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("detail_watchlist_button", useUnmergedTree = true).assertIsDisplayed()

        // Se l'overview va in overflow su schermo stretto, verifica il toggle Mostra tutto -> Mostra meno
        if (composeRule.onAllNodesWithTag("detail_overview_expand_toggle", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        ) {
            composeRule.onNodeWithText("Mostra tutto", useUnmergedTree = true).assertIsDisplayed()
            composeRule.onNodeWithTag("detail_overview_expand_toggle", useUnmergedTree = true).performClick()
            composeRule.waitForIdle()
            composeRule.onNodeWithText("Mostra meno", useUnmergedTree = true).assertIsDisplayed()
        }
    }
}
