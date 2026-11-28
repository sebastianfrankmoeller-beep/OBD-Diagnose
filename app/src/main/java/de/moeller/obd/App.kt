package de.moeller.obd

import android.app.Application
import de.moeller.obd.dtc.DtcDatabase
import de.moeller.obd.session.ObdSession
import de.moeller.obd.vehicle.ProfileRepository

class App : Application() {
    lateinit var profiles: ProfileRepository
        private set
    lateinit var session: ObdSession
        private set
    lateinit var dtcDb: DtcDatabase
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        profiles = ProfileRepository(this)
        session = ObdSession(this, profiles)
        dtcDb = DtcDatabase(this)
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
