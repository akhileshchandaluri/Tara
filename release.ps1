# Publishes a new version. Every Tara out there then offers it with one tap.
#
#   1. Raise versionCode and versionName in app/build.gradle.kts.
#   2. Write what's new at the top of CHANGELOG.md, under a heading like "## 1.0.0 (1 February 2027)".
#   3. Commit and push that, then run ./release.ps1. With -Dry nothing leaves this computer.
#
# The APK is built and signed here, because the key never leaves this computer. GitHub turns it into a release.
param([switch]$Dry)
$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot
function Fail($why) { Write-Host $why -ForegroundColor Red; exit 1 }

$build = Get-Content app/build.gradle.kts -Raw
$code = [int][regex]::Match($build, 'versionCode = (\d+)').Groups[1].Value
$name = [regex]::Match($build, 'versionName = "([^"]+)"').Groups[1].Value
$repo = [regex]::Match($build, '"REPO", "\\"([^\\]+)\\""').Groups[1].Value
$tag = "v$name"
$old = Get-Content news.json -Raw | ConvertFrom-Json
Write-Host "Tara $name ($code) for github.com/$repo"

# Before anything is built: is this really a new version, and is everything pushed?
if (-not (Test-Path keystore.properties)) { Fail 'keystore.properties is missing. Without the key nobody could install this as an update.' }
$log = (Get-Content CHANGELOG.md -Raw) -replace "`r", ''
$part = [regex]::Match($log, "(?ms)^## $([regex]::Escape($name))\b[^\n]*\n(.*?)(?=^## |\z)").Groups[1].Value.Trim()
if (-not $part) { Fail "CHANGELOG.md says nothing about $name yet." }
if (-not $Dry) {
    if ($code -le [int]$old.code) { Fail "Version $($old.code) is out already. Raise versionCode in app/build.gradle.kts." }
    if (git status --porcelain) { Fail 'There are changes that are not committed yet.' }
    if ((git branch --show-current) -ne 'main') { Fail 'Switch to the branch main first.' }
    git fetch --quiet origin
    if ((git rev-parse HEAD) -ne (git rev-parse origin/main)) { Fail 'Push main first, so the release and the code are the same.' }
}

./gradle/start.ps1 :engine:test :app:assembleRelease
if ($LASTEXITCODE) { Fail 'The build or a test failed.' }

New-Item -Force -ItemType Directory dist | Out-Null
$file = "dist/Tara-$name.apk"
Copy-Item app/build/outputs/apk/release/app-release.apk $file -Force
$sha = (Get-FileHash $file -Algorithm SHA256).Hash.ToLower()

# The certificate has to be the one that all earlier versions carry. Otherwise no phone would take the update.
$sdk = if (Test-Path .sdk/build-tools) { '.sdk' } elseif ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { "$env:LOCALAPPDATA/Android/Sdk" }
$tool = Get-ChildItem "$sdk/build-tools/*/lib/apksigner.jar" | Sort-Object FullName | Select-Object -Last 1
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java' }
$said = & $java -jar $tool.FullName verify --print-certs $file 2>$null | Out-String
$signer = [regex]::Match($said, 'certificate SHA-256 digest: ([0-9a-f]{64})').Groups[1].Value
if (-not $signer) { Fail 'The APK is not signed.' }
if ($old.signer -and $old.signer -ne $signer) { Fail 'This APK is signed with another key than the versions before it.' }

# What the phones will read. The feedback form stays as it is.
$notes = @([regex]::Matches($part, '(?m)^- (.+)$') | ForEach-Object { $_.Groups[1].Value } | Select-Object -First 4)
$min = [int][regex]::Match($build, 'minSdk = (\d+)').Groups[1].Value
$news = [ordered]@{ code = $code; name = $name; apk = "https://github.com/$repo/releases/download/$tag/Tara-$name.apk"; size = (Get-Item $file).Length; sha256 = $sha; signer = $signer; minSdk = $min; notes = $notes; form = $old.form }
$text = ($news | ConvertTo-Json -Depth 5) -replace "`r", ''

$out = Join-Path $PSScriptRoot 'build/release'
if (Test-Path $out) { Remove-Item $out -Recurse -Force }
New-Item -ItemType Directory $out | Out-Null
# GitHub takes no file over 100 MB this way, so it travels in small parts and is put together again over there. When the connection breaks off, only one of them has to go again.
$in = [IO.File]::OpenRead((Resolve-Path $file)); $piece = New-Object byte[] (12MB); $k = 0
try { while (($read = $in.Read($piece, 0, $piece.Length)) -gt 0) { $k++; $to = [IO.File]::Create(("$out/Tara-$name.apk.part{0:d2}" -f $k)); try { $to.Write($piece, 0, $read) } finally { $to.Close() } } } finally { $in.Close() }
$plain = New-Object Text.UTF8Encoding $false
[IO.File]::WriteAllText("$out/news.json", "$text`n", $plain)
# The page where people download her. Most of them see her for the first time there, so it says first what she is and how to install her.
$hello = "**New here?** Tara is a free, open-source voice assistant for Android. Say what you want, and she does it in your apps. [See her work](https://github.com/$repo#see-her-work) or [watch the film, 2 minutes](https://youtu.be/hHLtC_eJZXw).`n`n**To install her,** tap ``Tara-$name.apk`` below under **Assets**, on a phone with Android 9 or newer, and open the file. Android asks once whether your browser may install apps. [Help if something gets in the way](https://github.com/$repo#get-her-on-your-phone). Whoever has Tara already gets this version from her by itself."
$bye = "**Do you like her?** Give her a star at the top of this page. It takes a second, and it helps others find her."
[IO.File]::WriteAllText("$out/notes.md", "$hello`n`n## What's new`n`n$part`n`n$bye`n`nSHA-256: ``$sha```n", $plain)
Write-Host "Ready: $file, $([math]::Round((Get-Item $file).Length / 1MB, 1)) MB, signed by $($signer.Substring(0, 12))"
if ($Dry) { Write-Host "Nothing was sent. What would go out is in build/release."; exit 0 }

# The branch "downloads" only carries the file to GitHub. It goes away again as soon as the release has it.
$from = git remote get-url origin
Push-Location $out
try {
    git init --quiet --initial-branch=downloads
    git config core.autocrlf false
    git config user.name (git -C $PSScriptRoot config user.name); git config user.email (git -C $PSScriptRoot config user.email)
    git add news.json notes.md; git commit --quiet -m "Tara $name"; $first = $true
    foreach ($p in Get-ChildItem "Tara-$name.apk.part*" | Sort-Object Name) {
        git add $p.Name; git commit --quiet -m "Tara $name"
        foreach ($try in 1..8) {
            if ($first) { git push --quiet --force $from downloads } else { git push --quiet $from downloads }
            if (-not $LASTEXITCODE) { break }
            Start-Sleep 6
        }
        if ($LASTEXITCODE) { Fail 'The APK could not be pushed.' }
        $first = $false
    }
} finally { Pop-Location }
git tag $tag; git push --quiet origin $tag
if ($LASTEXITCODE) { Fail 'The tag could not be pushed.' }
Write-Host 'GitHub is making the release.'

# The phones only hear about it once the file can really be downloaded.
$there = $false
foreach ($i in 1..60) {
    try { $there = (Invoke-WebRequest $news.apk -Method Head -UseBasicParsing).StatusCode -eq 200 } catch { $there = $false }
    if ($there) { break }
    Start-Sleep 5
}
if (-not $there) { Fail "The release is not there yet, see https://github.com/$repo/actions. Once it is, copy build/release/news.json over news.json, commit and push it." }
git push --quiet origin --delete downloads
Copy-Item "$out/news.json" news.json -Force
git add news.json; git commit --quiet -m "Announce Tara $name"; git push --quiet origin main
if ($LASTEXITCODE) { Fail 'The announcement could not be pushed. Try: git push' }
Write-Host "Done. Every Tara out there hears about $name within a day."
