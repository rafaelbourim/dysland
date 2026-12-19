# Mostrar o Galaxy no PC (USB, experimental)

Este modo é o inverso de **Monitor do PC**. O Android fornece a segunda tela,
e o Windows exibe só essa tela em uma janela Full HD do scrcpy. Mouse e teclado
que já estão conectados ao Galaxy continuam sob controle do Android; a conexão
não envia comandos de entrada do Windows ao Galaxy.

## Requisitos

- Windows 11 x64, Python 3.13 x64, na sessão normal do usuário.
- Uma pasta do scrcpy para Windows com `scrcpy.exe` e `adb.exe` e suporte à
  opção `--display-id`. Use uma distribuição oficial do projeto scrcpy.
- Galaxy compatível com DeX e topologia de telas do Android 16, cabo USB de dados
  e autorização de depuração USB concedida ao seu próprio PC. O suporte varia
  entre versões do One UI. Não use ADB por Wi-Fi para este fluxo.
- Dysland Tablet 0.5.40 ou posterior, compilado e assinado com sua própria chave.
  A chave de assinatura não é incluída. Para atualizar um APK existente sem
  apagar o app, use a mesma chave da instalação anterior.

## Primeiro uso

Abra o Dysland Tablet pelo menos uma vez no Galaxy. Na pasta
`tablet/windows/reverse`, em um PowerShell:

```powershell
py -3.13 -m venv .venv
.\.venv\Scripts\python.exe -m pip install PySide6-Essentials==6.12.0
.\build-helpers.ps1 -Sdk $env:ANDROID_HOME -Jdk $env:JAVA_HOME
.\.venv\Scripts\python.exe -B .\bridge.py pair --scrcpy-dir 'C:\Apps\scrcpy'
.\.venv\Scripts\python.exe -B .\bridge.py serve
```

Aponte o comando de pareamento para a pasta real do scrcpy. O Android SDK deve
conter a plataforma 35 e Build Tools 35.0.0; o compilador é o JDK 17 ou posterior.
Os dois auxiliares são compilados do código-fonte, sem baixar JARs prontos.

Com DeX ativo, expanda a Ilha do Galaxy e toque em **Mostrar Galaxy no Windows**.
A engrenagem do visor muda a posição relativa da segunda tela e a escala; o
perfil inicial é 1920 × 1080, H.264 a 20 Mb/s solicitados e escala 1:1.
Retrato e outros modelos são experimentais. Feche pelo menu **Desconectar
segunda tela** antes de trocar de dispositivo. O modo não apossa de uma tela
simulada que já esteja em uso.

### Iniciar junto com o Windows (opcional)

Encerre a ponte de teste antes de registrar o atalho:

```powershell
.\startup.ps1 -Pythonw '.\.venv\Scripts\pythonw.exe'
```

O atalho inicia somente a escuta local; a transmissão exige tocar no botão no
Galaxy. Sem USB, a ponte espera a reconexão. Não executa comandos do Android
quando o cabo estiver conectado a outro aparelho.

### Remover

Feche o visor, encerre a ponte e, com o Galaxy ainda conectado, rode
`.\.venv\Scripts\python.exe -B .\bridge.py forget`. Remova o atalho com
`.\startup.ps1 -Remove`. Desative a depuração USB no Galaxy se não precisar
dela para outras tarefas.

## Privacidade e verificação

A ponte escuta apenas em `127.0.0.1:39084` e usa ADB reverse no Galaxy USB
autorizado. Cada pareamento gera sua própria chave local, não registrada em
logs nem presente no código. A ponte não aceita origem de navegador, comandos
genéricos, transferência de arquivos ou controle da área de transferência.
O visor não tem áudio nem controle remoto do Windows. Não conceda depuração
USB a computadores ou contas em que você não confia.

Os testes da ponte cobrem requisições autenticadas, rejeição de origens web,
USB ausente e rotas conflitantes. Eles não substituem um teste do DeX em
hardware para conferir arraste e reconexão.
