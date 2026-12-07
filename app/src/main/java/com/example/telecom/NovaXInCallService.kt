package com.example.telecom

import android.content.Intent
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import com.example.MainActivity

class NovaXInCallService : InCallService() {

    override fun onCreate() {
        super.onCreate()
        TelecomCallBridge.onServiceAttached(this)
    }

    override fun onDestroy() {
        TelecomCallBridge.onServiceDetached(this)
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        TelecomCallBridge.onCallAdded(this, call)
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            action = ACTION_SHOW_ACTIVE_CALL
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
            )
        }
        runCatching { startActivity(launchIntent) }
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        TelecomCallBridge.onCallRemoved(call)
    }

    override fun onCallAudioStateChanged(audioState: CallAudioState?) {
        super.onCallAudioStateChanged(audioState)
        TelecomCallBridge.onAudioStateChanged(audioState)
    }

    companion object {
        const val ACTION_SHOW_ACTIVE_CALL = "com.example.ACTION_SHOW_ACTIVE_CALL"
    }
}
