package com.ttomoney.app.imports

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.ttomoney.app.TtoMoneyApplication
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal const val PILOT_CARD_APP = "com.shcard.smartpay"

class PaymentNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != PILOT_CARD_APP ||
            sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
        ) return

        val extras = sbn.notification.extras
        val body = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)
        val text = listOfNotNull(title, body).distinct().joinToString("\n")

        val app = application as TtoMoneyApplication
        scope.launch {
            try {
                if (!app.importEnabled.first()) return@launch
                app.paymentImporter.receive(
                    source = sbn.packageName,
                    deliveryKey = "${sbn.key}:${sbn.postTime}",
                    receivedAt = sbn.postTime,
                    text = text,
                    excludedKeywords = app.excludedKeywords.first(),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Do not log payment text or platform exception details.
                app.reportImportFailure()
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
