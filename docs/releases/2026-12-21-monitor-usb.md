# Atualização do Dysland PC e Tablet, dezembro de 2026

O Monitor USB usa Windows Graphics Capture, Direct3D 11 e codificação H.264 por hardware no Windows compatível. A captura se limita à tela virtual Amyuni verificada. A conexão continua por USB, com pareamento e autenticação; não abre acesso à rede local nem usa uma tela física como alternativa.

- Paisagem e retrato usam o modo nativo validado no Galaxy: 1920×1200 e 1200×1920. A troca envia um quadro-chave da nova orientação na mesma conexão. A imagem pode levar alguns segundos para preencher a tela após girar.
- O host cadastrado usa a mesma entrada na inicialização do Windows. No Android, se a Ilha estiver habilitada e autorizada, ela pode voltar após desbloquear; toque em **Monitor USB** para começar o vídeo. O vídeo não começa com o tablet bloqueado.
- A captura GPU é o padrão, sem cronômetro de demonstração e sem troca automática para GDI. É necessário um driver e um codificador por hardware compatíveis. A validação local foi feita com NVIDIA e não representa todos os adaptadores ou tablets.
- No Android 0.5.42, o aplicativo pode apresentar o último quadro mesmo quando a imagem para de mudar. O modo de baixa latência só é solicitado quando o codec informa suporte.

Instalação e diagnóstico: [Tablet](../../tablet/README.md), [Monitor USB](../../tablet/docs/tablet-monitor-usb.md) e [host GPU](../../tablet/windows/gpu/README.md). O driver externo, APKs, chaves de assinatura, certificados, logs e configurações de pareamento não fazem parte deste repositório.
