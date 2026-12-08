package com.example.beckerchat.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

enum class PacketType {
    TEXT,
    FILE_OFFER,
    FILE_ACCEPT,
    FILE_DECLINE,
    PING
}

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
    val timestamp: Long = System.currentTimeMillis()
)

enum class MessageType {
    TEXT,
    FILE
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val senderId: String,
    val senderName: String,
    val receiverId: String,
    val text: String,
    val timestamp: Long = System.currentTimeMillis(),
    val isMine: Boolean,
    val type: MessageType = MessageType.TEXT,
    var fileTransferInfo: FileTransferInfo? = null
) {
    val formattedTime: String
        get() = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestamp))
}

enum class TransferStatus {
    OFFERED,
    ACCEPTED,
    IN_PROGRESS,
    COMPLETED,
    DECLINED,
    CANCELLED,
    FAILED
}

data class FileTransferInfo(
    val transferId: String,
    val senderId: String,
    val senderName: String,
    val receiverId: String,
    val fileName: String,
    val fileSize: Long,
    var bytesTransferred: Long = 0L,
    var speedBps: Long = 0L,
    var isIncoming: Boolean = false,
    var status: TransferStatus = TransferStatus.OFFERED,
    var savePath: String? = null,
    val transferPort: Int = 0
) {
    val progressPercent: Int
        get() = if (fileSize > 0) ((bytesTransferred * 100) / fileSize).toInt().coerceIn(0, 100) else 0

    val formattedSize: String
        get() = formatBytes(fileSize)

    val formattedSpeed: String
        get() = "${formatBytes(speedBps)}/s"

    companion object {
        fun formatBytes(bytes: Long): String {
            if (bytes < 1024) return "$bytes B"
            val z = (63 - java.lang.Long.numberOfLeadingZeros(bytes)) / 10
            return String.format(Locale.US, "%.1f %sB", bytes.toDouble() / (1L shl (z * 10)), " KMGTPE"[z])
        }
    }
}
