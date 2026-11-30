package com.example

import android.app.Application
import com.example.data.PcRepository

class AppDashboardApplication : Application() {
    lateinit var repository: PcRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = PcRepository(applicationContext)
    }
}
