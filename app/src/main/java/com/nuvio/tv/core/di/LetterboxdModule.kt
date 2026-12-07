package com.nuvio.tv.core.di

import android.content.Context
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.core.profile.ProfileScopedCredentialStore
import com.nuvio.tv.core.tracking.TrackingHistoryWriter
import com.nuvio.tv.core.tracking.TrackingProvider
import com.nuvio.tv.core.tracking.sink.FileSinkJobStorage
import com.nuvio.tv.core.tracking.sink.SinkRunner
import com.nuvio.tv.core.tracking.sink.SinkWriteQueue
import com.nuvio.tv.core.tracking.sink.TrackingSinkAccount
import com.nuvio.tv.data.letterboxd.AndroidLetterboxdAuthPersistence
import com.nuvio.tv.data.letterboxd.LetterboxdAccount
import com.nuvio.tv.data.letterboxd.LetterboxdAuthStore
import com.nuvio.tv.data.letterboxd.LetterboxdSink
import com.nuvio.tv.data.letterboxd.LetterboxdSync
import com.nuvio.tv.data.letterboxd.LetterboxdTrackingHistoryWriter
import com.nuvio.tv.data.letterboxd.LetterboxdTrackingProvider
import com.nuvio.tv.data.letterboxd.LetterboxdWebClient
import com.nuvio.tv.data.local.ProfileDataStore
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
object LetterboxdModule {
    @Provides
    @Singleton
    fun authStore(
        persistence: AndroidLetterboxdAuthPersistence,
        profileDataStore: ProfileDataStore
    ): LetterboxdAuthStore {
        val store = LetterboxdAuthStore(persistence)
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            profileDataStore.activeProfileId.collect(store::selectProfile)
        }
        return store
    }

    @Provides
    @IntoSet
    fun credentialStore(store: LetterboxdAuthStore): ProfileScopedCredentialStore = store

    @Provides
    @Singleton
    fun webClient(): LetterboxdWebClient = LetterboxdWebClient(
        http = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(45, TimeUnit.SECONDS)
            .build(),
        userAgent = "Interval/${BuildConfig.VERSION_NAME} (Android TV)"
    )

    @Provides
    @Singleton
    fun sync(
        @ApplicationContext context: Context,
        client: LetterboxdWebClient,
        auth: LetterboxdAuthStore
    ): LetterboxdSync {
        val sink = LetterboxdSink(client, auth)
        val queue = SinkWriteQueue(
            storage = FileSinkJobStorage(File(context.filesDir, "tracking/letterboxd_queue.json")),
            clock = System::currentTimeMillis,
            log = { android.util.Log.d("TrackingSink", "letterboxd $it") },
            handler = sink::handle
        )
        val runner = SinkRunner(queue, CoroutineScope(SupervisorJob() + Dispatchers.IO), System::currentTimeMillis)
        runner.start() // pick up writes left over from a previous run
        return LetterboxdSync(queue, runner)
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class LetterboxdBindingsModule {
    @Binds
    @IntoSet
    abstract fun provider(provider: LetterboxdTrackingProvider): TrackingProvider

    @Binds
    @IntoSet
    abstract fun account(account: LetterboxdAccount): TrackingSinkAccount

    @Binds
    @IntoSet
    abstract fun historyWriter(writer: LetterboxdTrackingHistoryWriter): TrackingHistoryWriter
}
