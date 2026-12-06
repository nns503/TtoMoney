package com.ttomoney.app.imports

import android.content.pm.PackageManager

internal enum class NotificationSource(
    val packageName: String,
    val label: String,
    val requireReview: Boolean = false,
) {
    SOL_PAY("com.shcard.smartpay", "신한 SOL페이"),
    NAVER_PAY("com.naverfin.payapp", "네이버페이"),
    KAKAO_PAY("com.kakaopay.app", "카카오페이"),
    KAKAO_TALK("com.kakao.talk", "카카오톡 결제 알림", requireReview = true),
    KB_PAY("com.kbcard.cxh.appcard", "KB Pay", requireReview = true),
    HYUNDAI_CARD("com.hyundaicard.appcard", "현대카드", requireReview = true),
    MONIMO("net.ib.android.smcard", "모니모", requireReview = true),
    SHINHAN_SUPER_SOL("com.shinhan.sbanking", "신한 슈퍼SOL", requireReview = true),
    ;

    companion object {
        fun find(packageName: String) = entries.firstOrNull { it.packageName == packageName }

        fun installedIn(packageManager: PackageManager) = entries.filter { source ->
            try {
                packageManager.getApplicationInfo(source.packageName, 0).enabled
            } catch (_: PackageManager.NameNotFoundException) {
                false
            }
        }
    }
}

data class AutomaticImportSettings(
    val enabled: Boolean = false,
    val disclosureAccepted: Boolean = false,
    val selectedPackages: Set<String> = emptySet(),
    val excludedKeywords: Set<String> = emptySet(),
    val excludedMerchants: Set<String> = emptySet(),
)
