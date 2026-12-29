package mx.sisetracker.ui

import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import kotlinx.serialization.Serializable
import mx.sisetracker.R
import mx.sisetracker.core.OrganoTitle
import mx.sisetracker.ui.acuerdo.AcuerdoScreen
import mx.sisetracker.ui.agenda.AgendaScreen
import mx.sisetracker.ui.capture.CaptureSheet
import mx.sisetracker.ui.capture.ImportDialog
import mx.sisetracker.ui.cases.CaseScreen
import mx.sisetracker.ui.components.SiseMotion
import mx.sisetracker.ui.home.HomeScreen
import mx.sisetracker.ui.portal.PortalScreen
import mx.sisetracker.ui.search.SearchScreen
import mx.sisetracker.ui.searchacuerdos.AcuerdoSearchScreen
import mx.sisetracker.ui.sentencias.BuscadorScreen
import mx.sisetracker.ui.sentencias.SentenciaScreen
import mx.sisetracker.ui.sentencias.SentenciasScreen
import mx.sisetracker.ui.settings.SettingsScreen

@Serializable
data object HomeRoute

@Serializable
data object AgendaRoute

/** The "Buscar" tab. [SearchRoute] is the same screen on top of another one. */
@Serializable
data object SearchTabRoute

/** The search screen, pre-filled from a related case ("Buscar este expediente"). */
@Serializable
data class SearchRoute(
    val expediente: String? = null,
    val organoName: String? = null,
    val tipoAsuntoName: String? = null,
)

@Serializable
data class PortalRoute(val circuito: String)

@Serializable
data class CaseRoute(val neun: String)

@Serializable
data class AcuerdoRoute(val neun: String, val orden: Int)

/** Full-text search over the saved acuerdos, optionally starting with [query]. */
@Serializable
data class AcuerdoSearchRoute(val query: String? = null)

@Serializable
data object SettingsRoute

/** The saved sentencias. */
@Serializable
data object SentenciasRoute

/** The official "Buscador de Sentencias", for the saved case [neun] if given; with [casePage], that case's own page there. */
@Serializable
data class BuscadorRoute(val neun: String? = null, val casePage: Boolean = false)

/** A saved sentencia; with [page], its text there, looking for [query]. */
@Serializable
data class SentenciaRoute(val id: Long, val page: Int? = null, val query: String? = null)

/** The bottom bar's screens. */
internal enum class MainTab(val route: Any, @param:StringRes val label: Int) {
    HOME(HomeRoute, R.string.tab_home),
    AGENDA(AgendaRoute, R.string.tab_agenda),
    SENTENCIAS(SentenciasRoute, R.string.sentencias_title),
    SEARCH(SearchTabRoute, R.string.tab_search),
    SETTINGS(SettingsRoute, R.string.settings_title),
}

private fun NavDestination.tab(): MainTab? = MainTab.entries.firstOrNull { hasRoute(it.route::class) }

private fun AnimatedContentTransitionScope<NavBackStackEntry>.betweenTabs(): Boolean =
    initialState.destination.tab() != null && targetState.destination.tab() != null

@Composable
fun SiseNavHost(
    appViewModel: AppViewModel,
    navController: NavHostController = rememberNavController(),
) {
    // A newly saved case opens on top of "Mis expedientes".
    val openSavedCase: (String) -> Unit = { neun ->
        navController.navigate(CaseRoute(neun)) {
            popUpTo<HomeRoute>()
            launchSingleTop = true
        }
    }
    // Each tab keeps its own state, and back from any of them goes to "Mis expedientes".
    val openTab: (MainTab) -> Unit = { tab ->
        navController.navigate(tab.route) {
            popUpTo<HomeRoute> { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    val openPortal: (String) -> Unit = { circuito -> navController.navigate(PortalRoute(circuito)) }
    val openCase: (String) -> Unit = { neun -> navController.navigate(CaseRoute(neun)) }
    val back: () -> Unit = { navController.popBackStack() }

    val currentEntry by navController.currentBackStackEntryAsState()
    // Before the first frame has an entry, it's about to be the start screen.
    val currentTab = currentEntry.let { if (it == null) MainTab.HOME else it.destination.tab() }
    var barHeightPx by remember { mutableIntStateOf(0) }
    val barHeight = with(LocalDensity.current) { barHeightPx.toDp() }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        // Tabs fade; a screen opened from another moves in a little from the side, and back reverses it.
        NavHost(
            navController = navController,
            startDestination = HomeRoute,
            enterTransition = {
                if (betweenTabs()) fadeIn(SiseMotion.spec()) else sideIn(AnimatedContentTransitionScope.SlideDirection.Start)
            },
            exitTransition = {
                if (betweenTabs()) fadeOut(SiseMotion.spec()) else sideOut(AnimatedContentTransitionScope.SlideDirection.Start)
            },
            popEnterTransition = {
                if (betweenTabs()) fadeIn(SiseMotion.spec()) else sideIn(AnimatedContentTransitionScope.SlideDirection.End)
            },
            popExitTransition = {
                if (betweenTabs()) fadeOut(SiseMotion.spec()) else sideOut(AnimatedContentTransitionScope.SlideDirection.End)
            },
        ) {
            composable<HomeRoute> {
                AboveBar(barHeight) {
                    HomeScreen(
                        onSearchClick = { openTab(MainTab.SEARCH) },
                        onOpenCase = openCase,
                        onSearchAcuerdos = { query -> navController.navigate(AcuerdoSearchRoute(query.ifBlank { null })) },
                        onCaseLinkFound = appViewModel::onCaseCaptured,
                    )
                }
            }
            composable<AgendaRoute> {
                AboveBar(barHeight) { AgendaScreen(onOpenCase = openCase) }
            }
            composable<SearchTabRoute> {
                AboveBar(barHeight) {
                    SearchScreen(
                        onBack = null,
                        onOpenPortal = openPortal,
                        onCaseLinkFound = appViewModel::onCaseCaptured,
                        onOpenCase = openSavedCase,
                    )
                }
            }
            composable<SettingsRoute> {
                AboveBar(barHeight) { SettingsScreen(onImportFile = appViewModel::onImportFile) }
            }
            composable<SentenciasRoute> {
                AboveBar(barHeight) {
                    SentenciasScreen(
                        onSearchPortal = { navController.navigate(BuscadorRoute()) },
                        onOpen = { id -> navController.navigate(SentenciaRoute(id)) },
                        onOpenHit = { id, page, query -> navController.navigate(SentenciaRoute(id, page, query)) },
                    )
                }
            }
            composable<BuscadorRoute> { entry ->
                val route = entry.toRoute<BuscadorRoute>()
                BuscadorScreen(
                    onBack = back,
                    onOpenSaved = { id -> navController.navigate(SentenciaRoute(id)) },
                    caseNeun = route.neun.takeIf { route.casePage },
                )
            }
            composable<SentenciaRoute> { entry ->
                SentenciaScreen(
                    onBack = back,
                    onOpenCase = openCase,
                    onSearchCase = { sentencia ->
                        navController.navigate(SearchRoute(sentencia.expediente, sentencia.organoName, sentencia.tipoAsunto))
                    },
                    openPage = entry.toRoute<SentenciaRoute>().page,
                )
            }
            composable<AcuerdoSearchRoute> {
                AcuerdoSearchScreen(
                    onBack = back,
                    onOpenAcuerdo = { neun, orden -> navController.navigate(AcuerdoRoute(neun, orden)) },
                    onOpenCase = openCase,
                )
            }
            composable<SearchRoute> {
                SearchScreen(
                    onBack = back,
                    onOpenPortal = openPortal,
                    onCaseLinkFound = appViewModel::onCaseCaptured,
                    onOpenCase = openSavedCase,
                )
            }
            composable<PortalRoute> { entry ->
                PortalScreen(
                    circuito = entry.toRoute<PortalRoute>().circuito,
                    onBack = back,
                    onCaseCaptured = appViewModel::onCaseCaptured,
                )
            }
            composable<CaseRoute> { entry ->
                val neun = entry.toRoute<CaseRoute>().neun
                CaseScreen(
                    onBack = back,
                    onOpenAcuerdo = { orden -> navController.navigate(AcuerdoRoute(neun, orden)) },
                    onSearchRelated = { related ->
                        navController.navigate(
                            SearchRoute(
                                expediente = related.expediente,
                                organoName = OrganoTitle.organo(related.organo),
                                tipoAsuntoName = OrganoTitle.tipoAsunto(related.organo),
                            ),
                        )
                    },
                    onOpenCase = openCase,
                    onOpenSentencia = { id -> navController.navigate(SentenciaRoute(id)) },
                    onSearchSentencias = { navController.navigate(BuscadorRoute(neun)) },
                    onOfficialFile = { navController.navigate(BuscadorRoute(neun, casePage = true)) },
                )
            }
            composable<AcuerdoRoute> {
                AcuerdoScreen(onBack = back)
            }
        }

        AnimatedVisibility(
            visible = currentTab != null,
            enter = slideInVertically(SiseMotion.spec()) { it },
            exit = slideOutVertically(SiseMotion.spec()) { it },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            val unseen by appViewModel.unseenCount.collectAsStateWithLifecycle()
            MainBar(
                current = currentTab,
                unseen = unseen,
                onOpen = openTab,
                modifier = Modifier.onSizeChanged { barHeightPx = it.height },
            )
        }
    }

    val capture by appViewModel.capture.collectAsStateWithLifecycle()
    capture?.let { state ->
        CaptureSheet(
            state = state,
            onSave = appViewModel::onSaveCaptured,
            onDismiss = appViewModel::onCaptureDismissed,
        )
    }

    val import by appViewModel.import.collectAsStateWithLifecycle()
    import?.let { state ->
        ImportDialog(state = state, onConfirm = appViewModel::onConfirmImport, onDismiss = appViewModel::onImportDismissed)
    }

    val context = LocalContext.current
    val message by appViewModel.message.collectAsStateWithLifecycle()
    val messageText = when (val shown = message) {
        is AppMessage.Imported -> pluralStringResource(R.plurals.import_done, shown.count, shown.count)
        AppMessage.NoLinks -> stringResource(R.string.import_no_links)
        null -> null
    }
    LaunchedEffect(message) {
        val text = messageText ?: return@LaunchedEffect
        appViewModel.onMessageShown()
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()
    }

    val caseToOpen by appViewModel.openCase.collectAsStateWithLifecycle()
    LaunchedEffect(caseToOpen) {
        caseToOpen?.let { neun ->
            openSavedCase(neun)
            appViewModel.onCaseOpened()
        }
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.sideIn(
    direction: AnimatedContentTransitionScope.SlideDirection,
): EnterTransition = slideIntoContainer(direction, SiseMotion.spec()) { it / SIDE_FRACTION } + fadeIn(SiseMotion.spec())

private fun AnimatedContentTransitionScope<NavBackStackEntry>.sideOut(
    direction: AnimatedContentTransitionScope.SlideDirection,
): ExitTransition = slideOutOfContainer(direction, SiseMotion.spec()) { it / SIDE_FRACTION } + fadeOut(SiseMotion.spec())

/** Screens move an eighth of the width: enough to show the direction. */
private const val SIDE_FRACTION = 8

private const val MAX_BAR_FONT_SCALE = 1.08f

/** A main screen, kept clear of the bottom bar drawn over it. */
@Composable
private fun AboveBar(barHeight: Dp, content: @Composable () -> Unit) {
    val padding = PaddingValues(bottom = barHeight)
    Box(
        Modifier
            .padding(padding)
            .consumeWindowInsets(padding),
    ) { content() }
}

@Composable
internal fun MainBar(current: MainTab?, unseen: Int, onOpen: (MainTab) -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier) {
        HorizontalDivider(color = colors.outlineVariant)
        NavigationBar(containerColor = colors.surfaceContainerLow) {
            // Five names side by side only fit a narrow phone a little larger than usual, so
            // with large text these stay all the same size instead of being cut.
            val density = LocalDensity.current
            val limited = Density(density.density, density.fontScale.coerceAtMost(MAX_BAR_FONT_SCALE))
            MainTab.entries.forEach { tab ->
                NavigationBarItem(
                    selected = tab == current,
                    onClick = { if (tab != current) onOpen(tab) },
                    icon = {
                        BadgedBox(
                            badge = {
                                if (tab == MainTab.HOME && unseen > 0) {
                                    Badge(containerColor = colors.tertiary, contentColor = colors.onTertiary) {
                                        CompositionLocalProvider(LocalDensity provides limited) { Text(unseen.toString()) }
                                    }
                                }
                            },
                        ) { Icon(tab.icon(), contentDescription = null) }
                    },
                    label = {
                        CompositionLocalProvider(LocalDensity provides limited) {
                            Text(stringResource(tab.label), maxLines = 1, softWrap = false, fontSize = 11.sp, letterSpacing = 0.sp)
                        }
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = colors.onPrimaryContainer,
                        selectedTextColor = colors.primary,
                        indicatorColor = colors.primaryContainer,
                        unselectedIconColor = colors.onSurfaceVariant,
                        unselectedTextColor = colors.onSurfaceVariant,
                    ),
                )
            }
        }
    }
}

@Composable
private fun MainTab.icon(): Painter = when (this) {
    MainTab.HOME -> painterResource(R.drawable.ic_folder)
    MainTab.AGENDA -> painterResource(R.drawable.ic_event)
    MainTab.SENTENCIAS -> painterResource(R.drawable.ic_library_books)
    MainTab.SEARCH -> rememberVectorPainter(Icons.Filled.Search)
    MainTab.SETTINGS -> rememberVectorPainter(Icons.Filled.Settings)
}
