/*
 * Copyright (c) 2026, David Uhden Collado
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package dev.uhden.ui

import android.Manifest
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.rememberNavController
import dev.uhden.AnonApplication
import dev.uhden.R
import dev.uhden.model.WalletManager
import dev.uhden.services.AnonNeroService
import dev.uhden.services.AnonWalletHandler
import dev.uhden.services.NOTIFICATION_ID
import dev.uhden.services.TorService
import dev.uhden.services.WalletState
import dev.uhden.services.startAnonService
import dev.uhden.ui.home.LockScreen
import dev.uhden.ui.home.LockScreenMode
import dev.uhden.ui.home.LockScreenShortCut
import dev.uhden.ui.home.graph.homeGraph
import dev.uhden.ui.home.graph.routes.Home
import dev.uhden.ui.home.graph.routes.HomeScreenRoute
import dev.uhden.ui.home.graph.routes.LockScreenRoute
import dev.uhden.ui.onboard.OnboardViewModel
import dev.uhden.ui.onboard.ProvisionStatus
import dev.uhden.ui.onboard.graph.LandingScreenRoute
import dev.uhden.ui.onboard.graph.OnboardingWelcomeScreen
import dev.uhden.ui.onboard.graph.onboardingGraph
import dev.uhden.ui.theme.AnonNeroTheme
import dev.uhden.ui.theme.ThemeMode
import dev.uhden.ui.theme.ThemeStore
import dev.uhden.util.LocaleController
import dev.uhden.util.SecureClipboard
import dev.uhden.util.StealthMode
import dev.uhden.util.WALLET_PREFERENCES
import dev.uhden.util.WalletProfileStore
import dev.uhden.util.WalletSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.koin.android.ext.android.inject
import org.koin.androidx.compose.koinViewModel
import org.koin.core.qualifier.named
import timber.log.Timber
import java.lang.ref.WeakReference

private const val TAG = "MainActivity"
private const val PERMISSION_PROMPT_MS = 5_000L

/**
 * Single Android activity and Compose host.
 *
 * Responsibilities that must remain here rather than in a composable:
 * - applying the per-app locale before the view tree is created;
 * - installing the splash screen before `super.onCreate`;
 * - setting `FLAG_SECURE` for every window content;
 * - deciding whether the lock overlay is shown from [WalletState.backgroundSyncFlow];
 * - entering background sync when the user leaves the app, and on screen-off when
 *   stealth auto-lock is enabled;
 * - closing the wallet, stopping Tor and the foreground service, and killing the process
 *   on a real finish.
 *
 * The activity does not own the wallet. It delegates open/close/sync to the services and
 * survives configuration changes without closing the wallet.
 */
class MainActivity : ComponentActivity() {
    companion object {
        private val activityLock = Any()
        private var activeActivity: WeakReference<MainActivity>? = null
        private var pendingNotificationServiceStart = false

        private fun onMain(block: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) {
                block()
            } else {
                Handler(Looper.getMainLooper()).post(block)
            }
        }

        /**
         * Starts the foreground wallet service from the latest live activity. If rotation
         * leaves no live owner yet, the request is retained for the next resumed activity.
         */
        internal fun requestNotificationServiceStart() {
            onMain {
                val activity =
                    synchronized(activityLock) {
                        activeActivity?.get()?.takeUnless { it.isFinishing || it.isDestroyed }
                    }
                if (activity != null) {
                    activity.startNotificationService()
                } else {
                    synchronized(activityLock) { pendingNotificationServiceStart = true }
                }
            }
        }

        private fun registerActiveActivity(activity: MainActivity) {
            synchronized(activityLock) { activeActivity = WeakReference(activity) }
        }

        private fun unregisterActiveActivity(activity: MainActivity) {
            synchronized(activityLock) {
                if (activeActivity?.get() === activity) activeActivity = null
            }
        }

        private fun consumePendingNotificationServiceStart(): Boolean =
            synchronized(activityLock) {
                val pending = pendingNotificationServiceStart
                pendingNotificationServiceStart = false
                pending
            }
    }

    private val walletState: WalletState by inject()
    private val walletHandler: AnonWalletHandler by inject()
    private val torService: TorService by inject()
    private val touchGuard = WindowTouchGuard()
    val anonPrefs: SharedPreferences by inject(named(WALLET_PREFERENCES))

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(LocaleController.wrap(newBase))
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        when (touchGuard.onEvent(event.actionMasked, event.flags)) {
            WindowTouchGuard.Action.DELIVER -> {
                super.dispatchTouchEvent(event)
            }

            WindowTouchGuard.Action.CONSUME -> {
                true
            }

            WindowTouchGuard.Action.CANCEL -> {
                // End any press already delivered to Compose without changing Android's event.
                val cancel = MotionEvent.obtainNoHistory(event)
                try {
                    cancel.action = MotionEvent.ACTION_CANCEL
                    super.dispatchTouchEvent(cancel)
                } finally {
                    cancel.recycle()
                }
                true
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashscreen = installSplashScreen()
        // Only a live configuration change has the retained owners for restored routes.
        // After process death, restart from wallet discovery and require authentication.
        super.onCreate(savedInstanceState.takeIf { lastNonConfigurationInstance != null })
        ContextCompat.registerReceiver(
            this,
            screenOffReceiver,
            IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        schedulePickerExpiry()
        var walletExist by mutableStateOf<Boolean?>(null)
        // The per-app locale can change without a process restart; re-create the
        // channels so their user-visible names follow the selected language.
        (application as? AnonApplication)?.initNotificationChannels()
        ThemeStore.load(anonPrefs)
        StealthMode.load(anonPrefs)
        if (StealthMode.isEnabled(anonPrefs)) walletState.setHideAmounts(true)
        // Treat the entire activity window as sensitive. Android uses FLAG_SECURE to
        // suppress ordinary screenshots and task snapshots, including during navigation.
        window.setFlags(
            android.view.WindowManager.LayoutParams.FLAG_SECURE,
            android.view.WindowManager.LayoutParams.FLAG_SECURE,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            window.setHideOverlayWindows(true)
        }

        val scrimColor = Color.Black.copy(alpha = 0.1f).toArgb()

        fun applySystemBars(lightBars: Boolean) {
            enableEdgeToEdge(
                statusBarStyle =
                    if (lightBars) {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, scrimColor)
                    } else {
                        SystemBarStyle.dark(scrimColor)
                    },
                navigationBarStyle =
                    if (lightBars) {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, scrimColor)
                    } else {
                        SystemBarStyle.dark(scrimColor)
                    },
            )
        }
        val systemDark =
            (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        val initialLightBars =
            when (ThemeStore.mode.value) {
                ThemeMode.LIGHT -> true
                ThemeMode.SYSTEM -> !systemDark
                ThemeMode.DARK, ThemeMode.OLED -> false
            }
        splashscreen.setKeepOnScreenCondition { walletExist == null }
        applySystemBars(initialLightBars)
        setContent {
            val context = LocalContext.current
            val focusManager = LocalFocusManager.current
            val keyboardController = LocalSoftwareKeyboardController.current
            val onboardViewModel = koinViewModel<OnboardViewModel>()

            LaunchedEffect(Unit) {
                walletExist =
                    withContext(Dispatchers.IO) {
                        try {
                            WalletProfileStore.anyWalletExists(context.applicationContext, anonPrefs)
                        } catch (_: SecurityException) {
                            // Inaccessible storage must never authorize new wallet setup.
                            true
                        }
                    }
            }
            val hasWallet = walletExist ?: return@setContent
            val themeMode by ThemeStore.mode.collectAsState()
            val systemDarkMode = isSystemInDarkTheme()
            val lightBars =
                when (themeMode) {
                    ThemeMode.LIGHT -> true
                    ThemeMode.SYSTEM -> !systemDarkMode
                    ThemeMode.DARK, ThemeMode.OLED -> false
                }
            LaunchedEffect(lightBars) { applySystemBars(lightBars) }
            val startAtHome =
                remember {
                    WalletManager.instance?.wallet != null
                }
            AnonNeroTheme(mode = themeMode) {
                val navController = rememberNavController()
                val showLockScreen by
                    walletState.backgroundSyncFlow.collectAsState(initial = walletState.backgroundSync)
                LaunchedEffect(showLockScreen) {
                    if (showLockScreen) {
                        focusManager.clearFocus(force = true)
                        keyboardController?.hide()
                    }
                }
                LaunchedEffect(showLockScreen, onboardViewModel.status) {
                    if (!showLockScreen) return@LaunchedEffect
                    if (onboardViewModel.status == ProvisionStatus.RUNNING) {
                        // Provisioning already captured its inputs; preserve its safe
                        // completion path and release the unconfigured overlay immediately.
                        onboardViewModel.clearSensitiveStateOnLock()
                        walletState.dismissLockWithoutWallet()
                        return@LaunchedEffect
                    }
                    val persistedWallet =
                        withContext(Dispatchers.IO) {
                            try {
                                WalletProfileStore.anyWalletExists(context.applicationContext, anonPrefs)
                            } catch (_: SecurityException) {
                                // Inaccessible storage must not authorize dismissing the lock.
                                true
                            }
                        }
                    if (!persistedWallet && walletState.backgroundSync && WalletManager.instance?.wallet == null) {
                        // No configured wallet credential can unlock this overlay. Clear
                        // sensitive onboarding state, return to the safe first step, and
                        // dismiss the otherwise deadlocked gate. A configured wallet whose
                        // managed slot is closed for a fresh unlock keeps the overlay.
                        onboardViewModel.clearSensitiveStateOnLock()
                        navController.navigate(OnboardingWelcomeScreen) {
                            popUpTo(OnboardingWelcomeScreen) { inclusive = true }
                            launchSingleTop = true
                        }
                        walletState.dismissLockWithoutWallet()
                    }
                }
                Box(
                    modifier =
                        androidx.compose.ui.Modifier
                            .fillMaxSize(),
                ) {
                    Box(
                        modifier =
                            androidx.compose.ui.Modifier
                                .fillMaxSize()
                                .then(
                                    if (showLockScreen) {
                                        androidx.compose.ui.Modifier
                                            .clearAndSetSemantics { }
                                    } else {
                                        androidx.compose.ui.Modifier
                                    },
                                ),
                    ) {
                        NavHost(
                            navController = navController,
                            popExitTransition = {
                                ExitTransition.None
                            },
                            popEnterTransition = {
                                EnterTransition.None
                            },
                            startDestination = if (hasWallet) Home else LandingScreenRoute,
                        ) {
                            // landing screen and onboarding screens
                            onboardingGraph(navController, onboardViewModel)
                            // home bottom navigation
                            homeGraph(
                                navController,
                                startAtHome = startAtHome,
                            )
                        }
                    }
                    if (showLockScreen) {
                        // The overlay blocks Back via LockScreen's BackHandler and blocks
                        // lower-layer traversal through semantics clearing above. Its pointer
                        // guard is a sibling behind the unlock surface, never an ancestor that
                        // would cancel keypad gestures when a touch emits a move event.
                        LockOverlay(
                            modifier =
                                androidx.compose.ui.Modifier
                                    .fillMaxSize(),
                        ) {
                            LockScreen(
                                mode = LockScreenMode.LOCK_SCREEN,
                                modifier =
                                    androidx.compose.ui.Modifier
                                        .fillMaxSize(),
                                onUnLocked = { _, shortCut ->
                                    // A fresh unlock opened a wallet from underneath the
                                    // overlay. Replace a lingering cold-start PIN route and
                                    // publish the requested destination action.
                                    if (
                                        navController.currentBackStackEntry?.destination?.hasRoute<LockScreenRoute>() == true
                                    ) {
                                        navController.navigate(HomeScreenRoute()) {
                                            popUpTo(LockScreenRoute) { inclusive = true }
                                            launchSingleTop = true
                                        }
                                    }
                                    if (shortCut != LockScreenShortCut.HOME) {
                                        walletState.emitUnlockShortcut(shortCut)
                                    }
                                },
                                onVerified = { owner, pin, shortCut ->
                                    // The lock screen stays up until wallet2 has actually left
                                    // background sync; hiding it first showed a wallet that
                                    // looked unlocked but had no spend key. Use the process
                                    // scope so rotation does not cancel the security transition.
                                    val profile = owner.profile
                                    val appContext = context.applicationContext
                                    walletHandler.scope.launch(Dispatchers.IO) {
                                        val exited =
                                            try {
                                                walletState.exitBackgroundSync(pin, owner)
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                Timber.tag(TAG).w("Unlock transition failed")
                                                false
                                            }
                                        withContext(Dispatchers.Main) {
                                            if (!exited) {
                                                android.widget.Toast
                                                    .makeText(
                                                        appContext,
                                                        appContext.getString(R.string.could_not_unlock_wallet),
                                                        android.widget.Toast.LENGTH_LONG,
                                                    ).show()
                                            } else if (WalletSession.profile == profile && shortCut != LockScreenShortCut.HOME) {
                                                walletState.emitUnlockShortcut(shortCut)
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun launchWalletService() {
        runCatching { startAnonService(applicationContext) }
            .onFailure { Timber.tag(TAG).w("Wallet service did not start") }
    }

    private val requestPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { isGranted ->
            endPermissionPrompt()
            if (isGranted) launchWalletService()
        }

    fun startNotificationService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            beginPermissionPrompt()
            try {
                requestPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } catch (_: RuntimeException) {
                endPermissionPrompt()
            }
        } else {
            launchWalletService()
        }
    }

    fun stopNotificationService() {
        stopService(Intent(applicationContext, AnonNeroService::class.java))
    }

    private var permissionStartedAt: Long? = null
    private var deferredPermissionLock = false
    private val picker by viewModels<DocumentPickerGuard>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val permissionPromptTimeout = Runnable { endPermissionPrompt() }
    private val pickerTimeout = Runnable { schedulePickerExpiry() }
    private val screenOffReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                if (intent.action != Intent.ACTION_SCREEN_OFF) return
                expirePicker()
                if (permissionStartedAt != null && shouldAutoLock()) {
                    deferredPermissionLock = false
                    endPermissionPrompt()
                    requestWalletLock()
                }
            }
        }

    private fun shouldAutoLock(): Boolean = StealthMode.isEnabled(anonPrefs) && StealthMode.autoLock(anonPrefs)

    private fun requestWalletLock() {
        walletState.requestBackgroundSync(walletHandler.scope)
        if (StealthMode.isEnabled(anonPrefs)) walletState.setHideAmounts(true)
        torService.clearEventLogs()
    }

    private fun expirePicker() {
        mainHandler.removeCallbacks(pickerTimeout)
        if (picker.expire()) requestWalletLock()
    }

    private fun schedulePickerExpiry() {
        mainHandler.removeCallbacks(pickerTimeout)
        // Handler delays stop during deep sleep. Recheck elapsed time on every return.
        val remaining = picker.remainingMillis(SystemClock.elapsedRealtime()) ?: return
        if (remaining == 0L || !mainHandler.postDelayed(pickerTimeout, remaining)) expirePicker()
    }

    internal fun beginPermissionPrompt() {
        if (permissionStartedAt != null) return
        permissionStartedAt = SystemClock.elapsedRealtime()
        // A permanently denied request can return without a resume or status change.
        if (!mainHandler.postDelayed(permissionPromptTimeout, PERMISSION_PROMPT_MS)) endPermissionPrompt()
    }

    internal fun endPermissionPrompt() {
        val started = permissionStartedAt ?: return
        permissionStartedAt = null
        mainHandler.removeCallbacks(permissionPromptTimeout)
        val missedLock = deferredPermissionLock && SystemClock.elapsedRealtime() - started !in 0L until PERMISSION_PROMPT_MS
        deferredPermissionLock = false
        if (missedLock) requestWalletLock()
    }

    override fun onResume() {
        // Android normally returns the result before resuming. Never leave an
        // outstanding exception to the lock policy if the wallet resumes without it.
        expirePicker()
        super.onResume()
        // A permission dialog or another paused state has returned. Do not keep the
        // prompt guard armed after its result/cancel, and finish clipboard recovery now
        // that the process is foregrounded.
        endPermissionPrompt()
        registerActiveActivity(this)
        if (consumePendingNotificationServiceStart() && WalletManager.instance?.wallet != null) {
            startNotificationService()
        }
        SecureClipboard.recoverPending(this)
    }

    override fun onPause() {
        unregisterActiveActivity(this)
        super.onPause()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (permissionStartedAt != null) {
            deferredPermissionLock = true
            return
        }
        // Document launches set NO_USER_ACTION. A separate leave hint still locks.
        if (picker.waiting) expirePicker() else requestWalletLock()
    }

    override fun onStop() {
        super.onStop()
        if (isChangingConfigurations || isFinishing || picker.waiting) return
        // onUserLeaveHint covers Home/Recents; screen-off and some OEM app switches go
        // straight to onStop. Stealth mode opts into the stricter lock.
        if (shouldAutoLock()) {
            if (permissionStartedAt != null) deferredPermissionLock = true else requestWalletLock()
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun startActivityForResult(
        intent: Intent,
        requestCode: Int,
        options: Bundle?,
    ) {
        // Shares, settings and browsers follow the normal leave policy.
        if (requestCode < 0 || (intent.action != Intent.ACTION_OPEN_DOCUMENT && intent.action != Intent.ACTION_CREATE_DOCUMENT)) {
            super.startActivityForResult(intent, requestCode, options)
            return
        }
        if (!picker.begin(requestCode, SystemClock.elapsedRealtime())) throw ActivityNotFoundException()
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION)
            super.startActivityForResult(intent, requestCode, options)
            schedulePickerExpiry()
        } catch (failure: RuntimeException) {
            picker.finish(requestCode)
            throw failure
        }
    }

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        schedulePickerExpiry()
        val discard = picker.finish(requestCode)
        if (!picker.waiting) mainHandler.removeCallbacks(pickerTimeout)
        if (discard) {
            super.onActivityResult(requestCode, RESULT_CANCELED, null)
        } else {
            super.onActivityResult(requestCode, resultCode, data)
        }
    }

    override fun onDestroy() {
        unregisterActiveActivity(this)
        endPermissionPrompt()
        mainHandler.removeCallbacks(pickerTimeout)
        unregisterReceiver(screenOffReceiver)
        // A language change recreates the activity. Do not close the wallet, stop Tor
        // or kill the process for that internal configuration change.
        if (isChangingConfigurations) {
            super.onDestroy()
            return
        }
        // Use an independent IO scope so activity teardown can attempt a store and close
        // before process termination. The coroutine timeout is cooperative and cannot
        // interrupt a blocking wallet2 call.
        val closeScope = CoroutineScope(Dispatchers.IO)
        closeScope
            .launch {
                try {
                    withTimeoutOrNull(5_000) {
                        // Lock order: walletNetworkMutex then transportApplyMutex, matching
                        // route changes and background-sync transitions so transport loss
                        // cannot revoke the route while the wallet is storing or closing.
                        walletState.walletNetworkMutex.withLock {
                            walletState.transportApplyMutex.withLock {
                                WalletManager.instance?.wallet?.let { wallet ->
                                    if (!walletHandler.teardownWalletLocked(wallet)) {
                                        Timber.tag(TAG).w("Wallet teardown incomplete")
                                    }
                                }
                            }
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    Timber.tag(TAG).w("Wallet teardown failed")
                }
                // Request a confirmed daemon stop within a bounded window before the
                // process is killed; dispose also clears in-memory Tor event state.
                withTimeoutOrNull(3_000) { torService.stopAndWait(3_000) }
                torService.dispose()
            }.invokeOnCompletion { failure ->
                if (failure != null) {
                    Timber.tag(TAG).e(failure)
                }
                // Normal teardown/exit: clear sensitive clipboard and notifications and
                // purge cache-only scratch/export artifacts before killing the process.
                val appContext = applicationContext
                SecureClipboard.clear(appContext)
                val notificationManager =
                    appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                notificationManager?.cancel(NOTIFICATION_ID)
                notificationManager?.cancel(NOTIFICATION_ID + 1)
                stopNotificationService()
                (application as? AnonApplication)?.purgeTransientCacheArtifacts()
                Process.killProcess(Process.myPid())
            }
        super.onDestroy()
    }
}

/**
 * Hosts the unlock surface above a full-screen pointer guard.
 *
 * The guard must stay a sibling behind [content], not an ancestor of it. Compose reports a
 * consumed final-pass change to descendant tap detectors, so an ancestor guard cancels a
 * keypad press as soon as a touch emits a move event. As a sibling it receives points with
 * no unlock-surface pointer target and keeps gaps from reaching covered content.
 */
@Composable
internal fun LockOverlay(
    modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier = modifier) {
        Box(
            modifier =
                androidx.compose.ui.Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent(PointerEventPass.Final).changes.forEach { it.consume() }
                            }
                        }
                    },
        )
        content()
    }
}
