# MangaTranslate — protótipo Android com modo ao vivo

## O que esta revisão acrescenta
- Solicitação de autorização oficial de compartilhamento de tela do Android.
- Serviço em primeiro plano do tipo `mediaProjection`.
- Captura periódica da tela (aprox. a cada 1,8 s), sem exigir que o usuário selecione cada imagem.
- OCR de inglês/alfabeto latino e japonês com ML Kit.
- Tradução dos blocos reconhecidos para português.
- Camada visual não clicável sobre outros aplicativos, desenhando a tradução nas posições detectadas.
- Mantém também a opção de traduzir uma imagem escolhida da galeria.

## Limitações importantes do protótipo
- Não é uma tradução perfeita nem instantânea quadro a quadro: captura em intervalos para reduzir consumo de bateria e aquecimento.
- A cobertura do texto é feita com caixas brancas. Em balões claros costuma ficar mais legível; em arte detalhada ou fundos coloridos pode cobrir partes do desenho.
- A posição e a escala podem variar conforme barras do sistema, rotação e densidade de tela. É necessário testar no aparelho.
- Em alguns aplicativos, especialmente os que usam `FLAG_SECURE` ou conteúdo protegido, o Android bloqueia a captura. Não há como contornar legitimamente essa restrição.
- Alguns aparelhos podem restringir captura em segundo plano ou sobreposição; o Android sempre pede consentimento.
- Modelos de tradução precisam ser baixados na primeira utilização e consomem armazenamento.
- Este é código-fonte de protótipo; não foi compilado/testado num aparelho físico e não é APK pronto.

## Compilar
Abra a pasta no Android Studio, sincronize o Gradle e use Build > Build APK(s).


## Notificação persistente
Enquanto a tradução da tela estiver ativa, o Android exibe uma notificação contínua:
- Título: "MangaTranslate está sendo usado".
- Texto: informa que a tradução de tela está ativa e os idiomas.
- Ação "Parar tradução": encerra o serviço de captura e remove a sobreposição.
A notificação é necessária para deixar claro que o compartilhamento de tela está ativo.

## Gerar o APK automaticamente (GitHub Actions)

Este projeto inclui o workflow `.github/workflows/android.yml`. Ele compila o APK na nuvem, sem precisar instalar Android Studio no computador.

1. Extraia o ZIP do projeto.
2. No GitHub, crie um repositório novo (pode ser privado).
3. Envie **todo o conteúdo da pasta `MangaTranslate`** para a raiz do repositório, incluindo a pasta oculta `.github`.
4. Abra a aba **Actions** do repositório.
5. Se aparecer a opção, confirme **I understand my workflows, go ahead and enable them**.
6. Selecione **Build Android APK** e clique em **Run workflow**. Um envio de código para `main` ou `master` também inicia a compilação automaticamente.
7. Aguarde o trabalho terminar com um visto verde. Abra a execução concluída e, na seção **Artifacts**, baixe `MangaTranslate-debug-APK`.
8. Extraia o arquivo baixado. Dentro dele estará `app-debug.apk`. Envie esse APK para o celular e instale-o. Talvez seja necessário permitir a instalação de apps dessa origem nas configurações do Android.

Se a compilação falhar, abra a execução em **Actions**, copie o trecho do primeiro erro vermelho e envie aqui para eu corrigir.

**Importante:** o workflow automatiza a compilação, mas não significa que o app já esteja compilado ou testado. O APK só existirá depois que o GitHub Actions concluir a execução com sucesso. Este é um APK de depuração, adequado para teste, não uma versão publicada na Play Store.
