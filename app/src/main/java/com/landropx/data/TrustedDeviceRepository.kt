package com.landropx.data

import android.content.Context
import com.landropx.engine.trust.TrustedDeviceCodec
import com.landropx.engine.trust.TrustedDeviceRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists this device's local identity ID and trusted paired devices locally.
 * Enables frictionless auto-reconnect on returning Wi-Fi / Hotspot networks without re-scanning.
 */
class TrustedDeviceRepository(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val localDeviceId: String = loadOrCreateLocalDeviceId()

    private val _trustedDevices = MutableStateFlow(loadTrustedDevices())
    val trustedDevices: StateFlow<List<TrustedDeviceRecord>> = _trustedDevices.asStateFlow()

    @Synchronized
    fun saveOrUpdateTrusted(record: TrustedDeviceRecord) {
        val current = _trustedDevices.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.deviceId == record.deviceId }
        if (existingIdx >= 0) {
            val prev = current[existingIdx]
            current[existingIdx] = record.copy(
                authToken = record.authToken.ifBlank { prev.authToken }
            )
        } else {
            current.add(0, record)
        }
        val capped = current.sortedByDescending { it.lastSeenMs }.take(32)
        _trustedDevices.value = capped
        prefs.edit().putString(KEY_TRUSTED_JSON, TrustedDeviceCodec.encodeList(capped)).apply()
    }

    @Synchronized
    fun removeTrusted(deviceId: String) {
        val updated = _trustedDevices.value.filterNot { it.deviceId == deviceId }
        _trustedDevices.value = updated
        prefs.edit().putString(KEY_TRUSTED_JSON, TrustedDeviceCodec.encodeList(updated)).apply()
    }

    fun findById(deviceId: String): TrustedDeviceRecord? {
        return _trustedDevices.value.firstOrNull { it.deviceId == deviceId }
    }

    fun computeProofForPeer(peerDeviceId: String): String {
        val record = findById(peerDeviceId) ?: return ""
        return TrustedDeviceCodec.computeAuthProof(record.authToken, peerDeviceId)
    }

    fun verifyIncomingPeer(peerDeviceId: String, proof: String): Boolean {
        val record = findById(peerDeviceId) ?: return false
        return TrustedDeviceCodec.verifyAuthProof(record, localDeviceId, proof)
    }

    private fun loadOrCreateLocalDeviceId(): String {
        val existing = prefs.getString(KEY_LOCAL_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = TrustedDeviceCodec.generateRandomToken(8)
        prefs.edit().putString(KEY_LOCAL_DEVICE_ID, created).apply()
        return created
    }

    private fun loadTrustedDevices(): List<TrustedDeviceRecord> {
        val raw = prefs.getString(KEY_TRUSTED_JSON, "").orEmpty()
        return TrustedDeviceCodec.decodeList(raw)
    }

    companion object {
        private const val PREFS_NAME = "landropx_trust"
        private const val KEY_LOCAL_DEVICE_ID = "local_device_id"
        private const val KEY_TRUSTED_JSON = "trusted_devices_json"
    }
}
