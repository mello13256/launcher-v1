package com.hexa.launcher

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hexa.launcher.launch.ActionExecutor
import com.hexa.launcher.ui.home.Haptic
import com.hexa.launcher.ui.home.HomeScreen
import com.hexa.launcher.ui.home.HomeViewModel
import com.hexa.launcher.ui.home.LaunchHost
import com.hexa.launcher.ui.settings.SettingsActivity
import com.hexa.launcher.ui.theme.AnimPrefs
import com.hexa.launcher.ui.theme.HexaTheme

/**
 * The HOME activity. singleTask + stateNotNeeded + no recents entry, like any launcher. Pressing
 * Home while it is in front arrives as onNewIntent and resets overlays.
 */
class MainActivity : ComponentActivity(), LaunchHost {

    // Explicit factory bound to this activity's application: the default one keeps the first
    // application it was given in a static instance.
    private val vm: HomeViewModel by viewModels { viewModelFactory { initializer { HomeViewModel(application) } } }

    private val bindWidget = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.onWidgetBindResult(it.resultCode == RESULT_OK)
    }

    override lateinit var executor: ActionExecutor

    override val rootView: View get() = window.decorView

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        executor = ActionExecutor(this, graph.apps, graph.shortcuts, graph.perf)
        vm.attach(this)
        setContent {
            val config by vm.config.collectAsStateWithLifecycle()
            HexaTheme(AnimPrefs.from(config.animation)) { HomeScreen(vm) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) vm.onHomeIntent()
    }

    override fun onStart() {
        super.onStart()
        graph.music.start()
        graph.widgets.startListening()
    }

    override fun onResume() {
        super.onResume()
        graph.widgets.holdMs = vm.config.value.interaction.holdMs.toLong()
        vm.onResume()
    }

    override fun onStop() {
        super.onStop()
        graph.music.stop()
        graph.widgets.stopListening()
        vm.onStop()
    }

    override fun requestWidgetBind(intent: Intent) {
        try {
            bindWidget.launch(intent)
        } catch (e: Exception) {
            vm.onWidgetBindResult(false)
        }
    }

    override fun requestWidgetConfigure(appWidgetId: Int) {
        if (!graph.widgets.startConfigure(this, appWidgetId, REQUEST_CONFIGURE)) vm.onWidgetConfigureResult(false)
    }

    @Deprecated("Widget configuration activities are started through AppWidgetHost, which reports here.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CONFIGURE) vm.onWidgetConfigureResult(resultCode == RESULT_OK)
    }

    override fun onDestroy() {
        vm.detach(this)
        super.onDestroy()
    }

    override fun haptic(kind: Haptic) {
        if (!vm.config.value.interaction.haptics) return
        val constant = when (kind) {
            Haptic.TAP -> HapticFeedbackConstants.VIRTUAL_KEY
            Haptic.LONG_PRESS -> HapticFeedbackConstants.LONG_PRESS
            Haptic.CONFIRM -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY
            Haptic.REJECT -> if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
        }
        window.decorView.performHapticFeedback(constant)
    }

    override fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun openSettings(tab: String?) {
        startActivity(Intent(this, SettingsActivity::class.java).apply { tab?.let { putExtra(SettingsActivity.EXTRA_TAB, it) } })
    }

    override fun startIntent(intent: Intent): Boolean = executor.startIntent(intent)

    companion object {
        private const val REQUEST_CONFIGURE = 4301
    }
}
