package com.beckerchat.model

data class Peer(
    val id: String,
    var username: String,
    val hostAddress: String,
    val tcpPort: Int,
    var lastSeen: Long = System.currentTimeMillis(),
    val isLocalhost: Boolean = false
) {
    val displayName: String
        get() = "$username ($hostAddress:$tcpPort)"

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is Peer) return false
        return id == other.id
    }

    override fun hashCode(): Int {
        return id.hashCode()
    }
}
