# Duck Hunt Android

Recriacao nativa para Android inspirada no Duck Hunt de Nintendo 8-bit.

## Projeto

- Android nativo em Java, sem WebView e sem emulador.
- Tela cheia, orientacao retrato e interface em pixel art.
- O toque na tela funciona como disparo: toque diretamente no pato.
- Cada pato permite ate tres disparos.
- Dez patos por rodada, pontuacao e progressao de rodadas.
- Efeitos simples de audio quando o dispositivo permite.

## Compilar

Abra este repositorio no Android Studio ou execute:

```bash
gradle assembleDebug
```

O APK de depuracao sera gerado em:

`app/build/outputs/apk/debug/app-debug.apk`

## GitHub Actions

Cada envio para a branch `main` compila o APK, publica um artefato do workflow e cria uma Release de teste com o APK.

Os arquivos `Duck Hunt (World).nes` e `Duck Hunt.zip` que ja existiam no repositorio sao mantidos sem alteracoes. O aplicativo Android nao executa a ROM: a jogabilidade foi implementada em codigo Android nativo.
