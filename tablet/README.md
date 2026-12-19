# Dysland Tablet

Ilha dinâmica para Android. Controle a música, acompanhe a letra e consulte notificações sem sair do aplicativo que já está usando. Em um Windows compatível, o modo **Monitor** também pode transformar o tablet em uma extensão do desktop pelo cabo USB, usando exclusivamente uma tela virtual dedicada.

**Versão Android deste código:** 0.5.39 (58). O nome visível no Android é **Dysland**. O monitor USB é experimental. O [Dysland PC](../pc/README.md) está no mesmo repositório, mas a instalação continua independente. Esta versão inclui teclado e touchpad USB, ações da Ilha, assistente e melhorias de mídia. O modo Galaxy → PC da instalação de desenvolvimento depende de uma ponte e pareamento local que ainda não fazem parte do instalador público; o modo não é ativado no APK compilado deste checkout.

| O que você quer fazer | Guia |
| --- | --- |
| Compilar, assinar e instalar o app Android | [Android: do código ao APK](docs/tablet-android.md) |
| Configurar o tablet como monitor auxiliar | [Windows: primeiro pareamento, uso e remoção](docs/tablet-monitor-usb.md) |
| Entender segurança, arquitetura e diagnóstico | [Protocolo e testes](docs/tablet-protocolo-usb.md) |

## Capturas

As imagens abaixo são da interface Android **0.5.3**, em ambiente de teste com faixa, capa e letra fictícias. Elas mostram a Ilha e a configuração inicial, não o visor USB da versão 0.5.7.

### Ilha recolhida e expandida

<p><img src="docs/images/ilha-recolhida.png" width="280" alt="Ilha recolhida com a capa e o título de uma faixa fictícia"></p>
<p><img src="docs/images/ilha-expandida.png" width="612" alt="Ilha expandida com controles de reprodução e três linhas de letra sincronizada"></p>

### Tela inicial

<p><img src="docs/images/tela-inicial.png" width="360" alt="Tela inicial do Dysland Tablet com prévia da Ilha, preferências e atalho Monitor do PC"></p>

## O que já tem

- **Ilha:** cápsula flutuante com título, capa, progresso e controles compatíveis com o player. Temas claro, escuro OLED e do sistema. A abertura automática após reiniciar é opcional e depende das permissões e da política do Android.
- **Letras sincronizadas:** letras LRC locais e busca opcional no [LRCLIB](https://lrclib.net/). A busca envia os dados da faixa necessários ao provedor; ela não faz parte da conexão USB do monitor.
- **Notificações:** cápsula separada, com acesso opcional e abertura explícita em aparelho desbloqueado.
- **Monitor auxiliar USB:** oferta local no Windows após o primeiro pareamento; o vídeo começa pelo botão **Monitor** da Ilha. Exibe o conteúdo da tela virtual, o cursor sobre ela e adapta a orientação quando a combinação tablet/driver aceita a resolução. Não envia toque, teclado ou caneta ao Windows.

## Primeiro uso do monitor

1. Instale e abra o Dysland no tablet. Habilite a Ilha e a permissão de sobreposição.
2. Prepare o monitor virtual independente no Windows e as dependências indicadas no [guia](docs/tablet-monitor-usb.md).
3. Rode `windows/setup.ps1`. Com o tablet ligado por cabo de dados, aprove a depuração USB no Android e confirme o tablet reconhecido pelo assistente. Não há código ou porta para digitar.
4. Nos usos seguintes, conecte o cabo e toque em **Monitor** na Ilha. O host retorna ao estado de espera quando a sessão acaba. Não é preciso abrir o Dysland PC.

A velocidade e a nitidez variam conforme máquina, driver, resolução, cabo e decodificador. Não é uma promessa de FPS ou suporte universal. O Windows não recorre a um monitor físico se a tela virtual não puder ser comprovada.

## Código, histórico e distribuição

`android/` guarda o código de referência Android, o Manifesto, os recursos e o script de compilação. `windows/` guarda o host USB em Python, o conversor NV12 em C# e os testes. Drivers, APKs, binários de dependências, chaves e dados de pareamento não são incluídos.

O histórico anterior do projeto aparece também sob o nome **Luma Pad**. Use o histórico Git para versões antigas; os builds e as assinaturas antigas não são recriados pelo código atual. Erros e ideias podem ser enviados por [Issues](https://github.com/rafaelbourim/dysland/issues). O Dysland é distribuído sob a [licença MIT](LICENSE). Dependências externas mantêm seus próprios termos.


Veja também o [histórico preservado](docs/HISTORICO.md), o [guia de contribuição](CONTRIBUTING.md) e as [regras de versão](docs/VERSOES.md).
