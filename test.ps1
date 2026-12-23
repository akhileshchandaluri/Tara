# Runs the engine's tests. They need no phone, no key and no internet.
Set-Location $PSScriptRoot
./gradle/start.ps1 :engine:test
exit $LASTEXITCODE
