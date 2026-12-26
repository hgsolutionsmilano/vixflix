package com.example

import android.app.Application
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.DEFAULT_PRIMARY_PROFILE_ID
import com.example.data.local.VixFlixDatabase
import com.example.data.remote.MediaItem
import com.example.data.remote.TmdbGenreMap
import com.example.data.repository.CatalogFeed
import com.example.data.repository.VixFlixRepository
import com.example.ui.NavTab
import com.example.ui.VixFlixViewModel
import com.example.ui.components.DpadFocusObserverRegistry
import com.example.ui.components.NetflixHeroBanner
import com.example.ui.components.resolveHeroSliderCardImageUrl
import com.example.ui.screens.VixFlixAppScreen
import com.example.ui.screens.resolveHeroSliderItems
import com.example.ui.theme.MyApplicationTheme
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.Executors
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(
    sdk = [34],
    application = VixFlixApplication::class,
    qualifiers = "w960dp-h540dp-television-notouch-dpad"
)
@OptIn(ExperimentalTestApi::class)
class HeroSliderNavigationTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application
    private lateinit var server: FakeHeroSliderTmdbServer
    private lateinit var db: VixFlixDatabase

    @Before
    fun setUp() {
        DpadFocusObserverRegistry.clearHistoryForTesting()
        app = ApplicationProvider.getApplicationContext()
        configureDeviceProfile(isTv = true)
        server = FakeHeroSliderTmdbServer().apply { start() }
        db = Room.inMemoryDatabaseBuilder(app, VixFlixDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        server.stop()
    }

    private fun configureDeviceProfile(isTv: Boolean) {
        val config = Configuration(app.resources.configuration).apply {
            uiMode = (uiMode and Configuration.UI_MODE_TYPE_MASK.inv()) or
                if (isTv) Configuration.UI_MODE_TYPE_TELEVISION else Configuration.UI_MODE_TYPE_NORMAL
        }
        @Suppress("DEPRECATION")
        app.resources.updateConfiguration(config, app.resources.displayMetrics)
        val shadowPm = shadowOf(app.packageManager)
        shadowPm.setSystemFeature(PackageManager.FEATURE_LEANBACK, isTv)
        @Suppress("DEPRECATION")
        shadowPm.setSystemFeature(PackageManager.FEATURE_TELEVISION, isTv)
    }

    private fun launchApp(): VixFlixViewModel = runBlocking {
        val repository = VixFlixRepository(
            dao = db.vixFlixDao(),
            tmdbBaseUrl = "http://127.0.0.1:${server.port}/3/"
        )
        repository.ensureDefaultPrimaryProfile()
        val viewModel = VixFlixViewModel(app, repository)
        viewModel.selectProfile(DEFAULT_PRIMARY_PROFILE_ID)

        composeRule.setContent {
            MyApplicationTheme {
                VixFlixAppScreen(
                    viewModel = viewModel,
                    splashMinDurationMs = 0L,
                    respectStartupProfileGate = false
                )
            }
        }
        composeRule.waitUntil(timeoutMillis = 6_000L) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("hero_slider_row", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        viewModel
    }

    private fun assertNoHeroOverlayButtonsPresent() {
        assertTrue(
            "hero_play_button must be completely removed",
            composeRule.onAllNodesWithTag("hero_play_button", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            "hero_info_button must be completely removed",
            composeRule.onAllNodesWithTag("hero_info_button", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            "hero_watchlist_button must be completely removed",
            composeRule.onAllNodesWithTag("hero_watchlist_button", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            "No 'Riproduci' button text may remain inside Hero",
            composeRule.onAllNodesWithText("Riproduci", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
        assertTrue(
            "No 'Info' button text may remain inside Hero",
            composeRule.onAllNodesWithText("Info", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun allMainHeroes_removeAllButtons_andPopulateDistinctMixForHomeTvAndMovies() {
        val viewModel = launchApp()

        // 1. HOME Hero: niente bottoni, presenza slider orizzontale con mix Film + Serie TV
        assertNoHeroOverlayButtonsPresent()
        composeRule.onNodeWithTag("hero_banner_card", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("hero_slider_row", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("hero_slider_card_movie_100", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("hero_slider_card_tv_500", useUnmergedTree = true).assertIsDisplayed()

        // 2. SERIE TV Hero: niente bottoni, slider con sole Serie TV
        viewModel.selectTab(NavTab.SERIES)
        composeRule.waitUntil(timeoutMillis = 4_000L) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("hero_slider_card_tv_500", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        assertNoHeroOverlayButtonsPresent()
        composeRule.onNodeWithTag("hero_slider_card_tv_500", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(
            "Series Hero slider must not contain Movie cards",
            composeRule.onAllNodesWithTag("hero_slider_card_movie_200", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )

        // 3. FILM Hero: niente bottoni, slider con soli Film
        viewModel.selectTab(NavTab.MOVIES)
        composeRule.waitUntil(timeoutMillis = 4_000L) {
            shadowOf(Looper.getMainLooper()).idle()
            composeRule.onAllNodesWithTag("hero_slider_card_movie_200", useUnmergedTree = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        assertNoHeroOverlayButtonsPresent()
        composeRule.onNodeWithTag("hero_slider_card_movie_200", useUnmergedTree = true).assertIsDisplayed()
        assertTrue(
            "Movies Hero slider must not contain TV Series cards",
            composeRule.onAllNodesWithTag("hero_slider_card_tv_500", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    fun heroSlider_dpadHorizontalScroll_updatesSpotlightAndOpensMovieOrSeriesDetailWithoutStartingPlayback_andRestoresFocusOnBack() {
        val viewModel = launchApp()

        // Focus iniziale sulla prima card Hero della Home (movie_100)
        composeRule.onNodeWithTag("hero_slider_card_movie_100", useUnmergedTree = true).assertIsFocused()
        composeRule.onNodeWithTag("hero_spotlight_title", useUnmergedTree = true)
            .assertTextContains("Film 100")
        composeRule.onNodeWithTag("hero_spotlight_genres", useUnmergedTree = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("hero_spotlight_overview", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertTextContains("Trama film 100")

        // Scorri a destra fino alla 4a card (che è una serie TV: tv_500, indice 3) verificando aggiornamento spotlight e scrolling
        val expectedKeys = listOf("movie_100", "tv_500", "movie_101", "movie_102", "tv_501", "movie_103")
        for (i in 0 until 5) {
            val currentKey = expectedKeys[i]
            val nextKey = expectedKeys[i + 1]
            composeRule.onNodeWithTag("hero_slider_card_$currentKey", useUnmergedTree = true)
                .performKeyInput { pressKey(Key.DirectionRight) }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("hero_slider_card_$nextKey", useUnmergedTree = true)
                .assertIsFocused()
                .assertIsDisplayed()
        }
        composeRule.onNodeWithTag("hero_spotlight_title", useUnmergedTree = true)
            .assertTextContains("Film 103")

        // Premi OK su un Film nello slider (movie_103): deve aprire Dettaglio Film (MAI avviare il player direttamente)
        composeRule.onNodeWithTag("hero_slider_card_movie_103", useUnmergedTree = true)
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            shadowOf(Looper.getMainLooper()).idle()
            viewModel.detailState.value?.let { !it.isLoading && it.details != null } == true &&
                composeRule.onAllNodesWithTag("detail_play_button", useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        assertNull("Selecting a Movie in Hero slider must open Detail, not start playback", viewModel.playbackSession.value)
        assertEquals(103, viewModel.detailState.value?.mediaItem?.id)

        // Torna indietro dal Dettaglio con BACK: stessa schermata, posizione slider e focus esatto su movie_103!
        composeRule.onNodeWithTag("detail_play_button", useUnmergedTree = true)
            .performKeyInput { pressKey(Key.Back) }
        composeRule.waitUntil(timeoutMillis = 4_000L) {
            shadowOf(Looper.getMainLooper()).idle()
            viewModel.detailState.value == null
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(150L)
        composeRule.waitForIdle()

        assertEquals(NavTab.HOME, viewModel.selectedTab.value)
        composeRule.onNodeWithTag("hero_slider_card_movie_103", useUnmergedTree = true)
            .assertIsDisplayed()
            .assertIsFocused()

        // Torna indietro fino a tv_500 (indice 1) e apri il dettaglio di una SERIE TV con OK
        repeat(4) { idx ->
            val fromKey = expectedKeys[5 - idx]
            val toKey = expectedKeys[4 - idx]
            composeRule.onNodeWithTag("hero_slider_card_$fromKey", useUnmergedTree = true)
                .performKeyInput { pressKey(Key.DirectionLeft) }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("hero_slider_card_$toKey", useUnmergedTree = true).assertIsFocused()
        }

        composeRule.onNodeWithTag("hero_slider_card_tv_500", useUnmergedTree = true)
            .performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            shadowOf(Looper.getMainLooper()).idle()
            viewModel.detailState.value?.let { !it.isLoading && !it.isLoadingEpisodes && it.episodes.isNotEmpty() } == true &&
                composeRule.onAllNodesWithTag("detail_episodes_button", useUnmergedTree = true)
                    .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        assertNull("Selecting a TV Series in Hero slider must open Detail, not start playback", viewModel.playbackSession.value)
        assertEquals(500, viewModel.detailState.value?.mediaItem?.id)
        composeRule.onNodeWithTag("detail_episodes_button", useUnmergedTree = true).assertIsDisplayed()

        // Torna indietro e verifica che il focus ritorni su tv_500; poi Sinistra su movie_100 -> Sinistra apre la NavRail
        composeRule.onNodeWithTag("detail_play_button", useUnmergedTree = true)
            .performKeyInput { pressKey(Key.Back) }
        composeRule.waitUntil(timeoutMillis = 4_000L) {
            shadowOf(Looper.getMainLooper()).idle()
            viewModel.detailState.value == null
        }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(150L)
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("hero_slider_card_tv_500", useUnmergedTree = true).assertIsFocused()
        composeRule.onNodeWithTag("hero_slider_card_tv_500", useUnmergedTree = true)
            .performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("hero_slider_card_movie_100", useUnmergedTree = true).assertIsFocused()
        composeRule.onNodeWithTag("hero_slider_card_movie_100", useUnmergedTree = true)
            .performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("tv_rail_home", useUnmergedTree = true).assertIsFocused()
    }

    @Test
    fun heroSlider_edgeCases_singleItemHidesIndicators_andZeroItemsSkipsHeroWithoutEmptyGap() {
        val singleMovie = MediaItem(
            id = 901,
            mediaType = "movie",
            title = "Titolo Singolo",
            overview = "Un solo elemento in evidenza",
            posterPath = "/p901.jpg",
            backdropPath = "/b901.jpg",
            voteAverage = 8.5,
            releaseYear = "2025"
        )
        val blankPlaceholder = MediaItem(
            id = 0,
            mediaType = "movie",
            title = "",
            overview = "",
            posterPath = null,
            backdropPath = null,
            voteAverage = 0.0,
            releaseYear = ""
        )

        // 1. Verifica risoluzione URL orizzontale w780 e fallback
        assertEquals(
            "https://image.tmdb.org/t/p/w780/b901.jpg",
            resolveHeroSliderCardImageUrl(singleMovie)
        )
        assertEquals(
            "https://image.tmdb.org/t/p/w500/p901.jpg",
            resolveHeroSliderCardImageUrl(singleMovie.copy(backdropPath = null))
        )

        // 2. Verifica filtro resolver per 0 elementi e 1 elemento
        val emptyFeed = CatalogFeed(
            heroBanner = blankPlaceholder,
            top10Today = emptyList(),
            trendingMovies = emptyList(),
            trendingTv = emptyList(),
            popularMovies = emptyList(),
            popularTv = emptyList(),
            nowPlayingMovies = emptyList(),
            topRatedMovies = emptyList(),
            actionMovies = emptyList(),
            sciFiMovies = emptyList()
        )
        assertTrue(resolveHeroSliderItems(NavTab.HOME, emptyFeed).isEmpty())
        assertTrue(resolveHeroSliderItems(NavTab.SERIES, emptyFeed).isEmpty())
        assertTrue(resolveHeroSliderItems(NavTab.MOVIES, emptyFeed).isEmpty())

        var showSingle by mutableStateOf(true)
        var openedTitle: String? = null

        composeRule.setContent {
            MyApplicationTheme {
                NetflixHeroBanner(
                    items = if (showSingle) listOf(singleMovie) else emptyList(),
                    onOpenDetails = { openedTitle = it.title },
                    isTvLayout = true
                )
            }
        }
        composeRule.waitForIdle()

        // Caso 1 elemento: card visibile, cliccabile per Dettaglio, indicatori scroll nascosti
        composeRule.onNodeWithTag("hero_banner_card", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("hero_slider_card_movie_901", useUnmergedTree = true)
            .assertIsDisplayed()
            .performClick()
        assertEquals("Titolo Singolo", openedTitle)
        assertTrue(
            "Scroll indicators must be hidden when Hero has only 1 item",
            composeRule.onAllNodesWithTag("hero_slider_indicator", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )

        // Caso 0 elementi: nessun render di Hero, zero crash, zero spazi vuoti
        composeRule.runOnUiThread { showSingle = false }
        composeRule.waitForIdle()
        assertTrue(
            "Hero must not render at all when slider has 0 items",
            composeRule.onAllNodesWithTag("hero_banner_card", useUnmergedTree = true)
                .fetchSemanticsNodes().isEmpty()
        )
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1920dp-h1080dp-television-notouch-dpad")
    fun heroSlider_rendersCleanlyWithoutButtonsOnFullHdAnd4kTv() {
        launchApp()
        assertNoHeroOverlayButtonsPresent()
        val heroBounds = composeRule.onNodeWithTag("hero_banner_card", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val sliderBounds = composeRule.onNodeWithTag("hero_slider_row", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue("1080p TV Hero width must fill wide viewport (${heroBounds.width})", heroBounds.width.value >= 1600f)
        assertTrue("1080p TV Hero slider must fit inside Hero bounds", sliderBounds.bottom <= heroBounds.bottom)
        composeRule.onNodeWithTag("hero_slider_card_movie_100", useUnmergedTree = true).assertIsFocused()
    }

    @Test
    @Config(sdk = [34], qualifiers = "w1280dp-h800dp-land")
    fun heroSlider_rendersCleanlyWithoutButtonsOnTabletLandscape() {
        configureDeviceProfile(isTv = false)
        val viewModel = launchApp()
        assertNoHeroOverlayButtonsPresent()
        val heroBounds = composeRule.onNodeWithTag("hero_banner_card", useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        assertTrue("Tablet Hero height must be compact and proportional (${heroBounds.height})", heroBounds.height.value in 300f..500f)

        composeRule.onNodeWithTag("hero_slider_card_movie_100", useUnmergedTree = true).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            shadowOf(Looper.getMainLooper()).idle()
            viewModel.detailState.value != null
        }
        assertNull("Tablet Hero tap must open Detail instead of player", viewModel.playbackSession.value)
    }

    @Test
    @Config(sdk = [34], qualifiers = "w360dp-h780dp-port")
    fun heroSlider_rendersCleanlyWithoutButtonsOnMobilePortrait() {
        configureDeviceProfile(isTv = false)
        val viewModel = launchApp()
        assertNoHeroOverlayButtonsPresent()
        composeRule.onNodeWithTag("hero_banner_card", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("hero_slider_row", useUnmergedTree = true).assertIsDisplayed()

        composeRule.onNodeWithTag("hero_slider_card_movie_100", useUnmergedTree = true).performClick()
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            shadowOf(Looper.getMainLooper()).idle()
            viewModel.detailState.value != null
        }
        assertNull("Mobile Hero tap must open Detail instead of player", viewModel.playbackSession.value)
    }
}

private class FakeHeroSliderTmdbServer {
    private var socket: ServerSocket? = null
    private val executor = Executors.newCachedThreadPool()

    val port: Int
        get() = socket?.localPort ?: 0

    fun start() {
        socket = ServerSocket(0, 32, InetAddress.getLoopbackAddress())
        val serverSocket = socket!!
        executor.submit {
            while (!serverSocket.isClosed) {
                try {
                    val client = serverSocket.accept()
                    executor.submit { handleClient(client) }
                } catch (_: SocketException) {
                    break
                }
            }
        }
    }

    fun stop() {
        runCatching { socket?.close() }
        executor.shutdownNow()
    }

    private fun handleClient(client: Socket) {
        client.use { s ->
            val input = BufferedInputStream(s.getInputStream())
            val requestLine = readLine(input) ?: return
            while (true) {
                val header = readLine(input) ?: break
                if (header.isEmpty()) break
            }
            val path = requestLine.split(" ").getOrNull(1).orEmpty()
            val genresJson = TmdbGenreMap.defaultMovieGenres.joinToString(",") {
                """{"id":${it.id},"name":"${it.name}"}"""
            }
            when {
                path.startsWith("/3/genre/movie/list") -> {
                    writeJson(s, 200, """{"genres":[$genresJson]}""")
                }
                path.startsWith("/3/trending/all/day") -> {
                    writeJson(
                        s,
                        200,
                        """
                        {"page":1,"total_pages":1,"results":[
                          {"id":100,"media_type":"movie","title":"Film 100","overview":"Trama film 100","poster_path":"/p100.jpg","backdrop_path":"/b100.jpg","vote_average":8.6,"release_date":"2025-01-10","genre_ids":[28,878]},
                          {"id":500,"media_type":"tv","name":"Serie 500","overview":"Trama serie 500","poster_path":"/p500.jpg","backdrop_path":"/b500.jpg","vote_average":8.9,"first_air_date":"2025-02-01","genre_ids":[10765]},
                          {"id":101,"media_type":"movie","title":"Film 101","overview":"Trama film 101","poster_path":"/p101.jpg","backdrop_path":"/b101.jpg","vote_average":8.1,"release_date":"2024-11-12","genre_ids":[28]},
                          {"id":102,"media_type":"movie","title":"Film 102","overview":"Trama film 102","poster_path":"/p102.jpg","backdrop_path":"/b102.jpg","vote_average":7.9,"release_date":"2024-10-05","genre_ids":[35]},
                          {"id":501,"media_type":"tv","name":"Serie 501","overview":"Trama serie 501","poster_path":"/p501.jpg","backdrop_path":"/b501.jpg","vote_average":8.4,"first_air_date":"2024-09-20","genre_ids":[18]},
                          {"id":103,"media_type":"movie","title":"Film 103","overview":"Trama film 103","poster_path":"/p103.jpg","backdrop_path":"/b103.jpg","vote_average":8.7,"release_date":"2025-03-01","genre_ids":[878]}
                        ]}
                        """.trimIndent()
                    )
                }
                path.startsWith("/3/trending/movie/week") || path.startsWith("/3/movie/popular") || path.startsWith("/3/movie/now_playing") || path.startsWith("/3/movie/top_rated") -> {
                    writeJson(
                        s,
                        200,
                        """
                        {"page":1,"total_pages":1,"results":[
                          {"id":200,"media_type":"movie","title":"Film Hero 200","overview":"Trama film 200","poster_path":"/p200.jpg","backdrop_path":"/b200.jpg","vote_average":8.4,"release_date":"2025-01-15","genre_ids":[28]},
                          {"id":201,"media_type":"movie","title":"Film Hero 201","overview":"Trama film 201","poster_path":"/p201.jpg","backdrop_path":"/b201.jpg","vote_average":8.0,"release_date":"2024-12-10","genre_ids":[878]},
                          {"id":202,"media_type":"movie","title":"Film Hero 202","overview":"Trama film 202","poster_path":"/p202.jpg","backdrop_path":"/b202.jpg","vote_average":7.8,"release_date":"2024-08-22","genre_ids":[12]}
                        ]}
                        """.trimIndent()
                    )
                }
                path.startsWith("/3/trending/tv/week") || path.startsWith("/3/tv/popular") -> {
                    writeJson(
                        s,
                        200,
                        """
                        {"page":1,"total_pages":1,"results":[
                          {"id":500,"media_type":"tv","name":"Serie 500","overview":"Trama serie 500","poster_path":"/p500.jpg","backdrop_path":"/b500.jpg","vote_average":8.9,"first_air_date":"2025-02-01","genre_ids":[10765]},
                          {"id":501,"media_type":"tv","name":"Serie 501","overview":"Trama serie 501","poster_path":"/p501.jpg","backdrop_path":"/b501.jpg","vote_average":8.4,"first_air_date":"2024-09-20","genre_ids":[18]},
                          {"id":502,"media_type":"tv","name":"Serie 502","overview":"Trama serie 502","poster_path":"/p502.jpg","backdrop_path":"/b502.jpg","vote_average":8.2,"first_air_date":"2024-05-11","genre_ids":[80]}
                        ]}
                        """.trimIndent()
                    )
                }
                path.contains("/season/") -> {
                    writeJson(
                        s,
                        200,
                        """
                        {
                          "id":5001,
                          "season_number":1,
                          "episodes":[
                            {"id":1001,"name":"Episodio 1","overview":"Primo episodio","episode_number":1,"season_number":1,"runtime":48,"still_path":"/ep1.jpg"}
                          ]
                        }
                        """.trimIndent()
                    )
                }
                path.startsWith("/3/tv/") -> {
                    writeJson(
                        s,
                        200,
                        """
                        {
                          "id":500,
                          "name":"Serie 500",
                          "overview":"Dettaglio completo serie 500",
                          "poster_path":"/p500.jpg",
                          "backdrop_path":"/b500.jpg",
                          "vote_average":8.9,
                          "first_air_date":"2025-02-01",
                          "genres":[{"id":10765,"name":"Sci-Fi & Fantasy"}],
                          "seasons":[{"id":1,"season_number":1,"episode_count":1,"name":"Stagione 1"}],
                          "credits":{"cast":[]},
                          "similar":{"page":1,"total_pages":1,"results":[]},
                          "videos":{"results":[]}
                        }
                        """.trimIndent()
                    )
                }
                path.startsWith("/3/movie/") -> {
                    val movieId = path.substringAfter("/3/movie/").substringBefore("?").toIntOrNull() ?: 100
                    writeJson(
                        s,
                        200,
                        """
                        {
                          "id":$movieId,
                          "title":"Film $movieId",
                          "overview":"Dettaglio completo film $movieId",
                          "poster_path":"/p$movieId.jpg",
                          "backdrop_path":"/b$movieId.jpg",
                          "vote_average":8.7,
                          "release_date":"2025-03-01",
                          "runtime":134,
                          "genres":[{"id":28,"name":"Azione"}],
                          "credits":{"cast":[]},
                          "similar":{"page":1,"total_pages":1,"results":[]},
                          "videos":{"results":[]}
                        }
                        """.trimIndent()
                    )
                }
                else -> writeJson(s, 200, """{"page":1,"total_pages":1,"results":[]}""")
            }
        }
    }

    private fun readLine(input: BufferedInputStream): String? {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) return if (buffer.size() == 0) null else buffer.toString("UTF-8")
            if (b == '\n'.code) return buffer.toString("UTF-8").trimEnd('\r')
            buffer.write(b)
        }
    }

    private fun writeJson(socket: Socket, code: Int, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $code OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        val out = socket.getOutputStream()
        out.write(header.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }
}
