[CmdletBinding()]
param([ValidateSet('Wizard','BuildOnly','Status','Forget')][string]$Mode='Wizard',
      [string]$Python,[string]$Adb,[string]$OpenSsl)
$ErrorActionPreference='Stop'
$root=$PSScriptRoot
$data=Join-Path $root 'usb-settings'
$profile=Join-Path $data 'galaxy.json'
$paths=Join-Path $data 'host-paths.json'
$disabled=Join-Path $data 'disabled'
$watch=Join-Path $root 'dysland_usb_offer.pyw'
$argsText='-B "'+$watch+'"'
$link=Join-Path ([Environment]::GetFolderPath('Startup')) 'Dysland Tablet - Monitor USB.lnk'
function Tool([string]$Given,[string]$Name) {
    if (!$Given) {$Given=(Get-Command $Name -CommandType Application -ErrorAction SilentlyContinue|Select-Object -First 1).Source}
    if (!$Given) {throw "Informe o caminho completo de $Name."}
    $f=Get-Item -LiteralPath $Given
    if ($f.PSIsContainer -or $f.Extension -ne '.exe') {throw "Executavel invalido: $Name"}
    $f.FullName
}
function WriteJson([string]$Path,$Object) {
    $temp="$Path.$([Guid]::NewGuid().ToString('N')).tmp"
    [IO.File]::WriteAllText($temp,($Object|ConvertTo-Json -Compress),[Text.UTF8Encoding]::new($false))
    Move-Item -LiteralPath $temp -Destination $Path -Force
}
function CheckLink {
    if (Test-Path -LiteralPath $link) {
        $candidate=(New-Object -ComObject WScript.Shell).CreateShortcut($link)
        if ($candidate.Arguments -cne $argsText) {throw 'O atalho pertence a outra pasta. Nada alterado.'}
        return $candidate
    }
}
if ($Mode -eq 'Status') {
    "Inscrito: $(Test-Path -LiteralPath $profile)"
    "Pausado: $(Test-Path -LiteralPath $disabled)"
    "Inicializacao cadastrada: $([bool](CheckLink))"
    if (Test-Path -LiteralPath (Join-Path $data 'offer.log')) {
        Get-Content -LiteralPath (Join-Path $data 'offer.log') -Tail 6
    }
    return
}
if ($Mode -eq 'Forget') {
    $existing=CheckLink
    if (!(Test-Path -LiteralPath $profile)) { 'Nao ha dispositivo inscrito nesta copia.'; return }
    if ((Read-Host 'Feche o Monitor no Android. Esquecer este dispositivo neste PC? Digite SIM') -cne 'SIM'){return}
    New-Item -ItemType File -Force -Path $disabled|Out-Null
    if ($existing){Remove-Item -LiteralPath $link}
    Remove-Item -LiteralPath $profile
    'Associacao removida. O host encerra ao detectar a pausa. Nao execute o assistente de novo ate o host fechar.'
    return
}
if (!$Python) {
    $located=Get-ChildItem -LiteralPath (Join-Path $env:LOCALAPPDATA 'Programs\Python') -Directory -ErrorAction SilentlyContinue |
        Where-Object {Test-Path -LiteralPath (Join-Path $_.FullName 'python.exe') -PathType Leaf} |
        Sort-Object Name -Descending | Select-Object -First 1
    if ($located) {$Python=Join-Path $located.FullName 'python.exe'}
}
$Python=Tool $Python 'python.exe'
$pythonw=Join-Path (Split-Path -Parent $Python) 'pythonw.exe'
$comp=Join-Path $env:WINDIR 'Microsoft.NET\Framework64\v4.0.30319\csc.exe'
if (!(Test-Path -LiteralPath $comp -PathType Leaf)) {throw 'Compilador .NET Framework x64 ausente.'}
& $Python -B -c "import platform,sys; raise SystemExit(0 if sys.version_info >= (3,11) and platform.machine() in ('AMD64','x86_64') and sys.maxsize>2**32 else 1)"
if ($LASTEXITCODE) {throw 'Use Python x64 3.11 ou superior.'}
function BuildConverter {
    $out=Join-Path $root 'GdiNv12ConvertAdaptive.exe'
    $tmp=Join-Path $root ('GdiNv12ConvertAdaptive-'+[Guid]::NewGuid().ToString('N')+'.exe')
    & $comp /nologo /optimize+ /platform:x64 /target:exe "/out:$tmp" (Join-Path $root 'GdiNv12ConvertAdaptive.cs')
    if ($LASTEXITCODE -or !(Test-Path -LiteralPath $tmp -PathType Leaf)) {throw 'Compilacao do conversor falhou.'}
    Move-Item -LiteralPath $tmp -Destination $out -Force
    (Get-FileHash -LiteralPath $out -Algorithm SHA256).Hash.ToLowerInvariant() | Set-Content -LiteralPath "$out.sha256" -Encoding ascii
}
if ($Mode -eq 'BuildOnly') {BuildConverter; 'Conversor compilado. Nenhuma associacao, tarefa de inicializacao ou captura.';return}
if (!(Test-Path -LiteralPath $pythonw -PathType Leaf)){throw 'pythonw.exe ausente ao lado de python.exe.'}
if (!$Adb) {
    foreach($sdk in @($env:ANDROID_HOME,$env:ANDROID_SDK_ROOT,(Join-Path $env:LOCALAPPDATA 'Android\Sdk'))){
        if (!$sdk){continue}
        $found=Join-Path $sdk 'platform-tools\adb.exe'
        if (Test-Path -LiteralPath $found -PathType Leaf){$Adb=$found;break}
    }
}
$Adb=Tool $Adb 'adb.exe'
if (!$OpenSsl) {
    $gitSsl=Join-Path $env:ProgramFiles 'Git\usr\bin\openssl.exe'
    if (Test-Path -LiteralPath $gitSsl -PathType Leaf){$OpenSsl=$gitSsl}
}
$OpenSsl=Tool $OpenSsl 'openssl.exe'
& $OpenSsl version | Out-Null
if ($LASTEXITCODE -ne 0) {throw 'OpenSSL nao esta funcional.'}
$existing=CheckLink
if ($existing -and $existing.TargetPath -ne $pythonw) {throw 'Atalho existente usa outro Python; revise a instalacao.'}
'1/3: Abra Dysland Tablet e habilite a Ilha nas configuracoes do app.'
'2/3: Conecte um unico tablet com cabo de dados. Ative Depuracao USB e aceite a chave deste PC. Em PC proprio e confiavel, pode marcar Sempre permitir.'
$serial=''
for($n=0;$n -lt 4;$n++){
    if ((Read-Host 'Pressione Enter apos autorizar, ou digite SAIR') -eq 'SAIR'){return}
    $candidate=(& $Adb -d get-serialno 2>$null|Out-String).Trim()
    if (!$LASTEXITCODE -and $candidate -match '^[A-Za-z0-9_-]{4,64}$'){
        $state=(& $Adb -s $candidate get-state 2>$null|Out-String).Trim()
        if (!$LASTEXITCODE -and $state -eq 'device'){$serial=$candidate;break}
    }
    'Dispositivo indisponivel: use cabo de dados, confira o aviso no Android e desconecte outros aparelhos. No Windows, consulte o driver OEM.'
}
if (!$serial){throw 'Nao foi encontrado exatamente um tablet USB autorizado. Nada inscrito.'}
$info=(& $Adb -s $serial shell dumpsys package com.bourim.dysland.usb|Out-String)
$v=[regex]::Match($info,'\bversionCode=(\d+)')
if ($LASTEXITCODE -or !$v.Success -or [int]$v.Groups[1].Value -lt 31 -or $info -notmatch 'com\.bourim\.lumapad\.UsbMonitorOfferReceiver'){throw 'Instale Dysland Tablet 0.5.7 ou superior com o receptor USB. Nada inscrito.'}
'3/3: Procurando monitor virtual Amyuni estendido e verificado, sem abrir tela.'
Push-Location -LiteralPath $root
try {& $Python -B -c 'from active_session import discovery; raise SystemExit(0 if discovery() else 1)'; $proof=$LASTEXITCODE}
finally {Pop-Location}
if ($proof -ne 0){throw 'Monitor Amyuni ausente, nao aceito ou duplicado. Consulte o guia; monitor fisico nao sera utilizado.'}
if ((Test-Path -LiteralPath $profile) -and ((Get-Content -LiteralPath $profile -Raw|ConvertFrom-Json).usb_serial -cne $serial)){throw 'Outro tablet ja foi inscrito. Desassocie pelo modo Forget antes de trocar.'}
if ((Test-Path -LiteralPath $disabled) -and (Test-Path -LiteralPath $profile)){throw 'O perfil atual esta pausado. Leia o guia antes de retomar.'}
$model=(& $Adb -s $serial shell getprop ro.product.model|Out-String).Trim() -replace '[^A-Za-z0-9 ._-]',''
if (!$model){$model='Android USB'}
$last=$serial.Substring([Math]::Max(0,$serial.Length-4))
Write-Host "$model (final USB $last) reconhecido."
if ((Read-Host 'Lembrar somente este tablet e tornar a oferta disponivel no login? Digite SIM') -cne 'SIM'){ 'Cancelado: nenhum pareamento configurado.'; return }
$again=(& $Adb -d get-serialno 2>$null|Out-String).Trim()
if ($LASTEXITCODE -or $again -cne $serial){throw 'O tablet mudou; nenhuma inscricao foi gravada.'}
BuildConverter
New-Item -ItemType Directory -Path $data -Force|Out-Null
WriteJson $paths @{adb=$Adb;openssl=$OpenSsl}
WriteJson $profile @{usb_serial=$serial}
$wsh=New-Object -ComObject WScript.Shell
$s=$wsh.CreateShortcut($link)
$s.TargetPath=$pythonw
$s.WorkingDirectory=$root
$s.Arguments=$argsText
$s.Save()
if (Test-Path -LiteralPath $disabled){Remove-Item -LiteralPath $disabled}
Start-Process -FilePath $pythonw -ArgumentList $argsText -WorkingDirectory $root -WindowStyle Hidden
'Pronto. Para transmitir, toque em Monitor na Ilha do tablet. O assistente nao iniciou captura.'
