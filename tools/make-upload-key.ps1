# Creates Hapuya's Google Play upload key. Run it once, yourself, in PowerShell:
#   powershell -ExecutionPolicy Bypass -File tools\make-upload-key.ps1
#
# It asks for a password (typed by you, never shown or stored in the repo), creates
#   %USERPROFILE%\.hapuya\hapuya-upload.jks
# and writes %USERPROFILE%\.hapuya\upload-signing.properties, which the release build reads.
# Both stay outside the repo. Back them up somewhere safe (a password manager or an
# encrypted drive): with Play App Signing a lost upload key can be reset through Play
# support, but it takes days.

$ErrorActionPreference = "Stop"
$dir = Join-Path $env:USERPROFILE ".hapuya"
$jks = Join-Path $dir "hapuya-upload.jks"
$props = Join-Path $dir "upload-signing.properties"
if (Test-Path $jks) { Write-Host "An upload key already exists at $jks. Nothing changed."; exit 0 }
New-Item -ItemType Directory -Force $dir | Out-Null

$keytool = "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe"
if (-not (Test-Path $keytool)) { $keytool = "keytool" }

$p1 = Read-Host "Choose a password for the upload key (at least 8 characters)" -AsSecureString
$p2 = Read-Host "Type it again" -AsSecureString
$plain = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($p1))
$plain2 = [Runtime.InteropServices.Marshal]::PtrToStringAuto([Runtime.InteropServices.Marshal]::SecureStringToBSTR($p2))
if ($plain -ne $plain2) { Write-Host "The two passwords differ. Nothing changed."; exit 1 }
if ($plain.Length -lt 8) { Write-Host "Use at least 8 characters. Nothing changed."; exit 1 }

$name = Read-Host "Your name or company, as it should appear in the certificate (e.g. Splash Stars)"
& $keytool -genkeypair -v -keystore $jks -alias upload -keyalg RSA -keysize 4096 -validity 10000 `
  -storepass $plain -keypass $plain -dname "CN=$name, O=$name"
if ($LASTEXITCODE -ne 0) { Write-Host "keytool failed. Nothing else changed."; exit 1 }

@"
storeFile=$($jks -replace '\\','/')
storePassword=$plain
keyAlias=upload
keyPassword=$plain
"@ | Set-Content -Encoding ascii $props

# Only this Windows user may read the two files.
icacls $props /inheritance:r /grant:r "$($env:USERNAME):(R,W)" | Out-Null
icacls $jks /inheritance:r /grant:r "$($env:USERNAME):(R,W)" | Out-Null
Write-Host ""
Write-Host "Done. Upload key: $jks"
Write-Host "Back up the .jks file and the password now. Then the release build signs itself."
