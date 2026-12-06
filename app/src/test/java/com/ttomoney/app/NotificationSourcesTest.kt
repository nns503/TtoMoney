package com.ttomoney.app

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import com.ttomoney.app.imports.NotificationSource
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class NotificationSourcesTest {
    @Test fun refreshShowsOnlySupportedAndEnabledInstalledApps() {
        val manager = ApplicationProvider.getApplicationContext<Application>().packageManager
        val packages = shadowOf(manager)
        fun install(name: String, isEnabled: Boolean) {
            packages.installPackage(PackageInfo().apply {
                packageName = name
                applicationInfo = ApplicationInfo().apply {
                    packageName = name
                    enabled = isEnabled
                }
            })
        }

        assertEquals(emptyList<NotificationSource>(), NotificationSource.installedIn(manager))
        install(NotificationSource.SOL_PAY.packageName, true)
        install(NotificationSource.KAKAO_PAY.packageName, false)
        install("com.example.other", true)
        assertEquals(listOf(NotificationSource.SOL_PAY), NotificationSource.installedIn(manager))
        packages.removePackage(NotificationSource.SOL_PAY.packageName)
        assertEquals(emptyList<NotificationSource>(), NotificationSource.installedIn(manager))
    }
}
