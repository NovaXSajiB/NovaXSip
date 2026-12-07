package com.example

import android.Manifest
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Contacts
import androidx.compose.material.icons.rounded.Dialpad
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.audio.LocalUiSoundPlayer
import com.example.audio.UiSoundPlayer
import com.example.data.model.SipRegistrationState
import com.example.ui.CallAppViewModel
import com.example.ui.MainTab
import com.example.ui.components.ContactActionDialog
import com.example.ui.components.DefaultDialerPromptDialog
import com.example.ui.components.DeveloperContactDialog
import com.example.ui.components.MistSplashScreen
import com.example.ui.components.RealtimeAiSheet
import com.example.ui.components.SimChooserDialog
import com.example.ui.components.SipLoginDialog
import com.example.ui.screens.ActiveCallScreen
import com.example.ui.screens.CallLogsScreen
import com.example.ui.screens.ContactsScreen
import com.example.ui.screens.DialerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.DeepMidnight
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.HangupRed
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.OceanCard
import com.example.ui.theme.OceanSurface
import com.example.ui.theme.SajibDroidTheme
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SpaceGroteskFontFamily
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {

    private val sharedViewModel: CallAppViewModel by viewModels()
    private var uiSoundPlayer: UiSoundPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        val soundPlayer = UiSoundPlayer(this).also { uiSoundPlayer = it }
        handleIncomingDialIntent(intent)
        setContent {
            CompositionLocalProvider(LocalUiSoundPlayer provides soundPlayer) {
                SajibDroidTheme {
                    NovaXSipAppRoot(viewModel = sharedViewModel)
                }
            }
        }
    }

    override fun onDestroy() {
        uiSoundPlayer?.release()
        uiSoundPlayer = null
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingDialIntent(intent)
    }

    private fun handleIncomingDialIntent(intent: Intent?) {
        val data = intent?.data ?: return
        if (data.scheme.equals("tel", ignoreCase = true)) {
            val number = data.schemeSpecificPart.orEmpty().trim()
            if (number.isNotBlank()) {
                sharedViewModel.setDialInput(number)
                sharedViewModel.selectTab(MainTab.DIALER)
                sharedViewModel.onSplashFinished()
            }
        }
    }
}

@Composable
fun NovaXSipAppRoot(
    viewModel: CallAppViewModel = viewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val callLogs by viewModel.unifiedCallLogs.collectAsStateWithLifecycle()
    val recordings by viewModel.recordingsList.collectAsStateWithLifecycle()
    val aiListening by viewModel.aiListening.collectAsStateWithLifecycle()
    val aiPartialTranscript by viewModel.aiPartialTranscript.collectAsStateWithLifecycle()
    val aiSpeaking by viewModel.aiSpeaking.collectAsStateWithLifecycle()
    val aiVoiceError by viewModel.aiVoiceError.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiSound = LocalUiSoundPlayer.current
    val snackbarHostState = remember { SnackbarHostState() }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshPermissions()
    }

    val defaultDialerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshPermissions()
    }

    val requestCorePermissions = {
        val perms = buildList {
            add(Manifest.permission.RECORD_AUDIO)
            add(Manifest.permission.CALL_PHONE)
            add(Manifest.permission.READ_PHONE_STATE)
            add(Manifest.permission.READ_CONTACTS)
            add(Manifest.permission.READ_CALL_LOG)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                add(Manifest.permission.READ_PHONE_NUMBERS)
                add(Manifest.permission.ANSWER_PHONE_CALLS)
            }
        }.toTypedArray()
        permissionsLauncher.launch(perms)
    }

    val launchDefaultDialerPrompt = {
        val intent = viewModel.createDefaultDialerIntent()
        val launched = intent?.let {
            runCatching {
                defaultDialerLauncher.launch(it)
                true
            }.getOrDefault(false)
        } ?: false
        if (!launched) {
            runCatching {
                context.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearSnackbar()
        }
    }

    // Request permissions right after splash closes if not yet granted
    LaunchedEffect(uiState.showMistSplash) {
        if (!uiState.showMistSplash &&
            (!uiState.hasRecordAudioPermission || !uiState.hasCallPhonePermission || !uiState.hasPhoneStatePermission)
        ) {
            requestCorePermissions()
        }
    }

    Crossfade(
        targetState = Pair(uiState.showMistSplash, uiState.activeCall.isInCallScreen),
        animationSpec = tween(durationMillis = 260),
        label = "root_screen_crossfade"
    ) { (showSplash, inCallScreen) ->
        if (showSplash) {
            MistSplashScreen(onFinished = { viewModel.onSplashFinished() })
        } else if (inCallScreen) {
            ActiveCallScreen(
                activeCall = uiState.activeCall,
                recordingState = uiState.recordingState,
                onSwitchCallMode = { viewModel.switchActiveCallMode() },
                onAnswerIncoming = { viewModel.answerIncomingCarrierCall() },
                onToggleMute = { viewModel.toggleMute() },
                onToggleSpeaker = { viewModel.toggleSpeaker() },
                onToggleHold = { viewModel.toggleCarrierHold() },
                onToggleKeypad = { viewModel.toggleInCallKeypad() },
                onSendDtmf = { viewModel.sendInCallDtmf(it) },
                onToggleRecord = {
                    if (!uiState.hasRecordAudioPermission) {
                        requestCorePermissions()
                    } else {
                        viewModel.toggleCallRecording()
                    }
                },
                onHangup = { viewModel.endActiveCall() }
            )
        } else {
            Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = DeepMidnight,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            NovaXTopHeaderBar(
                username = uiState.sipConfig.username,
                regState = uiState.sipRegState,
                statusText = uiState.sipStatusText,
                onOpenLogin = {
                    uiSound.playClick()
                    viewModel.openLoginDialog()
                }
            )
        },
        bottomBar = {
            NavigationBar(
                containerColor = OceanSurface,
                tonalElevation = 0.dp
            ) {
                NavigationBarItem(
                    selected = uiState.selectedTab == MainTab.DIALER,
                    onClick = {
                        uiSound.playClick()
                        viewModel.selectTab(MainTab.DIALER)
                    },
                    icon = { Icon(Icons.Rounded.Dialpad, contentDescription = null) },
                    label = { Text(stringResource(R.string.tab_dialer)) },
                    colors = navItemColors(),
                    modifier = Modifier.testTag("nav_dialer")
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == MainTab.CONTACTS,
                    onClick = {
                        uiSound.playClick()
                        viewModel.selectTab(MainTab.CONTACTS)
                    },
                    icon = { Icon(Icons.Rounded.Contacts, contentDescription = null) },
                    label = { Text(stringResource(R.string.tab_contacts)) },
                    colors = navItemColors(),
                    modifier = Modifier.testTag("nav_contacts")
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == MainTab.CALL_LOGS,
                    onClick = {
                        uiSound.playClick()
                        viewModel.selectTab(MainTab.CALL_LOGS)
                    },
                    icon = { Icon(Icons.Rounded.History, contentDescription = null) },
                    label = { Text(stringResource(R.string.tab_logs)) },
                    colors = navItemColors(),
                    modifier = Modifier.testTag("nav_logs")
                )
                NavigationBarItem(
                    selected = uiState.selectedTab == MainTab.SETTINGS,
                    onClick = {
                        uiSound.playClick()
                        viewModel.selectTab(MainTab.SETTINGS)
                    },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                    label = { Text(stringResource(R.string.tab_settings)) },
                    colors = navItemColors(),
                    modifier = Modifier.testTag("nav_settings")
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(DeepMidnight, OceanSurface.copy(alpha = 0.7f), DeepMidnight)
                    )
                )
                .padding(innerPadding)
        ) {
            when (uiState.selectedTab) {
                MainTab.DIALER -> DialerScreen(
                    dialInput = uiState.dialInput,
                    selectedCallMode = uiState.selectedCallMode,
                    contacts = uiState.contacts,
                    availableSims = uiState.availableSims,
                    selectedSimHandleId = uiState.sipConfig.preferredSimHandleId,
                    isDefaultDialer = uiState.isDefaultDialer,
                    hasPhoneStatePermission = uiState.hasPhoneStatePermission,
                    onInputChanged = { viewModel.setDialInput(it) },
                    onAppendDigit = { viewModel.appendDialDigit(it) },
                    onBackspace = { viewModel.backspaceDialDigit() },
                    onClearAll = { viewModel.setDialInput("") },
                    onModeSelected = { viewModel.setPreferredCallMode(it) },
                    onSelectSim = { viewModel.selectPreferredSim(it) },
                    onRequestDefaultDialer = launchDefaultDialerPrompt,
                    onRequestPhonePermissions = requestCorePermissions,
                    onCallClick = { mode -> viewModel.placeCall(uiState.dialInput, overrideMode = mode) },
                    onSelectContact = { contact -> viewModel.setDialInput(contact.phoneNumber) }
                )

                MainTab.CONTACTS -> ContactsScreen(
                    contacts = uiState.contacts,
                    searchQuery = uiState.contactSearchQuery,
                    hasContactsPermission = uiState.hasContactsPermission,
                    onSearchQueryChange = { viewModel.setContactSearchQuery(it) },
                    onRequestPermission = requestCorePermissions,
                    onOpenRealtimeAi = { viewModel.openRealtimeAi() },
                    onOpenContactCard = { contact -> viewModel.openContactActionDialog(contact) },
                    onCallContact = { contact, mode ->
                        viewModel.placeCall(
                            numberInput = contact.phoneNumber,
                            overrideMode = mode,
                            contactNameHint = contact.name
                        )
                    },
                    onSmsContact = { contact ->
                        viewModel.sendSmsToContact(contact.phoneNumber)
                    }
                )

                MainTab.CALL_LOGS -> CallLogsScreen(
                    logs = callLogs,
                    recordings = recordings,
                    selectedFilter = uiState.logFilter,
                    playbackState = uiState.playbackState,
                    hasCallLogPermission = uiState.hasCallLogPermission,
                    recordingsFolder = viewModel.getRecordingsFolderPath(),
                    onSelectFilter = { viewModel.setLogFilter(it) },
                    onRequestCallLogPermission = requestCorePermissions,
                    onCallBack = { number, mode, name ->
                        viewModel.placeCall(number, overrideMode = mode, contactNameHint = name)
                    },
                    onTogglePlayRecording = { viewModel.togglePlayRecording(it) },
                    onShareRecording = { rec ->
                        viewModel.shareRecordingIntent(rec)?.let { shareIntent ->
                            context.startActivity(Intent.createChooser(shareIntent, "Share Call Recording"))
                        }
                    },
                    onDeleteRecording = { viewModel.deleteRecording(it) }
                )

                MainTab.SETTINGS -> SettingsScreen(
                    sipConfig = uiState.sipConfig,
                    sipStatusText = uiState.sipStatusText,
                    onOpenLogin = { viewModel.openLoginDialog() },
                    onLogoutSip = { viewModel.logoutSipAccount() },
                    onOpenContactDeveloper = { viewModel.openContactDeveloperDialog() }
                )
            }
        }
    }
        }
    }

    val pendingSimTarget = uiState.pendingSimChoiceTarget
    if (pendingSimTarget != null && uiState.availableSims.isNotEmpty()) {
        SimChooserDialog(
            targetNumber = pendingSimTarget,
            sims = uiState.availableSims,
            onSelectSim = { sim -> viewModel.confirmSimAndPlaceCall(sim) },
            onDismiss = { viewModel.dismissSimChooser() }
        )
    }

    if (uiState.showContactDeveloperDialog) {
        DeveloperContactDialog(
            onDismiss = { viewModel.dismissContactDeveloperDialog() }
        )
    }

    if (uiState.showLoginDialog && !uiState.showMistSplash) {
        SipLoginDialog(
            initialConfig = uiState.sipConfig,
            onConnect = { server, user, pass, transport ->
                viewModel.saveAndConnectSip(server, user, pass, transport)
            },
            onDismiss = { viewModel.dismissLoginDialog() }
        )
    } else if (uiState.showDefaultDialerPrompt && !uiState.showMistSplash && !uiState.isDefaultDialer) {
        DefaultDialerPromptDialog(
            onSetDefaultClick = {
                viewModel.dismissDefaultDialerPrompt()
                launchDefaultDialerPrompt()
            },
            onDismiss = { viewModel.dismissDefaultDialerPrompt() }
        )
    }

    if (uiState.aiChat.isOpen) {
        RealtimeAiSheet(
            aiState = uiState.aiChat,
            isListening = aiListening,
            partialTranscript = aiPartialTranscript,
            isSpeaking = aiSpeaking,
            voiceError = aiVoiceError,
            onSendQuery = { viewModel.askRealtimeAi(it) },
            onToggleVoiceMic = {
                if (!uiState.hasRecordAudioPermission) {
                    requestCorePermissions()
                } else {
                    viewModel.toggleAiVoiceMic()
                }
            },
            onToggleTtsMute = { viewModel.toggleAiTts() },
            onCallContact = { contact, mode ->
                viewModel.closeRealtimeAi()
                viewModel.placeCall(
                    numberInput = contact.phoneNumber,
                    overrideMode = mode,
                    contactNameHint = contact.name
                )
            },
            onSmsContact = { contact, bodyHint ->
                viewModel.closeRealtimeAi()
                viewModel.sendSmsToContact(contact.phoneNumber, bodyHint)
            },
            onOpenContactCard = { contact ->
                viewModel.closeRealtimeAi()
                viewModel.openContactActionDialog(contact)
            },
            onDismiss = { viewModel.closeRealtimeAi() }
        )
    }

    uiState.selectedContactForAction?.let { selectedContact ->
        ContactActionDialog(
            contact = selectedContact,
            smsBodyHint = uiState.pendingSmsBodyHint,
            onCall = { mode ->
                viewModel.dismissContactActionDialog()
                viewModel.placeCall(
                    numberInput = selectedContact.phoneNumber,
                    overrideMode = mode,
                    contactNameHint = selectedContact.name
                )
            },
            onSendSms = {
                val hint = uiState.pendingSmsBodyHint
                viewModel.dismissContactActionDialog()
                viewModel.sendSmsToContact(selectedContact.phoneNumber, hint)
            },
            onDismiss = { viewModel.dismissContactActionDialog() }
        )
    }
}

@Composable
private fun NovaXTopHeaderBar(
    username: String,
    regState: SipRegistrationState,
    statusText: String,
    onOpenLogin: () -> Unit
) {
    val dotColor = when (regState) {
        SipRegistrationState.REGISTERED -> NeonEmerald
        SipRegistrationState.AUTHENTICATED, SipRegistrationState.CONNECTING -> SignalAmber
        SipRegistrationState.FAILED -> HangupRed
        SipRegistrationState.UNCONFIGURED -> TextSecondary
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = onOpenLogin)
                .padding(end = 8.dp, top = 2.dp, bottom = 2.dp)
                .testTag("top_sip_status_area")
        ) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = TextPrimary)) { append("NOVAX ") }
                    withStyle(SpanStyle(color = NeonEmerald)) { append("SIP") }
                },
                fontFamily = SpaceGroteskFontFamily,
                fontWeight = FontWeight.Bold,
                fontStyle = FontStyle.Italic,
                fontSize = 19.sp,
                maxLines = 1,
                softWrap = false
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (regState == SipRegistrationState.UNCONFIGURED) "Tap to login SIP • Carrier ready" else statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 12.sp,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (username.isNotBlank()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(OceanCard)
                        .clickable(onClick = onOpenLogin)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = username,
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 12.sp,
                        color = ElectricCyan,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
            }
            IconButton(
                onClick = onOpenLogin,
                modifier = Modifier.testTag("top_login_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.AccountCircle,
                    contentDescription = "SIP Account Login",
                    tint = ElectricCyan
                )
            }
        }
    }
}

@Composable
private fun navItemColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = ElectricCyan,
    selectedTextColor = ElectricCyan,
    indicatorColor = ElectricCyan.copy(alpha = 0.16f),
    unselectedIconColor = TextSecondary,
    unselectedTextColor = TextSecondary
)
