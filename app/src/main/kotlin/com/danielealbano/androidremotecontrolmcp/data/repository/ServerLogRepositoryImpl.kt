package com.danielealbano.androidremotecontrolmcp.data.repository

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.util.Log
import com.danielealbano.androidremotecontrolmcp.data.model.ServerLogEntry
import com.danielealbano.androidremotecontrolmcp.di.IoDispatcher
import com.danielealbano.androidremotecontrolmcp.utils.Logger
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.IllegalFormatException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Disk-backed [ServerLogRepository]. [log] enqueues to an unbounded channel drained by a single
 * writer coroutine (writes are strictly ordered; callers never block). The full index is held in
 * an in-memory cache — loaded once from the store's memory-mapped read, appended incrementally
 * per write, pruned on rotation, reset on [clear] — so readers never rescan the segment files.
 * Messages are written in the app's language when logged. Messages and tool names pass through
 * [Logger.sanitize] as a backstop (it masks UUID-format tokens only); non-UUID secrets never reach
 * [log] because the emitters exclude them by construction (settings render lambdas never output
 * secret values).
 */
@Singleton
class ServerLogRepositoryImpl internal constructor(
    private val store: ServerLogSegmentedStore,
    private val ioDispatcher: CoroutineDispatcher,
    private val resolve: (UiText) -> String,
    private val resolveInEnglish: (UiText) -> String,
) : ServerLogRepository {
    // The application's resources follow the app's language, also when it changes while the app runs
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) : this(
        ServerLogSegmentedStore(File(context.filesDir, LOG_DIRECTORY_NAME)),
        ioDispatcher,
        { it.resolve(context.resources) },
        { it.resolve(englishResources(context)) },
    )

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val queue = Channel<ServerLogEntry>(Channel.UNLIMITED)
    private val cacheMutex = Mutex()
    private var indexCache: MutableList<ServerLogIndexEntry>? = null

    private val _revision = MutableStateFlow(0L)
    override val revision: StateFlow<Long> = _revision.asStateFlow()

    init {
        scope.launch {
            for (entry in queue) {
                try {
                    cacheMutex.withLock {
                        val result =
                            store.append(entry.timestamp, entry.type, entry.message, entry.toolName, entry.durationMs)
                        indexCache?.let { cache ->
                            result.removedSegmentSeqs.forEach { seq ->
                                cache.removeAll { ref -> ref.segmentSeq == seq }
                            }
                            cache.add(result.entry)
                        }
                    }
                    _revision.update { it + 1 }
                } catch (e: IOException) {
                    Log.w(TAG, "Failed to persist server log entry", e)
                }
            }
        }
    }

    override fun log(
        type: ServerLogEntry.Type,
        message: UiText?,
        toolName: String?,
        durationMs: Long?,
    ) {
        queue.trySend(
            ServerLogEntry(
                timestamp = System.currentTimeMillis(),
                type = type,
                message = Logger.sanitize(message?.let(::textOf).orEmpty()),
                toolName = toolName?.let(Logger::sanitize),
                durationMs = durationMs,
            ),
        )
    }

    /**
     * [text] in the app's language; a translation that does not fit its values (it must never stop the caller: a
     * tool call, a refusal, a settings change) falls back to English, and English to the values alone.
     */
    private fun textOf(text: UiText): String =
        try {
            resolve(text)
        } catch (e: IllegalFormatException) {
            inEnglish(text, e)
        } catch (e: Resources.NotFoundException) {
            inEnglish(text, e)
        }

    private fun inEnglish(
        text: UiText,
        failure: Exception,
    ): String {
        Log.e(TAG, "Server log text ${text.resId} cannot be written in the app's language", failure)
        return inEnglishOrValues(text)
    }

    /** The values of [text] for a text that cannot be written, a nested text in English when it can be. */
    private fun valuesOf(text: UiText): String =
        text.args.joinToString(", ") { value ->
            if (value is UiText) inEnglishOrValues(value) else value.toString()
        }

    private fun inEnglishOrValues(text: UiText): String =
        try {
            resolveInEnglish(text)
        } catch (e: IllegalFormatException) {
            Log.e(TAG, "Server log text ${text.resId} cannot be written in English", e)
            valuesOf(text)
        } catch (e: Resources.NotFoundException) {
            Log.e(TAG, "Server log text ${text.resId} cannot be written in English", e)
            valuesOf(text)
        }

    override suspend fun readIndex(): List<ServerLogIndexEntry> =
        withContext(ioDispatcher) { cacheMutex.withLock { ensureCacheLocked().toList() } }

    override suspend fun readEntry(ref: ServerLogIndexEntry) = withContext(ioDispatcher) { store.readEntry(ref) }

    override suspend fun recent(count: Int): List<ServerLogEntry> =
        withContext(ioDispatcher) {
            val refs = cacheMutex.withLock { ensureCacheLocked().takeLast(count) }
            refs.asReversed().map { store.readEntry(it) }
        }

    override suspend fun clear() {
        withContext(ioDispatcher) {
            cacheMutex.withLock {
                store.clear()
                indexCache = mutableListOf()
            }
        }
        _revision.update { it + 1 }
    }

    /** Loads the cache from disk on first use. Caller MUST hold [cacheMutex]. */
    private suspend fun ensureCacheLocked(): MutableList<ServerLogIndexEntry> =
        indexCache ?: store.readIndex().toMutableList().also { indexCache = it }

    companion object {
        const val LOG_DIRECTORY_NAME = "server_logs"
        private const val TAG = "MCP:ServerLogRepo"

        private fun englishResources(context: Context): Resources {
            val english = Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) }
            return context.createConfigurationContext(english).resources
        }
    }
}
