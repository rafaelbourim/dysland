# Android: do código ao APK

O app usa Java e APIs nativas. O mínimo é Android 11 (API 30); o alvo é Android 15 (API 35). O pacote atual é `com.bourim.dysland.usb`, código de versão `31`, nome de versão `0.5.7`. Os nomes internos históricos `com.bourim.lumapad.*` são nomes de classes, não o identificador instalável desta variante.

## 1. Instale as ferramentas

- JDK 17 x64 (por exemplo, [Eclipse Temurin](https://adoptium.net/temurin/releases/?version=17)).
- [Android SDK Command-line Tools](https://developer.android.com/studio#command-line-tools-only). No SDK Manager, instale `platforms;android-35`, `build-tools;35.0.0` e `platform-tools`.
- PowerShell no Windows, ambiente verificado para o script abaixo. Não é necessário Gradle, Maven, emulador ou conta Google para compilar. As ferramentas devem ser instaladas de fonte oficial e as licenças aceitas no SDK Manager.

Com o `sdkmanager` oficial já instalado e seu diretório no PATH:

```powershell
sdkmanager --licenses
sdkmanager "platforms;android-35" "build-tools;35.0.0" "platform-tools"
```

## 2. Compile no clone

Na raiz do repositório:

```powershell
$env:ANDROID_HOME = 'C:\caminho\Android\Sdk'
$env:JAVA_HOME = 'C:\caminho\jdk-17'
.\android\build.ps1
```

O script usa AAPT2 para recursos, Javac para Java 8, D8 para bytecode Android e zipalign para alinhar o APK. A saída é `android/build/Dysland-Tablet-unsigned.apk`. Use `-Sdk` e `-Jdk` para caminhos explícitos e `-OutDir` para colocar o build fora do clone. Não tente instalar o APK sem assinatura. O build é repetível a partir das versões declaradas, sem garantia de identidade binária entre duas compilações.

## 3. Assine sem expor a chave

Para uma primeira instalação própria, crie uma chave fora do repositório e guarde uma cópia segura:

```powershell
& "$env:JAVA_HOME\bin\keytool.exe" -genkeypair -keystore "$HOME\dysland-dev.p12" -storetype PKCS12 -alias dysland-dev -keyalg RSA -keysize 2048 -validity 3650
$apkSigner = "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat"
& $apkSigner sign --ks "$HOME\dysland-dev.p12" --ks-key-alias dysland-dev --out .\android\build\Dysland-Tablet.apk .\android\build\Dysland-Tablet-unsigned.apk
& $apkSigner verify --verbose --print-certs .\android\build\Dysland-Tablet.apk
```

Use os prompts da ferramenta para a senha; não a escreva no comando, no Git ou num arquivo de exemplo. Em outro computador, você precisa da **mesma chave** para atualizar sua instalação. Nenhuma chave do projeto acompanha este código.

## 4. Instale ou atualize

1. No Android, habilite Opções do desenvolvedor e Depuração USB. Conecte com um cabo de dados. Aceite a impressão digital de depuração **apenas do computador em que confia**.
2. No Windows:
   ```powershell
   $adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
   & $adb devices
   & $adb -d install -r .\android\build\Dysland-Tablet.apk
   ```
3. Abra **Dysland**. Ative a Ilha no app e, solicitado, permita sobreposição. Ative acesso a notificações apenas se quiser esse recurso. A política de bateria pode restringir a Ilha após reinício; consulte as configurações normais do Android, sem afrouxar perfis corporativos.

| Situação | O que fazer |
| --- | --- |
| Mesma variante USB, mesma chave e versão igual/superior | `adb -d install -r` mantém os dados dessa variante. |
| Mesma variante USB, mas chave diferente | O Android deve rejeitar a atualização. Use a chave correspondente; se indisponível, reinstalar com a própria chave é uma escolha manual que apaga os dados da variante removida. |
| Dysland antigo 0.5.3 (`com.bourim.lumapad`) | É outro identificador. A instalação USB pode coexistir com ele; não é atualização em cima do antigo. Use só uma Ilha ativa para evitar ambiguidade. |
| Versão instalada tem versionCode superior | Não force downgrade. Compile uma atualização com versão adequada, ou faça uma reinstalação explícita ciente da perda de dados. |
| Verificação do APK falha | Não instale. Refaça o build/alinhamento/assinatura e confirme com `apksigner verify`. |

Não publique APK assinado com chave de teste como atualização de uma instalação de terceiros. Se a versão antiga só existe como binário, este snapshot não recupera sua assinatura nem seu código integral.
