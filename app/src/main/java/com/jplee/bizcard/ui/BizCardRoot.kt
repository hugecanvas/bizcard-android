package com.jplee.bizcard.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.jplee.bizcard.di.AppContainer
import com.jplee.bizcard.ui.cards.CardListScreen
import com.jplee.bizcard.ui.detail.CardDetailScreen
import com.jplee.bizcard.ui.edit.CardEditScreen
import com.jplee.bizcard.ui.navigation.Routes
import com.jplee.bizcard.ui.onboarding.OnboardingScreen
import com.jplee.bizcard.ui.settings.SettingsScreen
import com.jplee.bizcard.ui.duplicates.DuplicatesScreen
import com.jplee.bizcard.ui.suggestions.SuggestionsScreen
import com.jplee.bizcard.ui.theme.BizCardTheme
import com.jplee.bizcard.ui.theme.LocalWalletColors

/**
 * 앱 최상위 화면. MainActivity가 이 함수만 호출하므로 시그니처를 유지해요.
 * 시작 화면: 폴더 미지정 → 온보딩, 지정됨 → 명함 목록. 설정을 읽는 동안에는 빈 화면이에요.
 */
@Composable
fun BizCardRoot(container: AppContainer, callerCardId: Long? = null, onCallerOpened: () -> Unit = {}) {
    BizCardTheme {
        // 설정을 읽는 동안에도 화면 머리글과 같은 색이라 흰 화면이 번쩍이지 않아요.
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = LocalWalletColors.current.header,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            val rootVm: RootViewModel = viewModel(factory = RootViewModel.factory(container))
            val startRoute by rootVm.startRoute.collectAsStateWithLifecycle()
            startRoute?.let { BizCardNavHost(container, it, callerCardId, onCallerOpened) }
        }
    }
}

@Composable
private fun BizCardNavHost(
    container: AppContainer,
    startRoute: String,
    callerCardId: Long?,
    onCallerOpened: () -> Unit,
) {
    val navController = rememberNavController()
    val idArgument = listOf(navArgument(Routes.ARG_ID) { type = NavType.LongType })

    LaunchedEffect(callerCardId) {
        if (callerCardId != null) {
            navController.navigate(Routes.cardDetail(callerCardId)) { launchSingleTop = true }
            onCallerOpened()
        }
    }
    NavHost(navController = navController, startDestination = startRoute) {
        composable(Routes.ONBOARDING) { entry ->
            OnboardingScreen(
                container = container,
                onFinished = {
                    if (navController.isCurrent(entry)) {
                        navController.navigate(Routes.CARDS) {
                            popUpTo(Routes.ONBOARDING) { inclusive = true }
                            launchSingleTop = true
                        }
                    }
                },
            )
        }
        composable(Routes.CARDS) { entry ->
            CardListScreen(
                container = container,
                onOpenCard = { id -> if (navController.isCurrent(entry)) navController.navigate(Routes.cardDetail(id)) },
                onOpenSettings = { if (navController.isCurrent(entry)) navController.navigate(Routes.SETTINGS) },
                onOpenDuplicates = { if (navController.isCurrent(entry)) navController.navigate(Routes.DUPLICATES) },
            )
        }
        composable(Routes.CARD_DETAIL, arguments = idArgument) { entry ->
            val id = entry.arguments?.getLong(Routes.ARG_ID) ?: 0L
            CardDetailScreen(
                container = container,
                cardId = id,
                onBack = { navController.popIfCurrent(entry) },
                onEdit = { if (navController.isCurrent(entry)) navController.navigate(Routes.cardEdit(id)) },
                onDeleted = { navController.popIfCurrent(entry) },
            )
        }
        composable(Routes.CARD_EDIT, arguments = idArgument) { entry ->
            val id = entry.arguments?.getLong(Routes.ARG_ID) ?: 0L
            CardEditScreen(
                container = container,
                cardId = id,
                onDone = { navController.popIfCurrent(entry) },
            )
        }
        composable(Routes.SETTINGS) { entry ->
            SettingsScreen(
                container = container,
                onBack = { navController.popIfCurrent(entry) },
                onOpenSuggestions = { if (navController.isCurrent(entry)) navController.navigate(Routes.SUGGESTIONS) },
                onOpenDuplicates = { if (navController.isCurrent(entry)) navController.navigate(Routes.DUPLICATES) },
            )
        }
        composable(Routes.DUPLICATES) { entry ->
            DuplicatesScreen(container, onBack = { navController.popIfCurrent(entry) })
        }
        composable(Routes.SUGGESTIONS) { entry ->
            SuggestionsScreen(
                container = container,
                onBack = { navController.popIfCurrent(entry) },
            )
        }
    }
}

/**
 * 이 화면이 지금 맨 위 화면인지. 빠른 중복 탭으로 두 번 이동하거나 두 번 뒤로 가는 것을 막아요.
 * (폴더 선택 결과처럼 화면이 RESUMED 되기 전에 오는 이벤트도 놓치지 않도록 수명주기 대신 백스택으로 판단해요)
 */
private fun NavHostController.isCurrent(entry: NavBackStackEntry): Boolean =
    currentBackStackEntry?.id == entry.id

private fun NavHostController.popIfCurrent(entry: NavBackStackEntry) {
    if (isCurrent(entry)) popBackStack()
}
