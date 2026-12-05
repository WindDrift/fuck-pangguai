package io.github.winddrift.fuckpangguai

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagFlow
import io.github.winddrift.fuckpangguai.diagnostics.model.DiagLevel
import io.github.winddrift.fuckpangguai.storage.ThemeSettings
import io.github.winddrift.fuckpangguai.ui.PangguaiRoot
import io.github.winddrift.fuckpangguai.ui.theme.PangguaiTheme
import io.github.winddrift.fuckpangguai.ui.theme.resolveDark

class MainActivity : ComponentActivity() {
    override fun onStart() {
        super.onStart()
        val graph = (application as PangguaiApp).graph
        graph.diagnostics.event(DiagLevel.Debug, DiagFlow.App, "foreground")
        graph.waterSessionManager.onAppForeground()
        graph.pointsController.onAppForeground()
    }

    override fun onStop() {
        val graph = (application as PangguaiApp).graph
        graph.diagnostics.event(DiagLevel.Debug, DiagFlow.App, "background")
        graph.diagnostics.flushAsync()
        graph.pointsController.onAppBackground()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNfcEntryIntent(intent)
    }

    private fun handleNfcEntryIntent(intent: Intent?) {
        (application as PangguaiApp).graph.nfcEntryController.handleIntent(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleNfcEntryIntent(intent)
        enableEdgeToEdge()
        val graph = (application as PangguaiApp).graph
        setContent {
            val themeSettings by graph.settingsStore.themeSettings
                .collectAsStateWithLifecycle(initialValue = ThemeSettings())
            val dark = themeSettings.mode.resolveDark(isSystemInDarkTheme())
            val view = LocalView.current

            SideEffect {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }

            PangguaiTheme(themeSettings) {
                PangguaiRoot(
                    controller = graph.controller,
                    scanController = graph.scanController,
                    newConfirmController = graph::newConfirmController,
                    waterSessionManager = graph.waterSessionManager,
                    historyRepository = graph.historyRepository,
                    historyController = graph.historyController,
                    settingsStore = graph.settingsStore,
                    diagnosticsController = graph.diagnosticsController,
                    assetController = graph.assetController,
                    pointsController = graph.pointsController,
                    ticketRechargeController = graph.ticketRechargeController,
                    nfcTagStore = graph.nfcTagStore,
                    nfcEntryController = graph.nfcEntryController,
                    updateController = graph.updateController,
                    onWarmUpLocation = graph.locationProvider::warmUp,
                )
            }
        }
    }
}
