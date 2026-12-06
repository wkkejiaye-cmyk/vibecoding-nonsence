$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$sdk = Join-Path $root 'sdk'
$jdk = Join-Path $sdk 'jdk17'
$bt = Join-Path $sdk 'build-tools\34.0.0'
$androidJar = Join-Path $sdk 'platforms\android-34\android.jar'
$build = Join-Path $root 'build'
$dist = Join-Path $root 'dist'
$keystoreDir = Join-Path $root 'keystore'
$keystore = Join-Path $keystoreDir 'vpntime.jks'
$py = 'C:\Users\Windows11\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe'

$env:JAVA_HOME = $jdk
$env:PATH = (Join-Path $jdk 'bin') + ';' + $bt + ';' + $env:PATH

if (-not (Test-Path $androidJar)) { throw "android.jar not found: $androidJar" }
if (-not (Test-Path (Join-Path $jdk 'bin\javac.exe'))) { throw "JDK not found: $jdk" }

if (Test-Path $build) { Remove-Item -Recurse -Force $build }
New-Item -ItemType Directory -Force -Path $build, (Join-Path $build 'gen'),
    (Join-Path $build 'classes'), (Join-Path $build 'dex'), $dist, $keystoreDir | Out-Null

Write-Host '==> aapt2 compile'
& (Join-Path $bt 'aapt2.exe') compile --dir (Join-Path $root 'res') -o (Join-Path $build 'res.zip')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

Write-Host '==> aapt2 link'
& (Join-Path $bt 'aapt2.exe') link -o (Join-Path $build 'base.apk') `
    -I $androidJar `
    --manifest (Join-Path $root 'AndroidManifest.xml') `
    --java (Join-Path $build 'gen') `
    --min-sdk-version 24 `
    --target-sdk-version 34 `
    --version-code 1 `
    --version-name '1.0' `
    --auto-add-overlay `
    (Join-Path $build 'res.zip')
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

Write-Host '==> javac'
$javaFiles = Get-ChildItem (Join-Path $root 'src') -Recurse -Filter *.java |
    ForEach-Object { $_.FullName }
$rJava = Join-Path $build 'gen\com\vpntime\app\R.java'
& (Join-Path $jdk 'bin\javac.exe') -encoding UTF-8 --release 11 `
    -cp $androidJar -d (Join-Path $build 'classes') $rJava $javaFiles
if ($LASTEXITCODE -ne 0) { throw 'javac failed' }

Write-Host '==> jar'
& (Join-Path $jdk 'bin\jar.exe') --create --file (Join-Path $build 'classes.jar') `
    -C (Join-Path $build 'classes') .
if ($LASTEXITCODE -ne 0) { throw 'jar failed' }

Write-Host '==> d8'
& (Join-Path $bt 'd8.bat') --lib $androidJar --min-api 24 `
    --output (Join-Path $build 'dex') (Join-Path $build 'classes.jar')
if ($LASTEXITCODE -ne 0) { throw 'd8 failed' }

Write-Host '==> add classes.dex'
& $py (Join-Path $root 'tools\add_dex.py') (Join-Path $build 'base.apk') `
    (Join-Path $build 'dex\classes.dex') (Join-Path $build 'unsigned.apk')
if ($LASTEXITCODE -ne 0) { throw 'add_dex failed' }

Write-Host '==> zipalign'
& (Join-Path $bt 'zipalign.exe') -f 4 (Join-Path $build 'unsigned.apk') (Join-Path $build 'aligned.apk')
if ($LASTEXITCODE -ne 0) { throw 'zipalign failed' }

if (-not (Test-Path $keystore)) {
    Write-Host '==> generate keystore'
    & (Join-Path $jdk 'bin\keytool.exe') -genkeypair -v `
        -keystore $keystore -alias vpntime -keyalg RSA -keysize 2048 -validity 10000 `
        -storepass vpntime123 -keypass vpntime123 `
        -dname 'CN=VPN Time, OU=Personal, O=VPN Time, L=Shanghai, ST=Shanghai, C=CN'
    if ($LASTEXITCODE -ne 0) { throw 'keytool failed' }
}

Write-Host '==> apksigner'
$outApk = Join-Path $dist 'VPN-Time-1.0.apk'
& (Join-Path $bt 'apksigner.bat') sign `
    --ks $keystore --ks-key-alias vpntime `
    --ks-pass pass:vpntime123 --key-pass pass:vpntime123 `
    --min-sdk-version 23 `
    --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true `
    --out $outApk (Join-Path $build 'aligned.apk')
if ($LASTEXITCODE -ne 0) { throw 'apksigner sign failed' }

Write-Host '==> verify'
& (Join-Path $bt 'apksigner.bat') verify --verbose --print-certs $outApk
if ($LASTEXITCODE -ne 0) { throw 'apksigner verify failed' }

Write-Host '==> badging'
& (Join-Path $bt 'aapt2.exe') dump badging $outApk | Select-Object -First 12

$hash = (Get-FileHash $outApk -Algorithm SHA256).Hash
$size = [math]::Round((Get-Item $outApk).Length / 1MB, 2)
Write-Host ''
Write-Host "APK: $outApk"
Write-Host "Size: $size MB"
Write-Host "SHA256: $hash"
