package com.example.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.CallMode
import com.example.data.model.SipAccountConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.sipDataStore: DataStore<Preferences> by preferencesDataStore(name = "sajib_sip_prefs")

class SipPreferencesRepository(private val context: Context) {

    private object Keys {
        val SIP_SERVER = stringPreferencesKey("sip_server")
        val SIP_PORT = intPreferencesKey("sip_port")
        val USERNAME = stringPreferencesKey("sip_username")
        val PASSWORD = stringPreferencesKey("sip_password")
        val TRANSPORT = stringPreferencesKey("sip_transport")
        val DISPLAY_NAME = stringPreferencesKey("sip_display_name")
        val AUTO_RECORD = booleanPreferencesKey("auto_record_calls")
        val PREFERRED_MODE = stringPreferencesKey("preferred_call_mode")
        val PREFERRED_SIM_ID = stringPreferencesKey("preferred_sim_handle_id")
    }

    val sipConfigFlow: Flow<SipAccountConfig> = context.sipDataStore.data.map { prefs ->
        val modeStr = prefs[Keys.PREFERRED_MODE] ?: CallMode.SIP.name
        val mode = runCatching { CallMode.valueOf(modeStr) }.getOrDefault(CallMode.SIP)
        SipAccountConfig(
            sipServer = prefs[Keys.SIP_SERVER] ?: "",
            sipPort = prefs[Keys.SIP_PORT] ?: 5060,
            username = prefs[Keys.USERNAME] ?: "",
            password = prefs[Keys.PASSWORD] ?: "",
            transport = prefs[Keys.TRANSPORT] ?: "UDP",
            displayName = prefs[Keys.DISPLAY_NAME] ?: "",
            autoRecordCalls = prefs[Keys.AUTO_RECORD] ?: false,
            preferredCallMode = mode,
            preferredSimHandleId = prefs[Keys.PREFERRED_SIM_ID]?.takeIf { it.isNotBlank() }
        )
    }

    suspend fun saveSipAccount(
        serverInput: String,
        username: String,
        password: String,
        transport: String = "UDP",
        displayName: String = ""
    ) {
        val (host, port) = parseServerAndPort(serverInput)
        context.sipDataStore.edit { prefs ->
            prefs[Keys.SIP_SERVER] = host
            prefs[Keys.SIP_PORT] = port
            prefs[Keys.USERNAME] = username.trim()
            prefs[Keys.PASSWORD] = password
            prefs[Keys.TRANSPORT] = transport
            prefs[Keys.DISPLAY_NAME] = displayName.trim()
        }
    }

    suspend fun clearSipAccount() {
        context.sipDataStore.edit { prefs ->
            prefs.remove(Keys.SIP_SERVER)
            prefs.remove(Keys.SIP_PORT)
            prefs.remove(Keys.USERNAME)
            prefs.remove(Keys.PASSWORD)
        }
    }

    suspend fun setAutoRecord(enabled: Boolean) {
        context.sipDataStore.edit { prefs ->
            prefs[Keys.AUTO_RECORD] = enabled
        }
    }

    suspend fun setPreferredCallMode(mode: CallMode) {
        context.sipDataStore.edit { prefs ->
            prefs[Keys.PREFERRED_MODE] = mode.name
        }
    }

    suspend fun setPreferredSimHandleId(handleId: String?) {
        context.sipDataStore.edit { prefs ->
            if (handleId.isNullOrBlank()) {
                prefs.remove(Keys.PREFERRED_SIM_ID)
            } else {
                prefs[Keys.PREFERRED_SIM_ID] = handleId
            }
        }
    }

    companion object {
        fun parseServerAndPort(raw: String): Pair<String, Int> {
            val cleaned = raw.trim()
                .removePrefix("sip:")
                .removePrefix("sips:")
                .substringBefore("/")
                .trim()
            if (cleaned.contains(":")) {
                val host = cleaned.substringBefore(":").trim()
                val port = cleaned.substringAfter(":").trim().toIntOrNull() ?: 5060
                return host to port
            }
            return cleaned to 5060
        }
    }
}
