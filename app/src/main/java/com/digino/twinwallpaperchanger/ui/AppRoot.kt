package com.digino.twinwallpaperchanger.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.TabletAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.digino.twinwallpaperchanger.R
import com.digino.twinwallpaperchanger.domain.model.Screen
import com.digino.twinwallpaperchanger.ui.albumdetail.AlbumDetailScreen
import com.digino.twinwallpaperchanger.ui.albums.AlbumListScreen
import com.digino.twinwallpaperchanger.ui.editor.CropEditorScreen
import com.digino.twinwallpaperchanger.ui.help.HelpScreen
import com.digino.twinwallpaperchanger.ui.settings.SettingsScreen
import com.digino.twinwallpaperchanger.ui.viewer.ImageViewerScreen
import kotlinx.serialization.Serializable
import kotlin.reflect.KClass

@Serializable
data object OuterAlbumsRoute

@Serializable
data object InnerAlbumsRoute

@Serializable
data object SettingsRoute

@Serializable
data object HelpRoute

@Serializable
data class AlbumDetailRoute(val albumId: Long, val openPicker: Boolean = false)

@Serializable
data class ImageViewerRoute(val albumId: Long, val imageId: Long)

@Serializable
data class CropEditorRoute(val albumId: Long, val imageId: Long)

/** 하단 내비게이션 3탭(plan.md §6.1). */
private enum class TopLevelTab(
    val route: Any,
    val routeClass: KClass<*>,
    @StringRes val label: Int,
    val icon: ImageVector,
) {
    OUTER(OuterAlbumsRoute, OuterAlbumsRoute::class, R.string.tab_outer_albums, Icons.Outlined.PhoneAndroid),
    INNER(InnerAlbumsRoute, InnerAlbumsRoute::class, R.string.tab_inner_albums, Icons.Outlined.TabletAndroid),
    SETTINGS(SettingsRoute, SettingsRoute::class, R.string.tab_settings, Icons.Outlined.Settings),
}

/**
 * 탭 화면에서만 하단 내비게이션을 보여 준다. 상단바는 각 화면이 직접 그린다.
 * 바깥 Scaffold는 하단 바 높이만큼만 패딩을 주고, 그만큼의 인셋을 소비해서 안쪽 Scaffold가 중복으로 띄우지 않게 한다.
 */
@Composable
fun AppRoot() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    val currentTab = TopLevelTab.entries.firstOrNull { tab ->
        destination?.hierarchy?.any { it.hasRoute(tab.routeClass) } == true
    }
    val openHelp = { navController.navigate(HelpRoute) }
    val openAlbum = { albumId: Long, openPicker: Boolean -> navController.navigate(AlbumDetailRoute(albumId, openPicker)) }
    val back: () -> Unit = { navController.popBackStack() }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            if (currentTab != null) {
                NavigationBar {
                    TopLevelTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = tab == currentTab,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = null) },
                            label = { Text(stringResource(tab.label)) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = OuterAlbumsRoute,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            composable<OuterAlbumsRoute> { AlbumListScreen(Screen.OUTER, openAlbum, openHelp) }
            composable<InnerAlbumsRoute> { AlbumListScreen(Screen.INNER, openAlbum, openHelp) }
            composable<SettingsRoute> { SettingsScreen(openHelp) }
            composable<HelpRoute> { HelpScreen(back) }
            composable<AlbumDetailRoute> { entry ->
                val route = entry.toRoute<AlbumDetailRoute>()
                AlbumDetailScreen(route.albumId, route.openPicker, back) { imageId ->
                    navController.navigate(ImageViewerRoute(route.albumId, imageId))
                }
            }
            composable<ImageViewerRoute> { entry ->
                val route = entry.toRoute<ImageViewerRoute>()
                ImageViewerScreen(route.albumId, route.imageId, back) { imageId ->
                    navController.navigate(CropEditorRoute(route.albumId, imageId))
                }
            }
            composable<CropEditorRoute> { entry ->
                val route = entry.toRoute<CropEditorRoute>()
                CropEditorScreen(route.albumId, route.imageId, back)
            }
        }
    }
}
