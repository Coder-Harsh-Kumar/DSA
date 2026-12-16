package com.spacebachao.app.ui

import android.content.Context
import android.content.ContextWrapper
import com.spacebachao.app.ads.Ads
import com.spacebachao.app.data.Tier
import android.app.Activity
import android.os.Build
import com.spacebachao.app.data.ItemStatus
import androidx.core.app.ActivityCompat
import android.provider.Settings
import android.net.Uri
import android.content.Intent
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.LocalContentColor
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spacebachao.app.AppViewModel
import com.spacebachao.app.EnhanceViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.spacebachao.app.Perms
import com.spacebachao.app.ui.theme.LocalPalette

private enum class Screen { HOME, BIN, SETTINGS, DUPLICATES }

@Composable
fun AppRoot(vm: AppViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    // Logo animation once per app start (not again after rotating the phone)
    var splashDone by rememberSaveable { mutableStateOf(false) }

    // "Don't allow" twice: Android stops asking, so the welcome page offers the app's settings instead
    var deniedForever by rememberSaveable { mutableStateOf(false) }
    // AI Enhance: pick one photo with Android's photo picker (no extra permission), then work on it
    val enhanceVm: EnhanceViewModel = viewModel()
    val enhanceUi by enhanceVm.state.collectAsStateWithLifecycle()
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) enhanceVm.start(uri)
    }
    val pickForEnhance: () -> Unit = {
        photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        vm.onPermissionsResult()
        if (!Perms.hasMediaAccess(context)) {
            val activity = context.findActivity()
            deniedForever = activity != null &&
                Perms.media().none { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
        }
    }

    val writeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result -> vm.onWriteRequestResult(result.resultCode == Activity.RESULT_OK) }

    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result -> vm.onDeleteRequestResult(result.resultCode == Activity.RESULT_OK) }

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> vm.addPdfs(uris) }

    // Free plan: start ads after the logo animation (asks for consent first where the law needs it)
    LaunchedEffect(state.tier, splashDone) {
        if (state.tier == Tier.FREE && splashDone) context.findActivity()?.let { Ads.start(it) }
    }
    // Free plan: have the full-screen ad ready before the batch ends
    LaunchedEffect(state.selected.isNotEmpty(), state.tier) {
        if (state.tier == Tier.FREE && state.selected.isNotEmpty()) Ads.preload(context)
    }
    // Free plan: one full-screen ad after a batch is done
    LaunchedEffect(state.adAfterJob) {
        if (!state.adAfterJob) return@LaunchedEffect
        val activity = context.findActivity()
        if (activity == null || state.tier != Tier.FREE) vm.adShown() else Ads.showAfterBatch(activity) { vm.adShown() }
    }

    // Android 11+: the system "Allow this app to modify these files?" popup
    LaunchedEffect(state.writeRequest) {
        val uris = state.writeRequest ?: return@LaunchedEffect
        vm.onWriteRequestLaunched()
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val pendingIntent = MediaStore.createWriteRequest(context.contentResolver, uris)
                writeLauncher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
            } catch (e: Exception) {
                vm.onWriteRequestResult(false)
            }
        } else {
            vm.onWriteRequestResult(true)
        }
    }

    // After HEIC conversion: "Allow this app to delete these originals?"
    LaunchedEffect(state.deleteRequest) {
        val uris = state.deleteRequest ?: return@LaunchedEffect
        vm.onDeleteRequestLaunched()
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                val pendingIntent = MediaStore.createDeleteRequest(context.contentResolver, uris)
                deleteLauncher.launch(IntentSenderRequest.Builder(pendingIntent.intentSender).build())
            } catch (e: Exception) {
                vm.onDeleteRequestResult(false)
            }
        } else {
            // Android 10 has no such popup: the originals that couldn't be removed keep their place
            vm.onDeleteRequestResult(false)
        }
    }

    LaunchedEffect(state.message) {
        val msg = state.message ?: return@LaunchedEffect
        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        vm.clearMessage()
    }

    val job = state.job
    val paywall = state.paywall
    // "Quick guide" in Settings: go back to the home screen, where the tour runs
    LaunchedEffect(state.showGuide) { if (state.showGuide) screen = Screen.HOME }
    BackHandler(enabled = paywall != null) { vm.dismissPaywall() }
    BackHandler(enabled = paywall == null && screen != Screen.HOME && job == null) { screen = Screen.HOME }
    // Back must not close the app while compressing
    BackHandler(enabled = job?.running == true) { }
    BackHandler(enabled = job != null && !job.running && paywall == null) { vm.dismissJob() }

    // Soft colourful background behind glass; text colour set for light and dark mode
    AppBackground {
        CompositionLocalProvider(LocalContentColor provides LocalPalette.current.label) {
          Box(Modifier.fillMaxSize()) {
            when {
                !state.hasPermission -> WelcomeScreen(
                    seen = state.welcomeSeen,
                    deniedForever = deniedForever,
                    onSeen = vm::markWelcomeSeen,
                    onGrant = { permissionLauncher.launch(Perms.required()) },
                    onOpenSettings = {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                            )
                        }
                    },
                )
                paywall != null -> ProScreen(state, paywall, vm)
                job != null -> JobScreen(
                    job = job,
                    binDays = state.effectiveBinDays,
                    binSize = state.binSize,
                    onCancel = vm::cancelJob,
                    onDone = {
                        val saved = job.savedSoFar
                        vm.dismissJob()
                        // Ask for a Play rating only after the app has clearly helped (see shouldAskForRating)
                        if (vm.shouldAskForRating(saved)) context.findActivity()?.let { Rating.ask(it) }
                    },
                    onEmptyBin = vm::emptyBin,
                    onGetPro = { vm.openPro() },
                    showAds = state.tier == Tier.FREE && state.online,
                    onShare = { ShareSavings.share(context, job.savedSoFar, state.totalSaved, job.results.count { it.status == ItemStatus.SAVED }) },
                    limitExtra = { EarnSpaceButton(state, vm) },
                )
                screen == Screen.BIN -> BinScreen(state, vm, onBack = { screen = Screen.HOME })
                screen == Screen.SETTINGS -> SettingsScreen(state, vm, onBack = { screen = Screen.HOME })
                screen == Screen.DUPLICATES -> DuplicatesScreen(vm, onBack = { screen = Screen.HOME })
                else -> HomeScreen(
                    state = state,
                    vm = vm,
                    onPickPdf = { pdfLauncher.launch(arrayOf("application/pdf")) },
                    onOpenBin = { screen = Screen.BIN },
                    onOpenSettings = { screen = Screen.SETTINGS },
                    onOpenDuplicates = { screen = Screen.DUPLICATES },
                    onEnhance = pickForEnhance,
                    enhanceAi = enhanceVm.aiAvailable,
                )
            }
            if (enhanceUi.open) {
                EnhanceScreen(
                    ui = enhanceUi,
                    vm = enhanceVm,
                    onPickAnother = pickForEnhance,
                    onSaved = {
                        // Free plan: the usual full-screen ad after something was made (if one is ready)
                        if (!state.isPro) context.findActivity()?.let { Ads.showAfterBatch(it) {} }
                    },
                )
            }
            if (state.askMediaAccess) {
                MediaAccessDialog(
                    binDays = state.effectiveBinDays,
                    onTurnOn = vm::openMediaAccess,
                    onNotNow = vm::skipMediaAccess,
                )
            }
            if (state.netPrompt) {
                NetPromptDialog(
                    online = state.online,
                    onContinue = vm::continueAfterNetPrompt,
                    onGetPro = vm::netPromptGetPro,
                    onDismiss = vm::dismissNetPrompt,
                )
            }
            if (!splashDone) LogoSplash(onDone = { splashDone = true })
          }
        }
    }
}
