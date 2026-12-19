# Versões e compatibilidade

Dysland é o nome do ecossistema. **Dysland PC** é o ambiente de desktop para Windows; **[Dysland Tablet](https://github.com/rafaelbourim/dysland)** é a Ilha para Android. O componente Windows que transforma o tablet em monitor auxiliar está **no repositório do tablet**, e não depende deste app.

## Versão de referência

- **Dysland PC 2026.12.14**: primeiro snapshot Windows publicado com este nome. A data identifica a revisão-base do antigo Luma Desktop, não uma versão do Android.
- **Dysland Tablet 0.5.7**: linha Android correspondente à configuração documentada neste momento. O app de desktop não é instalado junto e não precisa ter a mesma versão.
- O driver virtual, o ADB e as credenciais de pareamento têm ciclo próprio. Não fazem parte dos commits deste repositório.

## Atualizar sem misturar os projetos

1. Em mudanças no Dock, Ilha ou barra do Windows, altere este repositório.
2. Em mudanças no Android, na associação USB ou na captura/rotação do monitor auxiliar, altere o repositório do Tablet.
3. Antes de marcar versão, execute os testes indicados no README e registre o que foi verificado em Windows real, em simulação ou não verificado.
4. Atualize `VERSION`, o README e a tag correspondente apenas do projeto alterado. Se a mudança atravessar os dois projetos, referencie o commit ou a tag do outro lado sem exigir instalação conjunta.
5. Não adicione chaves, logs reais, configurações de conta, artefatos de build ou dependências redistribuídas sem revisão de licença.

Para preparar atualizações locais, faça um commit em sua branch e revise o diff antes de publicar. Não é necessário substituir os dados em `%LOCALAPPDATA%\DyslandPC` a cada mudança de código.
