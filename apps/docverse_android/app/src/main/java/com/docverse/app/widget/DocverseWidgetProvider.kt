package com.docverse.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.docverse.app.MainActivity
import com.docverse.app.R

class DocverseWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            val views = RemoteViews(context.packageName, R.layout.docverse_home_widget).apply {
                setOnClickPendingIntent(
                    R.id.widget_btn_scan,
                    buildActionIntent(context, ACTION_SCAN, 101)
                )
                setOnClickPendingIntent(
                    R.id.widget_btn_share,
                    buildActionIntent(context, ACTION_QUICK_SHARE, 102)
                )
                setOnClickPendingIntent(
                    R.id.widget_btn_vault,
                    buildActionIntent(context, ACTION_VAULT, 103)
                )
                setOnClickPendingIntent(
                    R.id.widget_root,
                    buildActionIntent(context, ACTION_VAULT, 104)
                )
            }
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    private fun buildActionIntent(context: Context, actionValue: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            putExtra(EXTRA_WIDGET_ACTION, actionValue)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val EXTRA_WIDGET_ACTION = "docverse_widget_action"
        const val ACTION_SCAN = "scan"
        const val ACTION_QUICK_SHARE = "quick_share"
        const val ACTION_VAULT = "vault"
    }
}
