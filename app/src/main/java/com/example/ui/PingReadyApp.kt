package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Contacts
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.ai.GeminiReminderService
import com.example.data.PingReadyRepository
import com.example.ui.auth.AuthScreen
import com.example.ui.auth.attemptAutoSignIn
import com.example.ui.auth.signOut
import com.example.ui.screens.ContactsTab
import com.example.ui.screens.ReadyToSendSheet
import com.example.ui.screens.RemindersTab
import com.example.ui.screens.SettingsTab
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

enum class PingReadyTab(val label: String) {
    REMINDERS("Reminders"),
    CONTACTS("Contacts"),
    SETTINGS("Settings")
}

internal fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { auth ->
        trySend(auth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

@Composable
fun PingReadyApp(
    notificationReminderId: String?,
    onConsumeNotificationReminderId: () -> Unit,
    auth: FirebaseAuth = Firebase.auth
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val currentUser by auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)

    LaunchedEffect(Unit) {
        if (auth.currentUser == null) {
            attemptAutoSignIn(
                context = context,
                credentialManager = credentialManager,
                onAuthSuccess = {},
                onUnauthenticated = {},
                scope = scope
            )
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = {})
    } else {
        val uid = user.uid
        key(uid) {
            val viewModel: PingReadyViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY]) {
                            "APPLICATION_KEY missing from CreationExtras"
                        }
                        val databaseId = app.getString(R.string.firestore_database_id)
                        val db = FirebaseFirestore.getInstance(databaseId)
                        PingReadyViewModel(
                            repository = PingReadyRepository(db),
                            aiService = GeminiReminderService(),
                            currentUserId = uid,
                            appContext = app.applicationContext
                        )
                    }
                }
            )

            AuthenticatedPingReadyScaffold(
                viewModel = viewModel,
                userEmail = user.email,
                userName = user.displayName,
                notificationReminderId = notificationReminderId,
                onConsumeNotificationReminderId = onConsumeNotificationReminderId,
                onSignOut = {
                    signOut(credentialManager = credentialManager, scope = scope)
                }
            )
        }
    }
}

@Composable
private fun AuthenticatedPingReadyScaffold(
    viewModel: PingReadyViewModel,
    userEmail: String?,
    userName: String?,
    notificationReminderId: String?,
    onConsumeNotificationReminderId: () -> Unit,
    onSignOut: () -> Unit
) {
    val contactsState by viewModel.contactsState.collectAsStateWithLifecycle()
    val remindersState by viewModel.remindersState.collectAsStateWithLifecycle()
    val settings by viewModel.settingsState.collectAsStateWithLifecycle()
    val quickNote by viewModel.quickNote.collectAsStateWithLifecycle()
    val parseState by viewModel.parseState.collectAsStateWithLifecycle()
    val toneState by viewModel.toneState.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    val pendingSendConfirmation by viewModel.pendingSendConfirmation.collectAsStateWithLifecycle()
    val activeReadyId by viewModel.activeReadyReminderId.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    val isSaving by viewModel.isSaving.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(PingReadyTab.REMINDERS) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(notificationReminderId) {
        if (!notificationReminderId.isNullOrBlank()) {
            currentTab = PingReadyTab.REMINDERS
            viewModel.openReadyToSend(notificationReminderId)
            onConsumeNotificationReminderId()
        }
    }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeSnackbar()
        }
    }

    val allReminders = (remindersState as? UiState.Success)?.data ?: emptyList()
    val activeReadyReminder = remember(allReminders, activeReadyId) {
        activeReadyId?.let { id -> allReminders.firstOrNull { it.id == id } }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        PingReadyTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_tab_${tab.name.lowercase()}")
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
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        PingReadyTab.entries.forEach { tab ->
                            val selected = currentTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentTab = tab },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag("nav_rail_${tab.name.lowercase()}")
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    val contentModifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 720.dp)

                    when (currentTab) {
                        PingReadyTab.REMINDERS -> {
                            RemindersTab(
                                quickNote = quickNote,
                                parseState = parseState,
                                remindersState = remindersState,
                                selectedFilter = selectedFilter,
                                pendingSendConfirmation = pendingSendConfirmation,
                                defaultCountryCode = settings.defaultCountryCode,
                                isSaving = isSaving,
                                onQuickNoteChange = viewModel::setQuickNote,
                                onParseClick = viewModel::parseQuickNote,
                                onUpdatePreview = viewModel::updatePreviewDraft,
                                onDiscardPreview = viewModel::clearPreview,
                                onConfirmSchedulePreview = viewModel::confirmSchedulePreview,
                                onSelectFilter = viewModel::selectFilter,
                                onOpenReadyToSend = { viewModel.openReadyToSend(it.id) },
                                onTestNotificationNow = viewModel::triggerTestNotificationNow,
                                onDeleteReminder = viewModel::deleteReminder,
                                onConfirmTaskDone = viewModel::confirmTaskDone,
                                onDismissTaskDone = viewModel::dismissTaskDonePrompt,
                                onPostMessage = viewModel::postMessage,
                                modifier = contentModifier
                            )
                        }
                        PingReadyTab.CONTACTS -> {
                            ContactsTab(
                                contactsState = contactsState,
                                defaultCountryCode = settings.defaultCountryCode,
                                isSaving = isSaving,
                                onSaveContact = viewModel::saveContact,
                                onImportDeviceContacts = viewModel::importDeviceContacts,
                                onDeleteContact = viewModel::deleteContact,
                                onPostMessage = viewModel::postMessage,
                                modifier = contentModifier
                            )
                        }
                        PingReadyTab.SETTINGS -> {
                            SettingsTab(
                                userEmail = userEmail,
                                userName = userName,
                                settings = settings,
                                isSaving = isSaving,
                                onSaveSettings = viewModel::saveSettings,
                                onSignOutClick = onSignOut,
                                modifier = contentModifier
                            )
                        }
                    }
                }
            }
        }
    }

    if (activeReadyReminder != null) {
        ReadyToSendSheet(
            reminder = activeReadyReminder,
            defaultCountryCode = settings.defaultCountryCode,
            toneState = toneState,
            isSaving = isSaving,
            onRegenerateTone = viewModel::regenerateTone,
            onSavePhoneAndDraft = viewModel::updateReminderPhoneAndDraft,
            onSnooze = viewModel::snoozeReminder,
            onWhatsAppLaunched = viewModel::onWhatsAppHandoffStarted,
            onPostMessage = viewModel::postMessage,
            onDismiss = viewModel::closeReadyToSend
        )
    }
}

private fun tabIcon(tab: PingReadyTab, selected: Boolean) = when (tab) {
    PingReadyTab.REMINDERS -> if (selected) Icons.Filled.Notifications else Icons.Outlined.Notifications
    PingReadyTab.CONTACTS -> if (selected) Icons.Filled.Contacts else Icons.Outlined.Contacts
    PingReadyTab.SETTINGS -> if (selected) Icons.Filled.Settings else Icons.Outlined.Settings
}
