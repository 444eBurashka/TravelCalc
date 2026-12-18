package com.example.travelcalc

import android.app.Application
import timber.log.Timber

class TravelCalcApplication : Application() {
    internal val graph by lazy { AppGraph(this) }

    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.DEBUG) {
            Timber.plant(Timber.DebugTree())
            Timber.tag("TravelCalc").i("Application started")
        }
    }
}
