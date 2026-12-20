package com.plx.lx04cast

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.util.Log

/** Client of the exported Mi Sound Box command service on X08A 2.14.132.
 * Only register our own package and only while this app is the active receiver.
 * Keep the regular MediaSession available on firmware without this optional API. */
internal class MicoCommands(private val context: Context, private val player: PlaybackCoordinator) : ServiceConnection {
    private val main = Handler(Looper.getMainLooper())
    private var bound = false
    private var service: IBinder? = null
    private var launcherUid = -1
    private var lastSkip = 0L
    private val callback = object : Binder() {
        init { attachInterface(null, CALLBACK) }
        override fun onTransact(code: Int, input: Parcel, output: Parcel?, flags: Int): Boolean {
            if (code != IBinder.FIRST_CALL_TRANSACTION) return super.onTransact(code,input,output,flags)
            input.enforceInterface(CALLBACK)
            if (Binder.getCallingUid() != launcherUid) return false
            val command = input.readString().orEmpty()
            input.readString() // Optional SDK argument, not used for media transport.
            main.post {
                if (!bound || !AppSettings.voiceEnabled || StateHub.state.source.isEmpty()) return@post
                when (command) {
                    "next", "previous" -> {
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - lastSkip < 500) return@post
                        lastSkip = now
                        val ok = if (command == "next") player.skipNext() else player.skipPrevious()
                        Log.i(TAG, "Mico $command submitted=$ok")
                    }
                    "pause" -> player.pause()
                    "resume", "play" -> player.play()
                    "stopPlay" -> player.stopPlayback()
                }
            }
            output?.writeNoException()
            return true
        }
    }

    fun start() {
        if (bound) return
        try {
            launcherUid = context.packageManager.getApplicationInfo(LAUNCHER,0).uid
            val intent = Intent("android.intent.action.MI_SOUND_BOX_COMMAND_SERVICE").setPackage(LAUNCHER)
            bound = context.bindService(intent, this, Context.BIND_AUTO_CREATE)
            if (!bound) Log.w(TAG,"Command service unavailable")
        } catch (e: Exception) { Log.w(TAG, "No command binding: ${e.javaClass.simpleName}") }
    }

    override fun onServiceConnected(name: ComponentName, remote: IBinder) {
        if (!bound || name.packageName != LAUNCHER) return
        if (runCatching { remote.interfaceDescriptor }.getOrNull() != SERVICE) return
        if (register(remote, true)) service = remote
    }
    override fun onServiceDisconnected(name: ComponentName) { service = null }
    override fun onBindingDied(name: ComponentName) { stop() }

    private fun register(remote: IBinder, add: Boolean): Boolean {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(SERVICE)
            data.writeString(context.packageName)
            data.writeStrongBinder(callback)
            // IMiCommandInterface.registerCallback / unregisterCallback.
            val transaction = IBinder.FIRST_CALL_TRANSACTION + if (add) 0 else 1
            if (!remote.transact(transaction,data,reply,0)) return false
            reply.readException()
            Log.i(TAG, "Mico callback active=$add")
            return true
        } catch (e: Exception) {
            Log.w(TAG, "Command service unavailable: ${e.javaClass.simpleName}")
            return false
        } finally {
            reply.recycle()
            data.recycle()
        }
    }

    fun stop() {
        if (!bound) return
        bound = false
        service?.let { register(it,false) }
        service = null
        runCatching { context.unbindService(this) }
    }

    companion object {
        private const val LAUNCHER = "com.xiaomi.micolauncher"
        private const val TAG = "Pro8Voice"
        private const val SERVICE = "com.xiaomi.mi_soundbox_command_sdk.IMiCommandInterface"
        private const val CALLBACK = "com.xiaomi.mi_soundbox_command_sdk.IMiCommandCallback"
    }
}
