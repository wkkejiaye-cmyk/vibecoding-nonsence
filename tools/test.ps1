$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$jdk = Join-Path $root 'sdk\jdk17'
$out = Join-Path $root 'build\test-classes'
New-Item -ItemType Directory -Force -Path $out | Out-Null

$srcs = @(
    (Join-Path $root 'src\com\vpntime\app\data\Session.java'),
    (Join-Path $root 'src\com\vpntime\app\data\IntervalUtils.java'),
    (Join-Path $root 'src\com\vpntime\app\data\Stats.java'),
    (Join-Path $root 'src\com\vpntime\app\util\Formats.java'),
    (Join-Path $root 'tests\LogicTest.java')
)

& (Join-Path $jdk 'bin\javac.exe') -encoding UTF-8 --release 11 -d $out $srcs
if ($LASTEXITCODE -ne 0) { throw 'test compile failed' }

$oldEncoding = [Console]::OutputEncoding
$oldJavaOptions = $env:JAVA_TOOL_OPTIONS
try {
    [Console]::OutputEncoding = [System.Text.Encoding]::UTF8
    $env:JAVA_TOOL_OPTIONS = '-Dfile.encoding=UTF-8'
    & (Join-Path $jdk 'bin\java.exe') -cp $out LogicTest
} finally {
    [Console]::OutputEncoding = $oldEncoding
    $env:JAVA_TOOL_OPTIONS = $oldJavaOptions
}
if ($LASTEXITCODE -ne 0) { throw 'tests failed' }
