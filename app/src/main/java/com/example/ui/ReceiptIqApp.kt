package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.RateReview
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.model.UiState
import com.example.ui.auth.AuthScreen
import com.example.ui.screens.CategoriesScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.ReceiptsScreen
import com.example.ui.screens.ReviewScreen
import com.example.ui.screens.SettingsDialog
import com.example.ui.screens.UploadScreen
import com.example.ui.viewmodel.ReceiptIqViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ReceiptIqDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    DASHBOARD("dashboard", "Dashboard", Icons.Filled.Dashboard),
    UPLOAD("upload", "Upload", Icons.Filled.CloudUpload),
    RECEIPTS("receipts", "Receipts", Icons.Filled.ReceiptLong),
    CATEGORIES("categories", "Categories", Icons.Filled.Style),
    REVIEW("review", "Review", Icons.Filled.RateReview)
}

@Composable
fun ReceiptIqApp(
    darkThemeEnabled: Boolean,
    onToggleDarkTheme: (Boolean) -> Unit
) {
    var currentUser by remember { mutableStateOf<FirebaseUser?>(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    val signedInUser = currentUser
    if (signedInUser == null) {
        AuthScreen(
            onSignedIn = {
                currentUser = Firebase.auth.currentUser
            }
        )
    } else {
        key(signedInUser.uid) {
            AuthenticatedReceiptIqShell(
                user = signedInUser,
                darkThemeEnabled = darkThemeEnabled,
                onToggleDarkTheme = onToggleDarkTheme
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedReceiptIqShell(
    user: FirebaseUser,
    darkThemeEnabled: Boolean,
    onToggleDarkTheme: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vm: ReceiptIqViewModel = viewModel(
        key = user.uid,
        factory = remember(user.uid) { ReceiptIqViewModel.factory(context, user.uid) }
    )

    LaunchedEffect(user.uid) {
        vm.ensureInitialized(user)
    }

    val profileState by vm.userProfile.collectAsStateWithLifecycle()
    val categoriesState by vm.categories.collectAsStateWithLifecycle()
    val entitiesState by vm.entityGroups.collectAsStateWithLifecycle()
    val receiptsState by vm.receipts.collectAsStateWithLifecycle()
    val transactionsState by vm.transactions.collectAsStateWithLifecycle()
    val batchState by vm.batchState.collectAsStateWithLifecycle()
    val selectedReceiptId by vm.selectedReceiptId.collectAsStateWithLifecycle()
    val snackbarMessage by vm.snackbarMessage.collectAsStateWithLifecycle()
    val busyMessage by vm.busyMessage.collectAsStateWithLifecycle()
    val backendHealth by vm.backendHealth.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var currentDest by remember { mutableStateOf(ReceiptIqDestination.DASHBOARD) }
    var showSettings by remember { mutableStateOf(false) }

    // Return to Dashboard on system Back when on a non-home tab
    if (currentDest != ReceiptIqDestination.DASHBOARD) {
        BackHandler { currentDest = ReceiptIqDestination.DASHBOARD }
    }

    LaunchedEffect(snackbarMessage) {
        snackbarMessage?.let {
            snackbarHostState.showSnackbar(it)
            vm.clearMessage()
        }
    }

    val profile = (profileState as? UiState.Success)?.data
    val categories = (categoriesState as? UiState.Success)?.data ?: emptyList()
    val entities = (entitiesState as? UiState.Success)?.data ?: emptyList()
    val receipts = (receiptsState as? UiState.Success)?.data ?: emptyList()
    val transactions = (transactionsState as? UiState.Success)?.data ?: emptyList()

    val isLoadingInitial = receiptsState is UiState.Loading && categoriesState is UiState.Loading

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 700.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Filled.DocumentScanner,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "ReceiptIQ",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showSettings = true },
                            modifier = Modifier.testTag("open_settings_button")
                        ) {
                            Icon(Icons.Filled.Settings, contentDescription = "Settings")
                        }
                    }
                )
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        ReceiptIqDestination.entries.forEach { dest ->
                            NavigationBarItem(
                                selected = currentDest == dest,
                                onClick = { currentDest = dest },
                                icon = { Icon(dest.icon, contentDescription = dest.label) },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        ReceiptIqDestination.entries.forEach { dest ->
                            NavigationRailItem(
                                selected = currentDest == dest,
                                onClick = { currentDest = dest },
                                icon = { Icon(dest.icon, contentDescription = dest.label) },
                                label = { Text(dest.label) },
                                modifier = Modifier.testTag("nav_${dest.route}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 920.dp)
                            .fillMaxSize()
                    ) {
                        if (isLoadingInitial) {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator()
                            }
                        } else {
                            when (currentDest) {
                                ReceiptIqDestination.DASHBOARD -> DashboardScreen(
                                    receipts = receipts,
                                    transactions = transactions,
                                    categories = categories,
                                    onNavigateUpload = { currentDest = ReceiptIqDestination.UPLOAD },
                                    onExportPdf = { list -> vm.exportConsolidatedPdf(list) },
                                    onExportExcel = { list -> vm.exportConsolidatedExcel(list) },
                                    onSaveTransaction = { tx -> vm.saveManualTransaction(tx) },
                                    onDeleteTransaction = { id -> vm.deleteTransaction(id) }
                                )

                                ReceiptIqDestination.UPLOAD -> UploadScreen(
                                    categories = categories,
                                    batchState = batchState,
                                    defaultLanguage = profile?.preferredLanguage ?: "eng+kan",
                                    onStartBatch = { inputs, cat, lang ->
                                        vm.startBatchOcr(inputs, cat, lang)
                                    },
                                    onRetryFailed = { cat, lang ->
                                        vm.retryFailedBatch(cat, lang)
                                    },
                                    onCancelBatch = { vm.cancelBatch() },
                                    onClearBatch = { vm.clearBatch() },
                                    onOpenReview = { id ->
                                        vm.selectReceipt(id)
                                        currentDest = ReceiptIqDestination.REVIEW
                                    },
                                    onExportBatchPdf = { list ->
                                        vm.exportConsolidatedPdf(list, "Consolidated Receipt Report")
                                    },
                                    onExportBatchExcel = { list -> vm.exportConsolidatedExcel(list) }
                                )

                                ReceiptIqDestination.RECEIPTS -> ReceiptsScreen(
                                    receipts = receipts,
                                    categories = categories,
                                    entityGroups = entities,
                                    onOpenReview = { id ->
                                        vm.selectReceipt(id)
                                        currentDest = ReceiptIqDestination.REVIEW
                                    },
                                    onEditEntityQuick = { r, name, addr ->
                                        vm.updateReceiptEntityQuick(r, name, addr)
                                    },
                                    onAssignCategory = { r, cat -> vm.assignReceiptCategory(r, cat) },
                                    onDeleteReceipt = { id -> vm.deleteReceipt(id) },
                                    onExportPdf = { list, templeMode ->
                                        vm.exportConsolidatedPdf(
                                            targetReceipts = list,
                                            title = "Consolidated Receipt Report",
                                            templeGroupedMode = templeMode
                                        )
                                    },
                                    onExportExcel = { list -> vm.exportConsolidatedExcel(list) }
                                )

                                ReceiptIqDestination.CATEGORIES -> CategoriesScreen(
                                    categories = categories,
                                    receipts = receipts,
                                    transactions = transactions,
                                    onSaveCategory = { cat -> vm.saveCategory(cat) },
                                    onDeleteCategory = { id -> vm.deleteCategory(id) },
                                    onOpenReview = { id ->
                                        vm.selectReceipt(id)
                                        currentDest = ReceiptIqDestination.REVIEW
                                    },
                                    onExportPdf = { list, _ -> vm.exportConsolidatedPdf(list, "Consolidated Receipt Report") },
                                    onExportExcel = { list -> vm.exportConsolidatedExcel(list) }
                                )

                                ReceiptIqDestination.REVIEW -> ReviewScreen(
                                    receipts = receipts,
                                    selectedReceiptId = selectedReceiptId,
                                    categories = categories,
                                    entityGroups = entities,
                                    onSelectReceipt = { id -> vm.selectReceipt(id) },
                                    onLoadPreview = { r -> vm.loadPreviewBitmap(r) },
                                    onLoadThumbnail = { r -> vm.loadThumbnailBitmap(r) },
                                    onReRunOcr = { r, lang -> vm.reRunOcr(r, lang) },
                                    onSaveChanges = { r, f, i, en, ea, amt, dt, cid, cname, pm, rno, dn, w ->
                                        vm.saveReceiptReview(r, f, i, en, ea, amt, dt, cid, cname, pm, rno, dn, w)
                                    },
                                    onExportPdf = { r -> vm.exportConsolidatedPdf(listOf(r), "Consolidated Receipt Report") },
                                    onExportExcel = { r -> vm.exportConsolidatedExcel(listOf(r)) }
                                )
                            }
                        }

                        if (busyMessage != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shadowElevation = 4.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .align(Alignment.TopCenter)
                            ) {
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    Text(
                                        text = busyMessage!!,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            userEmail = user.email ?: user.displayName ?: "Signed-in User",
            profile = profile,
            darkThemeEnabled = darkThemeEnabled,
            backendHealth = backendHealth,
            onToggleDarkTheme = onToggleDarkTheme,
            onSavePreferences = { lang, url ->
                vm.updatePreferences(preferredLanguage = lang, backendBaseUrl = url)
            },
            onTestBackend = { url -> vm.testBackendHealth(url) },
            onSignOut = {
                showSettings = false
                scope.launch {
                    withContext(NonCancellable) {
                        vm.cancelBatch()
                        Firebase.auth.signOut()
                    }
                }
            },
            onDismiss = { showSettings = false }
        )
    }
}
