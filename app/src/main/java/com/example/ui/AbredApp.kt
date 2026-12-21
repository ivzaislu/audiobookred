package com.example.ui

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.example.data.model.*
import com.example.data.narration.TextAudioReadingPosition
import com.example.ui.theme.AbredSizes
import com.example.ui.theme.AbredTheme
import com.example.ui.viewmodel.AppSettingsViewModel
import com.example.ui.viewmodel.PlaybackViewModel
import com.example.ui.viewmodel.BrowseKind
import com.example.ui.viewmodel.BrowseTarget
import com.example.ui.viewmodel.BrowseUiState
import com.example.ui.viewmodel.SeriesRoute
import kotlinx.coroutines.launch

internal fun shouldDismissMiniPlayer(offsetX: Float, threshold: Float = 120f): Boolean =
    kotlin.math.abs(offsetX) >= threshold

@Composable
fun AbredApp(
    vm: PlaybackViewModel = hiltViewModel(),
    settingsViewModel: AppSettingsViewModel = hiltViewModel(),
) {
    val player by vm.playerState.collectAsStateWithLifecycle()
    val textHighlight by vm.textHighlight.collectAsStateWithLifecycle()
    val playbackPreparation by vm.preparationState.collectAsStateWithLifecycle()
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()

    val appBackStack = rememberNavBackStack(TopLevelDestination.Home)
    val currentDestination = appBackStack.lastOrNull()
    val currentTopLevel = appBackStack.asReversed()
        .firstOrNull { it is TopLevelDestination } as? TopLevelDestination
        ?: TopLevelDestination.Home
    val isNestedDestination = currentDestination !is TopLevelDestination
    val isPlayerDestination = currentDestination == PlayerDestination

    var dismissedMiniPlayerBookId by remember { mutableStateOf<String?>(null) }
    var libraryEntryKey by remember { mutableIntStateOf(0) }
    var requestedAudioReadingPosition by remember { mutableStateOf<TextAudioReadingPosition?>(null) }

    val homeListState = rememberLazyListState()
    val catalogListState = rememberLazyListState()
    val snackbarHostState = remember { SnackbarHostState() }
    val uiScope = rememberCoroutineScope()
    val resetHomeViewport: () -> Unit = { uiScope.launch { homeListState.scrollToItem(0) } }
    val resetCatalogViewport: () -> Unit = { uiScope.launch { catalogListState.scrollToItem(0) } }
    // Browse/Series scroll state is created per NavEntry (see entryProvider below):
    // a single shared LazyListState bleeds scroll positions between co-existing
    // entries (M7). Each fresh entry starts at the top anyway, so the old
    // reset-before-navigate helpers became unnecessary and are gone.

    LaunchedEffect(vm) {
        vm.messages.collect { message -> snackbarHostState.showSnackbar(message) }
    }

    LaunchedEffect(player.book?.id) {
        if (player.book?.id != dismissedMiniPlayerBookId) dismissedMiniPlayerBookId = null
    }

    val showMiniPlayer = player.book != null && dismissedMiniPlayerBookId != player.book?.id

    val openPlayer: () -> Unit = {
        if (shouldRestoreMiniPlayerAfterFullPlayerOpen(dismissedMiniPlayerBookId, player.book?.id)) {
            dismissedMiniPlayerBookId = null
        }
        if (appBackStack.lastOrNull() != PlayerDestination) appBackStack.add(PlayerDestination)
    }

    LaunchedEffect(
        playbackPreparation.active,
        playbackPreparation.ready,
        player.book?.id,
    ) {
        if (
            currentDestination !is TextReaderDestination &&
            shouldOpenPlayerForReadyPreparation(
                preparationActive = playbackPreparation.active,
                preparationReady = playbackPreparation.ready,
                hasPreparedBook = player.book != null,
            )
        ) {
            openPlayer()
        }
    }

    val pruneNestedDestinationsBelowPlayer: () -> Unit = {
        if (appBackStack.lastOrNull() == PlayerDestination) {
            var index = appBackStack.lastIndex - 1
            while (
                index > 0 &&
                appBackStack[index] !is TopLevelDestination &&
                appBackStack[index] !is BookDestination &&
                appBackStack[index] !is TextBookDestination
            ) {
                appBackStack.removeAt(index)
                index -= 1
            }
        }
    }

    val openBookDestination: (String, Boolean) -> Unit = { id, downloaded ->
        val destination = BookDestination(bookId = id, downloaded = downloaded)
        if (appBackStack.lastOrNull() != destination) appBackStack.add(destination)
    }
    val openRootBook: (String) -> Unit = { id -> openBookDestination(id, false) }
    val openTextBook: (String) -> Unit = { id ->
        appBackStack.openOrReturnTo(TextBookDestination(id))
    }
    val readTextBook: (String) -> Unit = { id ->
        requestedAudioReadingPosition = null
        appBackStack.openOrReturnTo(TextReaderDestination(id))
    }

    val openBrowseDestination: (BrowseDestinationKind, String, String) -> Unit = { kind, id, name ->
        appBackStack.add(BrowseDestination(kind = kind, id = id, name = name))
    }

    val openOtherSourcesSearch: (String, String, String?) -> Unit = { query, excludedSource, seriesName ->
        val clean = query.trim()
        if (clean.isNotBlank()) {
            appBackStack.add(
                BrowseDestination(
                    kind = BrowseDestinationKind.Search,
                    id = clean,
                    name = seriesName?.takeIf { it.isNotBlank() }?.let { "Цикл: $it" } ?: clean,
                    excludeSource = excludedSource.trim().lowercase().takeIf { it.isNotBlank() },
                    seriesName = seriesName?.trim()?.takeIf { it.isNotBlank() },
                )
            )
        }
    }

    val openSourceSeriesDestination: (String, String?) -> Unit = { bookId, provider ->
        appBackStack.add(SourceSeriesDestination(bookId, provider))
    }
    val openMySeriesDestination: (MySeriesDto) -> Unit = { series ->
        val seedBookId = series.currentBook?.book?.id
            ?: series.nextBook?.book?.id
        if (!seedBookId.isNullOrBlank()) {
            openSourceSeriesDestination(seedBookId, series.provider)
        }
    }

    val navigateToTab: (TopLevelDestination) -> Unit = { nextTab ->
        val reselectingCurrentTab = currentTopLevel == nextTab && !isNestedDestination
        if (!reselectingCurrentTab) {
            appBackStack.clear()
            appBackStack.add(TopLevelDestination.Home)
            if (nextTab != TopLevelDestination.Home) appBackStack.add(nextTab)
        }
        when (nextTab) {
            TopLevelDestination.Home -> resetHomeViewport()
            TopLevelDestination.Catalog -> resetCatalogViewport()
            TopLevelDestination.Library -> if (!reselectingCurrentTab) libraryEntryKey += 1
            TopLevelDestination.Settings -> Unit
        }
    }

    val popAppDestination: () -> Unit = {
        if (appBackStack.size > 1) appBackStack.removeLastOrNull()
    }

    AbredTheme(themeMode = settings.themeMode) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                val showBottomNavigation = settings.pinBottomNavigation || !isNestedDestination
                if (
                    currentDestination !is TextReaderDestination && !isPlayerDestination &&
                    (playbackPreparation.active || showBottomNavigation)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        when {
                            playbackPreparation.active -> {
                                TorrServerPreparationMiniPlayer(
                                    preparation = playbackPreparation,
                                )
                            }

                            showMiniPlayer -> {
                                MiniPlayer(
                                    state = player,
                                    showProgressPercent = settings.showProgressPercent,
                                    simplifyChapterTitles = settings.simplifyChapterTitles,
                                    onPreviousChapter = vm::previousChapter,
                                    onTogglePlayback = vm::togglePlayback,
                                    onNextChapter = vm::nextChapter,
                                    onOpen = openPlayer,
                                    onDismiss = { dismissedMiniPlayerBookId = player.book?.id }
                                )
                            }
                        }
                        if (showBottomNavigation) {
                            AppBottomNavigation(
                                selectedDestination = currentTopLevel,
                                onDestinationSelected = navigateToTab,
                                showTopDivider = !playbackPreparation.active && !showMiniPlayer,
                            )
                        }
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                NavDisplay(
                    backStack = appBackStack,
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                    modifier = Modifier.fillMaxSize(),
                    onBack = popAppDestination,
                    transitionSpec = {
                        if (currentDestination is TopLevelDestination) appTabTransition() else appForwardTransition()
                    },
                    popTransitionSpec = { appBackTransition() },
                    predictivePopTransitionSpec = { _ -> appBackTransition() },
                    entryProvider = { key ->
                        when (key) {
                            TopLevelDestination.Home -> NavEntry(key) {
                                PreparedHomeScreen(
                                    listState = homeListState,
                                    onBook = openRootBook,
                                    onOpenTextBook = openTextBook,
                                    onContinueTextBook = { id -> vm.playTextBook(id, null, onStarted = openPlayer) },
                                    onContinueBook = { id ->
                                        if (player.book?.id == id) {
                                            if (!player.isPlaying) vm.togglePlayback()
                                            openPlayer()
                                        } else {
                                            vm.resume(id, onStarted = openPlayer)
                                        }
                                    },
                                    onDownloadedBook = { id -> openBookDestination(id, true) },
                                    onSeries = openMySeriesDestination,
                                    onSearch = { query ->
                                        val clean = query.trim()
                                        if (clean.isNotBlank()) openBrowseDestination(BrowseDestinationKind.Search, clean, clean)
                                    },
                                    showProgressPercent = settings.showProgressPercent
                                )
                            }
                            TopLevelDestination.Catalog -> NavEntry(key) {
                                PreparedCatalogScreen(
                                    listState = catalogListState,
                                    onBook = openRootBook,
                                    onReadTextBook = readTextBook,
                                    onListenTextBook = { id -> vm.playTextBook(id, null, onStarted = openPlayer) },
                                    onPlaySavedAudio = vm::playDownloadedBook,
                                    showProgressPercent = settings.showProgressPercent,
                                )
                            }
                            TopLevelDestination.Library -> NavEntry(key) {
                                PreparedLibraryScreen(
                                    entryKey = libraryEntryKey,
                                    onBook = openRootBook,
                                    onContinueBook = { id ->
                                        if (player.book?.id == id) {
                                            if (!player.isPlaying) vm.togglePlayback()
                                            openPlayer()
                                        } else {
                                            vm.resume(id, onStarted = openPlayer)
                                        }
                                    },
                                    onDownloadedBook = { id -> openBookDestination(id, true) },
                                    onPlayDownloaded = vm::playDownloadedBook,
                                    onPlayText = { bookId, fragmentId -> vm.playTextBook(bookId, fragmentId) {} },
                                    onTextBook = openTextBook,
                                    onPlayBookmark = { item ->
                                        vm.playBookmark(item, onStarted = openPlayer)
                                    },
                                    onSeries = openMySeriesDestination,
                                    showProgressPercent = settings.showProgressPercent,
                                )
                            }
                            TopLevelDestination.Settings -> NavEntry(key) {
                                PreparedSettingsScreen(
                                    onStorage = { appBackStack.add(SettingsDestination.Storage) },
                                    onHome = { appBackStack.add(SettingsDestination.Home) },
                                    onPlayer = { appBackStack.add(SettingsDestination.Player) },
                                    onReader = { appBackStack.add(SettingsDestination.Reader) },
                                    onSources = { appBackStack.add(SettingsDestination.Sources) },
                                    onExternalServices = {
                                        appBackStack.add(SettingsDestination.ExternalServices)
                                    },
                                )
                            }
                            // Keep legacy enum values decodable, but route every retired
                            // profile/sync destination into the current local Storage screen.
                            SettingsDestination.Profile,
                            SettingsDestination.Sync,
                            SettingsDestination.Storage -> NavEntry(key) {
                                PreparedStorageSettingsScreen(onBack = popAppDestination)
                            }
                            SettingsDestination.Home -> NavEntry(key) {
                                PreparedHomeSettingsScreen(onBack = popAppDestination)
                            }
                            SettingsDestination.Player -> NavEntry(key) {
                                PreparedPlayerSettingsScreen(onBack = popAppDestination)
                            }
                            SettingsDestination.Reader -> NavEntry(key) {
                                PreparedReaderSettingsScreen(
                                    onBack = popAppDestination,
                                    onVoiceSelected = { voice ->
                                        vm.playerState.value.book?.id?.let { bookId ->
                                            vm.setRuVoiceVoice(bookId, voice)
                                        }
                                    },
                                )
                            }
                            SettingsDestination.Sources -> NavEntry(key) {
                                PreparedSourceSettingsScreen(onBack = popAppDestination)
                            }
                            SettingsDestination.ExternalServices -> NavEntry(key) {
                                PreparedExternalServicesSettingsScreen(onBack = popAppDestination)
                            }
                            is TextBookDestination -> NavEntry(key) {
                                PreparedTextBookDetailScreen(
                                    bookId = key.bookId,
                                    onBack = popAppDestination,
                                    onRead = readTextBook,
                                    onListen = { id -> vm.playTextBook(id, null, onStarted = openPlayer) },
                                    onSeries = { series -> appBackStack.openOrReturnTo(TextCycleDestination(series)) },
                                    showProgressPercent = settings.showProgressPercent,
                                    onAuthorSearch = { source, name -> appBackStack.openOrReturnTo(TextAuthorDestination(source, name)) },
                                    onPlaySavedAudio = vm::playDownloadedBook,
                                )
                            }
                            is TextAuthorDestination -> NavEntry(key) {
                                PreparedTextAuthorScreen(
                                    sourceCode = key.sourceCode, authorName = key.authorName,
                                    onBack = popAppDestination, onRead = readTextBook,
                                    onListen = { id -> vm.playTextBook(id, null, onStarted = openPlayer) },
                                    showProgressPercent = settings.showProgressPercent,
                                    onPlaySavedAudio = vm::playDownloadedBook,
                                )
                            }
                            is TextCycleDestination -> NavEntry(key) {
                                PreparedTextCycleScreen(
                                    seriesKey = key.seriesKey,
                                    onBack = popAppDestination,
                                    onBook = openTextBook,
                                    onListen = { id -> vm.playTextBook(id, null, onStarted = openPlayer) },
                                )
                            }
                            is TextReaderDestination -> NavEntry(key) {
                                PreparedTextReaderScreen(
                                    bookId = key.bookId,
                                    onBack = popAppDestination,
                                    onPlayText = { book, fragment -> vm.playTextBook(book, fragment) {} },
                                    onListenFromText = { book, fragment, fraction -> vm.listenFromText(book, fragment, fraction) },
                                    textHighlight = textHighlight,
                                    audioBookId = player.book?.id,
                                    audioPlaying = player.isPlaying,
                                    audioBuffering = player.isLoading,
                                    audioError = player.error,
                                    onToggleAudio = vm::togglePlayback,
                                    audioSpeed = player.speed,
                                    onSeekBy = vm::seekBy,
                                    onSetAudioSpeed = vm::setPlaybackSpeed,
                                    rewindSeconds = settings.rewindSeconds,
                                    forwardSeconds = settings.forwardSeconds,
                                    requestedAudioReadingPosition = requestedAudioReadingPosition,
                                    onAudioReadingPositionConsumed = { requestedAudioReadingPosition = null },
                                )
                            }
                            is BookDestination -> NavEntry(key) {
                                PreparedBookDetailScreen(
                                    routeId = key.bookId,
                                    downloaded = key.downloaded,
                                    playerState = player,
                                    showProgressPercent = settings.showProgressPercent,
                                    onResumeBook = { book ->
                                        vm.resume(book, onStarted = openPlayer)
                                    },
                                    onTogglePlayback = { vm.togglePlayback() },
                                    onPlayBookmark = { book, bookmark ->
                                        vm.playBookmark(book, bookmark, onStarted = openPlayer)
                                    },
                                    onBack = popAppDestination,
                                    onPlayer = openPlayer,
                                    onSourceSeries = openSourceSeriesDestination,
                                    onAuthor = { author ->
                                        openBrowseDestination(BrowseDestinationKind.Author, author.id, author.name)
                                    },
                                    onNarrator = { narrator ->
                                        openBrowseDestination(BrowseDestinationKind.Narrator, narrator.id, narrator.name)
                                    },
                                    onGenre = { genre ->
                                        openBrowseDestination(BrowseDestinationKind.Genre, genre.id, genre.name)
                                    },
                                    onSimilarBook = { id -> openBookDestination(id, false) },
                                    onSearchOtherSources = { query, source ->
                                        openOtherSourcesSearch(query, source, null)
                                    },
                                )
                            }
                            PlayerDestination -> NavEntry(key) {
                                PlayerScreen(
                                    state = player,
                                    preparation = playbackPreparation,
                                    rewindSeconds = settings.rewindSeconds,
                                    forwardSeconds = settings.forwardSeconds,
                                    onAddBookmark = vm::addBookmark,
                                    onSeekTo = vm::seekTo,
                                    onSeekBy = vm::seekBy,
                                    onPreviousChapter = vm::previousChapter,
                                    onTogglePlayback = vm::togglePlayback,
                                    onNextChapter = vm::nextChapter,
                                    onSetPlaybackSpeed = vm::setPlaybackSpeed,
                                    onPlayChapter = { chapterIndex ->
                                        player.book?.let { book -> vm.play(book, chapterIndex) }
                                    },
                                    onBack = popAppDestination,
                                    onReadFromAudio = {
                                        uiScope.launch {
                                            try {
                                                val target = vm.currentTextReadingPosition()
                                                if (target == null) {
                                                    snackbarHostState.showSnackbar("Текст этой аудиокниги не найден в библиотеке.")
                                                } else {
                                                    requestedAudioReadingPosition = target
                                                    appBackStack.openOrReturnTo(TextReaderDestination(target.bookId))
                                                }
                                            } catch (error: Exception) {
                                                snackbarHostState.showSnackbar(
                                                    error.message ?: "Не удалось найти место в тексте книги."
                                                )
                                            }
                                        }
                                    },
                                    onOpenBook = { bookId ->
                                        if (bookId.startsWith("txt_")) {
                                            openTextBook(bookId)
                                        } else {
                                        val underlyingBook = appBackStack.getOrNull(appBackStack.lastIndex - 1) as? BookDestination
                                        if (underlyingBook?.bookId == bookId) {
                                            popAppDestination()
                                        } else {
                                            pruneNestedDestinationsBelowPlayer()
                                            openBookDestination(bookId, false)
                                        }
                                        }
                                    },
                                    onAuthor = { author ->
                                        pruneNestedDestinationsBelowPlayer()
                                        openBrowseDestination(BrowseDestinationKind.Author, author.id, author.name)
                                    },
                                    onNarrator = { narrator ->
                                        pruneNestedDestinationsBelowPlayer()
                                        openBrowseDestination(BrowseDestinationKind.Narrator, narrator.id, narrator.name)
                                    },
                                    onSeries = { _ ->
                                        pruneNestedDestinationsBelowPlayer()
                                        player.book?.let { book ->
                                            openSourceSeriesDestination(
                                                book.id,
                                                book.selectedSource.takeIf { it.isNotBlank() },
                                            )
                                        }
                                    },
                                )
                            }
                            is BrowseDestination -> NavEntry(key) {
                                val listState = rememberLazyListState()
                                val kind = when (key.kind) {
                                    BrowseDestinationKind.Author -> BrowseKind.Author
                                    BrowseDestinationKind.Narrator -> BrowseKind.Narrator
                                    BrowseDestinationKind.Genre -> BrowseKind.Genre
                                    BrowseDestinationKind.Search -> BrowseKind.Search
                                    BrowseDestinationKind.Source -> BrowseKind.Source
                                }
                                PagingBrowseBooksHost(
                                    state = BrowseUiState(
                                        BrowseTarget(
                                            kind = kind,
                                            id = key.id,
                                            name = key.name,
                                            excludeSource = key.excludeSource,
                                            seriesName = key.seriesName,
                                        )
                                    ),
                                    listState = listState,
                                    onBack = popAppDestination,
                                    onBook = { id -> openBookDestination(id, false) },
                                    showProgressPercent = settings.showProgressPercent,
                                )
                            }
                            // Legacy destinations remain readable so a process restored from an
                            // older saved back stack does not crash. Current UI never creates them.
                            is CanonicalSeriesDestination -> NavEntry(key) {
                                val listState = rememberLazyListState()
                                PagingSeriesScreen(
                                    route = SeriesRoute.Canonical(key.seriesId, key.bookId),
                                    listState = listState,
                                    onBack = popAppDestination,
                                    onBook = { id -> openBookDestination(id, false) },
                                    onSearchOtherSources = { name, provider ->
                                        openOtherSourcesSearch(name, provider, name)
                                    },
                                )
                            }
                            is SourceSeriesDestination -> NavEntry(key) {
                                val listState = rememberLazyListState()
                                PagingSeriesScreen(
                                    route = SeriesRoute.Source(key.bookId, key.provider),
                                    listState = listState,
                                    onBack = popAppDestination,
                                    onBook = { id -> openBookDestination(id, false) },
                                    onSearchOtherSources = { name, provider ->
                                        openOtherSourcesSearch(name, provider, name)
                                    },
                                )
                            }
                            is AudioSeriesDestination -> NavEntry(key) {
                                val listState = rememberLazyListState()
                                PagingSeriesScreen(
                                    route = SeriesRoute.Audio(key.seriesId, key.bookId),
                                    listState = listState,
                                    onBack = popAppDestination,
                                    onBook = { id -> openBookDestination(id, false) },
                                    onSearchOtherSources = { name, provider ->
                                        openOtherSourcesSearch(name, provider, name)
                                    },
                                )
                            }
                            else -> error("Unknown destination: $key")
                        }
                    },
                )
            }
        }
    }
}

