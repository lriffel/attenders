package org.lauderdalebaptist.attenders

import android.app.Application

class AttendersApp : Application() {
    lateinit var prefs: Prefs
        private set
    lateinit var store: LocalStore
        private set
    lateinit var api: ApiClient
        private set

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        store = LocalStore(this)
        api = ApiClient(prefs)
    }
}
