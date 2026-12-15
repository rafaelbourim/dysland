[CmdletBinding()]
param(
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Jdk = $env:JAVA_HOME,
    [string]$OutDir = (Join-Path $PSScriptRoot 'build')
)
$ErrorActionPreference = 'Stop'
if (!$Sdk -or !$Jdk) { throw 'Informe -Sdk e -Jdk ou defina ANDROID_HOME e JAVA_HOME.' }
$tools = Join-Path $Sdk 'build-tools\35.0.0'
$android = Join-Path $Sdk 'platforms\android-35\android.jar'
$java = Join-Path $Jdk 'bin\java.exe'
$javac = Join-Path $Jdk 'bin\javac.exe'
$jar = Join-Path $Jdk 'bin\jar.exe'
$aapt = Join-Path $tools 'aapt2.exe'
$zipalign = Join-Path $tools 'zipalign.exe'
$d8 = Join-Path $tools 'lib\d8.jar'
foreach ($path in @($android,$java,$javac,$jar,$aapt,$zipalign,$d8)) {
    if (!(Test-Path -LiteralPath $path -PathType Leaf)) { throw "Ferramenta ausente: $path" }
}
function Run {
    param([string]$Exe,[string[]]$Arguments)
    & $Exe @Arguments
    if ($LASTEXITCODE -ne 0) { throw "Falha em $(Split-Path -Leaf $Exe) (codigo $LASTEXITCODE)." }
}
$out = (New-Item -Type Directory -Path $OutDir -Force).FullName
$work = Join-Path $out ('work-' + [Guid]::NewGuid().ToString('N'))
$files = New-Item -Type Directory -Path $work, "$work\gen", "$work\classes", "$work\dex"
$manifest = Join-Path $PSScriptRoot 'AndroidManifest.xml'
$res = Join-Path $PSScriptRoot 'res'
Run $aapt @('compile','--dir',$res,'-o',"$work\res.zip")
Run $aapt @('link','-I',$android,'--manifest',$manifest,'--java',"$work\gen",'--auto-add-overlay','-o',"$work\base.apk","$work\res.zip")
$sources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src'),"$work\gen" -File -Filter '*.java' -Recurse | ForEach-Object { $_.FullName })
if ($sources.Count -lt 2) { throw 'Fontes Java ausentes.' }
Run $javac (@('-encoding','UTF-8','--release','8','-classpath',$android,'-d',"$work\classes") + $sources)
Run $jar @('cf',"$work\classes.jar",'-C',"$work\classes",'.')
Run $java @('-cp',$d8,'com.android.tools.r8.D8','--release','--min-api','30','--lib',$android,'--output',"$work\dex","$work\classes.jar")
$dex = @(Get-ChildItem -LiteralPath "$work\dex" -Filter 'classes*.dex' -File)
if ($dex.Count -eq 0) { throw 'Nenhum DEX foi produzido.' }
foreach ($part in $dex) { Run $jar @('uf',"$work\base.apk",'-C',"$work\dex",$part.Name) }
$apk = Join-Path $out 'Dysland-Tablet-unsigned.apk'
Run $zipalign @('-f','-p','4',"$work\base.apk",$apk)
Run $zipalign @('-c','-p','4',$apk)
Get-FileHash -LiteralPath $apk -Algorithm SHA256
