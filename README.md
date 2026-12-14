<p align="center"><img src="docs/images/icone.png" width="110" alt="Ícone do Dysland: cápsula aberta em marfim sobre grafite"></p>

# Dysland

Uma ilha dinâmica para tablets Android. A ideia é deixar música e notificações ao alcance de um toque, sem trocar de app.

**Versão de referência: 0.5.3. Projeto em desenvolvimento.** A tela inicial desta versão foi refeita com fundo OLED preto, controles arredondados e uma prévia interativa da Ilha. O ícone e o nome aprovados foram mantidos.

## A Ilha em uso

<p><img src="docs/images/ilha-recolhida.png" width="320" alt="Ilha recolhida com capa e título da faixa em reprodução"></p>

<p><img src="docs/images/ilha-expandida.png" width="612" alt="Ilha expandida com capa, controles de reprodução e três linhas de letra sincronizada"></p>

*Capturas da interface Android em ambiente de teste, com faixa, capa e letra fictícias.*

## Tela inicial

<p align="center"><img src="docs/images/tela-inicial.png" width="360" alt="Tela inicial do Dysland 0.5.3: fundo preto, prévia da Ilha e controles agrupados"></p>

*Captura da versão 0.5.3 renderizada em Android simulado, sem faixas nem notificações pessoais.*

## O que já tem

- **Reprodução:** título, capa, progresso e controles disponibilizados pelo player, sem sair da tela atual.
- **Letras sincronizadas:** carrossel vertical quando há uma letra compatível. A busca opcional usa o [LRCLIB](https://lrclib.net/docs); arquivos LRC locais também são aceitos.
- **Notificações:** cápsula discreta à direita da Ilha. O conteúdo só aparece ao tocar, com o aparelho desbloqueado e a permissão adequada.
- **Aparência:** claro, escuro OLED ou tema do sistema, com uma borda fina para distinguir a cápsula do fundo.
- **Inicialização:** opção de manter a Ilha ativa após reiniciar, a partir do primeiro desbloqueio, quando o Android permitir. É possível desativar pelo app.

## O que vem pela frente

O **monitor do PC** ainda é experimental. A tela de conexão já existe, mas usar o tablet como extensão real do Windows ainda depende da criação da tela virtual no PC e de validação de ponta a ponta. A 0.5.3 **não** promete essa função pronta.

Também estamos refinando a fluidez, o comportamento em diferentes telas e a cobertura da busca de letras. Sem data prometida para as próximas funções.

## Compilar

O código usa Java e as APIs nativas do Android, com alvo Android 15 (API 35) e mínimo Android 11 (API 30). Para compilar localmente: Android SDK com plataforma API 35, Build Tools 35.0.0, Java, Eclipse ECJ e `zip`.

```sh
export ANDROID_SDK_ROOT=/caminho/android-sdk
export ECJ_JAR=/caminho/ecj.jar
bash scripts/build-unsigned.sh
```

A saída é um APK **sem assinatura** para desenvolvimento. Assine com sua própria chave para instalar. Builds assinadas com outra chave não substituem uma instalação já assinada. SDK, chaves, APKs e dados de pareamento não fazem parte do repositório.

## Histórico e contribuições

O [histórico](docs/HISTORICO.md) distingue os snapshots de código recuperados das três versões antigas que só foram preservadas em binário. O desenvolvimento inicial aparece com o nome Luma Pad.

Bugs e ideias podem ir para [Issues](https://github.com/rafaelbourim/dysland/issues). Para código, veja o [guia de contribuição](CONTRIBUTING.md) e abra um pull request. A licença de distribuição ainda não foi definida.
