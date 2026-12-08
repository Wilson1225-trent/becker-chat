package com.example.beckerchat

import android.R
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.beckerchat.model.ChatMessage
import com.example.beckerchat.model.FileTransferInfo
import com.example.beckerchat.model.MessageType
import com.example.beckerchat.model.Peer
import com.example.beckerchat.model.TransferStatus
import com.example.beckerchat.net.ChatClient
import com.example.beckerchat.net.ChatServer
import com.example.beckerchat.net.FileTransferEngine
import com.example.beckerchat.net.PeerDiscovery
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class MainActivity : AppCompatActivity(), ChatServer.Listener, FileTransferEngine.TransferListener {

    private lateinit var myId: String
    private lateinit var myUsername: String
    private var serverPort: Int = 0

    private lateinit var chatClient: ChatClient
    private lateinit var chatServer: ChatServer
    private lateinit var fileEngine: FileTransferEngine
    private lateinit var peerDiscovery: PeerDiscovery

    // UI Views
    private lateinit var peersRecyclerView: RecyclerView
    private lateinit var messagesRecyclerView: RecyclerView
    private lateinit var messageInput: EditText
    private lateinit var sendButton: Button
    private lateinit var attachButton: Button
    private lateinit var statusText: TextView

    private val peerList = mutableListOf<Peer>()
    private lateinit var peerAdapter: PeerAdapter
    private val chatHistories = ConcurrentHashMap<String, MutableList<ChatMessage>>()
    private val activeMessages = mutableListOf<ChatMessage>()
    private lateinit var messageAdapter: MessageAdapter

    private var selectedPeer: Peer? = null

    companion object {
        private const val PICK_FILE_REQUEST = 101
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(createUiLayout())

        myId = UUID.randomUUID().toString()
        val androidDevice = Build.MODEL ?: "Android"
        myUsername = "Mobile-$androidDevice"

        chatServer = ChatServer(0, this)
        serverPort = chatServer.start()

        chatClient = ChatClient(myId, myUsername, serverPort)
        fileEngine = FileTransferEngine(this, chatClient)
        fileEngine.setListener(this)

        peerDiscovery = PeerDiscovery(
            context = this,
            myId = myId,
            myUsername = myUsername,
            myTcpPort = serverPort,
            onPeersUpdated = { peers ->
                runOnUiThread {
                    peerList.clear()
                    peerList.addAll(peers)
                    peerAdapter.notifyDataSetChanged()
                }
            }
        )
        peerDiscovery.start()
    }

    private fun createUiLayout(): View {
        val root = LinearLayoutManager(this).let { _ ->
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.parseColor("#1C1E24"))
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
        }

        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#181A20"))
            setPadding(32, 24, 32, 24)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            elevation = 8f

            val title = TextView(this@MainActivity).apply {
                text = "💬 Becker Chat Mobile"
                setTextColor(Color.parseColor("#64C8FF"))
                textSize = 18f
                setTypeface(null, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            addView(title)

            statusText = TextView(this@MainActivity).apply {
                text = "Port: $serverPort"
                setTextColor(Color.parseColor("#A0A5B5"))
                textSize = 12f
            }
            addView(statusText)
        }
        root.addView(header)

        // Peer List (Horizontal)
        peersRecyclerView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity, LinearLayoutManager.HORIZONTAL, false)
            setPadding(16, 16, 16, 16)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                200
            )
        }
        root.addView(peersRecyclerView)
        peerAdapter = PeerAdapter(peerList) { peer ->
            selectedPeer = peer
            statusText.text = "Chat: ${peer.username}"
            renderChat(peer.id)
        }
        peersRecyclerView.adapter = peerAdapter

        // Messages List
        messagesRecyclerView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity).apply { stackFromEnd = true }
            setPadding(16, 16, 16, 16)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        root.addView(messagesRecyclerView)
        messageAdapter = MessageAdapter(activeMessages) { info ->
            openDownloadedFile(info)
        }
        messagesRecyclerView.adapter = messageAdapter

        // Bottom Input Bar
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#181A20"))
            setPadding(24, 16, 24, 16)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )

            attachButton = Button(this@MainActivity).apply {
                text = "📎"
                textSize = 18f
                setOnClickListener { openFilePicker() }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            addView(attachButton)

            messageInput = EditText(this@MainActivity).apply {
                hint = "Type message..."
                setHintTextColor(Color.parseColor("#707585"))
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = 16
                    marginEnd = 16
                }
            }
            addView(messageInput)

            sendButton = Button(this@MainActivity).apply {
                text = "Send"
                setBackgroundColor(Color.parseColor("#286EE6"))
                setTextColor(Color.WHITE)
                setOnClickListener { sendText() }
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            addView(sendButton)
        }
        root.addView(bottomBar)

        return root
    }

    private fun openFilePicker() {
        if (selectedPeer == null) {
            Toast.makeText(this, "Select a peer first!", Toast.LENGTH_SHORT).show()
            return
        }
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        startActivityForResult(Intent.createChooser(intent, "Select File to Send"), PICK_FILE_REQUEST)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_FILE_REQUEST && resultCode == RESULT_OK) {
            data?.data?.let { uri ->
                sendFileFromUri(uri)
            }
        }
    }

    private fun sendFileFromUri(uri: Uri) {
        val peer = selectedPeer ?: return
        val cursor = contentResolver.query(uri, null, null, null, null)
        var fileName = "shared_file"
        var fileSize = 0L
        cursor?.use {
            val nameIndex = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            val sizeIndex = it.getColumnIndex(OpenableColumns.SIZE)
            if (it.moveToFirst()) {
                if (nameIndex != -1) fileName = it.getString(nameIndex)
                if (sizeIndex != -1) fileSize = it.getLong(sizeIndex)
            }
        }

        val inputStream = contentResolver.openInputStream(uri) ?: return
        val info = fileEngine.offerFileToSend(
            inputStream = inputStream,
            fileName = fileName,
            fileSize = fileSize,
            targetHost = peer.hostAddress,
            targetTcpPort = peer.tcpPort,
            targetId = peer.id
        )

        val msg = ChatMessage(
            senderId = myId,
            senderName = myUsername,
            receiverId = peer.id,
            text = "Sent file: $fileName",
            isMine = true,
            type = MessageType.FILE,
            fileTransferInfo = info
        )

        getOrCreateHistory(peer.id).add(msg)
        renderChat(peer.id)
    }

    private fun sendText() {
        val peer = selectedPeer ?: return
        val text = messageInput.text.toString().trim()
        if (text.isEmpty()) return
        messageInput.setText("")

        val msg = ChatMessage(
            senderId = myId,
            senderName = myUsername,
            receiverId = peer.id,
            text = text,
            isMine = true
        )

        getOrCreateHistory(peer.id).add(msg)
        renderChat(peer.id)

        chatClient.sendTextMessage(peer.hostAddress, peer.tcpPort, text)
    }

    private fun renderChat(peerId: String) {
        activeMessages.clear()
        activeMessages.addAll(chatHistories[peerId] ?: emptyList())
        messageAdapter.notifyDataSetChanged()
        if (activeMessages.isNotEmpty()) {
            messagesRecyclerView.scrollToPosition(activeMessages.size - 1)
        }
    }

    private fun getOrCreateHistory(peerId: String): MutableList<ChatMessage> {
        return chatHistories.getOrPut(peerId) { mutableListOf() }
    }

    override fun onTextMessageReceived(senderId: String, senderName: String, senderPort: Int, senderIp: String, text: String, timestamp: Long) {
        runOnUiThread {
            val msg = ChatMessage(senderId = senderId, senderName = senderName, receiverId = myId, text = text, timestamp = timestamp, isMine = false)
            getOrCreateHistory(senderId).add(msg)
            if (selectedPeer?.id == senderId) {
                renderChat(senderId)
            } else {
                Toast.makeText(this, "New message from $senderName", Toast.LENGTH_SHORT).show()
            }
        }
    }

    override fun onFileOfferReceived(senderId: String, senderName: String, senderIp: String, fileId: String, fileName: String, fileSize: Long, filePort: Int) {
        runOnUiThread {
            val info = FileTransferInfo(
                transferId = fileId,
                senderId = senderId,
                senderName = senderName,
                receiverId = myId,
                fileName = fileName,
                fileSize = fileSize,
                isIncoming = true,
                status = TransferStatus.IN_PROGRESS,
                transferPort = filePort
            )

            val msg = ChatMessage(
                senderId = senderId,
                senderName = senderName,
                receiverId = myId,
                text = "📥 Auto-Downloading: $fileName",
                isMine = false,
                type = MessageType.FILE,
                fileTransferInfo = info
            )

            getOrCreateHistory(senderId).add(msg)
            if (selectedPeer?.id == senderId) {
                renderChat(senderId)
            }

            // AUTO-DOWNLOAD DIRECTLY TO ANDROID DOWNLOADS!
            fileEngine.acceptIncomingOffer(info, senderIp)
        }
    }

    override fun onFileAcceptReceived(fileId: String) {}
    override fun onFileDeclineReceived(fileId: String) {}

    override fun onTransferUpdated(info: FileTransferInfo) {
        messageAdapter.notifyDataSetChanged()
    }

    private fun openDownloadedFile(info: FileTransferInfo) {
        val path = info.savePath ?: return
        val file = File(path)
        if (!file.exists()) return

        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, contentResolver.getType(uri) ?: "*/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(this, "Could not open file: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        peerDiscovery.stop()
        chatServer.stop()
        chatClient.shutdown()
        fileEngine.shutdown()
    }

    // Adapters for RecyclerView
    private class PeerAdapter(private val peers: List<Peer>, private val onClick: (Peer) -> Unit) : RecyclerView.Adapter<PeerAdapter.Holder>() {
        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val name: TextView = view.findViewById(R.id.text1)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val tv = TextView(parent.context).apply {
                setPadding(24, 16, 24, 16)
                setTextColor(Color.WHITE)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            }
            return Holder(tv)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val p = peers[position]
            holder.name.text = "🟢 ${p.username}"
            holder.itemView.setOnClickListener { onClick(p) }
        }

        override fun getItemCount() = peers.size
    }

    private class MessageAdapter(private val messages: List<ChatMessage>, private val onOpen: (FileTransferInfo) -> Unit) : RecyclerView.Adapter<MessageAdapter.Holder>() {
        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val text: TextView = view.findViewById(R.id.text1)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val tv = TextView(parent.context).apply {
                setPadding(16, 12, 16, 12)
                setTextColor(Color.WHITE)
                textSize = 14f
            }
            return Holder(tv)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val msg = messages[position]
            holder.text.text = "${msg.senderName}: ${msg.text}"
            if (msg.type == MessageType.FILE && msg.fileTransferInfo?.status == TransferStatus.COMPLETED) {
                holder.itemView.setOnClickListener {
                    msg.fileTransferInfo?.let { info -> onOpen(info) }
                }
            }
        }

        override fun getItemCount() = messages.size
    }
}
