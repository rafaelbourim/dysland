# Monitor USB: arquitetura, limites e testes

## Caminho dos dados

1. A oferta do Windows é específica ao dispositivo autorizado pelo ADB por cabo. O host não cria autorização ADB, não abre portas de firewall e não escuta na LAN. O listener nasce em loopback Windows com porta volátil e recebe uma conexão pelo redirecionamento USB local do ADB.
2. O receptor Android aceita apenas a chamada explícita protegida por `android.permission.DUMP`, valida os campos e mantém a oferta temporária em memória. O Android não abre a atividade de vídeo ao receber a oferta. Tocar em **Monitor** na Ilha valida essa intenção e inicia a sessão.
3. O cliente verifica a impressão digital TLS oferecida e a sessão prova que possui o material secreto por desafio HMAC. Um cliente incompatível, com segredo incorreto ou sem confirmação não obtém acesso à captura. O segredo expira e não deve ser impresso ou salvo para diagnóstico.
4. O Windows exige exatamente uma saída virtual Amyuni aprovada, não espelhada, pelo caminho do dispositivo, identidade do adaptador e do alvo, modo e topologia. Captura apenas o DC do alvo, sem fallback para o desktop ou monitor físico. Modo e identidade são revalidados durante a sessão, inclusive antes da entrega de um quadro.
5. A orientação é negociada só para clientes USB compatíveis. O host fecha a fonte e o encoder antigos antes de trocar o modo da saída autorizada, valida novamente a geometria e não reposiciona outros monitores. Se a troca segura falhar, mantém o último modo só quando ele ainda puder ser provado.
6. O vídeo usa NV12 e H.264 pelo Media Foundation, com encoder persistente por geometria, recuperação por IDR e parâmetros SPS/PPS, uma operação de envio por vez e atraso limitado no socket. O cursor é composto apenas quando está dentro da tela virtual; não existe injeção de entrada. Metas de cadência dependem da máquina e não são garantia de latência fim a fim.

A autorização de depuração do Android confere acesso significativo ao PC autorizado. Prefira cabo dedicado e um computador próprio e confiável. A exclusão do pareamento Dysland é diferente de revogar o ADB no Android. O helper Windows não lê fotos, arquivos ou outras telas do tablet. A captura do monitor pode incluir qualquer janela que você conscientemente deixe na tela virtual, portanto não arraste conteúdo privado para ela quando não quiser exibi-lo.

## Onde está o código

- Android: `android/src/com/bourim/lumapad/UsbMonitorOfferReceiver.java` e Ilha; `android/src/app/luma/remote/` para protocolo, sessão e decodificação.
- Windows: `dysland_usb_offer.pyw` oferece a sessão passivamente; `dysland_usb.py` valida a conexão local; `amyuni_provenance.py`, `display_inventory.py` e `adaptive_orientation.py` verificam o destino; `active_session.py`, `gdi_display_source.py`, `fast_nv12.py` e `mf_h264_encoder.py` transformam os quadros.

## Validação sem dispositivo e sem captura real

A partir de `windows/`, com Python x64 e OpenSSL oficial:

```powershell
.\setup.ps1 -Mode BuildOnly
$env:DYSLAND_TEST_OPENSSL = 'C:\Program Files\Git\usr\bin\openssl.exe'
python -B .\test_dysland_usb_entry.py .
python -B .\test_rotate_usb_protocol.py .
python -B .\test_adaptive_orientation.py .
python -B .\test_mf_h264_encoder.py
python -B -m unittest -v test_gdi_display_source test_monitor_pair_v2
```

Os testes acima usam loopback local e geram os próprios pixels em memória; simulações de modo não reorganizam suas telas. Algumas verificações exercitam apenas inventário de displays em modo leitura. O build Android fica em [Android](tablet-android.md). Um teste real adicional exige o tablet, uma tela virtual e toque deliberado do dono. Esses fixtures não certificam a apresentação em hardware ou FPS pelo cabo.
