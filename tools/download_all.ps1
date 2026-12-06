$ErrorActionPreference = 'Stop'
$env:HTTPS_PROXY = 'http://127.0.0.1:6616'
$env:PYTHONIOENCODING = 'utf-8'
$py = 'C:\Users\Windows11\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe'
$root = 'C:\Users\Windows11\Documents\deepseek-harness\default-workspace\vpn-time'
$fetch = Join-Path $root 'tools\fetch.py'
$dl = Join-Path $root 'downloads'
$jobs = @(
    @('https://api.adoptium.net/v3/binary/latest/17/ga/windows/x64/jdk/hotspot/normal/eclipse', 'jdk17.zip'),
    @('https://dl.google.com/android/repository/platform-34-ext7_r03.zip', 'platform-34.zip'),
    @('https://dl.google.com/android/repository/build-tools_r34-windows.zip', 'build-tools-34.zip')
)
foreach ($j in $jobs) {
    $out = Join-Path $dl $j[1]
    Write-Output "=== $($j[1]) ==="
    & $py $fetch $j[0] $out
    if ($LASTEXITCODE -ne 0) { throw "download failed: $($j[1])" }
}
Write-Output 'ALL DOWNLOADS COMPLETE'
Get-ChildItem $dl | Select-Object Name, Length
