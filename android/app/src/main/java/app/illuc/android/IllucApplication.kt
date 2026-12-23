package app.illuc.android

import android.app.Application
import app.illuc.android.data.api.IllucApiClient
import app.illuc.android.data.auth.SecureSessionStore
import app.illuc.android.data.local.IllucDatabase
import app.illuc.android.data.repository.IllucRepository
import app.illuc.android.util.AndroidNetworkStatusMonitor
import app.illuc.android.util.NetworkStatusMonitor

class IllucApplication : Application() {
    lateinit var repository: IllucRepository
        private set

    lateinit var networkMonitor: NetworkStatusMonitor
        private set

    override fun onCreate() {
        super.onCreate()
        val database = IllucDatabase.create(this)
        val sessionStore = SecureSessionStore.create(this)
        val apiClient = IllucApiClient()
        repository = IllucRepository(
            apiClient = apiClient,
            dao = database.illucDao(),
            sessionStore = sessionStore,
        )
        networkMonitor = AndroidNetworkStatusMonitor(this)
    }
}
