package dev.kosuke.routeline.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings

/** Opens this app's page in the system notification settings. */
fun openNotificationSettings(context: Context) {
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    runCatching { context.startActivity(intent) }
}
