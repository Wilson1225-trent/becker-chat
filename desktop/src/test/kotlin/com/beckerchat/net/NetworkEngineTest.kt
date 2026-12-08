package com.beckerchat.net

import com.beckerchat.model.FileTransferInfo
import com.beckerchat.model.NetworkPacket
import com.beckerchat.model.PacketType
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class NetworkEngineTest {

    @Test
    fun testPacketSerialization() {
        val gson = Gson()
        val original = NetworkPacket(
            type = PacketType.TEXT,
            senderId = "test-id-1",
            senderName = "Alice",
            senderTcpPort = 9877,
            content = "Hello LAN!"
        )

        val json = gson.toJson(original)
        val deserialized = gson.fromJson(json, NetworkPacket::class.java)

        assertNotNull(deserialized)
        assertEquals(original.type, deserialized.type)
        assertEquals(original.senderId, deserialized.senderId)
        assertEquals(original.content, deserialized.content)
    }

    @Test
    fun testFileTransferFormatting() {
        val info = FileTransferInfo(
            transferId = "transfer-123",
            senderId = "user-1",
            senderName = "Bob",
            receiverId = "user-2",
            fileName = "big_file.iso",
            fileSize = 1073741824L, // 1 GB
            bytesTransferred = 536870912L // 512 MB
        )

        assertEquals(50, info.progressPercent)
        assertEquals("1.0 GB", info.formattedSize)
    }
}
