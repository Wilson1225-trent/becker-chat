plugins {
    id("org.jetbrains.kotlin.jvm")
    application
}

dependencies {
    implementation(libs.flatlaf)
    implementation(libs.gson)
    testImplementation(libs.junit)
}

application {
    mainClass.set("com.beckerchat.MainKt")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
}

tasks.register<Jar>("uberJar") {
    group = "build"
    description = "Assembles a executable fat JAR containing all dependencies"
    archiveClassifier.set("all")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    manifest {
        attributes["Main-Class"] = "com.beckerchat.MainKt"
    }
    val dependencies = configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) }
    from(dependencies)
    with(tasks.jar.get() as CopySpec)
}

tasks.register<Exec>("createAppImage") {
    group = "distribution"
    description = "Creates native Windows desktop application executable folder with bundled JRE"
    dependsOn("uberJar")

    val inputDir = layout.buildDirectory.dir("libs").get().asFile.absolutePath
    val outputDirFile = layout.buildDirectory.dir("dist").get().asFile

    doFirst {
        val appFolder = File(outputDirFile, "BeckerChat")
        if (appFolder.exists()) appFolder.deleteRecursively()
    }

    commandLine(
        "jpackage",
        "--type", "app-image",
        "--dest", outputDirFile.absolutePath,
        "--name", "BeckerChat",
        "--input", inputDir,
        "--main-jar", "desktop-all.jar",
        "--main-class", "com.beckerchat.MainKt"
    )

    doLast {
        val appFolder = File(outputDirFile, "BeckerChat")
        val batFile = File(appFolder, "Install-BeckerChat.bat")
        val scriptContent = """
            @echo off
            TITLE Becker Chat Installer
            echo ==========================================
            echo    Installing Becker Chat to your PC...
            echo ==========================================

            set "INSTALL_DIR=%LOCALAPPDATA%\Programs\BeckerChat"
            if not exist "%INSTALL_DIR%" mkdir "%INSTALL_DIR%"

            xcopy /E /I /Y "%~dp0*" "%INSTALL_DIR%\"

            :: Create Desktop Shortcut
            echo Set oWS = WScript.CreateObject("WScript.Shell") > "%TEMP%\Shortcut.vbs"
            echo sLinkFile = oWS.ExpandEnvironmentStrings("%USERPROFILE%\Desktop\Becker Chat.lnk") >> "%TEMP%\Shortcut.vbs"
            echo Set oLink = oWS.CreateShortcut(sLinkFile) >> "%TEMP%\Shortcut.vbs"
            echo oLink.TargetPath = "%INSTALL_DIR%\BeckerChat.exe" >> "%TEMP%\Shortcut.vbs"
            echo oLink.WorkingDirectory = "%INSTALL_DIR%" >> "%TEMP%\Shortcut.vbs"
            echo oLink.Save >> "%TEMP%\Shortcut.vbs"
            cscript /nologo "%TEMP%\Shortcut.vbs"
            del "%TEMP%\Shortcut.vbs"

            :: Register Right-Click Context Menu
            set "JAR_PATH=%INSTALL_DIR%\app\desktop-all.jar"
            reg add "HKCU\Software\Classes\*\shell\BeckerChat" /ve /d "Send with Becker Chat" /f
            reg add "HKCU\Software\Classes\*\shell\BeckerChat\command" /ve /d "javaw -jar \"%JAR_PATH%\" \"%%1\"" /f

            echo.
            echo ==========================================
            echo    Installation Completed Successfully!
            echo ==========================================
            echo You can now find Becker Chat on your Desktop and right-click any file to send it!
            pause
        """.trimIndent()
        batFile.writeText(scriptContent)
    }
}

tasks.register<Zip>("createZip") {
    group = "distribution"
    description = "Zips the native Windows executable folder containing BeckerChat.exe and bundled JRE"
    dependsOn("createAppImage")

    archiveFileName.set("BeckerChat-Windows-Portable.zip")
    destinationDirectory.set(layout.buildDirectory.dir("dist"))

    from(layout.buildDirectory.dir("dist/BeckerChat")) {
        into("BeckerChat")
    }
}
