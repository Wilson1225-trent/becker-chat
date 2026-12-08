package com.beckerchat.ui

import com.beckerchat.model.ChatMessage
import com.beckerchat.model.FileTransferInfo
import com.beckerchat.model.MessageType
import com.beckerchat.model.Peer
import com.beckerchat.model.TransferStatus
import com.beckerchat.net.ChatClient
import com.beckerchat.net.ChatServer
import com.beckerchat.net.FileTransferEngine
import com.beckerchat.net.PeerDiscovery
import java.awt.BorderLayout
import java.awt.Color
import java.awt.Component
import java.awt.Desktop
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GridBagConstraints
import java.awt.GridBagLayout
import java.awt.Insets
import java.awt.RenderingHints
import java.awt.datatransfer.DataFlavor
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.io.File
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.DefaultListModel
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JProgressBar
import javax.swing.JScrollPane
import javax.swing.JTextField
import javax.swing.ListCellRenderer
import javax.swing.ListSelectionModel
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.TransferHandler

class MainFrame(
    private val myId: String,
    private var myUsername: String,
    private val serverPort: Int,
    initialFile: File? = null
) : JFrame("Becker Chat - Ultra LAN & Localhost Desktop"), ChatServer.Listener, FileTransferEngine.TransferListener {

    private val chatClient = ChatClient(myId, myUsername, serverPort)
    private val chatServer = ChatServer(serverPort, this)
    private val fileEngine = FileTransferEngine(chatClient)
    private lateinit var peerDiscovery: PeerDiscovery

    // UI Components
    private val peerListModel = DefaultListModel<Peer>()
    private val peerList = JList(peerListModel)
    private val messagesPanel = JPanel()
    private val messagesScrollPane = JScrollPane(messagesPanel)
    private val messageInputField = JTextField()
    private val sendButton = JButton("Send")
    private val attachFileButton = JButton("📎 Attach File")
    private val currentChatLabel = JLabel("Select a peer to start messaging")
    private val usernameField = JTextField(myUsername, 10)
    private val localIpLabel = JLabel()
    private val dropOverlayPanel = DropOverlayPanel()

    // Animation & Pulsing timer
    private var pulseAlpha = 1.0f
    private var pulseIncrement = -0.05f
    private val animationTimer: Timer

    // Typing indicator state
    private var lastTypingSentTime = 0L
    private val typingStopTimer = Timer(1500) {
        selectedPeer?.let { peer ->
            chatClient.sendTypingIndicator(peer.hostAddress, peer.tcpPort, false)
        }
    }.apply { isRepeats = false }

    // Pending file state (e.g. from right-clicking a file in Windows or Drag & Drop)
    private var pendingFileToSend: File? = initialFile
    private var pendingBannerPanel: JPanel? = null

    // State
    private var selectedPeer: Peer? = null
    private val chatHistories = ConcurrentHashMap<String, MutableList<ChatMessage>>()
    private val transferCardMap = ConcurrentHashMap<String, JPanel>()

    init {
        val actualPort = chatServer.start()
        fileEngine.setListener(this)

        peerDiscovery = PeerDiscovery(
            myId = myId,
            myUsername = myUsername,
            myTcpPort = actualPort,
            onPeersUpdated = { peers -> SwingUtilities.invokeLater { updatePeerList(peers) } }
        )
        peerDiscovery.start()

        // Setup smooth animation timer for online dot pulse & UI updates
        animationTimer = Timer(60) {
            pulseAlpha += pulseIncrement
            if (pulseAlpha <= 0.3f) {
                pulseAlpha = 0.3f
                pulseIncrement = 0.05f
            } else if (pulseAlpha >= 1.0f) {
                pulseAlpha = 1.0f
                pulseIncrement = -0.05f
            }
            peerList.repaint()
        }
        animationTimer.start()

        setupUI(actualPort)
        setupDragAndDrop()
    }

    private fun setupUI(actualPort: Int) {
        defaultCloseOperation = EXIT_ON_CLOSE
        size = Dimension(1040, 720)
        minimumSize = Dimension(840, 560)
        setLocationRelativeTo(null)

        // Glassmorphic / Layered Root
        val rootPanel = object : JPanel(BorderLayout()) {
            override fun paintComponent(g: Graphics) {
                val g2 = g as Graphics2D
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g2.color = Color(30, 32, 38)
                g2.fillRect(0, 0, width, height)
            }
        }
        contentPane = rootPanel

        // Top Glass Header Bar
        val headerPanel = JPanel(BorderLayout()).apply {
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Color(55, 60, 70)),
                BorderFactory.createEmptyBorder(12, 18, 12, 18)
            )
            background = Color(24, 26, 32)

            val titleBox = JPanel(FlowLayout(FlowLayout.LEFT, 12, 0)).apply {
                isOpaque = false
                val logoLabel = JLabel("💬 Becker Chat").apply {
                    font = font.deriveFont(Font.BOLD, 19f)
                    foreground = Color(100, 200, 255)
                }
                val localIp = getLocalIpAddress()
                localIpLabel.text = "IP: $localIp  |  Port: $actualPort"
                localIpLabel.foreground = Color(160, 170, 185)
                localIpLabel.font = localIpLabel.font.deriveFont(12f)

                add(logoLabel)
                add(localIpLabel)
            }

            val actionBox = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 0)).apply {
                isOpaque = false

                add(JLabel("Your Name:").apply { foreground = Color(180, 190, 200) })
                usernameField.apply {
                    font = font.deriveFont(Font.BOLD, 12f)
                    addActionListener { updateUsername(usernameField.text.trim()) }
                }
                add(usernameField)

                val updateNameBtn = JButton("Set Name").apply {
                    addActionListener { updateUsername(usernameField.text.trim()) }
                }
                add(updateNameBtn)

                val addPeerBtn = JButton("+ Add IP").apply {
                    addActionListener { showAddManualPeerDialog() }
                }
                add(addPeerBtn)

                val rightClickBtn = JButton("⚙ Right-Click Menu").apply {
                    toolTipText = "Add 'Send with Becker Chat' to Windows right-click menu"
                    addActionListener { installRightClickMenu() }
                }
                add(rightClickBtn)

                val openFolderBtn = JButton("📁 Downloads").apply {
                    addActionListener {
                        try {
                            Desktop.getDesktop().open(fileEngine.downloadDirectory)
                        } catch (e: Exception) {
                            JOptionPane.showMessageDialog(this@MainFrame, "Could not open download folder: ${e.message}")
                        }
                    }
                }
                add(openFolderBtn)
            }

            add(titleBox, BorderLayout.WEST)
            add(actionBox, BorderLayout.EAST)
        }
        rootPanel.add(headerPanel, BorderLayout.NORTH)

        // Left Sidebar: Active Peer List
        val sidebarPanel = JPanel(BorderLayout()).apply {
            preferredSize = Dimension(280, 0)
            border = BorderFactory.createMatteBorder(0, 0, 0, 1, Color(55, 60, 70))
            background = Color(20, 22, 27)

            val sidebarHeader = JPanel(BorderLayout()).apply {
                border = BorderFactory.createEmptyBorder(12, 14, 12, 14)
                isOpaque = false
                val lbl = JLabel("ACTIVE PEERS").apply {
                    font = font.deriveFont(Font.BOLD, 12f)
                    foreground = Color(140, 150, 165)
                }
                add(lbl, BorderLayout.WEST)
            }
            add(sidebarHeader, BorderLayout.NORTH)

            peerList.apply {
                selectionMode = ListSelectionModel.SINGLE_SELECTION
                cellRenderer = PeerCellRenderer()
                background = Color(20, 22, 27)
                foreground = Color.WHITE
                addListSelectionListener { e ->
                    if (!e.valueIsAdjusting) {
                        val selected = peerList.selectedValue
                        if (selected != null) {
                            selectPeer(selected)
                        }
                    }
                }
            }

            val scrollPane = JScrollPane(peerList).apply {
                border = BorderFactory.createEmptyBorder()
                viewport.background = Color(20, 22, 27)
            }
            add(scrollPane, BorderLayout.CENTER)
        }
        rootPanel.add(sidebarPanel, BorderLayout.WEST)

        // Center: Main Chat Container with Drag & Drop Overlay
        val centerLayeredContainer = JPanel(BorderLayout()).apply {
            background = Color(28, 30, 36)
        }

        val chatContainer = JPanel(BorderLayout()).apply {
            background = Color(28, 30, 36)

            val chatHeader = JPanel(BorderLayout()).apply {
                border = BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, Color(55, 60, 70)),
                    BorderFactory.createEmptyBorder(12, 18, 12, 18)
                )
                background = Color(28, 30, 36)
                currentChatLabel.font = currentChatLabel.font.deriveFont(Font.BOLD, 15f)
                currentChatLabel.foreground = Color.WHITE
                add(currentChatLabel, BorderLayout.WEST)
            }

            // Pending File Banner (if opened via Right Click / Command Line / Drag & Drop)
            val pendingFile = pendingFileToSend
            if (pendingFile != null) {
                val banner = JPanel(FlowLayout(FlowLayout.LEFT, 12, 8)).apply {
                    background = Color(25, 80, 150)
                    border = BorderFactory.createMatteBorder(0, 0, 1, 0, Color(55, 60, 70))

                    val label = JLabel("📌 Pending File: ${pendingFile.name} (${FileTransferInfo.formatBytes(pendingFile.length())}) — Select a peer to send!").apply {
                        foreground = Color.WHITE
                        font = font.deriveFont(Font.BOLD, 12f)
                    }

                    val sendAttachedBtn = JButton("🚀 Send File Now").apply {
                        font = font.deriveFont(Font.BOLD, 12f)
                        addActionListener { sendPendingFile() }
                    }

                    val cancelBtn = JButton("✕").apply {
                        addActionListener {
                            pendingFileToSend = null
                            isVisible = false
                        }
                    }

                    add(label)
                    add(sendAttachedBtn)
                    add(cancelBtn)
                }
                pendingBannerPanel = banner

                val topBox = JPanel().apply {
                    layout = BoxLayout(this, BoxLayout.Y_AXIS)
                    add(chatHeader)
                    add(banner)
                }
                add(topBox, BorderLayout.NORTH)
            } else {
                add(chatHeader, BorderLayout.NORTH)
            }

            messagesPanel.apply {
                layout = BoxLayout(messagesPanel, BoxLayout.Y_AXIS)
                background = Color(28, 30, 36)
                border = BorderFactory.createEmptyBorder(12, 18, 12, 18)
            }

            messagesScrollPane.apply {
                border = BorderFactory.createEmptyBorder()
                viewport.background = Color(28, 30, 36)
                verticalScrollBar.unitIncrement = 18
            }
            add(messagesScrollPane, BorderLayout.CENTER)

            // Bottom Input Bar
            val inputPanel = JPanel(BorderLayout(12, 0)).apply {
                border = BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(1, 0, 0, 0, Color(55, 60, 70)),
                    BorderFactory.createEmptyBorder(12, 18, 14, 18)
                )
                background = Color(24, 26, 32)

                messageInputField.font = messageInputField.font.deriveFont(14f)
                messageInputField.border = BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(Color(65, 70, 85), 1, true),
                    BorderFactory.createEmptyBorder(8, 12, 8, 12)
                )
                messageInputField.addActionListener { handleSendText() }
                messageInputField.addKeyListener(object : KeyAdapter() {
                    override fun keyPressed(e: KeyEvent?) {
                        val peer = selectedPeer ?: return
                        val now = System.currentTimeMillis()
                        if (now - lastTypingSentTime > 1000) {
                            lastTypingSentTime = now
                            chatClient.sendTypingIndicator(peer.hostAddress, peer.tcpPort, true)
                        }
                        typingStopTimer.restart()
                    }
                })

                attachFileButton.apply {
                    font = font.deriveFont(Font.BOLD, 12f)
                    addActionListener { handleAttachFile() }
                }

                sendButton.apply {
                    font = font.deriveFont(Font.BOLD, 13f)
                    background = Color(40, 110, 220)
                    foreground = Color.WHITE
                    addActionListener { handleSendText() }
                }

                val buttonsBox = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 0)).apply {
                    isOpaque = false
                    add(attachFileButton)
                    add(sendButton)
                }

                add(messageInputField, BorderLayout.CENTER)
                add(buttonsBox, BorderLayout.EAST)
            }
            add(inputPanel, BorderLayout.SOUTH)
        }

        centerLayeredContainer.add(chatContainer, BorderLayout.CENTER)
        rootPanel.add(centerLayeredContainer, BorderLayout.CENTER)
    }

    private fun setupDragAndDrop() {
        val transferHandler = object : TransferHandler() {
            override fun canImport(support: TransferSupport): Boolean {
                val can = support.isDataFlavorSupported(DataFlavor.javaFileListFlavor)
                if (can) {
                    dropOverlayPanel.isVisible = true
                    dropOverlayPanel.targetPeerName = selectedPeer?.username
                }
                return can
            }

            override fun importData(support: TransferSupport): Boolean {
                dropOverlayPanel.isVisible = false
                if (!canImport(support)) return false
                try {
                    val files = support.transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<*>
                    if (!files.isNullOrEmpty()) {
                        val file = files.firstOrNull() as? File ?: return false
                        handleDroppedFile(file)
                        return true
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
                return false
            }
        }

        this.transferHandler = transferHandler
        messagesScrollPane.transferHandler = transferHandler
    }

    private fun handleDroppedFile(file: File) {
        if (!file.exists()) return
        val peer = selectedPeer
        if (peer != null) {
            val info = fileEngine.offerFileToSend(
                file = file,
                targetHost = peer.hostAddress,
                targetTcpPort = peer.tcpPort,
                targetId = peer.id,
                targetName = peer.username
            )

            val msg = ChatMessage(
                senderId = myId,
                senderName = myUsername,
                receiverId = peer.id,
                text = "Dropped file to send: ${file.name}",
                isMine = true,
                type = MessageType.FILE,
                fileTransferInfo = info
            )

            getOrCreateHistory(peer.id).add(msg)
            addMessageCardToUI(msg)
            scrollToBottom()
        } else {
            pendingFileToSend = file
            JOptionPane.showMessageDialog(
                this,
                "File '${file.name}' ready to send! Please select a peer from the left sidebar and click 'Send File Now'.",
                "File Attached",
                JOptionPane.INFORMATION_MESSAGE
            )
        }
    }

    private fun updateUsername(newName: String) {
        if (newName.isBlank()) return
        myUsername = newName
        chatClient.myUsername = newName
        peerDiscovery.myUsername = newName
        JOptionPane.showMessageDialog(this, "Display name updated to '$newName'.")
    }

    private fun showAddManualPeerDialog() {
        val ipStr = JOptionPane.showInputDialog(this, "Enter LAN IP or Localhost IP:", "127.0.0.1") ?: return
        val portStr = JOptionPane.showInputDialog(this, "Enter Peer TCP Port:", "9877") ?: return
        val port = portStr.toIntOrNull() ?: 9877

        peerDiscovery.addManualPeer(ipStr.trim(), port, "Manual Peer")
    }

    private fun installRightClickMenu() {
        try {
            val jarPath = try {
                File(MainFrame::class.java.protectionDomain.codeSource.location.toURI()).absolutePath
            } catch (_: Exception) {
                ""
            }

            val os = System.getProperty("os.name").lowercase()
            if (os.contains("win")) {
                val appData = System.getenv("APPDATA") ?: (System.getProperty("user.home") + "\\AppData\\Roaming")
                val sendToDir = File(appData, "Microsoft\\Windows\\SendTo")
                if (sendToDir.exists()) {
                    val batFile = File(sendToDir, "Send with Becker Chat.bat")
                    val cmdContent = "@echo off\nif \"%~1\"==\"\" exit\nstart \"\" javaw -jar \"$jarPath\" \"%~1\""
                    batFile.writeText(cmdContent)
                }

                val regKey = "HKCU\\Software\\Classes\\*\\shell\\BeckerChat"
                val regCmdKey = "$regKey\\command"
                val regCmd = "reg add \"$regKey\" /ve /d \"Send with Becker Chat\" /f && reg add \"$regCmdKey\" /ve /d \"javaw -jar \\\"$jarPath\\\" \\\"%1\\\"\" /f"

                val p = ProcessBuilder("cmd.exe", "/c", regCmd).start()
                p.waitFor()

                JOptionPane.showMessageDialog(
                    this,
                    "✓ Right-click menu registered successfully!\n\nYou can now right-click ANY file in Windows File Explorer and select 'Send with Becker Chat'!",
                    "Right-Click Menu Installed",
                    JOptionPane.INFORMATION_MESSAGE
                )
            } else {
                JOptionPane.showMessageDialog(this, "Right-click menu installation is configured for Windows.", "OS Info", JOptionPane.INFORMATION_MESSAGE)
            }
        } catch (e: Exception) {
            JOptionPane.showMessageDialog(this, "Failed to register right-click menu: ${e.message}")
        }
    }

    private fun updatePeerList(peers: List<Peer>) {
        val currentSelectedId = selectedPeer?.id
        peerListModel.clear()
        for (p in peers) {
            peerListModel.addElement(p)
        }
        if (currentSelectedId != null) {
            for (i in 0 until peerListModel.size()) {
                if (peerListModel.getElementAt(i).id == currentSelectedId) {
                    peerList.selectedIndex = i
                    selectedPeer = peerListModel.getElementAt(i)
                    break
                }
            }
        }
    }

    private fun selectPeer(peer: Peer) {
        selectedPeer = peer
        currentChatLabel.text = "Chatting with: ${peer.username} (${peer.hostAddress}:${peer.tcpPort})"
        renderChatHistory(peer.id)
    }

    private fun renderChatHistory(peerId: String) {
        messagesPanel.removeAll()
        val history = chatHistories[peerId] ?: mutableListOf()
        for (msg in history) {
            addMessageCardToUI(msg)
        }
        messagesPanel.revalidate()
        messagesPanel.repaint()
        scrollToBottom()
    }

    private fun sendPendingFile() {
        val file = pendingFileToSend ?: return
        val peer = selectedPeer
        if (peer == null) {
            JOptionPane.showMessageDialog(this, "Please select an online peer from the left sidebar first!")
            return
        }

        val info = fileEngine.offerFileToSend(
            file = file,
            targetHost = peer.hostAddress,
            targetTcpPort = peer.tcpPort,
            targetId = peer.id,
            targetName = peer.username
        )

        val msg = ChatMessage(
            senderId = myId,
            senderName = myUsername,
            receiverId = peer.id,
            text = "Sent file offer: ${file.name}",
            isMine = true,
            type = MessageType.FILE,
            fileTransferInfo = info
        )

        getOrCreateHistory(peer.id).add(msg)
        addMessageCardToUI(msg)
        scrollToBottom()

        pendingFileToSend = null
        pendingBannerPanel?.isVisible = false
    }

    private fun handleSendText() {
        val peer = selectedPeer
        if (peer == null) {
            JOptionPane.showMessageDialog(this, "Please select an online peer from the left sidebar first!")
            return
        }

        val text = messageInputField.text.trim()
        if (text.isEmpty()) return

        messageInputField.text = ""

        val msg = ChatMessage(
            senderId = myId,
            senderName = myUsername,
            receiverId = peer.id,
            text = text,
            isMine = true
        )

        getOrCreateHistory(peer.id).add(msg)
        addMessageCardToUI(msg)
        scrollToBottom()

        chatClient.sendTextMessage(peer.hostAddress, peer.tcpPort, text) { success, err ->
            if (!success) {
                SwingUtilities.invokeLater {
                    JOptionPane.showMessageDialog(this, "Failed to send message to ${peer.username}: $err")
                }
            }
        }
    }

    private fun handleAttachFile() {
        val peer = selectedPeer
        if (peer == null) {
            JOptionPane.showMessageDialog(this, "Please select an online peer from the left sidebar first!")
            return
        }

        val fileChooser = JFileChooser()
        fileChooser.dialogTitle = "Select File to Send to ${peer.username}"
        val result = fileChooser.showOpenDialog(this)
        if (result != JFileChooser.APPROVE_OPTION) return

        val selectedFile = fileChooser.selectedFile ?: return
        val info = fileEngine.offerFileToSend(
            file = selectedFile,
            targetHost = peer.hostAddress,
            targetTcpPort = peer.tcpPort,
            targetId = peer.id,
            targetName = peer.username
        )

        val msg = ChatMessage(
            senderId = myId,
            senderName = myUsername,
            receiverId = peer.id,
            text = "Sent file offer: ${selectedFile.name}",
            isMine = true,
            type = MessageType.FILE,
            fileTransferInfo = info
        )

        getOrCreateHistory(peer.id).add(msg)
        addMessageCardToUI(msg)
        scrollToBottom()
    }

    // ChatServer Callbacks
    override fun onTextMessageReceived(
        senderId: String,
        senderName: String,
        senderPort: Int,
        senderIp: String,
        text: String,
        timestamp: Long
    ) {
        SwingUtilities.invokeLater {
            val peerKey = senderId
            val msg = ChatMessage(
                senderId = senderId,
                senderName = senderName,
                receiverId = myId,
                text = text,
                timestamp = timestamp,
                isMine = false
            )

            getOrCreateHistory(peerKey).add(msg)
            if (selectedPeer?.id == senderId) {
                addMessageCardToUI(msg)
                scrollToBottom()
            }
        }
    }

    override fun onFileOfferReceived(
        senderId: String,
        senderName: String,
        senderIp: String,
        fileId: String,
        fileName: String,
        fileSize: Long,
        filePort: Int
    ) {
        SwingUtilities.invokeLater {
            val info = FileTransferInfo(
                transferId = fileId,
                senderId = senderId,
                senderName = senderName,
                receiverId = myId,
                fileName = fileName,
                fileSize = fileSize,
                isIncoming = true,
                status = TransferStatus.OFFERED,
                transferPort = filePort
            )

            val msg = ChatMessage(
                senderId = senderId,
                senderName = senderName,
                receiverId = myId,
                text = "📥 File Offer: $fileName (${FileTransferInfo.formatBytes(fileSize)})",
                isMine = false,
                type = MessageType.FILE,
                fileTransferInfo = info
            )

            getOrCreateHistory(senderId).add(msg)
            if (selectedPeer?.id == senderId) {
                addMessageCardToUI(msg)
                scrollToBottom()
            }
        }
    }

    override fun onFileAcceptReceived(fileId: String) {
        SwingUtilities.invokeLater {
            fileEngine.getTransfer(fileId)?.let { info ->
                info.status = TransferStatus.IN_PROGRESS
                onTransferUpdated(info)
            }
        }
    }

    override fun onFileDeclineReceived(fileId: String) {
        SwingUtilities.invokeLater {
            fileEngine.getTransfer(fileId)?.let { info ->
                info.status = TransferStatus.DECLINED
                onTransferUpdated(info)
            }
        }
    }

    override fun onTypingReceived(senderId: String, senderName: String, isTyping: Boolean) {
        SwingUtilities.invokeLater {
            if (selectedPeer?.id == senderId) {
                if (isTyping) {
                    currentChatLabel.text = "Chatting with: $senderName ✍️ is typing..."
                } else {
                    currentChatLabel.text = "Chatting with: ${selectedPeer?.username} (${selectedPeer?.hostAddress}:${selectedPeer?.tcpPort})"
                }
            }
        }
    }

    // FileTransferEngine Callback
    override fun onTransferUpdated(info: FileTransferInfo) {
        val card = transferCardMap[info.transferId] ?: return
        val progressComponent = card.getClientProperty("progressBar") as? JProgressBar
        val statusLabel = card.getClientProperty("statusLabel") as? JLabel
        val actionBox = card.getClientProperty("actionBox") as? JPanel

        progressComponent?.value = info.progressPercent

        val statusText = when (info.status) {
            TransferStatus.OFFERED -> "Auto-Connecting..."
            TransferStatus.ACCEPTED -> "Accepted! Connecting..."
            TransferStatus.IN_PROGRESS -> "🚀 ${info.progressPercent}% (${FileTransferInfo.formatBytes(info.bytesTransferred)} / ${info.formattedSize}) @ ${info.formattedSpeed}"
            TransferStatus.COMPLETED -> "✓ Downloaded directly to Downloads (${info.formattedSize})"
            TransferStatus.DECLINED -> "Transfer declined."
            TransferStatus.CANCELLED -> "Cancelled."
            TransferStatus.FAILED -> "Failed."
        }
        statusLabel?.text = statusText

        if (info.status == TransferStatus.COMPLETED && actionBox != null) {
            actionBox.removeAll()
            val openFileBtn = JButton("📥 Open File").apply {
                font = font.deriveFont(Font.BOLD, 12f)
                background = Color(40, 140, 80)
                foreground = Color.WHITE
                addActionListener {
                    try {
                        val path = info.savePath ?: return@addActionListener
                        Desktop.getDesktop().open(File(path))
                    } catch (e: Exception) {
                        JOptionPane.showMessageDialog(this@MainFrame, "Could not open file: ${e.message}")
                    }
                }
            }
            val openFolderBtn = JButton("📁 Show in Downloads").apply {
                font = font.deriveFont(Font.BOLD, 11f)
                addActionListener {
                    try {
                        val path = info.savePath ?: return@addActionListener
                        val parentDir = File(path).parentFile ?: fileEngine.downloadDirectory
                        Desktop.getDesktop().open(parentDir)
                    } catch (e: Exception) {
                        JOptionPane.showMessageDialog(this@MainFrame, "Could not open downloads folder: ${e.message}")
                    }
                }
            }
            actionBox.add(openFileBtn)
            actionBox.add(openFolderBtn)
            actionBox.revalidate()
            actionBox.repaint()
        }
    }

    private fun addMessageCardToUI(msg: ChatMessage) {
        val outerPanel = JPanel(BorderLayout()).apply {
            isOpaque = false
            border = BorderFactory.createEmptyBorder(6, 0, 6, 0)
        }

        val cardBg = if (msg.isMine) Color(35, 85, 155) else Color(45, 48, 56)
        val align = if (msg.isMine) FlowLayout.RIGHT else FlowLayout.LEFT

        val wrapper = JPanel(FlowLayout(align)).apply {
            isOpaque = false
        }

        val bubble = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            background = cardBg
            border = BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(cardBg.brighter(), 1, true),
                BorderFactory.createEmptyBorder(10, 14, 10, 14)
            )
            maximumSize = Dimension(580, 450)
        }

        val senderLabel = JLabel("${msg.senderName} • ${msg.formattedTime}").apply {
            font = font.deriveFont(10f)
            foreground = Color(190, 200, 215)
        }
        bubble.add(senderLabel)
        bubble.add(Box.createVerticalStrut(4))

        if (msg.type == MessageType.TEXT) {
            val contentLabel = JLabel("<html><body style='width: 340px;'>${escapeHtml(msg.text)}</body></html>").apply {
                font = font.deriveFont(13f)
                foreground = Color.WHITE
            }
            bubble.add(contentLabel)
        } else if (msg.type == MessageType.FILE && msg.fileTransferInfo != null) {
            val info = msg.fileTransferInfo!!
            val fileCard = createFileTransferCard(info)
            transferCardMap[info.transferId] = fileCard
            bubble.add(fileCard)
        }

        wrapper.add(bubble)
        outerPanel.add(wrapper, BorderLayout.CENTER)
        messagesPanel.add(outerPanel)
    }

    private fun createFileTransferCard(info: FileTransferInfo): JPanel {
        return JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            isOpaque = false
            maximumSize = Dimension(460, 160)

            val fileTitle = JLabel("📄 ${info.fileName} (${info.formattedSize})").apply {
                font = font.deriveFont(Font.BOLD, 13f)
                foreground = Color.WHITE
            }
            add(fileTitle)
            add(Box.createVerticalStrut(8))

            val progressBar = JProgressBar(0, 100).apply {
                value = info.progressPercent
                isStringPainted = true
                preferredSize = Dimension(340, 20)
                background = Color(35, 38, 45)
                foreground = Color(50, 150, 250)
            }
            putClientProperty("progressBar", progressBar)
            add(progressBar)
            add(Box.createVerticalStrut(6))

            val statusLabel = JLabel(if (info.isIncoming) "Incoming file offer..." else "Waiting for receiver to download...").apply {
                font = font.deriveFont(11f)
                foreground = Color(190, 200, 210)
            }
            putClientProperty("statusLabel", statusLabel)
            add(statusLabel)
            add(Box.createVerticalStrut(8))

            val actionBox = JPanel(FlowLayout(FlowLayout.LEFT, 6, 0)).apply {
                isOpaque = false
            }
            putClientProperty("actionBox", actionBox)

            if (info.isIncoming && info.status == TransferStatus.OFFERED) {
                val downloadBtn = JButton("📥 Download").apply {
                    font = font.deriveFont(Font.BOLD, 12f)
                    background = Color(40, 120, 220)
                    foreground = Color.WHITE
                    addActionListener {
                        val selectedPeerHost = selectedPeer?.hostAddress ?: "127.0.0.1"
                        fileEngine.acceptIncomingOffer(info, selectedPeerHost)
                        actionBox.removeAll()
                        actionBox.revalidate()
                        actionBox.repaint()
                    }
                }
                val declineBtn = JButton("✕ Decline").apply {
                    font = font.deriveFont(11f)
                    addActionListener {
                        val selectedPeerHost = selectedPeer?.hostAddress ?: "127.0.0.1"
                        fileEngine.declineIncomingOffer(info, selectedPeerHost)
                        actionBox.removeAll()
                        actionBox.revalidate()
                        actionBox.repaint()
                    }
                }
                actionBox.add(downloadBtn)
                actionBox.add(declineBtn)
            }
            add(actionBox)
        }
    }

    private fun getOrCreateHistory(peerId: String): MutableList<ChatMessage> {
        return chatHistories.getOrPut(peerId) { mutableListOf() }
    }

    private fun scrollToBottom() {
        SwingUtilities.invokeLater {
            val vertical = messagesScrollPane.verticalScrollBar
            vertical.value = vertical.maximum
        }
    }

    private fun getLocalIpAddress(): String {
        try {
            val localhost = InetAddress.getLocalHost()
            return localhost.hostAddress
        } catch (_: Exception) {}
        return "127.0.0.1"
    }

    private fun escapeHtml(text: String): String {
        return text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\n", "<br/>")
    }

    // Custom ListCellRenderer for Peers with Avatar Initial Circles & Pulsing Status Dot
    private inner class PeerCellRenderer : ListCellRenderer<Peer> {
        override fun getListCellRendererComponent(
            list: JList<out Peer>,
            peer: Peer,
            index: Int,
            isSelected: Boolean,
            cellHasFocus: Boolean
        ): Component {
            val panel = JPanel(GridBagLayout()).apply {
                border = BorderFactory.createEmptyBorder(8, 12, 8, 12)
                background = if (isSelected) Color(40, 80, 140) else Color(20, 22, 27)
            }

            val gbc = GridBagConstraints().apply {
                insets = Insets(0, 4, 0, 8)
                fill = GridBagConstraints.HORIZONTAL
            }

            // Avatar Icon
            val avatarInitial = peer.username.take(1).uppercase()
            val avatarComponent = AvatarIconComponent(avatarInitial)
            gbc.gridx = 0; gbc.gridy = 0; gbc.gridheight = 2; gbc.weightx = 0.0
            panel.add(avatarComponent, gbc)

            gbc.gridheight = 1

            // Name
            val nameLabel = JLabel(peer.username).apply {
                font = font.deriveFont(Font.BOLD, 13f)
                foreground = Color.WHITE
            }
            gbc.gridx = 1; gbc.gridy = 0; gbc.weightx = 1.0
            panel.add(nameLabel, gbc)

            // Status details
            val ipLabel = JLabel("${peer.hostAddress}:${peer.tcpPort}").apply {
                font = font.deriveFont(11f)
                foreground = if (isSelected) Color(210, 225, 245) else Color(130, 140, 155)
            }
            gbc.gridx = 1; gbc.gridy = 1; gbc.weightx = 1.0
            panel.add(ipLabel, gbc)

            // Animated Pulsing Online Dot
            val pulseDot = object : JComponent() {
                override fun getPreferredSize() = Dimension(14, 14)
                override fun paintComponent(g: Graphics) {
                    val g2 = g as Graphics2D
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                    val color = if (peer.isLocalhost) Color(80, 190, 255) else Color(80, 220, 100)
                    val alphaColor = Color(color.red, color.green, color.blue, (pulseAlpha * 255).toInt().coerceIn(40, 255))
                    g2.color = alphaColor
                    g2.fillOval(2, 2, 10, 10)
                }
            }
            gbc.gridx = 2; gbc.gridy = 0; gbc.gridheight = 2; gbc.weightx = 0.0
            panel.add(pulseDot, gbc)

            return panel
        }
    }

    // Avatar Icon Graphic Component
    private inner class AvatarIconComponent(private val letter: String) : JComponent() {
        override fun getPreferredSize() = Dimension(34, 34)
        override fun paintComponent(g: Graphics) {
            val g2 = g as Graphics2D
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)

            val hue = (letter.hashCode() and 0x7FFFFFFF) % 360
            val bg = Color.getHSBColor(hue / 360f, 0.65f, 0.55f)

            g2.color = bg
            g2.fillOval(0, 0, 34, 34)

            g2.color = Color.WHITE
            g2.font = font.deriveFont(Font.BOLD, 14f)
            val fm = g2.fontMetrics
            val x = (34 - fm.stringWidth(letter)) / 2
            val y = (34 - fm.height) / 2 + fm.ascent
            g2.drawString(letter, x, y)
        }
    }

    // Glassmorphic Drag & Drop Overlay Component
    private inner class DropOverlayPanel : JPanel() {
        var targetPeerName: String? = null

        init {
            isOpaque = false
            isVisible = false
        }

        override fun paintComponent(g: Graphics) {
            val g2 = g as Graphics2D
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)

            g2.color = Color(15, 25, 45, 220)
            g2.fillRect(0, 0, width, height)

            g2.color = Color(60, 140, 250)
            g2.font = font.deriveFont(Font.BOLD, 22f)

            val targetText = if (targetPeerName != null) "DROP FILES HERE TO SEND TO $targetPeerName" else "DROP FILES HERE TO ATTACH"
            val fm = g2.fontMetrics
            val x = (width - fm.stringWidth(targetText)) / 2
            val y = (height - fm.height) / 2 + fm.ascent

            g2.drawString(targetText, x, y)
        }
    }
}
