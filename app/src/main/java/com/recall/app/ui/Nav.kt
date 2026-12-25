package com.recall.app.ui

import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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
    val icon: ImageVector
)

@OptIn(ExperimentalMaterial3Api::class)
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
        Tab(Routes.TODAY, Routes.TODAY, "Today", Icons.Outlined.DateRange),
        Tab(Routes.LIBRARY, Routes.library(), "Library", Icons.Outlined.List),
        Tab(Routes.STATS, Routes.STATS, "Stats", Icons.Outlined.Info)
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
        Routes.MASTER_LIST -> "Master list"
        else -> "Today"
    }

    val quickAddViewModel: QuickAddViewModel =
        viewModel(factory = QuickAddViewModel.factory(repository))
    var quickAddOpen by rememberSaveable { mutableStateOf(false) }
    var librarySystem by rememberSaveable { mutableStateOf<String?>(null) }
    if (quickAddOpen) {
        QuickAddDialog(
            viewModel = quickAddViewModel,
            systemId = librarySystem.takeIf { currentRoute == Routes.LIBRARY },
            onDismiss = { quickAddOpen = false }
        )
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(title) },
                    navigationIcon = {
                        if (!onTab) {
                            IconButton(onClick = { navController.popBackStack() }) {
                                Icon(Icons.Outlined.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    actions = {
                        if (onTab) {
                            if (currentRoute != Routes.STATS) {
                                TextButton(
                                    onClick = {
                                        quickAddViewModel.reset()
                                        quickAddOpen = true
                                    }
                                ) { Text("Quick add") }
                            }
                            IconButton(onClick = { navController.navigate(Routes.settings()) }) {
                                Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
                HorizontalDivider()
            }
        },
        bottomBar = {
            if (onTab) {
                Column {
                    HorizontalDivider()
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.background,
                        tonalElevation = 0.dp
                    ) {
                        tabs.forEach { tab ->
                            NavigationBarItem(
                                selected = currentRoute == tab.route,
                                onClick = { navController.navigateToTab(tab.target) },
                                icon = { Icon(tab.icon, contentDescription = null) },
                                label = { Text(tab.label) }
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
                    onAdd = { navController.navigate(Routes.addEdit(systemId = it)) },
                    onSystemFilter = { librarySystem = it },
                    onMasterList = { navController.navigate(Routes.masterList(it)) }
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
