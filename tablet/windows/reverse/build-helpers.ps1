[CmdletBinding()]
param(
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Jdk = $env:JAVA_HOME,
    [string]$OutDir = (Join-Path $env:LOCALAPPDATA 'DyslandReverseMonitor\helpers')
)
$ErrorActionPreference = 'Stop'
if (!$Sdk -or !$Jdk) { throw 'Informe -Sdk e -Jdk ou defina ANDROID_HOME e JAVA_HOME.' }
$tools = Join-Path $Sdk 'build-tools\35.0.0'
$android = Join-Path $Sdk 'platforms\android-35\android.jar'
$java = Join-Path $Jdk 'bin\java.exe'
$javac = Join-Path $Jdk 'bin\javac.exe'
$d8 = Join-Path $tools 'lib\d8.jar'
foreach ($f in @($android,$java,$javac,$d8)) { if (!(Test-Path -LiteralPath $f -PathType Leaf)) { throw "Ausente: $f" } }
$dest = (New-Item -ItemType Directory -Path $OutDir -Force).FullName
$root = Join-Path $dest ('work-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory $root | Out-Null
foreach ($name in 'DyslandTopology','OverlayPinch') {
    $src = Join-Path $PSScriptRoot ('helpers\' + $name + '.java')
    $out = New-Item -ItemType Directory (Join-Path $root $name)
    & $javac '-encoding' 'UTF-8' '--release' '8' '-classpath' $android '-d' $out.FullName $src
    if ($LASTEXITCODE -ne 0) { throw "javac: $name" }
    $jar = Join-Path $dest ($name + '.jar')
    & $java -cp $d8 com.android.tools.r8.D8 --release --min-api 35 --lib $android --output (Join-Path $root ($name+'.jar')) (Join-Path $out.FullName ($name+'.class'))
    if ($LASTEXITCODE -ne 0) { throw "D8: $name" }
    Copy-Item -LiteralPath (Join-Path $root ($name+'.jar')) -Destination $jar
    Write-Output ("Criado: " + $name + ".jar")
}
