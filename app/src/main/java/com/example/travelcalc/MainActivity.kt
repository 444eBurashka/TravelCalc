package com.example.travelcalc

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.travelcalc.ui.TripsScreen
import com.example.travelcalc.ui.PersonalizedTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = TripStore(this)
        val loadedTrips = runCatching { store.load() }
        setContent {
            PersonalizedTheme { change ->
                TripsScreen(loadedTrips, store::save, change)
            }
        }
    }
}
