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

class PaymentNotificationListener : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val source = NotificationSource.find(sbn.packageName) ?: return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val app = application as TtoMoneyApplication
        scope.launch {
            try {
                val settings = app.automaticImportSettings.first()
                if (!settings.enabled || !settings.disclosureAccepted || source.packageName !in settings.selectedPackages) return@launch
                val extras = sbn.notification.extras
                val body = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                    ?: extras.getCharSequence(Notification.EXTRA_TEXT)
                    ?: return@launch
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                if (source == NotificationSource.KAKAO_TALK && title !in paymentChannelTitles) return@launch
                val text = listOfNotNull(title, body.toString()).distinct().joinToString("\n")
                app.paymentImporter.receive(
                    source = sbn.packageName,
                    deliveryKey = "${sbn.key}:${sbn.postTime}",
                    receivedAt = sbn.postTime,
                    text = text,
                    excludedKeywords = settings.excludedKeywords,
                    requireReview = source.requireReview,
                    excludedMerchants = settings.excludedMerchants,
                    channel = title.takeIf { source == NotificationSource.KAKAO_TALK },
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Do not log payment text or platform exception details.
                app.reportImportFailure()
            }
        }
    }

    private val paymentChannelTitles = setOf("카카오페이", "네이버페이", "Npay", "신한카드", "신한 SOL페이")

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
