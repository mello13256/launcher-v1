package com.hexa.launcher.ui.settings

import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.hexa.launcher.HomeRequest
import com.hexa.launcher.MainActivity
import com.hexa.launcher.graph
import com.hexa.launcher.ui.common.EditorModel
import com.hexa.launcher.ui.theme.AnimPrefs
import com.hexa.launcher.ui.theme.HexaTheme

class SettingsActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val editor = EditorModel(graph, lifecycleScope)
        setContent {
            HexaTheme(AnimPrefs(true, 1f)) {
                SettingsScreen(editor = editor, activity = this, onClose = ::finish, initialTab = intent.getStringExtra(EXTRA_TAB))
            }
        }
    }

    override fun onStop() {
        super.onStop()
        graph.flush()
    }

    /** Back to the home screen, optionally asking it to start a game, edit mode or a new widget. */
    fun goHome(request: HomeRequest?) {
        graph.pendingHome.value = request
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    companion object {
        /** Settings tab to open first ("games", "support", ...). */
        const val EXTRA_TAB = "tab"
    }

    fun isDefaultHome(): Boolean {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) return rm.isRoleHeld(RoleManager.ROLE_HOME)
        }
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName == packageName
    }

    /** Intent that asks the user to make Hexa the home app (role dialog on Android 10+). */
    fun defaultHomeIntent(): Intent {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                return rm.createRequestRoleIntent(RoleManager.ROLE_HOME)
            }
        }
        return Intent(Settings.ACTION_HOME_SETTINGS)
    }
}
