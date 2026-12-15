# Versões do Dysland Tablet

Este repositório entrega duas peças que trabalham juntas: o app Android e o host de Monitor USB para Windows. O [Dysland PC](https://github.com/rafaelbourim/dysland-pc), que oferece a interface de desktop, tem repositório e versões próprios e não é exigido pelo Monitor.

- **0.5.7 (versionCode 31):** código Android de referência e host Windows compatível, com pareamento assistido, conexão pela Ilha, cursor, tela cheia e orientação. O host é compilado e configurado no PC a partir de `windows/`. Este snapshot não distribui um APK assinado nem contém dados de pareamento.
- **0.5.3 e anteriores:** preservadas nas tags e commits originais. Para atualizar no Android sem perder dados é necessário manter o identificador de pacote e a chave da instalação anterior; uma assinatura diferente não a substitui.

## Como atualizar

1. Para mudanças de app ou de Monitor USB, altere este repositório. Se mudar o protocolo, atualize Android e host juntos ou documente a compatibilidade com versões anteriores.
2. Compile o APK sem assinatura e execute os testes do host sem capturar a tela. Valide instalação, primeiro pareamento, reconexão e rotação em hardware quando disponíveis; diferencie os resultados no changelog.
3. Mantenha `versionName`, `versionCode`, o README e a tag coerentes. Não inclua chaves, APKs gerados, logs, dependências locais, registros de dispositivos, ferramentas SDK ou drivers.
4. Para a interface de desktop independente, publique as alterações no repositório do Dysland PC e use as versões daquele projeto.
