package com.example.travelcalc

import android.app.Application
import timber.log.Timber

class TravelCalcApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
            Timber.tag("TravelCalc").i("Application started")
        }
    }
}
