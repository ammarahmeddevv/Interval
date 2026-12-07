package com.nuvio.tv.core.di

import android.content.Context
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.profile.ProfileScopedCredentialStore
import com.nuvio.tv.core.tracking.TrackingHistoryWriter
import com.nuvio.tv.core.tracking.TrackingProvider
import com.nuvio.tv.core.tracking.sink.FileSinkJobStorage
import com.nuvio.tv.core.tracking.sink.SinkRunner
import com.nuvio.tv.core.tracking.sink.SinkWriteQueue
import com.nuvio.tv.core.tracking.sink.TmdbApiIdResolver
import com.nuvio.tv.core.tracking.sink.TrackingSinkAccount
import com.nuvio.tv.data.local.ProfileDataStore
import com.nuvio.tv.data.serializd.AndroidSerializdAuthPersistence
import com.nuvio.tv.data.serializd.SerializdAccount
import com.nuvio.tv.data.serializd.SerializdAuthStore
import com.nuvio.tv.data.serializd.SerializdSink
import com.nuvio.tv.data.serializd.SerializdSync
import com.nuvio.tv.data.serializd.SerializdTrackingHistoryWriter
import com.nuvio.tv.data.serializd.SerializdTrackingProvider
import com.nuvio.tv.data.serializd.SerializdWebClient
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object SerializdModule {
    @Provides
    @Singleton
    fun authStore(
        persistence: AndroidSerializdAuthPersistence,
        profileDataStore: ProfileDataStore
    ): SerializdAuthStore {
        val store = SerializdAuthStore(persistence)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            profileDataStore.activeProfileId.collect(store::selectProfile)
        }
        return store
    }

    @Provides
    @IntoSet
    fun credentialStore(store: SerializdAuthStore): ProfileScopedCredentialStore = store

    @Provides
    @Singleton
    fun webClient(): SerializdWebClient = SerializdWebClient(
        http = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS) // the API host cold-starts slowly
            .callTimeout(60, TimeUnit.SECONDS)
            .build(),
        userAgent = "Interval/${BuildConfig.VERSION_NAME} (Android TV)"
    )

    @Provides
    @Singleton
    fun sync(
        @ApplicationContext context: Context,
        client: SerializdWebClient,
        auth: SerializdAuthStore,
        tmdb: TmdbApiIdResolver
    ): SerializdSync {
        val sink = SerializdSink(client, auth, tmdb)
        val queue = SinkWriteQueue(
            storage = FileSinkJobStorage(File(context.filesDir, "tracking/serializd_queue.json")),
            clock = System::currentTimeMillis,
            log = { android.util.Log.d("TrackingSink", "serializd $it") },
            handler = sink::handle
        )
        val runner = SinkRunner(queue, CoroutineScope(SupervisorJob() + Dispatchers.IO), System::currentTimeMillis)
        runner.start() // pick up writes left over from a previous run
        return SerializdSync(queue, runner)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SerializdBindingsModule {
    @Binds
    @IntoSet
    abstract fun provider(provider: SerializdTrackingProvider): TrackingProvider

    @Binds
    @IntoSet
    abstract fun account(account: SerializdAccount): TrackingSinkAccount

    @Binds
    @IntoSet
    abstract fun historyWriter(writer: SerializdTrackingHistoryWriter): TrackingHistoryWriter
}
