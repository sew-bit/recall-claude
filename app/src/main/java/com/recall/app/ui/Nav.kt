package com.recall.app.ui

import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.outlined.Add
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import com.recall.app.R
import com.recall.app.ui.components.RungPill
import com.recall.app.ui.started.StartedLine
import com.recall.app.ui.started.StartedViewModel
import com.recall.app.ui.theme.RecallColors
import com.recall.app.ui.theme.monoStyle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.recall.app.data.AppDatabase
import com.recall.app.data.DataTransfer
import com.recall.app.data.Repository
import com.recall.app.ui.library.AddEditScreen
import com.recall.app.ui.library.LibraryScreen
import com.recall.app.ui.library.LibraryView
import com.recall.app.ui.library.LibraryViewModel
import com.recall.app.ui.library.MasterListScreen
import com.recall.app.ui.library.MasterListViewModel
import com.recall.app.ui.library.QuickAddDialog
import com.recall.app.ui.library.QuickAddViewModel
import com.recall.app.ui.library.TopicDetailScreen
import com.recall.app.ui.library.TopicDetailViewModel
import com.recall.app.ui.settings.SettingsScreen
import com.recall.app.ui.settings.SettingsViewModel
import com.recall.app.ui.stats.StatsScreen
import com.recall.app.ui.stats.StatsViewModel
import com.recall.app.ui.today.TodayScreen
import com.recall.app.ui.today.TodayViewModel

object Args {
    const val VIEW = "view"
    const val TOPIC_ID = "topicId"
    const val SYSTEM_ID = "systemId"
    const val OPEN_EXPORT = "openExport"
}

object Routes {
    const val TODAY = "today"
    const val STATS = "stats"
    const val LIBRARY = "library?view={view}"
    const val DETAIL = "detail/{topicId}"
    const val ADD_EDIT = "addedit?topicId={topicId}&systemId={systemId}"
    const val SETTINGS = "settings?openExport={openExport}"
    const val MASTER_LIST = "masterlist?systemId={systemId}"

    fun masterList(systemId: String? = null): String =
        if (systemId == null) "masterlist"
        else "masterlist?${Args.SYSTEM_ID}=${Uri.encode(systemId)}"

    fun library(view: LibraryView = LibraryView.ROOT): String = "library?${Args.VIEW}=${view.name}"

    fun detail(topicId: String): String = "detail/${Uri.encode(topicId)}"

    fun addEdit(topicId: String? = null, systemId: String? = null): String {
        val query = listOfNotNull(
            topicId?.let { "${Args.TOPIC_ID}=${Uri.encode(it)}" },
            systemId?.let { "${Args.SYSTEM_ID}=${Uri.encode(it)}" }
        )
        return if (query.isEmpty()) "addedit" else "addedit?" + query.joinToString("&")
    }

    fun settings(openExport: Boolean = false): String =
        "settings?${Args.OPEN_EXPORT}=$openExport"
}

private data class Tab(
    val route: String,
    val target: String,
    val label: String,
    @DrawableRes val icon: Int
)

@Composable
fun RecallNavHost(
    repository: Repository,
    openExportRequested: Boolean,
    onOpenExportConsumed: () -> Unit
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Routes.TODAY

    val tabs = listOf(
        Tab(Routes.TODAY, Routes.TODAY, "Today", R.drawable.ic_nav_today),
        Tab(Routes.LIBRARY, Routes.library(), "Library", R.drawable.ic_nav_library),
        Tab(Routes.MASTER_LIST, Routes.masterList(), "Master", R.drawable.ic_nav_master),
        Tab(Routes.STATS, Routes.STATS, "Stats", R.drawable.ic_nav_stats)
    )
    // Every Library view shares one route pattern, so only the view argument identifies the root.
    val libraryView = backStackEntry?.arguments?.getString(Args.VIEW) ?: LibraryView.ROOT.name
    val onTab = tabs.any { it.route == currentRoute } &&
        (currentRoute != Routes.LIBRARY || libraryView == LibraryView.ROOT.name)

    val title = when (currentRoute) {
        Routes.LIBRARY -> "Library"
        Routes.STATS -> "Stats"
        Routes.DETAIL -> "Topic"
        Routes.ADD_EDIT -> "Add / Edit"
        Routes.SETTINGS -> "Settings"
        Routes.MASTER_LIST -> "Master"
        else -> "Today"
    }
    val library by remember(repository) { repository.observeLibrary() }
        .collectAsState(initial = null)
    val topicCount = library?.topics?.count { it.archivedAt == null } ?: 0
    val subtitle = when (currentRoute) {
        Routes.STATS -> "Calibration ledger"
        Routes.LIBRARY -> "$topicCount topics"
        Routes.MASTER_LIST -> "$topicCount topics · the source of every list"
        else -> LocalDate.now().format(HEADER_DATE) + " · Reminder queue"
    }
    val startedViewModel: StartedViewModel =
        viewModel(factory = StartedViewModel.factory(repository))

    val quickAddViewModel: QuickAddViewModel =
        viewModel(factory = QuickAddViewModel.factory(repository))
    var quickAddOpen by rememberSaveable { mutableStateOf(false) }
    // The system chip in view, so + files into it.
    var librarySystem by rememberSaveable { mutableStateOf<String?>(null) }
    var masterSystem by rememberSaveable { mutableStateOf<String?>(null) }
    val targetSystem = when (currentRoute) {
        Routes.LIBRARY -> librarySystem
        Routes.MASTER_LIST -> masterSystem
        else -> null
    }
    if (quickAddOpen) {
        QuickAddDialog(
            viewModel = quickAddViewModel,
            systemId = targetSystem,
            onDismiss = { quickAddOpen = false },
            onFullForm = {
                quickAddOpen = false
                navController.navigate(Routes.addEdit(systemId = targetSystem))
            }
        )
    }

    Scaffold(
        topBar = {
            Column(Modifier.statusBarsPadding()) {
                if (onTab) {
                    BrandHeader(
                        tag = title,
                        subtitle = subtitle,
                        onAdd = {
                            quickAddViewModel.reset()
                            quickAddOpen = true
                        },
                        onSettings = { navController.navigate(Routes.settings()) }
                    )
                } else {
                    BackHeader(
                        title = if (currentRoute == Routes.SETTINGS) "System Console" else title,
                        onBack = { navController.popBackStack() }
                    )
                }
                HorizontalDivider()
            }
        },
        bottomBar = {
            if (onTab) {
                Column {
                    StartedLine(
                        viewModel = startedViewModel,
                        onRead = { navController.navigate(Routes.detail(it)) },
                        onPick = { navController.navigateToTab(Routes.masterList()) }
                    )
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth().navigationBarsPadding().selectableGroup()) {
                        tabs.forEach { tab ->
                            TabItem(
                                tab = tab,
                                selected = currentRoute == tab.route,
                                onClick = { navController.navigateToTab(tab.target) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.TODAY,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            composable(Routes.TODAY) {
                val todayViewModel: TodayViewModel =
                    viewModel(factory = TodayViewModel.factory(repository))
                TodayScreen(
                    viewModel = todayViewModel,
                    onAddTopic = { navController.navigate(Routes.addEdit()) }
                )
            }

            composable(
                route = Routes.LIBRARY,
                arguments = listOf(
                    navArgument(Args.VIEW) {
                        type = NavType.StringType
                        defaultValue = LibraryView.ROOT.name
                    }
                )
            ) {
                val libraryViewModel: LibraryViewModel =
                    viewModel(factory = LibraryViewModel.factory(repository))
                LibraryScreen(
                    viewModel = libraryViewModel,
                    onOpenArchived = {
                        navController.navigate(Routes.library(LibraryView.ARCHIVED))
                    },
                    onOpenDetail = { navController.navigate(Routes.detail(it)) },
                    onSystemFilter = { librarySystem = it }
                )
            }

            composable(
                route = Routes.DETAIL,
                arguments = listOf(navArgument(Args.TOPIC_ID) { type = NavType.StringType })
            ) {
                val detailViewModel: TopicDetailViewModel =
                    viewModel(factory = TopicDetailViewModel.factory(repository))
                TopicDetailScreen(
                    viewModel = detailViewModel,
                    onEdit = { navController.navigate(Routes.addEdit(topicId = it)) },
                    onOpen = { navController.navigate(Routes.detail(it)) },
                    onGone = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.ADD_EDIT,
                arguments = listOf(
                    optionalString(Args.TOPIC_ID),
                    optionalString(Args.SYSTEM_ID)
                )
            ) {
                val addEditViewModel: LibraryViewModel =
                    viewModel(factory = LibraryViewModel.factory(repository))
                AddEditScreen(
                    viewModel = addEditViewModel,
                    onFinished = { navController.popBackStack() }
                )
            }

            composable(
                route = Routes.MASTER_LIST,
                arguments = listOf(optionalString(Args.SYSTEM_ID))
            ) {
                val masterViewModel: MasterListViewModel =
                    viewModel(factory = MasterListViewModel.factory(repository))
                val masterState by masterViewModel.state.collectAsState()
                LaunchedEffect(masterState.targetSystemId) {
                    masterSystem = masterState.targetSystemId
                }
                MasterListScreen(
                    viewModel = masterViewModel,
                    onOpenDetail = { navController.navigate(Routes.detail(it)) }
                )
            }

            composable(Routes.STATS) {
                val context = LocalContext.current.applicationContext
                val data = remember { DataTransfer(AppDatabase.getInstance(context)) }
                val statsViewModel: StatsViewModel =
                    viewModel(factory = StatsViewModel.factory(repository, data))
                StatsScreen(statsViewModel)
            }

            composable(
                route = Routes.SETTINGS,
                arguments = listOf(
                    navArgument(Args.OPEN_EXPORT) {
                        type = NavType.BoolType
                        defaultValue = false
                    }
                )
            ) { entry ->
                val openExport = entry.arguments?.getBoolean(Args.OPEN_EXPORT) ?: false
                val context = LocalContext.current.applicationContext
                val data = remember { DataTransfer(AppDatabase.getInstance(context)) }
                val settingsViewModel: SettingsViewModel =
                    viewModel(factory = SettingsViewModel.factory(data))
                SettingsScreen(
                    viewModel = settingsViewModel,
                    openExport = openExport,
                    onArchived = {
                        navController.navigate(Routes.library(LibraryView.ARCHIVED))
                    }
                )
            }
        }

        // Stays after NavHost so the graph is set before navigating.
        LaunchedEffect(openExportRequested) {
            if (openExportRequested) {
                navController.navigate(Routes.settings(openExport = true)) {
                    // A fresh entry, so the export sheet opens even if Settings is showing.
                    popUpTo(Routes.SETTINGS) { inclusive = true }
                }
                onOpenExportConsumed()
            }
        }
    }
}

private val HEADER_DATE = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)

/** "Recall" with a tag naming the screen, a mono subtitle, and the two actions. */
@Composable
private fun BrandHeader(tag: String, subtitle: String, onAdd: () -> Unit, onSettings: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Recall",
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge
                )
                RungPill(tag.uppercase(), color = RecallColors.Faint)
            }
            Text(
                subtitle,
                style = monoStyle(10.5f),
                color = RecallColors.Faint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onAdd) {
            Icon(Icons.Outlined.Add, contentDescription = "Add topic")
        }
        IconButton(onClick = onSettings) {
            Icon(
                Icons.Outlined.Settings,
                contentDescription = "Settings",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BackHeader(title: String, onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.Outlined.ArrowBack, contentDescription = "Back")
        }
        Text(
            title,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium
        )
    }
}

@Composable
private fun TabItem(tab: Tab, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val color = if (selected) MaterialTheme.colorScheme.onSurface else RecallColors.Faint
    Column(
        modifier = modifier
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .padding(top = 8.dp, bottom = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            painterResource(tab.icon),
            contentDescription = null,
            modifier = Modifier.size(19.dp),
            tint = color
        )
        Text(tab.label, style = MaterialTheme.typography.labelMedium, color = color)
    }
}

private fun NavHostController.navigateToTab(route: String) {
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun optionalString(name: String) = navArgument(name) {
    type = NavType.StringType
    nullable = true
    defaultValue = null
}
