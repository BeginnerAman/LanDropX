package com.landropx.app.core.network

sealed interface LocalNetworkState {
    data object Off : LocalNetworkState

    data class WifiOnNoNetwork(
        val reason: String? = null,
    ) : LocalNetworkState

    data class Ready(
        val ipv4: String,
        val interfaceName: String,
        val frequencyMhz: Int? = null,
        val linkSpeedMbps: Int? = null,
    ) : LocalNetworkState
}

enum class WifiRadioState {
    OFF,
    ENABLING,
    ON,
    UNKNOWN,
}

data class WifiLinkMetrics(
    val frequencyMhz: Int? = null,
    val linkSpeedMbps: Int? = null,
)

data class InterfaceAddressSnapshot(
    val hostAddress: String,
    val addressBytes: ByteArray,
    val isLoopbackAddress: Boolean = false,
    val isLinkLocalAddress: Boolean = false,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is InterfaceAddressSnapshot) return false
        return hostAddress == other.hostAddress &&
            addressBytes.contentEquals(other.addressBytes) &&
            isLoopbackAddress == other.isLoopbackAddress &&
            isLinkLocalAddress == other.isLinkLocalAddress
    }

    override fun hashCode(): Int {
        var result = hostAddress.hashCode()
        result = 31 * result + addressBytes.contentHashCode()
        result = 31 * result + isLoopbackAddress.hashCode()
        result = 31 * result + isLinkLocalAddress.hashCode()
        return result
    }
}

data class NetworkInterfaceSnapshot(
    val name: String,
    val isUp: Boolean,
    val isLoopback: Boolean,
    val addresses: List<InterfaceAddressSnapshot>,
)

data class SelectedLocalInterface(
    val ipv4: String,
    val interfaceName: String,
    val priority: Int,
)
