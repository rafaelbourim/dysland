# Windows: parear e usar o Monitor USB

O companheiro Windows deste repositório é separado do **Dysland PC**. Ele prepara uma oferta de vídeo autenticada em USB. O toque em **Monitor** na Ilha é quem inicia a reprodução do monitor virtual; o assistente não inicia captura.

## Antes da primeira vez

1. Instale no Android o [Dysland Tablet 0.5.7 (31) ou posterior compatível](tablet-android.md) e habilite a Ilha no app.
2. No Windows x64, instale [Python x64 3.11 ou superior](https://www.python.org/downloads/windows/), [ADB do Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) e OpenSSL (por exemplo, o incluído no [Git para Windows](https://git-scm.com/download/win)). Use os instaladores oficiais e mantenha o Windows Media Foundation e o .NET Framework x64 habilitados. Em edições Windows N, a Media Feature Pack pode ser necessária. Não são necessários pacotes do pip.
3. Instale **separadamente** o driver de **tela virtual estendida usbmmidd** da [Amyuni](https://www.amyuni.com/en/desktop-editions/usb-mobile-monitor/learn-more), seguindo o [tópico indicado pela fornecedora](https://www.amyuni.com/forum/viewtopic.php?f=31&t=3030). Não confunda com o driver ADB do tablet ou com o app Android USB Mobile Monitor da Amyuni, que não é necessário para este projeto. Use apenas o pacote vindo da fornecedora, mantenha as verificações de assinatura do Windows e aceite elevação só para o instalador legítimo que você deliberadamente escolheu. O Dysland **não** baixa, instala ou redistribui componentes Amyuni.
4. Nas configurações do Windows, escolha **Estender** a saída virtual, não Duplicar. Disponibilize uma única tela virtual Amyuni, sem clones nem sobreposição com o retângulo das outras telas. O host deste snapshot só aceita o driver instalado usbmmidd **2.0.0.1** com o INF aprovado; outra revisão falha de modo seguro. Se a fornecedora não disponibilizar a revisão compatível, não desative a verificação nem substitua a captura por outro monitor. Abra uma issue para adicionar suporte comprovado ao driver.
5. Use um cabo USB de dados. No Android, ative Depuração USB e confirme a chave do seu PC. Se for seu PC e você confiar nele, a caixa “Sempre permitir deste computador” evita repetir essa etapa. Caso o ADB ainda não veja o tablet, siga [os drivers USB do fabricante listados pelo Android](https://developer.android.com/studio/run/oem-usb); o driver OEM de depuração e a saída virtual são coisas diferentes.

## Assistente de primeiro pareamento

Abra **Parear.cmd** na pasta **windows**. Se preferir usar o terminal, na raiz do clone execute:

```powershell
.\windows\setup.ps1
```

Se os executáveis não tiverem sido encontrados, indique os caminhos das cópias oficiais, por exemplo:

```powershell
.\windows\setup.ps1 -Python 'C:\caminho\python.exe' -Adb 'C:\Android\platform-tools\adb.exe' -OpenSsl 'C:\Program Files\Git\usr\bin\openssl.exe'
```

O assistente mostra o que fazer no tablet, espera pelo cabo e pela autorização, recusa múltiplos dispositivos USB, verifica o receptor Android e a prova da tela Amyuni. Quando mostra o modelo do tablet e os últimos quatro caracteres do identificador USB, confira que é o seu. Confirme apenas se quiser que este PC lembre **aquele tablet**. Não existe token ou porta para digitar. O host roda apenas na sessão do usuário; não instala serviço de sistema nem exige administrador para o pareamento. Nenhuma captura é iniciada nessa etapa.

Se um host Dysland estiver rodando de uma pasta antiga, encerre-o normalmente antes de migrar. Não rode duas cópias. Mantenha o clone em uma pasta local estável, não em uma pasta sincronizada que será publicada. O atalho local depende dela. Use o fluxo padrão de aprovação da política de execução da sua máquina; o projeto não pede para desativar proteções.

## Uso diário

Conecte o cabo. Depois que o Windows e o Android reconhecerem o dispositivo, toque em **Monitor** na Ilha do tablet. A tela virtual pode mudar orientação junto com o Android quando os modos corretos existem. Arraste para ela apenas a janela que quer exibir. O cursor do Windows aparece quando está dentro dessa tela. A conexão é somente leitura: toque e caneta no Android não controlam o Windows.

Feche o visor ou desconecte o cabo para encerrar. Não há duração fixa para a transmissão. O host também interrompe ao bloquear o Windows, perder a sessão, detectar mudança inesperada de topologia ou deixar de comprovar a identidade da saída virtual. Ao fim normal, o modo anterior só é restaurado se o host ainda provar que a saída continua sendo a mesma e não foi mudada por outro programa.

## Diagnóstico

```powershell
.\windows\setup.ps1 -Mode Status
```

- **Sem tablet autorizado:** confira aviso de depuração no Android desbloqueado, cabo de dados, porta USB e driver OEM. Desconecte outros aparelhos USB. `adb devices -l` é só para diagnóstico local; ele pode mostrar o identificador completo do dispositivo. Não poste sua saída integral.
- **Tablet reconhecido, receptor ausente:** confira a variante `com.bourim.dysland.usb`, versão mínima 31 e assinatura do APK.
- **Tela virtual não comprovada:** confirme Estender, a versão assinada aceita do Amyuni e apenas uma saída independente. As telas físicas não são alternativas.
- **Esperando / `waiting`:** a Ilha pode receber uma oferta temporária silenciosa. Desbloqueie o tablet e toque em Monitor; não é preciso abrir um lançador no PC.
- **`accepted`:** o toque gerou uma sessão autenticada. `stream_timing` mostra FPS de quadros enviados, não FPS apresentados pelo tablet. O log local contém apenas estados e medidas resumidas; não armazena vídeo. Se persistir lentidão, informe orientação, modelo do tablet e a faixa de FPS, sem postar dados da sessão.
- **`orientation_rejected`:** o modo foi mantido se ainda verificável. Verifique se o Windows oferece a resolução naquela orientação e se a saída virtual pode crescer sem invadir uma tela física.
- **Sem imagem:** feche o visor, confirme que o Windows e o tablet estão desbloqueados, verifique o cabo e toque de novo. Não abra portas, não desligue TLS e não use modo LAN como solução.

## Retirar o pareamento ou trocar de PC

1. Feche o Monitor no tablet, então execute `.\windows\setup.ps1 -Mode Forget` neste clone. Confirme. Isso deixa a oferta desabilitada, retira o atalho deste clone e apaga somente a associação local. Espere o host encerrar; a limpeza de um túnel só age sobre a porta que o próprio host prova ter aberto.
2. No Android, use as permissões de Depuração USB para revogar computadores antigos caso queira. Isto pode afetar outras conexões ADB autorizadas. Não remova drivers ou outros aplicativos só para trocar de PC.
3. No computador novo, repita o assistente após preparar o driver e instalar as dependências oficiais. Não copie `usb-settings/` de outro PC.
4. Para voltar a configurar no mesmo clone, espere o host antigo encerrar e execute o assistente novamente. O instalador é opt-in: somente a sua confirmação restaura a inicialização automática.

## Compilar sem conectar um dispositivo

```powershell
.\windows\setup.ps1 -Mode BuildOnly -Python 'C:\caminho\python.exe'
```

Isso compila, com o compilador do .NET Framework, o conversor NV12 de `GdiNv12ConvertAdaptive.cs` e registra localmente o seu SHA-256. A checagem vincula o runtime ao binário gerado nessa cópia; não substitui a verificação de origem do checkout, do compilador ou do Windows. Não publique o EXE nem o arquivo SHA-256 gerado. O projeto reconhece a dependência externa do driver da Amyuni Technologies, que mantém titularidade e seus próprios termos.
