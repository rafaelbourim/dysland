# Histórico do Dysland

As versões anteriores foram recuperadas do desenvolvimento local. Cada etiqueta corresponde a um snapshot de conteúdo recuperável feito no momento desta reconstrução, não a uma data de lançamento original. Nas três versões com fonte incompleta, a referência preserva a procedência do binário, mas a árvore Git naquele ponto ainda contém a última fonte completa disponível.

| Versão | Registro |
|:--|:--|
| 0.1 | Protótipo inicial da Ilha |
| 0.1.1 | Revisão do protótipo inicial |
| 0.2 | Evolução da interface e integração de mídia |
| 0.3 | Nova base do reprodutor da Ilha |
| 0.3.1 | Build de teste preservado, código completo indisponível |
| 0.3.2 | Atualização da Ilha preservada, código completo indisponível |
| 0.3.3 | Atalho da reprodução no Spotify, código completo indisponível |
| 0.3.4 | Letras sincronizadas em carrossel |
| 0.3.5 | Profundidade no carrossel e espaçamento das ações |
| 0.3.6 | Notificações com largura ajustada ao conteúdo |
| 0.3.7 | Desfoque aplicado aos próprios glifos |
| 0.3.8 | Fundo contínuo na cápsula |
| 0.3.9 | Player central enquanto as letras carregam |
| 0.4.0 | Busca de letras reconhece mais edições da faixa |
| 0.4.1 | Versos longos quebram sem reticências |
| 0.4.2 | Ilha mais larga com altura fixa |
| 0.4.3 | Trajetória contínua entre versos |
| 0.4.4 | Mais respiro na cápsula de notificação |
| 0.4.5 | Título de exibição preserva a grafia do player |
| 0.4.6 | Trajetória de notificação acompanha a expansão |
| 0.4.7 | Notificação sempre à direita e com alinhamento central |
| 0.4.8 | Início automático e preferência persistente |
| 0.4.9 | Temas claro, OLED e automático |
| 0.5.0 | Capa mais visível no modo claro |
| 0.5.1 | Identidade Dysland |
| 0.5.2 | Ícone minimalista aprovado |
| **0.5.3** | Nova tela inicial OLED: controles arredondados, organização mais simples e identidade aprovada mantida. É a versão de referência atual. |


## 0.5.7 (código 31): Dysland Tablet e Monitor USB

A Ilha Android passa a abrir o Monitor USB diretamente, sem etapa de detalhes depois do toque, com visor em tela cheia e adaptação de orientação quando aceita pelo driver. O host Windows independente passa a ficar em **windows/**, com assistente de primeiro pareamento, oferta em segundo plano e captura limitada à tela virtual selecionada. O código Android de referência foi movido para **android/**; os commits e tags anteriores continuam no Git. Este repositório não distribui as chaves nem recria assinaturas antigas.
