package de.hotelremote.ui.learn

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import de.hotelremote.learn.LearnScanner
import de.hotelremote.learn.LearnStep
import de.hotelremote.ui.AppController
import de.hotelremote.ui.LearnSession

/**
 * Lernmodus mit Berechtigung und Kamera: Die Kamera ist nur offen, solange der Lernbildschirm im Vordergrund ist und
 * eine Taste wartet oder gerade erkannt wurde.
 */
@Composable
fun LearnRoute(
    session: LearnSession,
    scanner: LearnScanner,
    irAvailable: Boolean,
    roomTitle: String?,
    replacedKeys: Int,
    actions: AppController,
) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val live by scanner.live.collectAsStateWithLifecycle()
    var granted by remember { mutableStateOf(cameraAllowed(context)) }
    var denied by rememberSaveable { mutableStateOf(false) }
    var permanent by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        denied = !ok
        // Ohne weitere Rückfrage durch Android hilft nur noch der Weg über die Einstellungen.
        permanent = !ok && activity != null && !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
        if (ok) actions.learn { start() }
    }
    LifecycleResumeEffect(Unit) {
        granted = cameraAllowed(context)
        onPauseOrDispose {}
    }
    val step = session.progress.step
    val cameraNeeded = granted && session.supported != false &&
        (step is LearnStep.Listen || step is LearnStep.Learned || step is LearnStep.Duplicate)
    LifecycleResumeEffect(cameraNeeded) {
        if (cameraNeeded) scanner.open()
        onPauseOrDispose { scanner.close() }
    }
    LearnScreen(
        session = session,
        live = live,
        camera = CameraAccess(granted = granted, denied = denied && !granted, permanent = permanent),
        irAvailable = irAvailable,
        roomTitle = roomTitle,
        replacedKeys = replacedKeys,
        actions = LearnActions(
            onStep = { actions.learn(it) },
            onStart = {
                if (cameraAllowed(context)) actions.learn { start() } else permission.launch(Manifest.permission.CAMERA)
            },
            onSettings = { openAppSettings(context) },
            onRetry = scanner::retry,
            onTest = actions::testLearned,
            onSave = actions::saveLearned,
            onClose = actions::closeLearn,
            onBrand = actions::setLearnBrand,
        ),
    )
}

private fun cameraAllowed(context: Context) =
    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

private fun openAppSettings(context: Context) {
    try {
        context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)))
    } catch (e: ActivityNotFoundException) {
        Log.w("LearnRoute", "App-Einstellungen fehlen", e)
    }
}
