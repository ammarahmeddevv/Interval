package com.nuvio.tv.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class ProfileDataStoreFactoryClearTest {
    private val key = stringPreferencesKey("k")

    @Test
    fun `deleting a profile while a reader reopens its store does not open a second store`() = runBlocking {
        val dir = Files.createTempDirectory("ds").toFile()
        val context = mockk<Context>()
        every { context.filesDir } returns dir
        every { context.applicationContext } returns context
        val factory = ProfileDataStoreFactory(context)
        factory.get(4, "feature").edit { it[key] = "v" }

        // Like Continue Watching: every change re-reads through factory.get.
        val failures = mutableListOf<Throwable>()
        val readerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> failures += e })
        val firstRead = CompletableDeferred<Unit>()
        readerScope.launch {
            factory.get(4, "feature").data.collect {
                factory.get(4, "feature").data.first()
                firstRead.complete(Unit)
            }
        }
        withTimeout(5_000) { firstRead.await() }

        factory.clearProfile(4)
        Thread.sleep(300)
        readerScope.cancel()

        assertTrue("reader failed: $failures", failures.isEmpty())
        // The id is reused by the next new profile: it starts empty, on a working store.
        factory.markProfileCreated(4)
        val store = factory.get(4, "feature")
        assertNull(store.data.first()[key])
        store.edit { it[key] = "new" }
        assertEquals("new", store.data.first()[key])
        dir.deleteRecursively()
        Unit
    }
}
