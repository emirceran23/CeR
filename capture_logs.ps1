$AdbPath = "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
Write-Host "Capturing logs... Press Ctrl+C to stop"
& $AdbPath logcat -s CeR_Native:D
