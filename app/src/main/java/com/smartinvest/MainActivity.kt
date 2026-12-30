package com.smartinvest

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartinvest.ui.app.AppViewModel
import com.smartinvest.ui.navigation.SmartInvestNavHost
import com.smartinvest.ui.theme.SmartInvestTheme
import com.smartinvest.ui.util.MoneyVisibility
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val appViewModel: AppViewModel = hiltViewModel()
            val settings by appViewModel.settings.collectAsStateWithLifecycle()
            MoneyVisibility.update(settings.hideAmounts)
            SmartInvestTheme(
                themeMode = settings.themeMode,
                themeStyle = settings.themeStyle,
            ) {
                SmartInvestNavHost()
            }
        }
    }
}
