# Makes the finished APK and puts it in dist.
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
$name = [regex]::Match((Get-Content app/build.gradle.kts -Raw), 'versionName = "([^"]+)"').Groups[1].Value
./gradle/start.ps1 :app:assembleRelease
if ($LASTEXITCODE) { exit $LASTEXITCODE }
New-Item -Force -ItemType Directory dist | Out-Null
Copy-Item app/build/outputs/apk/release/app-release.apk "dist/Tara-$name.apk" -Force
Get-Item "dist/Tara-$name.apk" | Select-Object FullName, @{ n = 'MB'; e = { [math]::Round($_.Length / 1MB, 1) } }
