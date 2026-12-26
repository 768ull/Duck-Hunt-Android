# Duck Hunt Android — Native Port

Este aplicativo executa o **Duck Hunt original de NES** usando a ROM fornecida neste repositório. Não é uma recriação gráfica ou uma versão com regras inventadas.

## Como funciona

- A ROM original `Duck Hunt (World).nes` é incluída nos assets do aplicativo.
- O núcleo FCEUmm executa a ROM e preserva os gráficos, animações, fases, sons, pontuação, menus e regras originais.
- LibretroDroid integra o núcleo de emulação à aplicação Android nativa.
- O modo Zapper do FCEUmm é configurado para `touchscreen`.
- Toque diretamente na imagem do jogo para disparar. O próprio GLRetroView encaminha o toque ao núcleo FCEUmm como entrada da pistola Zapper e calcula a área real da imagem, inclusive as barras laterais.
- A aplicação fica em tela cheia e orientação paisagem. A imagem do NES mantém a proporção original de 4:3, com barras pretas laterais quando necessário.
- Os botões A, B, SELECT e START servem para a navegação original do jogo; o disparo é feito pelo toque na imagem. A aplicação exibe uma mensagem de diagnóstico caso o núcleo ou a ROM não iniciem corretamente.

## Projeto e compilação

O projeto usa Kotlin/Java para a integração Android e código nativo C/C++ para o emulador.

O GitHub Actions:
1. Compila o núcleo FCEUmm para Android arm64-v8a usando o NDK.
2. Inclui a biblioteca nativa no APK.
3. Compila a aplicação Android em modo debug.
4. Verifica se o APK contém a ROM e a biblioteca nativa ARM64.
5. Publica o APK em Actions Artifacts e em GitHub Releases.

O APK de depuração é gerado em:

`app/build/outputs/apk/debug/app-debug.apk`

## Componentes de terceiros

- FCEUmm / libretro-fceumm: https://github.com/libretro/libretro-fceumm
- LibretroDroid: https://github.com/Swordfish90/LibretroDroid

Consulte as licenças dos componentes originais antes de redistribuir builds.
