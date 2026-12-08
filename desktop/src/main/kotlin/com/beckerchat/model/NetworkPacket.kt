package com.beckerchat.model

import java.util.UUID

enum class PacketType {
    TEXT,
    FILE_OFFER,
    FILE_ACCEPT,
    FILE_DECLINE,
    PING,
    TYPING
}

data class NetworkPacket(
    val type: PacketType,
    val senderId: String,
    val senderName: String,
    val senderTcpPort: Int,
    val messageId: String = UUID.randomUUID().toString(),
    val content: String? = null,
    val fileId: String? = null,
    val fileName: String? = null,
    val fileSize: Long = 0L,
    val fileTransferPort: Int = 0,
    val isTyping: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)
