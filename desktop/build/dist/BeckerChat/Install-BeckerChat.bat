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