package com.hexa.launcher.widgets

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.MotionEvent
import android.view.ViewConfiguration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max

data class WidgetOption(val info: AppWidgetProviderInfo, val label: String, val appLabel: String)

/**
 * Hosts real Android widgets through [AppWidgetHost]. Views are created once per widget id and
 * reused; the host listens for updates only while the home screen is started.
 */
class WidgetHost(context: Context, private val io: CoroutineDispatcher) {

    private val appContext = context.applicationContext
    val manager: AppWidgetManager = AppWidgetManager.getInstance(appContext)
    private val host = object : AppWidgetHost(appContext, HOST_ID) {
        override fun onCreateView(context: Context, appWidgetId: Int, appWidget: AppWidgetProviderInfo?): AppWidgetHostView =
            HoldableWidgetView(context)
    }
    private val views = HashMap<Int, AppWidgetHostView>()

    /** Called when a widget is held down (enters edit mode). */
    var onHold: ((Int) -> Unit)? = null

    /** Minimum hold time in ms (the same setting as hives, never below the system value). */
    var holdMs: Long = 600

    fun startListening() = try {
        host.startListening()
    } catch (e: Exception) {
        // Some OEM builds throw while a profile is locked; widgets refresh at the next start.
    }

    fun stopListening() = try {
        host.stopListening()
    } catch (e: Exception) {
    }

    suspend fun options(context: Context): List<WidgetOption> = withContext(io) {
        val pm = context.packageManager
        val providers = try {
            manager.installedProviders
        } catch (e: Exception) {
            emptyList()
        }
        providers.map { info ->
            val appLabel = try {
                pm.getApplicationLabel(pm.getApplicationInfo(info.provider.packageName, 0)).toString()
            } catch (e: Exception) {
                info.provider.packageName
            }
            WidgetOption(info, info.loadLabel(pm) ?: appLabel, appLabel)
        }.sortedWith(compareBy({ it.appLabel.lowercase() }, { it.label.lowercase() }))
    }

    fun preview(context: Context, info: AppWidgetProviderInfo): Drawable? = try {
        info.loadPreviewImage(context, context.resources.displayMetrics.densityDpi) ?: info.loadIcon(context, context.resources.displayMetrics.densityDpi)
    } catch (e: Exception) {
        null
    }

    fun providerInfo(appWidgetId: Int): AppWidgetProviderInfo? = try {
        manager.getAppWidgetInfo(appWidgetId)
    } catch (e: Exception) {
        null
    }

    fun findProvider(flattened: String): AppWidgetProviderInfo? {
        val cn = ComponentName.unflattenFromString(flattened) ?: return null
        return try {
            manager.installedProviders.firstOrNull { it.provider == cn }
        } catch (e: Exception) {
            null
        }
    }

    fun allocateId(): Int = host.allocateAppWidgetId()

    /** Opens the widget's own configuration activity; the result arrives in [requestCode]. */
    fun startConfigure(activity: android.app.Activity, id: Int, requestCode: Int): Boolean = try {
        host.startAppWidgetConfigureActivityForResult(activity, id, 0, requestCode, null)
        true
    } catch (e: Exception) {
        false
    }

    /** True if the system let us bind without asking (otherwise the bind dialog must be shown). */
    fun bindIfAllowed(id: Int, info: AppWidgetProviderInfo): Boolean = try {
        manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null)
    } catch (e: Exception) {
        false
    }

    fun needsConfiguration(info: AppWidgetProviderInfo): Boolean {
        if (info.configure == null) return false
        if (Build.VERSION.SDK_INT >= 28 &&
            info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0 &&
            info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
        ) {
            return false
        }
        return true
    }

    fun delete(id: Int) {
        views.remove(id)
        try {
            host.deleteAppWidgetId(id)
        } catch (e: Exception) {
        }
    }

    fun view(context: Context, id: Int): AppWidgetHostView? {
        views[id]?.let { return it }
        val info = providerInfo(id) ?: return null
        val v = host.createView(context.applicationContext, id, info)
        (v as? HoldableWidgetView)?.let { hv ->
            hv.onHold = { onHold?.invoke(id) }
            hv.holdMs = { holdMs }
        }
        views[id] = v
        return v
    }

    /** Tells the widget its size in dp so it can choose a layout. */
    fun reportSize(id: Int, widthDp: Float, heightDp: Float) {
        val v = views[id] ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                v.updateAppWidgetSize(Bundle(), listOf(SizeF(widthDp, heightDp)))
            } else {
                @Suppress("DEPRECATION")
                v.updateAppWidgetSize(null, widthDp.toInt(), heightDp.toInt(), widthDp.toInt(), heightDp.toInt())
            }
        } catch (e: Exception) {
        }
    }

    companion object {
        const val HOST_ID = 0x48455842
    }
}

/** Host view that reports a long hold while letting the widget receive normal touches. */
class HoldableWidgetView(context: Context) : AppWidgetHostView(context) {
    var onHold: (() -> Unit)? = null
    var holdMs: () -> Long = { 600L }
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var fired = false
    private val trigger = Runnable {
        fired = true
        performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        onHold?.invoke()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                fired = false
                downX = ev.x
                downY = ev.y
                postDelayed(trigger, max(ViewConfiguration.getLongPressTimeout().toLong(), holdMs()))
            }
            MotionEvent.ACTION_MOVE -> if (abs(ev.x - downX) > slop || abs(ev.y - downY) > slop) removeCallbacks(trigger)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(trigger)
        }
        // Once the hold fired, take the gesture away from the widget.
        return fired
    }
}
