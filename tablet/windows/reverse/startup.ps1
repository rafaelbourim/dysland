[CmdletBinding()]
param([string]$Pythonw,[switch]$Remove)
$ErrorActionPreference = 'Stop'
$link = Join-Path ([Environment]::GetFolderPath('Startup')) 'Dysland - Galaxy USB.lnk'
if ($Remove) {
    if (Test-Path -LiteralPath $link) { Remove-Item -LiteralPath $link }
    return
}
$exe = (Get-Item -LiteralPath $Pythonw).FullName
if ([IO.Path]::GetFileName($exe) -ine 'pythonw.exe') { throw 'Informe pythonw.exe do ambiente preparado.' }
$bridge = Join-Path $PSScriptRoot 'bridge.py'
$s = New-Object -ComObject WScript.Shell
$shortcut = $s.CreateShortcut($link)
$shortcut.TargetPath = $exe
$shortcut.Arguments = '-B "' + $bridge + '" serve'
$shortcut.WorkingDirectory = $PSScriptRoot
$shortcut.Save()
