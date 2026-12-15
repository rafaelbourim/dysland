# Dysland PC

Ambiente de desktop para Windows com Ilha, Dock e barra superior. É a continuação do Luma Desktop, agora com o nome público Dysland PC. O [Dysland Tablet](https://github.com/rafaelbourim/dysland) é um projeto separado. Este clone não instala, captura nem transmite para o Galaxy.

## Capturas

Interface renderizada pelo **Dysland PC** com dados simulados. Nenhuma janela da área de trabalho pessoal foi capturada.

### Ilha · reprodução expandida

<p><img src="docs/images/ilha-midia.png" width="744" alt="Ilha expandida com capa de faixa fictícia, barra de progresso e controles de mídia"></p>

### Central de Controle

<p><img src="docs/images/central-controle.png" width="450" alt="Central de Controle com cartões de rede, Bluetooth, reprodução, tela e som"></p>

### Dock

<p><img src="docs/images/dock.png" width="450" alt="Dock com os atalhos Iniciar, Explorador, Aplicativos, Busca e Downloads"></p>

## Linha base

**2026.12.14** identifica a instalação Windows consolidada com correções locais da noite de 14/12, horário de Brasília. Não representa um histórico de versões publicadas. O clone não inclui dados do usuário, drivers, runtimes, prompts, Lousa, wallpaper nem servidor de Monitor USB.

| Componente | O que está nesta base |
|---|---|
| Ilha | Abertura e fechamento animados, áreas de mídia, temporizadores, letras, equalizador e superfícies de agenda/arquivos. A IA não vem conectada. |
| Dock | Janelas, fixação, miniaturas, agrupamento, busca, animação ao passar o mouse e recolhimento na borda. O botão Iniciar depende do Explorer e do estado da barra nativa. |
| Barra superior | Só nas telas secundárias. Reserva espaço para não cobrir menus de aplicativos e libera essa área na saída. A Central de Controle não tem placa externa; cada módulo mantém seu material. |
| Mídia | Sessões do Windows via WinRT. Cada comando depende do player escolhido. Não há OAuth ou biblioteca Spotify remota neste clone. |
| Letras | Consulta ao LRCLIB quando solicitada. Envia os metadados da faixa para tentar identificá-la; a disponibilidade depende da fonte. |
| Áudio | Mixer local e perfis de equalização. Equalizer APO é opcional, externo e não instalado pelo projeto. |
| Agenda e arquivos | Componentes locais. Não há credenciais, agenda Google integrada nem dados de outra instalação. |

## Instalação

Windows 11 x64 em sessão Explorer desbloqueada, CPython **3.13 x64**. No PowerShell, na pasta do clone:

    py -3.13 -m venv .venv
    .\.venv\Scripts\python.exe -m pip install -r requirements-windows.txt
    .\.venv\Scripts\python.exe -B .\DyslandPC.pyw --check
    .\.venv\Scripts\pythonw.exe -B .\DyslandPC.pyw

O pré-teste executa Qt offscreen com dados sintéticos, sem registrar barras. Não rode simultaneamente com outra instalação do Dysland/Luma. Logs e configurações ficam no Windows em %LOCALAPPDATA%\DyslandPC. Para encerrar a execução atual, use **Encerrar Dysland PC** na bandeja.

### Inicialização automática (opcional)

    powershell -NoProfile -ExecutionPolicy Bypass -File .\Inicio-Automatico.ps1

O script cria apenas um atalho no Startup do usuário atual, não um serviço. Para tirar o atalho sem apagar dados, use o script com -Remover.

### Barra nativa (opcional)

Por padrão o Dysland **não oculta a barra nativa**. Para optar explicitamente, passe --hide-taskbar ao iniciar o app ou -OcultarBarraWindows ao script de Startup. O guard só atua sobre janelas de barra do Explorer durante a vida do app, e tenta restaurar as janelas ao sair. Ctrl+Alt+Shift+T alterna a visibilidade. Restauração manual:

    .\.venv\Scripts\python.exe -B .\TaskbarGuard.pyw --restore

### Equalizer APO (opcional)

Com o APO instalado à parte e configurado somente para a saída de áudio desejada, crie config\DyslandPC\profiles.txt na instalação do APO e inclua Include: DyslandPC\profiles.txt no config.txt. O programa atualiza só o arquivo dedicado. Se não houver include, permissão de escrita ou saída ativa, o perfil continua local. Remova o include para desligar; não é necessário ativar captura de microfone.

## Desenvolvimento e testes

    .\.venv\Scripts\python.exe -B .\DyslandPC.pyw --check
    .\.venv\Scripts\python.exe -B .\tests\test_dock_motion.py
    .\.venv\Scripts\python.exe -B .\tests\test-center-edge.py

Os testes exercitam dois monitores sintéticos, retração, retorno, reversão, redução de movimento, centralização dos olhos e a geometria da Ilha ao abrir. Integração com Explorer, drivers e mídia requer verificação em uma sessão real Windows.

- **app/island/**: estado e componentes QML da Ilha, reprodução, letras e áudio.
- **app/Dock-Port/**: Dock, identidade das janelas, animação e fixação.
- **app/topbar/**: barra, reserva nativa de área e Central.
- **app/search/**: catálogo local.
- **app/conversa/**: formatação e transporte local de ensaio, sem IA conectada.
- **DyslandPC.pyw**, **TaskbarGuard.pyw**: entrada de sessão e guard opcional.

## Atualizações

Consulte [versões e compatibilidade](docs/VERSOES.md) para saber onde entra cada mudança e como atualizar os dois projetos sem acoplar os lançamentos.

## Componentes e licença

A interface usa Segoe UI do próprio Windows. Qt/PySide6 e WinRT são instalados separadamente, via pip, sob as licenças dos respectivos projetos. Este clone usa o material de vidro em QML; o shader de transição da capa vem acompanhado da fonte GLSL. Não distribui Inter, binários do Qt ou o shader de vidro sem fonte rastreada. **Nenhuma licença de código próprio foi declarada**; publicação não concede, por si só, direitos de redistribuição.
