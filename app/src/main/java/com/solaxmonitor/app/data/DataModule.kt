package com.solaxmonitor.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.solaxmonitor.app.data.api.SolaxService
import com.solaxmonitor.app.data.audit.AppDatabase
import com.solaxmonitor.app.data.audit.AuditDao
import com.solaxmonitor.app.data.credentials.CredentialStore
import com.solaxmonitor.app.data.credentials.KeystoreCredentialStore
import com.solaxmonitor.app.data.live.DataStoreLiveStore
import com.solaxmonitor.app.data.live.LiveStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    @Provides
    fun clock(): Clock = Clock.systemUTC()

    @Provides
    @Singleton
    fun service(): SolaxService = createSolaxService()

    @Provides
    @Singleton
    fun dataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(ReplaceFileCorruptionHandler { emptyPreferences() }) {
            context.preferencesDataStoreFile("settings")
        }

    @Provides
    fun credentialStore(store: KeystoreCredentialStore): CredentialStore = store

    @Provides
    @Singleton
    fun liveStore(store: DataStoreLiveStore): LiveStore = store

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "solax.db").build()

    @Provides
    fun auditDao(database: AppDatabase): AuditDao = database.auditDao()
}

/** No logging interceptor and no redirects: the Client Secret goes only to the address the owner entered. */
fun createSolaxService(): SolaxService {
    val client = OkHttpClient.Builder()
        .followRedirects(false)
        .callTimeout(40, TimeUnit.SECONDS)
        .build()
    val json = Json { ignoreUnknownKeys = true }
    return Retrofit.Builder()
        .baseUrl("https://openapi-eu.solaxcloud.com/") // Required by Retrofit. Every call passes its own full URL.
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(SolaxService::class.java)
}
