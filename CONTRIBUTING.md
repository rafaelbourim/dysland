# Como contribuir

**Encontrou um bug?** Abra uma Issue com a versão do Dysland, o modelo do tablet, a versão do Android ou da One UI e o menor caminho que reproduz o problema. Diga o que esperava que acontecesse e o que aconteceu. Se gravar a tela, use mídia e avisos fictícios ou oculte dados pessoais.

**Tem uma ideia?** Abra uma Issue descrevendo o que você quer conseguir fazer e por que o fluxo atual não resolve. Uma captura anotada ou um esboço já ajuda. Para alterações grandes, alinhe a ideia numa Issue antes do pull request.

**Quer mandar código?** Faça um fork, crie uma branch e mande um pull request para `main`. Mantenha a mudança pequena, linke a Issue, descreva como testou e separe o que passou no dispositivo, em emulação e o que ficou pendente. Para UI, inclua imagens quando possível e confira retrato e paisagem, tema claro e escuro e animações reduzidas, conforme o caso. As mudanças passam por revisão antes do merge.

Não adicione chaves de assinatura, APKs, arquivos de pareamento, letras de terceiros ou dumps do seu dispositivo. Não abra detalhes de uma vulnerabilidade em público: peça um canal de contato ou use **Report a vulnerability**, se estiver disponível.


O código Android atual está em **android/**, e o assistente de pareamento e host do Monitor USB estão em **windows/**. Os testes históricos em **tests/** servem de referência; o protocolo e os testes da versão atual estão em [Protocolo e testes](docs/tablet-protocolo-usb.md). Alterações de Ilha, Dock ou barra **no desktop Windows** pertencem ao [Dysland PC](https://github.com/rafaelbourim/dysland-pc), não ao host do Monitor.
