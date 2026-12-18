package de.moeller.obd

import android.app.Application
import de.moeller.obd.dashboard.DashboardStore
import de.moeller.obd.ddt.DdtRepository
import de.moeller.obd.dtc.DtcDatabase
import de.moeller.obd.history.HistoryStore
import de.moeller.obd.session.ObdSession
import de.moeller.obd.settings.SettingsStore
import de.moeller.obd.vehicle.ProfileRepository

class App : Application() {
    lateinit var profiles: ProfileRepository
        private set
    lateinit var session: ObdSession
        private set
    lateinit var dtcDb: DtcDatabase
        private set
    lateinit var history: HistoryStore
        private set
    lateinit var settings: SettingsStore
        private set
    lateinit var ddt: DdtRepository
        private set
    lateinit var dashboards: DashboardStore
        private set
    lateinit var didScans: de.moeller.obd.scan.DidScanStore
        private set
    lateinit var streamer: de.moeller.obd.stream.DriveStreamer
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        profiles = ProfileRepository(this)
        history = HistoryStore(this)
        settings = SettingsStore(this)
        ddt = DdtRepository(this)
        dashboards = DashboardStore(this)
        didScans = de.moeller.obd.scan.DidScanStore(this)
        session = ObdSession(this, profiles, history, ddt)
        dtcDb = DtcDatabase(this)
        streamer = de.moeller.obd.stream.DriveStreamer(this, session, de.moeller.obd.stream.StreamSettingsStore(this))
        streamer.attach()
    }

    companion object {
        lateinit var instance: App
            private set
    }
}
