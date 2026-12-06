package com.ttomoney.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import androidx.compose.ui.graphics.toArgb
import com.ttomoney.app.ui.LedgerDarkSurface
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ttomoney.app.ui.LedgerApp
import com.ttomoney.app.ui.LedgerViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val model: LedgerViewModel = viewModel(factory = LedgerViewModel.Factory(application as TtoMoneyApplication))
            val dark = model.darkMode.collectAsStateWithLifecycle().value
            SideEffect {
                val background = if (dark) LedgerDarkSurface.toArgb() else Color.WHITE
                window.setBackgroundDrawable(ColorDrawable(background))
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(Color.WHITE, LedgerDarkSurface.toArgb()) { dark },
                )
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            LedgerApp(model)
        }
    }
}
