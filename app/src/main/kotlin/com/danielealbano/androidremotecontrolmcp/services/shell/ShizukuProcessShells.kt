package com.danielealbano.androidremotecontrolmcp.services.shell

import android.os.DeadObjectException
import android.os.ParcelFileDescriptor
import android.util.Log
import com.danielealbano.androidremotecontrolmcp.R
import com.danielealbano.androidremotecontrolmcp.utils.uiText
import kotlinx.coroutines.CompletableDeferred
import moe.shizuku.server.IRemoteProcess
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

private const val TAG = "MCP:ShizukuProcessShells"
private const val WRAPPER_ERRORS_LOGGED_CHARS = 512
private const val READ_CHUNK_BYTES = 512
private const val COULD_NOT_START = "Shizuku could not start the command"
private val GO_LINE = byteArrayOf('\n'.code.toByte())

/**
 * The watchdog, a shell of its own with the script's pid as `$1` and the wrapper's stdin as its stdin. Once that stdin
 * reaches end of file (a stop, the end of the wrapper, the app dying or the Shizuku server dying) it kills the
 * script, when the pid still has the start time it had, so it cannot have been reused, then the script's process
 * group. Field 22 of `/proc/<pid>/stat`, the start time, is the 20th after the name in parentheses.
 */
private val WATCHDOG =
    listOf(
        "me=\$1",
        "start=",
        "if read -r s </proc/\$me/stat; then s=\${s##*) }; set -- \$s; start=\${20}; fi",
        "while read -r line; do :; done",
        "if [ -n \"\$start\" ] && read -r s </proc/\$me/stat; then",
        "s=\${s##*) }; set -- \$s; [ \"\${20}\" = \"\$start\" ] && kill -9 \$me",
        "fi",
        "kill -9 -\$me",
    ).joinToString("\n")

/**
 * What the Shizuku server runs through [shellPath], with the launch script as `$1`. It waits for the app's go line, so
 * nothing runs before the app holds all three pipes. The rest runs in a subshell, a process of its own that Shizuku
 * killing the wrapper when the app dies does not reach: it learns its own pid, starts [WATCHDOG] through a shell that
 * exits at once, so the watchdog is no child of the script and has none of its text in its command line, then becomes
 * the launch script, in the foreground, so the script keeps the signal handling it would have anywhere else (a
 * background job of a shell without job control ignores SIGINT and SIGQUIT), with stderr merged into stdout and stdin
 * from `/dev/null`. The wrapper exits with the script's exit code, and its own stderr carries nothing else, so the end
 * of it is the end of the wrapper.
 */
internal fun shizukuProcessWrapper(shellPath: String): String =
    listOf(
        "read -r go || exit 125",
        "exec 3<&0 </dev/null",
        "(",
        "me=\$(exec $shellPath -c 'echo \$PPID') && [ -n \"\$me\" ] || exit 124",
        "($shellPath -c '$WATCHDOG' watchdog \"\$me\" <&3 >/dev/null 2>&1 &)",
        "exec 3<&-",
        "exec $shellPath -c \"\$1\" sh 2>&1",
        ")",
        "exit \$?",
    ).joinToString("\n", postfix = "\n")

/**
 * Runs commands as Shizuku's user through the Shizuku server's own process API (deprecated upstream, which plans to
 * remove it in Shizuku API 14), for when Shizuku cannot start the shell helper. Each command runs in
 * [shizukuProcessWrapper]; stopping it closes the app's end of its stdin.
 */
internal class ShizukuProcessShells(
    private val api: ShizukuApi,
    private val openInput: (ParcelFileDescriptor) -> InputStream,
    private val openOutput: (ParcelFileDescriptor) -> OutputStream,
    private val shellPath: String = ShellScriptBuilder.ANDROID_SHELL_PATH,
) {
    private val wrapper = shizukuProcessWrapper(shellPath)

    private class Pipes(
        val stdout: InputStream,
        val stderr: InputStream,
        val stdin: OutputStream,
    )

    private class Launched(
        private val stdin: OutputStream,
        val exit: CompletableDeferred<ShellExit>,
    ) {
        private val stopped = AtomicBoolean(false)

        fun stop() {
            if (stopped.compareAndSet(false, true)) closeQuietly(stdin)
        }
    }

    private val launched = ConcurrentHashMap<Int, Launched>()

    /** Starts [script]; a blocking call. */
    fun spawn(
        processId: Int,
        script: String,
    ): SpawnedShell {
        val command = arrayOf(shellPath, "-c", wrapper, "sh", script)
        val remote = runCatching { api.newProcess(command) }.getOrElse { throw couldNotStart(it) }
        val pipes =
            runCatching { open(remote) }.getOrElse {
                runCatching { remote.destroy() }.onFailure { Log.w(TAG, "Shizuku could not stop a process", it) }
                throw couldNotStart(it)
            }
        val exit = CompletableDeferred<ShellExit>()
        val process = Launched(pipes.stdin, exit)
        launched[processId] = process
        thread(isDaemon = true, name = "shell-shizuku-exit-$processId") {
            exit.complete(awaitExit(remote, pipes.stderr))
        }
        return SpawnedShell(pipes.stdout, exit) { _ -> process.stop() }
    }

    fun release(processId: Int) {
        launched.remove(processId)?.stop()
    }

    fun releaseAll(exit: ShellExit) {
        launched.keys.toList().forEach { processId ->
            launched.remove(processId)?.let { process ->
                process.stop()
                process.exit.complete(exit)
            }
        }
    }

    private fun open(remote: IRemoteProcess): Pipes {
        val opened = mutableListOf<Closeable>()
        return runCatching {
            val stdout = openInput(requirePipe(remote.inputStream, "output")).also(opened::add)
            val stderr = openInput(requirePipe(remote.errorStream, "error")).also(opened::add)
            val stdin = openOutput(requirePipe(remote.outputStream, "input")).also(opened::add)
            stdin.write(GO_LINE)
            stdin.flush()
            Pipes(stdout, stderr, stdin)
        }.onFailure { opened.forEach(::closeQuietly) }.getOrThrow()
    }

    private fun awaitExit(
        remote: IRemoteProcess,
        stderr: InputStream,
    ): ShellExit {
        logWrapperErrors(stderr)
        return runCatching { ShellExit(remote.waitFor()) }.getOrElse { failure ->
            if (failure is DeadObjectException) {
                ShellExit(null, "Shizuku stopped", uiText(R.string.log_shell_exit_shizuku_stopped))
            } else {
                ShellExit(null, failure.message ?: failure.javaClass.simpleName)
            }
        }
    }

    private fun logWrapperErrors(stderr: InputStream) {
        val kept = StringBuilder()
        try {
            stderr.use { input ->
                val chunk = ByteArray(READ_CHUNK_BYTES)
                var count = input.read(chunk)
                while (count >= 0) {
                    if (kept.length < WRAPPER_ERRORS_LOGGED_CHARS) kept.append(String(chunk, 0, count, Charsets.UTF_8))
                    count = input.read(chunk)
                }
            }
        } catch (e: IOException) {
            Log.d(TAG, "The wrapper's error output closed", e)
        }
        if (kept.isNotEmpty()) Log.d(TAG, "Wrapper: ${kept.take(WRAPPER_ERRORS_LOGGED_CHARS).trim()}")
    }

    private fun requirePipe(
        pipe: ParcelFileDescriptor?,
        name: String,
    ): ParcelFileDescriptor {
        checkNotNull(pipe) { "Shizuku returned no $name pipe" }
        return pipe
    }

    private fun couldNotStart(cause: Throwable) =
        IllegalStateException("$COULD_NOT_START: ${cause.message ?: cause.javaClass.simpleName}", cause)
}

private fun closeQuietly(closeable: Closeable) {
    try {
        closeable.close()
    } catch (e: IOException) {
        Log.d(TAG, "Already closed", e)
    }
}
