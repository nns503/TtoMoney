package com.ttomoney.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationConsentTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun notificationImportStaysOffUntilUserAcceptsTheDisclosure() {
        val app = compose.activity.application as TtoMoneyApplication
        val toggle = compose.onNode(hasText("결제 알림 자동 등록") and isToggleable())
        compose.onNodeWithText("설정").performClick()
        compose.onNodeWithText("자동 입력 설정").performClick()
        toggle.assertIsOff()
        toggle.performClick()
        compose.onNodeWithText("결제 알림 접근 안내").assertExists()
        compose.onNodeWithText("취소").performClick()
        toggle.assertIsOff()
        assertFalse(runBlocking { app.automaticImportSettings.first().disclosureAccepted })

        toggle.performClick()
        compose.onNodeWithText("동의하고 계속").performClick()
        compose.waitUntil(8_000) { runBlocking { app.automaticImportSettings.first().enabled } }
        toggle.assertIsOn()
        assertTrue(runBlocking { app.automaticImportSettings.first().disclosureAccepted })
        toggle.performClick()
        compose.waitUntil(8_000) { !runBlocking { app.automaticImportSettings.first().enabled } }
        toggle.assertIsOff()
    }
}
