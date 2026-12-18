package com.example.travelcalc

import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import timber.log.Timber
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.travelcalc.ui.TripsScreen
import com.example.travelcalc.ui.PersonalizedTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        Timber.tag("TravelCalc").d("MainActivity created, restored=%b", savedInstanceState != null)
        enableEdgeToEdge()
        val controller = (application as TravelCalcApplication).graph.controller
        setContent {
            val state by controller.state.collectAsState()
            PersonalizedTheme(state.appearance) {
                TripsScreen(state, controller::dispatch)
            }
        }
    }
}
