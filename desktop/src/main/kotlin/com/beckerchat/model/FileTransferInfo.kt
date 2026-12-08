package com.beckerchat.model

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
            return String.format("%.1f %sB", bytes.toDouble() / (1L shl (z * 10)), " KMGTPE"[z])
        }
    }
}
