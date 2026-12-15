[CmdletBinding()]
param([switch]$Remover,[switch]$OcultarBarraWindows)
$ErrorActionPreference='Stop'
$root=$PSScriptRoot
$python=Join-Path $root '.venv\Scripts\pythonw.exe'
$app=Join-Path $root 'DyslandPC.pyw'
$target=Join-Path ([Environment]::GetFolderPath('Startup')) 'Dysland PC.lnk'
$link=(New-Object -ComObject WScript.Shell).CreateShortcut($target)
if ((Test-Path -LiteralPath $target) -and ($link.TargetPath -ne $python -or !$link.Arguments.Contains('"'+$app+'"'))){throw 'Atalho existente pertence a outra instalação.'}
if($Remover){if(Test-Path -LiteralPath $target){Remove-Item -LiteralPath $target};return}
if(!(Test-Path -LiteralPath $python)){throw 'Crie primeiro o ambiente .venv conforme o README.'}
$link.TargetPath=$python
$link.WorkingDirectory=$root
$link.Arguments='-B "'+$app+'"' + $(if($OcultarBarraWindows){' --hide-taskbar'}else{''})
$link.Description='Abrir Dysland PC ao entrar no Windows'
$link.Save()
