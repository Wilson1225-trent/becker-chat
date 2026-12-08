package com.example.beckerchat.net

import android.content.Context
import android.net.wifi.WifiManager
import com.example.beckerchat.model.Peer
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

class PeerDiscovery(
    private val context: Context,
    val myId: String,
    var myUsername: String,
    val myTcpPort: Int,
    private val onPeersUpdated: (List<Peer>) -> Unit
) {
    companion object {
        const val DISCOVERY_PORT = 9876
        private const val PACKET_HEADER = "BECKER_CHAT_V1"
        private const val PING_INTERVAL_MS = 2000L
        private const val PEER_TIMEOUT_MS = 6000L
    }

    private val peers = ConcurrentHashMap<String, Peer>()
    private var isRunning = false
    private var socket: DatagramSocket? = null
    private val scheduler: ScheduledExecutorService = Executors.newScheduledThreadPool(2)
    private var multicastLock: WifiManager.MulticastLock? = null

    val currentPeers: List<Peer>
        get() = peers.values.sortedBy { it.username }

    fun start() {
        if (isRunning) return
        isRunning = true

        try {
            val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wifi?.createMulticastLock("BeckerChatMulticastLock")?.apply {
                setReferenceCounted(true)
                acquire()
            }
        } catch (_: Exception) {}

        try {
            socket = DatagramSocket(null).apply {
                reuseAddress = true
                bind(InetSocketAddress(DISCOVERY_PORT))
                broadcast = true
            }
        } catch (e: Exception) {
            try {
                socket = DatagramSocket().apply { broadcast = true }
            } catch (_: Exception) {}
        }

        Thread({ listenForPings() }, "AndroidPeerDiscovery-Listener").apply { isDaemon = true; start() }

        scheduler.scheduleWithFixedDelay({
            sendPing()
            cleanupStalePeers()
        }, 0, PING_INTERVAL_MS, TimeUnit.MILLISECONDS)
    }

    fun stop() {
        isRunning = false
        scheduler.shutdownNow()
        socket?.close()
        try {
            if (multicastLock?.isHeld == true) {
                multicastLock?.release()
            }
        } catch (_: Exception) {}
        peers.clear()
        onPeersUpdated(emptyList())
    }

    private fun sendPing() {
        if (!isRunning) return
        val payload = "$PACKET_HEADER:$myId:$myUsername:$myTcpPort"
        val data = payload.toByteArray(Charsets.UTF_8)

        val broadcastAddresses = getBroadcastAddresses()
        for (addr in broadcastAddresses) {
            try {
                val packet = DatagramPacket(data, data.size, addr, DISCOVERY_PORT)
                socket?.send(packet)
            } catch (_: Exception) {}
        }
    }

    private fun listenForPings() {
        val buffer = ByteArray(2048)
        while (isRunning) {
            try {
                val packet = DatagramPacket(buffer, buffer.size)
                socket?.receive(packet) ?: break

                val message = String(packet.data, 0, packet.length, Charsets.UTF_8)
                val parts = message.split(":")

                if (parts.size >= 4 && parts[0] == PACKET_HEADER) {
                    val peerId = parts[1]
                    val peerUsername = parts[2]
                    val peerTcpPort = parts[3].toIntOrNull() ?: continue
                    val senderIp = packet.address.hostAddress ?: "127.0.0.1"

                    if (peerId == myId) continue

                    val isLocalhost = senderIp == "127.0.0.1" || senderIp == "0:0:0:0:0:0:0:1"
                    val peer = peers.getOrPut(peerId) {
                        Peer(
                            id = peerId,
                            username = peerUsername,
                            hostAddress = senderIp,
                            tcpPort = peerTcpPort,
                            isLocalhost = isLocalhost
                        )
                    }

                    peer.username = peerUsername
                    peer.lastSeen = System.currentTimeMillis()
                    notifyPeersChanged()
                }
            } catch (_: Exception) {
                if (!isRunning) break
            }
        }
    }

    private fun cleanupStalePeers() {
        val now = System.currentTimeMillis()
        var removed = false
        val iterator = peers.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (now - entry.value.lastSeen > PEER_TIMEOUT_MS) {
                iterator.remove()
                removed = true
            }
        }
        if (removed) {
            notifyPeersChanged()
        }
    }

    private fun notifyPeersChanged() {
        onPeersUpdated(currentPeers)
    }

    fun addManualPeer(host: String, port: Int, name: String = "Manual Peer") {
        val manualId = "manual-$host-$port"
        val peer = Peer(
            id = manualId,
            username = name,
            hostAddress = host,
            tcpPort = port,
            lastSeen = System.currentTimeMillis(),
            isLocalhost = host == "127.0.0.1"
        )
        peers[manualId] = peer
        notifyPeersChanged()
    }

    private fun getBroadcastAddresses(): List<InetAddress> {
        val addresses = mutableListOf<InetAddress>()
        try {
            addresses.add(InetAddress.getByName("255.255.255.255"))

            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                if (networkInterface.isLoopback || !networkInterface.isUp) continue

                for (interfaceAddress in networkInterface.interfaceAddresses) {
                    val broadcast = interfaceAddress.broadcast
                    if (broadcast != null) {
                        addresses.add(broadcast)
                    }
                }
            }
        } catch (_: Exception) {}
        return addresses.distinct()
    }
}
