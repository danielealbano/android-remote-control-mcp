package com.danielealbano.androidremotecontrolmcp.services.shell

import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import javax.inject.Inject

interface ShizukuApi {
    /** The binder of the running Shizuku server, a new object each time the server starts, or null. */
    fun binder(): IBinder?

    fun pingBinder(): Boolean

    fun version(): Int

    fun uid(): Int

    fun isPermissionGranted(): Boolean

    fun requestPermission(requestCode: Int)

    fun addPermissionResultListener(listener: Shizuku.OnRequestPermissionResultListener)

    fun removePermissionResultListener(listener: Shizuku.OnRequestPermissionResultListener)

    suspend fun bindUserService(
        args: Shizuku.UserServiceArgs,
        connection: ServiceConnection,
    )

    fun unbindUserService(
        args: Shizuku.UserServiceArgs,
        connection: ServiceConnection,
    )

    /**
     * Starts [command] as a child of the Shizuku server, as its user, through the server's own process API (which
     * Shizuku's client library keeps private); a blocking binder call.
     */
    fun newProcess(command: Array<String>): IRemoteProcess
}

class ShizukuApiImpl
    @Inject
    constructor() : ShizukuApi {
        override fun binder(): IBinder? = Shizuku.getBinder()

        override fun pingBinder(): Boolean = Shizuku.pingBinder()

        override fun version(): Int = Shizuku.getVersion()

        override fun uid(): Int = Shizuku.getUid()

        override fun isPermissionGranted(): Boolean = Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED

        override fun requestPermission(requestCode: Int) = Shizuku.requestPermission(requestCode)

        override fun addPermissionResultListener(listener: Shizuku.OnRequestPermissionResultListener) =
            Shizuku.addRequestPermissionResultListener(listener)

        override fun removePermissionResultListener(listener: Shizuku.OnRequestPermissionResultListener) {
            Shizuku.removeRequestPermissionResultListener(listener)
        }

        override suspend fun bindUserService(
            args: Shizuku.UserServiceArgs,
            connection: ServiceConnection,
        ) {
            withContext(Dispatchers.Main) { Shizuku.bindUserService(args, connection) }
        }

        override fun unbindUserService(
            args: Shizuku.UserServiceArgs,
            connection: ServiceConnection,
        ) = Shizuku.unbindUserService(args, connection, true)

        override fun newProcess(command: Array<String>): IRemoteProcess {
            val binder = Shizuku.getBinder() ?: throw IllegalStateException("Shizuku is not running")
            return IShizukuService.Stub.asInterface(binder).newProcess(command, null, null)
                ?: throw IllegalStateException("Shizuku returned no process")
        }
    }
