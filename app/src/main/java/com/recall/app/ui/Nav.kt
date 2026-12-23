package com.recall.app.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import com.recall.app.R
import com.recall.app.data.AppDatabase
import com.recall.app.data.DataTransfer
import com.recall.app.data.Repository
import com.recall.app.ui.library.AddEditScreen
import com.recall.app.ui.library.LibraryScreen
import com.recall.app.ui.library.LibraryView
import com.recall.app.ui.library.LibraryViewModel
import com.recall.app.ui.library.TopicDetailScreen
import com.recall.app.ui.library.TopicDetailViewModel
import com.recall.app.ui.settings.SettingsScreen
import com.recall.app.ui.settings.SettingsViewModel
import com.recall.app.ui.stats.StatsScreen
import com.recall.app.ui.stats.StatsViewModel
import com.recall.app.ui.today.TodayScreen
import com.recall.app.ui.today.TodayViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val headerDate: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)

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
    val icon: Int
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
        Tab(Routes.STATS, Routes.STATS, "Stats", R.drawable.ic_nav_stats)
    )
    // Every Library view shares one route pattern, so only the view argument identifies the root.
    val libraryView = backStackEntry?.arguments?.getString(Args.VIEW) ?: LibraryView.ROOT.name
    val onTab = tabs.any { it.route == currentRoute } &&
        (currentRoute != Routes.LIBRARY || libraryView == LibraryView.ROOT.name)

    // The system selected in Library, so the add button can preselect it.
    var librarySystemId by rememberSaveable { mutableStateOf<String?>(null) }

    val title = when (currentRoute) {
        Routes.LIBRARY -> if (libraryView == LibraryView.ARCHIVED.name) "Archived" else "Library"
        Routes.STATS -> "Stats"
        Routes.DETAIL -> "Topic"
        Routes.ADD_EDIT -> "Add / Edit"
        Routes.SETTINGS -> "Settings"
        else -> "Today"
    }

    Scaffold(
        topBar = {
            RecallTopBar(
                title = title,
                onTab = onTab,
                onBack = { navController.popBackStack() },
                onAdd = {
                    val systemId = librarySystemId.takeIf { currentRoute == Routes.LIBRARY }
                    navController.navigate(Routes.addEdit(systemId = systemId))
                },
                onSettings = { navController.navigate(Routes.settings()) }
            )
        },
        bottomBar = {
            if (onTab) {
                MinimalBottomBar(
                    tabs = tabs,
                    currentRoute = currentRoute,
                    onSelect = { navController.navigateToTab(it) }
                )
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
                    onSystemFilter = { librarySystemId = it }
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

/** True-black header. Tabs show the app name, screen tag, date, add and settings. */
@Composable
private fun RecallTopBar(
    title: String,
    onTab: Boolean,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onSettings: () -> Unit
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (onTab) {
                Column(Modifier.weight(1f).padding(start = 12.dp, top = 6.dp, bottom = 6.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Recall",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold
                            )
                        )
                        Text(
                            text = title.uppercase(),
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                                .semantics { heading() },
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        text = LocalDate.now().format(headerDate),
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onAdd, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Add, contentDescription = "Add topic")
                }
                IconButton(onClick = onSettings, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                }
            } else {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.ArrowBack, contentDescription = "Back")
                }
                Text(
                    text = title,
                    modifier = Modifier.weight(1f).padding(start = 8.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleMedium
                )
                Spacer(Modifier.size(48.dp))
            }
        }
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** Three anchors, icon over label; the selected one is full ink. */
@Composable
private fun MinimalBottomBar(
    tabs: List<Tab>,
    currentRoute: String,
    onSelect: (String) -> Unit
) {
    Column {
        HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
        ) {
            tabs.forEach { tab ->
                val selected = currentRoute == tab.route
                val tint = if (selected) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .selectable(
                            selected = selected,
                            role = Role.Tab,
                            onClick = { onSelect(tab.target) }
                        )
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        painter = painterResource(tab.icon),
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(tab.label, style = MaterialTheme.typography.labelSmall, color = tint)
                }
            }
        }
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
