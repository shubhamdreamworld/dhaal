# Builds Dhaal's release and, with -Publish, puts it where the website's Download button points:
# the GitHub release "dhaal" (its files keep their names, so the site needs no change).
#
#   .\tools\release.ps1             build and check only, nothing is uploaded
#   .\tools\release.ps1 -Publish    build, check, upload
#
# It refuses to go on when the APK isn't signed with the key of the published versions: phones
# would not install it over the Dhaal they have. That key is not on every PC (WORKLOG.md).
param([switch]$Publish)
$ErrorActionPreference = 'Stop'
# From 0.3.0 on (31 Dec 2026). 0.2.2 and 0.2.3 were signed with 72a72c…, from another PC.
$key = '1989de641705c7d9545fd0757eacd77d2f59764920f42da5281ac585836103f4'
$repo = 'shubhamdreamworld/meeraventures-apps'
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root

$gradle = Get-Content app\build.gradle.kts -Raw
$version = [regex]::Match($gradle, 'versionName = "([^"]+)"').Groups[1].Value
$code = [regex]::Match($gradle, 'versionCode = (\d+)').Groups[1].Value
Write-Host "Dhaal $version (code $code)"

.\gradlew.bat :app:testDebugUnitTest :app:assembleRelease --console=plain
if ($LASTEXITCODE -ne 0) { throw 'The build or its tests failed. Nothing was uploaded.' }

$sdk = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, "$env:LOCALAPPDATA\Android\Sdk") | Where-Object { $_ -and (Test-Path "$_\build-tools") } | Select-Object -First 1
if (-not $sdk -and (Test-Path local.properties)) {
    $line = Select-String -Path local.properties -Pattern '^sdk\.dir=(.+)$' | Select-Object -First 1
    if ($line) { $sdk = $line.Matches[0].Groups[1].Value.Replace('\\', '\').Replace('\:', ':') }
}
if (-not $sdk) { throw 'The Android SDK was not found. Set ANDROID_HOME.' }
$apksigner = Get-ChildItem "$sdk\build-tools\*\apksigner.bat" | Sort-Object { [version]($_.Directory.Name -replace '-.*') } | Select-Object -Last 1

$out = Join-Path ([IO.Path]::GetTempPath()) "dhaal-$version"
New-Item -ItemType Directory -Force $out | Out-Null
$rows = @(); $files = @()
foreach ($abi in 'arm64-v8a', 'armeabi-v7a') {
    $apk = "app\build\outputs\apk\release\app-$abi-release.apk"
    if (-not (Test-Path $apk)) { throw "$apk is missing (is keystore.properties here?)" }
    $signer = (& $apksigner.FullName verify --print-certs $apk) -join "`n"
    if ($signer -notmatch $key) { throw "STOP: this PC signs with another key than the published Dhaal. Phones would refuse this update. Nothing was uploaded." }
    $file = Join-Path $out "Dhaal-$abi.apk"
    Copy-Item $apk $file -Force
    $hash = (Get-FileHash $file -Algorithm SHA256).Hash.ToLower()
    $mb = [math]::Round((Get-Item $file).Length / 1MB)
    $rows += "| Dhaal-$abi.apk | $version (code $code) | $mb MB | ``$hash`` |"
    $files += $file
}
Write-Host "Signed with the right key. Files: $out" -ForegroundColor Green

$changes = Get-Content tools\release-notes.md -Raw -Encoding utf8
$notes = @"
**Dhaal $version**

$($changes.Trim())

From 0.3.0 on: install over the old version; your data stays.

| File | Version | Size | SHA-256 |
|---|---|---|---|
$($rows -join "`n")

These files always have the same names, so the download links on https://meeraventures.netlify.app never change.
"@
$notesFile = Join-Path $out 'notes.md'
[IO.File]::WriteAllText($notesFile, $notes, (New-Object Text.UTF8Encoding($false)))

if (-not $Publish) { Write-Host "Checked. Nothing was uploaded. To publish: .\tools\release.ps1 -Publish"; return }

$who = gh api user --jq .login
if ($who -ne 'shubhamdreamworld') { throw "gh is signed in as '$who', not shubhamdreamworld. Nothing was uploaded." }
gh release upload dhaal @files --clobber -R $repo
if ($LASTEXITCODE -ne 0) { throw 'The upload failed. Run it again.' }
gh release edit dhaal --title "Dhaal $version (latest)" --notes-file $notesFile -R $repo
if ($LASTEXITCODE -ne 0) { throw 'The files are up, but the notes were not changed. Run it again.' }
Write-Host "Dhaal $version is live: https://meeraventures.netlify.app/apps/dhaal" -ForegroundColor Green
