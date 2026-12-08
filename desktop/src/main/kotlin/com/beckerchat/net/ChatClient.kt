package com.beckerchat.net

import com.beckerchat.model.NetworkPacket
import com.beckerchat.model.PacketType
import com.google.gson.Gson
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.net.Socket
import java.util.concurrent.Executors

class ChatClient(
    val myId: String,
    var myUsername: String,
    val myTcpPort: Int
) {
    private val executor = Executors.newCachedThreadPool()
    private val gson = Gson()

    fun sendTextMessage(
        targetHost: String,
        targetPort: Int,
        text: String,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val packet = NetworkPacket(
            type = PacketType.TEXT,
            senderId = myId,
            senderName = myUsername,
            senderTcpPort = myTcpPort,
            content = text
        )
        sendPacket(targetHost, targetPort, packet, onComplete)
    }

    fun sendTypingIndicator(
        targetHost: String,
        targetPort: Int,
        isTyping: Boolean
    ) {
        val packet = NetworkPacket(
            type = PacketType.TYPING,
            senderId = myId,
            senderName = myUsername,
            senderTcpPort = myTcpPort,
            isTyping = isTyping
        )
        sendPacket(targetHost, targetPort, packet) { _, _ -> }
    }

    fun sendFileOffer(
        targetHost: String,
        targetPort: Int,
        fileId: String,
        fileName: String,
        fileSize: Long,
        fileTransferPort: Int,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val packet = NetworkPacket(
            type = PacketType.FILE_OFFER,
            senderId = myId,
            senderName = myUsername,
            senderTcpPort = myTcpPort,
            fileId = fileId,
            fileName = fileName,
            fileSize = fileSize,
            fileTransferPort = fileTransferPort
        )
        sendPacket(targetHost, targetPort, packet, onComplete)
    }

    fun sendFileAccept(
        targetHost: String,
        targetPort: Int,
        fileId: String,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val packet = NetworkPacket(
            type = PacketType.FILE_ACCEPT,
            senderId = myId,
            senderName = myUsername,
            senderTcpPort = myTcpPort,
            fileId = fileId
        )
        sendPacket(targetHost, targetPort, packet, onComplete)
    }

    fun sendFileDecline(
        targetHost: String,
        targetPort: Int,
        fileId: String,
        onComplete: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val packet = NetworkPacket(
            type = PacketType.FILE_DECLINE,
            senderId = myId,
            senderName = myUsername,
            senderTcpPort = myTcpPort,
            fileId = fileId
        )
        sendPacket(targetHost, targetPort, packet, onComplete)
    }

    private fun sendPacket(
        targetHost: String,
        targetPort: Int,
        packet: NetworkPacket,
        onComplete: (Boolean, String?) -> Unit
    ) {
        executor.execute {
            try {
                Socket(targetHost, targetPort).use { socket ->
                    socket.soTimeout = 5000
                    val writer = PrintWriter(OutputStreamWriter(socket.getOutputStream(), Charsets.UTF_8), true)
                    val jsonStr = gson.toJson(packet)
                    writer.println(jsonStr)
                    onComplete(true, null)
                }
            } catch (e: Exception) {
                onComplete(false, e.message ?: "Connection failed")
            }
        }
    }

    fun shutdown() {
        executor.shutdownNow()
    }
}
