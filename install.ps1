# Puts the newest APK from dist on the phone that is connected by USB, with USB debugging switched on.
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$adb = if (Test-Path '.sdk/platform-tools/adb.exe') { '.sdk/platform-tools/adb.exe' } else { 'adb' }
$apk = Get-ChildItem dist/Tara-*.apk -ErrorAction SilentlyContinue | Sort-Object LastWriteTime | Select-Object -Last 1
if (-not $apk) { Write-Host 'Run ./build.ps1 first.'; exit 1 }
$phones = @(& $adb devices | Select-Object -Skip 1 | Where-Object { $_ -match "`tdevice$" } | ForEach-Object { $_.Split("`t")[0] } | Where-Object { $_ -notlike 'emulator-*' })
if ($phones.Count -eq 0) { Write-Host 'No phone found. Connect it, switch on USB debugging and allow this computer.'; exit 1 }
Write-Host "Installing $($apk.Name)"
& $adb -s $phones[0] install -r $apk.FullName
