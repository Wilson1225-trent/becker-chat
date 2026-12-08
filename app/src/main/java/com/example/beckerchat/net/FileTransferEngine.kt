package com.example.beckerchat.net

import android.content.Context
import android.os.Environment
import android.os.Handler
import com.example.beckerchat.model.FileTransferInfo
import com.example.beckerchat.model.TransferStatus
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class FileTransferEngine(
    private val context: Context,
    private val chatClient: ChatClient
) {
    companion object {
        private const val BUFFER_SIZE = 1024 * 1024
    }

    private val executor = Executors.newCachedThreadPool()
    private val activeTransfers = ConcurrentHashMap<String, FileTransferInfo>()
    private val activeServers = ConcurrentHashMap<String, ServerSocket>()

    val downloadDirectory: File
        get() {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "BeckerChat Downloads")
            if (!dir.exists()) dir.mkdirs()
            return dir
        }

    interface TransferListener {
        fun onTransferUpdated(info: FileTransferInfo)
    }

    private var listener: TransferListener? = null

    fun setListener(transferListener: TransferListener) {
        this.listener = transferListener
    }

    fun getTransfer(transferId: String): FileTransferInfo? = activeTransfers[transferId]

    fun offerFileToSend(
        inputStream: InputStream,
        fileName: String,
        fileSize: Long,
        targetHost: String,
        targetTcpPort: Int,
        targetId: String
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
            fileName = fileName,
            fileSize = fileSize,
            isIncoming = false,
            status = TransferStatus.IN_PROGRESS,
            transferPort = transferPort
        )
        activeTransfers[transferId] = info
        notifyUpdated(info)

        executor.execute {
            try {
                serverSocket.soTimeout = 60000
                val clientSocket = serverSocket.accept()
                sendStreamData(inputStream, clientSocket, info)
            } catch (e: Exception) {
                if (info.status != TransferStatus.COMPLETED) {
                    info.status = TransferStatus.FAILED
                    notifyUpdated(info)
                }
            } finally {
                serverSocket.close()
                activeServers.remove(transferId)
            }
        }

        chatClient.sendFileOffer(
            targetHost = targetHost,
            targetPort = targetTcpPort,
            fileId = transferId,
            fileName = fileName,
            fileSize = fileSize,
            fileTransferPort = transferPort
        )

        return info
    }

    fun acceptIncomingOffer(info: FileTransferInfo, senderHost: String) {
        val transferId = info.transferId
        val destFile = File(downloadDirectory, info.fileName)
        info.status = TransferStatus.IN_PROGRESS
        info.savePath = destFile.absolutePath
        activeTransfers[transferId] = info
        notifyUpdated(info)

        chatClient.sendFileAccept(senderHost, info.transferPort, transferId)

        executor.execute {
            receiveBinaryData(senderHost, info.transferPort, destFile, info)
        }
    }

    private fun sendStreamData(inputStream: InputStream, socket: Socket, info: FileTransferInfo) {
        socket.use { s ->
            s.sendBufferSize = BUFFER_SIZE
            val out = BufferedOutputStream(s.getOutputStream(), BUFFER_SIZE)
            val bufferedIn = BufferedInputStream(inputStream, BUFFER_SIZE)

            val buffer = ByteArray(BUFFER_SIZE)
            var bytesRead: Int
            var totalTransferred = 0L
            val startTime = System.currentTimeMillis()
            var lastNoticeTime = startTime

            bufferedIn.use { input ->
                out.use { output ->
                    while (input.read(buffer).also { bytesRead = it } != -1) {
                        output.write(buffer, 0, bytesRead)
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
        }
    }

    private fun receiveBinaryData(host: String, port: Int, destFile: File, info: FileTransferInfo) {
        try {
            Socket(host, port).use { socket ->
                socket.receiveBufferSize = BUFFER_SIZE
                socket.soTimeout = 30000
                val inStream = BufferedInputStream(socket.getInputStream(), BUFFER_SIZE)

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
            }
        } catch (e: Exception) {
            e.printStackTrace()
            info.status = TransferStatus.FAILED
            notifyUpdated(info)
        }
    }

    private fun notifyUpdated(info: FileTransferInfo) {
        Handler(context.mainLooper).post {
            listener?.onTransferUpdated(info)
        }
    }

    fun shutdown() {
        executor.shutdownNow()
        activeServers.values.forEach { try { it.close() } catch (_: Exception) {} }
        activeServers.clear()
    }
}
