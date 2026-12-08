package com.beckerchat

import com.beckerchat.ui.MainFrame
import com.formdev.flatlaf.FlatDarkLaf
import java.io.File
import java.util.UUID
import javax.swing.SwingUtilities

fun main(args: Array<String>) {
    // Setup modern FlatLaf dark theme
    try {
        FlatDarkLaf.setup()
    } catch (_: Exception) {
        println("FlatLaf not available, fallback to system look and feel.")
    }

    val systemUser = System.getProperty("user.name") ?: "User"
    val randomSuffix = (100..999).random()
    val username = "$systemUser-$randomSuffix"
    val myId = UUID.randomUUID().toString()

    val initialFile = if (args.isNotEmpty()) {
        val f = File(args[0])
        if (f.exists() && f.isFile) f else null
    } else null

    SwingUtilities.invokeLater {
        val frame = MainFrame(
            myId = myId,
            myUsername = username,
            serverPort = 0,
            initialFile = initialFile
        )
        frame.isVisible = true
    }
}
