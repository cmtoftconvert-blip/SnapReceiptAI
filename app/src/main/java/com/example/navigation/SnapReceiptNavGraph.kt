package com.example.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.AppContainer
import com.example.core.designsystem.BottomNavTab
import com.example.core.designsystem.SnapReceiptBottomBar
import com.example.domain.model.ExtractionStatus
import com.example.feature.account.AccountBackupScreen
import com.example.feature.account.AccountBackupViewModel
import com.example.feature.assistant.AskAiScreen
import com.example.feature.assistant.AskAiViewModel
import com.example.feature.budgets.BudgetsScreen
import com.example.feature.budgets.BudgetsViewModel
import com.example.feature.dashboard.HomeScreen
import com.example.feature.dashboard.HomeViewModel
import com.example.feature.insights.InsightsScreen
import com.example.feature.insights.InsightsViewModel
import com.example.feature.onboarding.OnboardingScreen
import com.example.feature.onboarding.SplashScreen
import com.example.feature.processing.ProcessingScreen
import com.example.feature.processing.ProcessingViewModel
import com.example.feature.receipts.ReceiptDetailsScreen
import com.example.feature.receipts.ReceiptsScreen
import com.example.feature.receipts.ReceiptsViewModel
import com.example.feature.reports.ExportReportsScreen
import com.example.feature.reports.ExportReportsViewModel
import com.example.feature.review.ReviewScreen
import com.example.feature.review.ReviewViewModel
import com.example.feature.review.SavedConfirmationScreen
import com.example.feature.scanner.ScannerScreen
import com.example.feature.scanner.ScannerViewModel
import com.example.feature.settings.SettingsScreen
import com.example.feature.settings.SettingsViewModel

@Composable
fun SnapReceiptNavGraph(
    container: AppContainer,
    navController: NavHostController = rememberNavController(),
    startDestination: Any = SplashRoute
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination

    val currentTab: BottomNavTab? = when {
        destination?.hasRoute<HomeRoute>() == true -> BottomNavTab.HOME
        destination?.hasRoute<ReceiptsRoute>() == true -> BottomNavTab.RECEIPTS
        destination?.hasRoute<InsightsRoute>() == true -> BottomNavTab.INSIGHTS
        destination?.hasRoute<SettingsRoute>() == true -> BottomNavTab.SETTINGS
        else -> null
    }

    Scaffold(
        contentWindowInsets = if (currentTab != null) WindowInsets.safeDrawing else WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (currentTab != null) {
                SnapReceiptBottomBar(
                    currentTab = currentTab,
                    onSelectTab = { tab ->
                        when (tab) {
                            BottomNavTab.HOME -> navController.navigate(HomeRoute) {
                                popUpTo<HomeRoute> { inclusive = false }
                                launchSingleTop = true
                            }
                            BottomNavTab.RECEIPTS -> navController.navigate(ReceiptsRoute()) {
                                popUpTo<HomeRoute> { inclusive = false }
                                launchSingleTop = true
                            }
                            BottomNavTab.SCAN -> navController.navigate(ScannerRoute())
                            BottomNavTab.INSIGHTS -> navController.navigate(InsightsRoute) {
                                popUpTo<HomeRoute> { inclusive = false }
                                launchSingleTop = true
                            }
                            BottomNavTab.SETTINGS -> navController.navigate(SettingsRoute) {
                                popUpTo<HomeRoute> { inclusive = false }
                                launchSingleTop = true
                            }
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            NavHost(
                navController = navController,
                startDestination = startDestination
            ) {
                // 01 Splash
                composable<SplashRoute> {
                    SplashScreen(
                        database = container.database,
                        settingsDataStore = container.settingsDataStore,
                        onNavigateToOnboarding = {
                            navController.navigate(OnboardingRoute) {
                                popUpTo<SplashRoute> { inclusive = true }
                            }
                        },
                        onNavigateToHome = {
                            navController.navigate(HomeRoute) {
                                popUpTo<SplashRoute> { inclusive = true }
                            }
                        }
                    )
                }

                // 02 Onboarding
                composable<OnboardingRoute> {
                    OnboardingScreen(
                        settingsDataStore = container.settingsDataStore,
                        onCompleted = {
                            navController.navigate(HomeRoute) {
                                popUpTo<OnboardingRoute> { inclusive = true }
                            }
                        }
                    )
                }

                // 03 Home Dashboard
                composable<HomeRoute> {
                    val vm: HomeViewModel = viewModel(
                        factory = viewModelFactory {
                            initializer {
                                HomeViewModel(
                                    receiptRepository = container.receiptRepository,
                                    insightsRepository = container.insightsRepository,
                                    settingsDataStore = container.settingsDataStore
                                )
                            }
                        }
                    )
                    HomeScreen(
                        viewModel = vm,
                        onScanClick = { navController.navigate(ScannerRoute()) },
                        onOpenInsights = { navController.navigate(InsightsRoute) },
                        onOpenCategoryReceipts = { catId ->
                            navController.navigate(ReceiptsRoute(initialCategoryId = catId))
                        },
                        onOpenReceiptDetails = { id ->
                            navController.navigate(ReceiptDetailsRoute(receiptId = id))
                        },
                        onOpenPendingReceipt = { id, status ->
                            if (status == ExtractionStatus.REVIEW_REQUIRED || status == ExtractionStatus.FAILED) {
                                navController.navigate(ReviewRoute(receiptId = id))
                            } else {
                                navController.navigate(ProcessingRoute(receiptId = id))
                            }
                        },
                        onOpenAskAi = { navController.navigate(AskAiRoute) },
                        onOpenSettings = { navController.navigate(SettingsRoute) },
                        onOpenAllReceipts = { navController.navigate(ReceiptsRoute()) }
                    )
                }

                // 04 Receipt Scanner
                composable<ScannerRoute> { entry ->
                    val route = entry.toRoute<ScannerRoute>()
                    val vm: ScannerViewModel = viewModel(
                        key = "scanner_${route.retakeForReceiptId ?: "new"}",
                        factory = viewModelFactory {
                            initializer {
                                ScannerViewModel(
                                    retakeForReceiptId = route.retakeForReceiptId,
                                    imageStorageManager = container.imageStorageManager,
                                    receiptRepository = container.receiptRepository
                                )
                            }
                        }
                    )
                    ScannerScreen(
                        viewModel = vm,
                        onBack = { navController.popBackStack() },
                        onProcessReceipt = { receiptId ->
                            navController.navigate(ProcessingRoute(receiptId = receiptId)) {
                                popUpTo<ScannerRoute> { inclusive = true }
                            }
                        }
                    )
                }

                // 05 Processing Receipt
                composable<ProcessingRoute> { entry ->
                    val route = entry.toRoute<ProcessingRoute>()
                    val appContext = LocalContext.current.applicationContext
                    val vm: ProcessingViewModel = viewModel(
                        key = "processing_${route.receiptId}",
                        factory = viewModelFactory {
                            initializer {
                                ProcessingViewModel(
                                    receiptId = route.receiptId,
                                    appContext = appContext,
                                    receiptRepository = container.receiptRepository
                                )
                            }
                        }
                    )
                    ProcessingScreen(
                        receiptId = route.receiptId,
                        viewModel = vm,
                        onReadyForReview = { id ->
                            navController.navigate(ReviewRoute(receiptId = id)) {
                                popUpTo<ProcessingRoute> { inclusive = true }
                            }
                        },
                        onCancel = { navController.popBackStack() }
                    )
                }

                // 06 Review & Confirm
                composable<ReviewRoute> { entry ->
                    val route = entry.toRoute<ReviewRoute>()
                    val vm: ReviewViewModel = viewModel(
                        key = "review_${route.receiptId}",
                        factory = viewModelFactory {
                            initializer {
                                ReviewViewModel(
                                    receiptId = route.receiptId,
                                    receiptRepository = container.receiptRepository,
                                    settingsDataStore = container.settingsDataStore
                                )
                            }
                        }
                    )
                    ReviewScreen(
                        receiptId = route.receiptId,
                        viewModel = vm,
                        onBack = { navController.popBackStack() },
                        onRetake = { id ->
                            navController.navigate(ScannerRoute(retakeForReceiptId = id))
                        },
                        onSaved = { id ->
                            navController.navigate(SavedConfirmationRoute(receiptId = id)) {
                                popUpTo<ReviewRoute> { inclusive = true }
                            }
                        }
                    )
                }

                // 07 Saved Confirmation
                composable<SavedConfirmationRoute> { entry ->
                    val route = entry.toRoute<SavedConfirmationRoute>()
                    SavedConfirmationScreen(
                        receiptId = route.receiptId,
                        receiptRepository = container.receiptRepository,
                        settingsDataStore = container.settingsDataStore,
                        onScanAnother = {
                            navController.navigate(ScannerRoute()) {
                                popUpTo<SavedConfirmationRoute> { inclusive = true }
                            }
                        },
                        onViewDetails = { id ->
                            navController.navigate(ReceiptDetailsRoute(receiptId = id)) {
                                popUpTo<SavedConfirmationRoute> { inclusive = true }
                            }
                        },
                        onGoHome = {
                            navController.navigate(HomeRoute) {
                                popUpTo<HomeRoute> { inclusive = false }
                                launchSingleTop = true
                            }
                        }
                    )
                }

                // 08 Receipt Library
                composable<ReceiptsRoute> { entry ->
                    val route = entry.toRoute<ReceiptsRoute>()
                    val vm: ReceiptsViewModel = viewModel(
                        key = "receipts_${route.initialCategoryId ?: "all"}",
                        factory = viewModelFactory {
                            initializer {
                                ReceiptsViewModel(
                                    initialCategoryId = route.initialCategoryId,
                                    receiptRepository = container.receiptRepository,
                                    settingsDataStore = container.settingsDataStore
                                )
                            }
                        }
                    )
                    ReceiptsScreen(
                        viewModel = vm,
                        onOpenReceiptDetails = { id ->
                            navController.navigate(ReceiptDetailsRoute(receiptId = id))
                        },
                        onOpenScanner = { navController.navigate(ScannerRoute()) },
                        onExportSelected = { selected ->
                            val csv = if (selected.isEmpty()) null else selected.joinToString(",")
                            navController.navigate(ExportReportsRoute(preselectedIdsCsv = csv))
                        }
                    )
                }

                // 09 Receipt Details
                composable<ReceiptDetailsRoute> { entry ->
                    val route = entry.toRoute<ReceiptDetailsRoute>()
                    ReceiptDetailsScreen(
                        receiptId = route.receiptId,
                        receiptRepository = container.receiptRepository,
                        settingsDataStore = container.settingsDataStore,
                        reportExporter = container.reportExporter,
                        onBack = { navController.popBackStack() },
                        onEditReceipt = { id ->
                            navController.navigate(ReviewRoute(receiptId = id))
                        },
                        onExportSingleReceipt = { id ->
                            navController.navigate(ExportReportsRoute(preselectedIdsCsv = id))
                        }
                    )
                }

                // 10 Insights & Analytics
                composable<InsightsRoute> {
                    val vm: InsightsViewModel = viewModel(
                        factory = viewModelFactory {
                            initializer {
                                InsightsViewModel(
                                    receiptRepository = container.receiptRepository,
                                    budgetRepository = container.budgetRepository,
                                    insightsRepository = container.insightsRepository,
                                    settingsDataStore = container.settingsDataStore
                                )
                            }
                        }
                    )
                    InsightsScreen(
                        viewModel = vm,
                        onOpenAskAi = { navController.navigate(AskAiRoute) },
                        onOpenBudgets = { navController.navigate(BudgetsRoute) },
                        onOpenCategoryReceipts = { catId ->
                            navController.navigate(ReceiptsRoute(initialCategoryId = catId))
                        }
                    )
                }

                // 11 Ask SnapReceipt AI
                composable<AskAiRoute> {
                    val vm: AskAiViewModel = viewModel(
                        factory = viewModelFactory {
                            initializer {
                                AskAiViewModel(
                                    insightsRepository = container.insightsRepository,
                                    settingsDataStore = container.settingsDataStore
                                )
                            }
                        }
                    )
                    AskAiScreen(
                        viewModel = vm,
                        onBack = { navController.popBackStack() },
                        onOpenReceiptDetails = { id ->
                            navController.navigate(ReceiptDetailsRoute(receiptId = id))
                        }
                    )
                }

                // 12 Budgets
                composable<BudgetsRoute> {
                    val vm: BudgetsViewModel = viewModel(
                        factory = viewModelFactory {
                            initializer {
                                BudgetsViewModel(
                                    budgetRepository = container.budgetRepository,
                                    settingsDataStore = container.settingsDataStore
                                )
                            }
                        }
                    )
                    BudgetsScreen(
                        viewModel = vm,
                        onBack = { navController.popBackStack() }
                    )
                }

                // 13 Export & Reports
                composable<ExportReportsRoute> { entry ->
                    val route = entry.toRoute<ExportReportsRoute>()
                    val vm: ExportReportsViewModel = viewModel(
                        key = "export_${route.preselectedIdsCsv ?: "all"}",
                        factory = viewModelFactory {
                            initializer {
                                ExportReportsViewModel(
                                    preselectedIdsCsv = route.preselectedIdsCsv,
                                    receiptRepository = container.receiptRepository,
                                    settingsDataStore = container.settingsDataStore,
                                    reportExporter = container.reportExporter
                                )
                            }
                        }
                    )
                    ExportReportsScreen(
                        viewModel = vm,
                        onBack = { navController.popBackStack() }
                    )
                }

                // 14 Settings
                composable<SettingsRoute> {
                    val vm: SettingsViewModel = viewModel(
                        factory = viewModelFactory {
                            initializer {
                                SettingsViewModel(
                                    settingsDataStore = container.settingsDataStore,
                                    receiptRepository = container.receiptRepository,
                                    budgetRepository = container.budgetRepository,
                                    insightsRepository = container.insightsRepository
                                )
                            }
                        }
                    )
                    SettingsScreen(
                        viewModel = vm,
                        onOpenAccountBackup = { navController.navigate(AccountBackupRoute) },
                        onOpenExportReports = { navController.navigate(ExportReportsRoute()) },
                        onOpenBudgets = { navController.navigate(BudgetsRoute) }
                    )
                }

                // 15 Cloud Backup & Account
                composable<AccountBackupRoute> {
                    val vm: AccountBackupViewModel = viewModel(
                        factory = viewModelFactory {
                            initializer {
                                AccountBackupViewModel(
                                    cloudBackupRepository = container.cloudBackupRepository,
                                    receiptRepository = container.receiptRepository,
                                    budgetRepository = container.budgetRepository,
                                    settingsDataStore = container.settingsDataStore
                                )
                            }
                        }
                    )
                    AccountBackupScreen(
                        viewModel = vm,
                        onBack = { navController.popBackStack() }
                    )
                }
            }
        }
    }
}
