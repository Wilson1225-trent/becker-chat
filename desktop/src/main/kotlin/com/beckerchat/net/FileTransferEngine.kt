package com.beckerchat.net

import com.beckerchat.model.FileTransferInfo
import com.beckerchat.model.TransferStatus
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import javax.swing.SwingUtilities

class FileTransferEngine(
    private val chatClient: ChatClient
) {
    companion object {
        private const val BUFFER_SIZE = 1024 * 1024 // 1 MB buffer for maximum speed
        val DEFAULT_DOWNLOAD_DIR: File
            get() {
                val userHome = System.getProperty("user.home")
                val dir = File(userHome, "Downloads/BeckerChat Downloads")
                if (!dir.exists()) dir.mkdirs()
                return dir
            }
    }

    private val executor = Executors.newCachedThreadPool()
    private val activeTransfers = ConcurrentHashMap<String, FileTransferInfo>()
    private val activeServers = ConcurrentHashMap<String, ServerSocket>()

    var downloadDirectory: File = DEFAULT_DOWNLOAD_DIR

    interface TransferListener {
        fun onTransferUpdated(info: FileTransferInfo)
    }

    private var listener: TransferListener? = null

    fun setListener(transferListener: TransferListener) {
        this.listener = transferListener
    }

    fun getTransfer(transferId: String): FileTransferInfo? = activeTransfers[transferId]

    fun offerFileToSend(
        file: File,
        targetHost: String,
        targetTcpPort: Int,
        targetId: String,
        targetName: String
    ): FileTransferInfo {
        val transferId = UUID.randomUUID().toString()
        val serverSocket = ServerSocket(0)
        val transferPort = serverSocket.localPort
        activeServers[transferId] = serverSocket

        val info = FileTransferInfo(
            transferId = transferId,
            senderId = chatClient.myId,
            senderName = chatClient.myUsername,
            receiverId = targetId,
            fileName = file.name,
            fileSize = file.length(),
            isIncoming = false,
            status = TransferStatus.OFFERED,
            savePath = file.absolutePath,
            transferPort = transferPort
        )
        activeTransfers[transferId] = info
        notifyUpdated(info)

        // Wait for incoming connection from receiver on transferPort (infinite wait until receiver clicks Download)
        executor.execute {
            try {
                serverSocket.soTimeout = 0 // Infinite wait until receiver clicks Download
                val clientSocket = serverSocket.accept()
                info.status = TransferStatus.IN_PROGRESS
                notifyUpdated(info)

                sendBinaryData(file, clientSocket, info)
            } catch (e: Exception) {
                if (info.status != TransferStatus.COMPLETED) {
                    info.status = TransferStatus.FAILED
                    notifyUpdated(info)
                }
            } finally {
                try { serverSocket.close() } catch (_: Exception) {}
                activeServers.remove(transferId)
            }
        }

        // Send file offer to target via TCP control message
        chatClient.sendFileOffer(
            targetHost = targetHost,
            targetPort = targetTcpPort,
            fileId = transferId,
            fileName = file.name,
            fileSize = file.length(),
            fileTransferPort = transferPort
        )

        return info
    }

    fun acceptIncomingOffer(
        info: FileTransferInfo,
        senderHost: String,
        destinationFile: File = File(downloadDirectory, info.fileName)
    ) {
        val transferId = info.transferId
        info.status = TransferStatus.IN_PROGRESS
        info.savePath = destinationFile.absolutePath
        activeTransfers[transferId] = info
        notifyUpdated(info)

        // Send accept packet to sender
        chatClient.sendFileAccept(senderHost, info.transferPort, transferId)

        // Start receiving thread with connection retry logic
        executor.execute {
            receiveBinaryDataWithRetry(senderHost, info.transferPort, destinationFile, info)
        }
    }

    fun declineIncomingOffer(info: FileTransferInfo, senderHost: String) {
        info.status = TransferStatus.DECLINED
        notifyUpdated(info)
        chatClient.sendFileDecline(senderHost, info.transferPort, info.transferId)
    }

    private fun sendBinaryData(file: File, socket: Socket, info: FileTransferInfo) {
        socket.use { s ->
            s.sendBufferSize = BUFFER_SIZE
            val out = BufferedOutputStream(s.getOutputStream(), BUFFER_SIZE)
            val fileIn = BufferedInputStream(FileInputStream(file), BUFFER_SIZE)

            val buffer = ByteArray(BUFFER_SIZE)
            var bytesRead: Int
            var totalTransferred = 0L
            val startTime = System.currentTimeMillis()
            var lastNoticeTime = startTime

            fileIn.use { input ->
                while (input.read(buffer).also { bytesRead = it } != -1) {
                    out.write(buffer, 0, bytesRead)
                    totalTransferred += bytesRead
                    info.bytesTransferred = totalTransferred

                    val now = System.currentTimeMillis()
                    if (now - lastNoticeTime >= 200) {
                        val elapsedSec = (now - startTime) / 1000.0
                        if (elapsedSec > 0) {
                            info.speedBps = (totalTransferred / elapsedSec).toLong()
                        }
                        lastNoticeTime = now
                        notifyUpdated(info)
                    }
                }
                out.flush()
            }

            info.bytesTransferred = file.length()
            info.status = TransferStatus.COMPLETED
            val totalTimeSec = (System.currentTimeMillis() - startTime) / 1000.0
            if (totalTimeSec > 0) {
                info.speedBps = (file.length() / totalTimeSec).toLong()
            }
            notifyUpdated(info)
        }
    }

    private fun receiveBinaryDataWithRetry(host: String, port: Int, destFile: File, info: FileTransferInfo) {
        var socket: Socket? = null
        var attempts = 0
        val maxAttempts = 6

        while (socket == null && attempts < maxAttempts) {
            try {
                socket = Socket(host, port)
            } catch (_: Exception) {
                attempts++
                if (attempts >= maxAttempts) {
                    info.status = TransferStatus.FAILED
                    notifyUpdated(info)
                    return
                }
                try { Thread.sleep(500) } catch (_: Exception) {}
            }
        }

        socket?.use { s ->
            try {
                s.receiveBufferSize = BUFFER_SIZE
                s.soTimeout = 60000
                val inStream = BufferedInputStream(s.getInputStream(), BUFFER_SIZE)

                val parent = destFile.parentFile
                if (parent != null && !parent.exists()) parent.mkdirs()

                val fileOut = BufferedOutputStream(FileOutputStream(destFile), BUFFER_SIZE)
                val buffer = ByteArray(BUFFER_SIZE)
                var bytesRead: Int
                var totalReceived = 0L
                val startTime = System.currentTimeMillis()
                var lastNoticeTime = startTime

                fileOut.use { output ->
                    inStream.use { input ->
                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            totalReceived += bytesRead
                            info.bytesTransferred = totalReceived

                            val now = System.currentTimeMillis()
                            if (now - lastNoticeTime >= 200) {
                                val elapsedSec = (now - startTime) / 1000.0
                                if (elapsedSec > 0) {
                                    info.speedBps = (totalReceived / elapsedSec).toLong()
                                }
                                lastNoticeTime = now
                                notifyUpdated(info)
                            }
                        }
                        output.flush()
                    }
                }

                info.bytesTransferred = info.fileSize
                info.status = TransferStatus.COMPLETED
                val totalTimeSec = (System.currentTimeMillis() - startTime) / 1000.0
                if (totalTimeSec > 0) {
                    info.speedBps = (info.fileSize / totalTimeSec).toLong()
                }
                notifyUpdated(info)
            } catch (e: Exception) {
                e.printStackTrace()
                info.status = TransferStatus.FAILED
                notifyUpdated(info)
            }
        }
    }

    private fun notifyUpdated(info: FileTransferInfo) {
        SwingUtilities.invokeLater {
            listener?.onTransferUpdated(info)
        }
    }

    fun shutdown() {
        executor.shutdownNow()
        activeServers.values.forEach { try { it.close() } catch (_: Exception) {} }
        activeServers.clear()
    }
}
