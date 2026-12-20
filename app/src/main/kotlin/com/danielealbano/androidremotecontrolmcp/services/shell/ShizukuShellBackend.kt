package com.danielealbano.androidremotecontrolmcp.services.shell

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import android.os.ParcelFileDescriptor
import android.os.RemoteException
import android.util.Log
import com.danielealbano.androidremotecontrolmcp.BuildConfig
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.utils.UiText
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private const val TAG = "MCP:ShizukuShellBackend"
private const val PROCESS_SUFFIX = "shell"
private const val SERVICE_TAG = "shell"
private val BIND_TIMEOUT = 30.seconds
private const val STOPPED_WHILE_STARTING = "The shell helper was stopped while it was starting"
private const val SERVER_STOPPED = "The server stopped"

private fun openInputPipe(pipe: ParcelFileDescriptor): InputStream = ParcelFileDescriptor.AutoCloseInputStream(pipe)

private fun openOutputPipe(pipe: ParcelFileDescriptor): OutputStream = ParcelFileDescriptor.AutoCloseOutputStream(pipe)

internal class ShellServiceBinding(
    val args: Shizuku.UserServiceArgs,
    private val onLost: (ShellServiceBinding) -> Unit,
) : ServiceConnection {
    val connected = CompletableDeferred<IShellService>()

    @Volatile
    var service: IShellService? = null

    override fun onServiceConnected(
        name: ComponentName?,
        binder: IBinder?,
    ) {
        val bound = binder?.takeIf { it.pingBinder() }?.let(IShellService.Stub::asInterface) ?: return
        service = bound
        connected.complete(bound)
    }

    override fun onServiceDisconnected(name: ComponentName?) {
        service = null
        onLost(this)
    }
}

private inline fun useShizuku(
    action: String,
    block: () -> Unit,
): Boolean = runCatching(block).onFailure { Log.w(TAG, "Shizuku $action failed", it) }.isSuccess

internal class ShellExitCallback(
    private val exits: ConcurrentHashMap<Int, CompletableDeferred<ShellExit>>,
) : IShellProcessCallback.Stub() {
    override fun onExit(
        processId: Int,
        exitCode: Int,
    ) {
        exits[processId]?.complete(ShellExit(exitCode))
    }
}

/**
 * Runs elevated commands in the shell helper Shizuku starts; when Shizuku does not start the helper within
 * [bindTimeout], through [processShells] instead, until the Shizuku server or the app restarts.
 */
@Singleton
class ShizukuShellBackend internal constructor(
    private val packageName: String,
    private val api: ShizukuApi,
    private val openOutput: (ParcelFileDescriptor) -> InputStream,
    private val bindTimeout: Duration,
    private val processShells: ShizukuProcessShells,
) : ShellBackend {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        api: ShizukuApi,
    ) : this(
        context.packageName,
        api,
        ::openInputPipe,
        BIND_TIMEOUT,
        ShizukuProcessShells(api, ::openInputPipe, ::openOutputPipe),
    )

    override val kind = ShellBackendKind.SHIZUKU

    private val lock = Mutex()
    private val exits = ConcurrentHashMap<Int, CompletableDeferred<ShellExit>>()
    private val callback = ShellExitCallback(exits)
    private var generation = 0

    @Volatile
    private var binding: ShellServiceBinding? = null

    /** The Shizuku server binder on which the helper did not start; read and written under [lock]. */
    private var helperFailedFor: IBinder? = null

    override suspend fun spawn(
        processId: Int,
        script: String,
    ): SpawnedShell =
        lock.withLock {
            val server = api.binder()
            val helperFailedBefore = server != null && server === helperFailedFor
            val service = if (helperFailedBefore) null else bound()
            if (service == null) return@withLock spawnWithoutHelper(processId, script, helperFailedBefore, server)
            val exit = CompletableDeferred<ShellExit>()
            exits[processId] = exit
            check(binding?.service === service) { "The shell helper was stopped" }
            val descriptor = startOn(service, processId, script)
            SpawnedShell(openOutput(descriptor), exit) { _ -> killQuietly(service, processId) }
        }

    override suspend fun release(processId: Int) {
        processShells.release(processId)
        lock.withLock {
            exits.remove(processId)
            if (exits.isEmpty()) binding?.let(::drop)
        }
    }

    override fun releaseAll() {
        binding?.let(::drop)
        failPending(SERVER_STOPPED, uiText(R.string.log_shell_exit_server_stopped))
        processShells.releaseAll(ShellExit(null, SERVER_STOPPED, uiText(R.string.log_shell_exit_server_stopped)))
    }

    /** The helper's service, or null when Shizuku did not start the helper within [bindTimeout]. */
    private suspend fun bound(): IShellService? {
        binding?.service?.takeIf { it.asBinder().pingBinder() }?.let { return it }
        binding?.let { stale ->
            onLost(stale)
            drop(stale)
        }
        val fresh = ShellServiceBinding(newArgs(), ::onLost)
        binding = fresh
        if (!useShizuku("bind") { api.bindUserService(fresh.args, fresh) }) {
            binding = null
            throw IllegalStateException("Shizuku could not start the shell helper")
        }
        val service = if (binding === fresh) withTimeoutOrNull(bindTimeout) { fresh.connected.await() } else null
        val stopped = binding !== fresh
        if (service == null || stopped) {
            drop(fresh)
            if (stopped) throw IllegalStateException(STOPPED_WHILE_STARTING)
        }
        return service
    }

    /**
     * Runs [script] without the helper. When the helper has just timed out ([helperFailedBefore] false), the Shizuku
     * server binder of the start of the spawn, [server], is remembered if it is still the current one.
     */
    private suspend fun spawnWithoutHelper(
        processId: Int,
        script: String,
        helperFailedBefore: Boolean,
        server: IBinder?,
    ): SpawnedShell {
        if (!helperFailedBefore) {
            val remembered = server != null && server === api.binder()
            if (remembered) helperFailedFor = server
            val which = if (remembered) "this and the next elevated commands" else "this command"
            val until = if (remembered) " until Shizuku or the app restarts" else ""
            Log.w(
                TAG,
                "Shizuku did not start the shell helper within ${bindTimeout.inWholeSeconds} seconds; running " +
                    "$which through Shizuku's process API$until",
            )
        }
        return withContext(Dispatchers.IO) { processShells.spawn(processId, script) }
    }

    private fun newArgs(): Shizuku.UserServiceArgs {
        generation += 1
        return Shizuku
            .UserServiceArgs(ComponentName(packageName, ShellUserService::class.java.name))
            .daemon(false)
            .processNameSuffix(PROCESS_SUFFIX)
            .tag("$SERVICE_TAG-$generation")
            .version(BuildConfig.VERSION_CODE)
            .debuggable(false)
    }

    private fun onLost(lost: ShellServiceBinding) {
        if (binding !== lost) return
        binding = null
        failPending("Shizuku stopped", uiText(R.string.log_shell_exit_shizuku_stopped))
    }

    private fun drop(stale: ShellServiceBinding) {
        if (binding === stale) binding = null
        stale.connected.completeExceptionally(IllegalStateException(STOPPED_WHILE_STARTING))
        useShizuku("unbind") { api.unbindUserService(stale.args, stale) }
    }

    private suspend fun startOn(
        service: IShellService,
        processId: Int,
        script: String,
    ): ParcelFileDescriptor =
        withContext(Dispatchers.IO) {
            try {
                service.start(processId, script, callback)
            } catch (e: RemoteException) {
                throw IllegalStateException("Shizuku could not start the command: ${e.message}", e)
            }
        } ?: throw IllegalStateException("Shizuku returned no output stream")

    private fun killQuietly(
        service: IShellService,
        processId: Int,
    ) {
        try {
            service.kill(processId)
        } catch (e: RemoteException) {
            Log.w(TAG, "Shizuku could not stop process $processId", e)
        }
    }

    private fun failPending(
        reason: String,
        reasonText: UiText,
    ) {
        val pending = exits.values.toList()
        exits.clear()
        pending.forEach { it.complete(ShellExit(null, reason, reasonText)) }
    }
}
