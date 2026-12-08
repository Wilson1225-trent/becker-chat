package com.beckerchat.net

import com.beckerchat.model.NetworkPacket
import com.beckerchat.model.PacketType
import com.google.gson.Gson
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors

class ChatServer(
    val preferredPort: Int = 0,
    private val listener: Listener
) {
    interface Listener {
        fun onTextMessageReceived(senderId: String, senderName: String, senderPort: Int, senderIp: String, text: String, timestamp: Long)
        fun onFileOfferReceived(senderId: String, senderName: String, senderIp: String, fileId: String, fileName: String, fileSize: Long, filePort: Int)
        fun onFileAcceptReceived(fileId: String)
        fun onFileDeclineReceived(fileId: String)
        fun onTypingReceived(senderId: String, senderName: String, isTyping: Boolean)
    }

    private var serverSocket: ServerSocket? = null
    private var isRunning = false
    private val threadPool = Executors.newCachedThreadPool()
    private val gson = Gson()

    val localPort: Int
        get() = serverSocket?.localPort ?: 0

    fun start(): Int {
        if (isRunning) return localPort

        serverSocket = ServerSocket(preferredPort)
        isRunning = true

        Thread({
            while (isRunning) {
                try {
                    val clientSocket = serverSocket?.accept() ?: break
                    threadPool.execute { handleClient(clientSocket) }
                } catch (e: Exception) {
                    if (!isRunning) break
                }
            }
        }, "ChatServer-Acceptor").apply { isDaemon = true; start() }

        return localPort
    }

    fun stop() {
        isRunning = false
        serverSocket?.close()
        threadPool.shutdownNow()
    }

    private fun handleClient(socket: Socket) {
        socket.use { s ->
            try {
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val jsonStr = reader.readLine() ?: return
                val packet = gson.fromJson(jsonStr, NetworkPacket::class.java) ?: return
                val senderIp = s.inetAddress.hostAddress ?: "127.0.0.1"

                when (packet.type) {
                    PacketType.TEXT -> {
                        packet.content?.let { text ->
                            listener.onTextMessageReceived(
                                senderId = packet.senderId,
                                senderName = packet.senderName,
                                senderPort = packet.senderTcpPort,
                                senderIp = senderIp,
                                text = text,
                                timestamp = packet.timestamp
                            )
                        }
                    }
                    PacketType.FILE_OFFER -> {
                        if (packet.fileId != null && packet.fileName != null) {
                            listener.onFileOfferReceived(
                                senderId = packet.senderId,
                                senderName = packet.senderName,
                                senderIp = senderIp,
                                fileId = packet.fileId,
                                fileName = packet.fileName,
                                fileSize = packet.fileSize,
                                filePort = packet.fileTransferPort
                            )
                        }
                    }
                    PacketType.FILE_ACCEPT -> {
                        packet.fileId?.let { listener.onFileAcceptReceived(it) }
                    }
                    PacketType.FILE_DECLINE -> {
                        packet.fileId?.let { listener.onFileDeclineReceived(it) }
                    }
                    PacketType.TYPING -> {
                        listener.onTypingReceived(packet.senderId, packet.senderName, packet.isTyping)
                    }
                    PacketType.PING -> {}
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}
