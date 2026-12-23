package com.example.travelcalc

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import timber.log.Timber
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.travelcalc.ui.TripsScreen
import com.example.travelcalc.ui.PersonalizedTheme

class MainActivity : ComponentActivity() {
    private val model by viewModels<TripsViewModel> { (application as TravelCalcApplication).graph.factory }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        Timber.tag("TravelCalc").d("MainActivity created, restored=%b", savedInstanceState != null)
        enableEdgeToEdge()
        setContent { TripsContent(model) }
    }
}

@androidx.compose.runtime.Composable
internal fun TripsContent(model: TripsViewModel) {
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    val sync = (androidx.compose.ui.platform.LocalContext.current.applicationContext as TravelCalcApplication).graph.sync
    LaunchedEffect(sync) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                sync.automatic()
                kotlinx.coroutines.delay(60_000)
            }
        }
    }
    val state by model.state.collectAsStateWithLifecycle()
    PersonalizedTheme(state.appearance) {
        val host = remember { SnackbarHostState() }
        LaunchedEffect(model) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.events.collect { event ->
                    when (event) {
                        TripsEvent.SyncFailed -> host.showSnackbar("Сохранено на телефоне. Ошибка синхронизации.")
                    }
                }
            }
        }
        Box(Modifier.fillMaxSize()) {
            TripsScreen(state, model::dispatch, sync)
            SnackbarHost(host, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 84.dp))
        }
    }
}
