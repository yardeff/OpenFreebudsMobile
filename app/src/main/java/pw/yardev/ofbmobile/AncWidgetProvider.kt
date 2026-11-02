package pw.yardev.ofbmobile

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.widget.RemoteViews

class AncWidgetProvider : AppWidgetProvider() {

    companion object {
        private const val TAG = "AncWidgetProvider"
        const val ACTION_SET_ANC = "pw.yardev.ofbmobile.ACTION_SET_ANC"
        const val EXTRA_MODE = "extra_mode"

        fun updateAllWidgets(context: Context, mode: Int) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val thisWidget = ComponentName(context, AncWidgetProvider::class.java)
            val appWidgetIds = appWidgetManager.getAppWidgetIds(thisWidget)
            for (id in appWidgetIds) {
                updateAppWidget(context, appWidgetManager, id, mode)
            }
        }

        private fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            mode: Int
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_gopro_anc)

            // 1. Setup Click Intents
            views.setOnClickPendingIntent(
                R.id.btn_anc,
                createModePendingIntent(context, 1, appWidgetId * 10 + 1)
            )
            views.setOnClickPendingIntent(
                R.id.btn_aware,
                createModePendingIntent(context, 2, appWidgetId * 10 + 2)
            )
            views.setOnClickPendingIntent(
                R.id.btn_off,
                createModePendingIntent(context, 0, appWidgetId * 10 + 3)
            )

            // 2. Set Visual States
            when (mode) {
                1 -> { // Noise Cancellation Active
                    views.setInt(R.id.btn_anc, "setBackgroundResource", R.drawable.widget_btn_active)
                    views.setImageViewResource(R.id.img_anc, R.drawable.ic_widget_anc_active)

                    views.setInt(R.id.btn_aware, "setBackgroundResource", R.drawable.widget_btn_inactive)
                    views.setImageViewResource(R.id.img_aware, R.drawable.ic_widget_aware_inactive)

                    views.setInt(R.id.btn_off, "setBackgroundResource", R.drawable.widget_btn_inactive)
                    views.setImageViewResource(R.id.img_off, R.drawable.ic_widget_off_inactive)
                }
                2 -> { // Awareness Active
                    views.setInt(R.id.btn_anc, "setBackgroundResource", R.drawable.widget_btn_inactive)
                    views.setImageViewResource(R.id.img_anc, R.drawable.ic_widget_anc_inactive)

                    views.setInt(R.id.btn_aware, "setBackgroundResource", R.drawable.widget_btn_active)
                    views.setImageViewResource(R.id.img_aware, R.drawable.ic_widget_aware_active)

                    views.setInt(R.id.btn_off, "setBackgroundResource", R.drawable.widget_btn_inactive)
                    views.setImageViewResource(R.id.img_off, R.drawable.ic_widget_off_inactive)
                }
                else -> { // Off Active
                    views.setInt(R.id.btn_anc, "setBackgroundResource", R.drawable.widget_btn_inactive)
                    views.setImageViewResource(R.id.img_anc, R.drawable.ic_widget_anc_inactive)

                    views.setInt(R.id.btn_aware, "setBackgroundResource", R.drawable.widget_btn_inactive)
                    views.setImageViewResource(R.id.img_aware, R.drawable.ic_widget_aware_inactive)

                    views.setInt(R.id.btn_off, "setBackgroundResource", R.drawable.widget_btn_active)
                    views.setImageViewResource(R.id.img_off, R.drawable.ic_widget_off_active)
                }
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        private fun createModePendingIntent(context: Context, mode: Int, requestCode: Int): PendingIntent {
            val intent = Intent(context, AncWidgetProvider::class.java).apply {
                action = ACTION_SET_ANC
                putExtra(EXTRA_MODE, mode)
            }
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            return PendingIntent.getBroadcast(context, requestCode, intent, flags)
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val app = context.applicationContext as? OpenFreebudsApp
        val mode = app?.freeBudsManager?.ancState?.value?.mode ?: 0
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId, mode)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_SET_ANC) {
            val mode = intent.getIntExtra(EXTRA_MODE, 0)
            Log.d(TAG, "Widget clicked: set ANC mode $mode")
            val app = context.applicationContext as? OpenFreebudsApp
            app?.freeBudsManager?.setAncMode(mode)
            updateAllWidgets(context, mode)
        }
    }
}
