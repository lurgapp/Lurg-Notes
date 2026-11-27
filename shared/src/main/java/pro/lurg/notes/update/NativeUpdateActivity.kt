package pro.lurg.notes.update

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch

/** Connects the shared installer to Android's permission and confirmation screens. */
class NativeUpdateActivity(
    private val activity: ComponentActivity,
    private val updater: NativeApkUpdater,
) : DefaultLifecycleObserver {
    private var openingConfirmation = false
    private val permission = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        updater.resumeAfterPermission()
    }
    private val confirmation = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        openingConfirmation = false
        updater.installer.userActionActivityReturned()
    }

    init {
        activity.lifecycle.addObserver(this)
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                updater.state.collect { state ->
                    if (state.pendingConfirmation && !openingConfirmation) {
                        updater.installer.takeConfirmationIntent()?.let { intent ->
                            openingConfirmation = true
                            try {
                                confirmation.launch(intent)
                            } catch (_: Exception) {
                                openingConfirmation = false
                                updater.installer.confirmationLaunchFailed()
                            }
                        }
                    } else if (state.installRequested && state.readyFile != null && !state.installing) {
                        install()
                    }
                }
            }
        }
    }

    override fun onResume(owner: LifecycleOwner) {
        updater.resumeAfterPermission()
        updater.installer.setForeground(true)
    }

    override fun onPause(owner: LifecycleOwner) = updater.installer.setForeground(false)

    private fun install() {
        try {
            if (Build.VERSION.SDK_INT >= 26 && !activity.packageManager.canRequestPackageInstalls()) {
                if (updater.installationPermissionDeferred()) {
                    permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
                }
                return
            }
            updater.installer.requestApprovedInstall()
        } catch (_: Exception) {
            updater.installationLaunchFailed()
        }
    }
}
