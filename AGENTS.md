# AGENTS.md

## Projeto

**F.S. LTDA — Gestor Financeiro**: app Android nativo de finanças pessoais (lançamentos, controle mensal, orçamentos, metas, anotações, widget, notificações de vencimento), sincronizado com Supabase e com Modo Visitante offline.

- **Stack:** Kotlin 2.0.21, Jetpack Compose (Material 3, BOM 2024.10.01), AGP 8.5.2, Gradle 8.8 (wrapper), JDK 17, `compileSdk`/`targetSdk` 35, `minSdk` 26.
- **Libs:** kotlinx-coroutines, kotlinx-serialization-json, OkHttp (REST do Supabase), WorkManager, Coil, androidx.biometric. Testes: JUnit 4.
- **Módulo único:** `:app`, pacote `br.com.fsltda.financeiro`.
- **Fora do app Android:** `docs/` é a versão Web/iPhone PWA (JS puro, publicada no GitHub Pages); `apk/` guarda o APK publicado e `version.json` (lido por `AppUpdateManager` para checar atualizações).

```
app/src/main/java/br/com/fsltda/financeiro/
  MainActivity.kt        # entrada, intents de atalho/compartilhar
  model/Models.kt        # data classes @Serializable, enums, serializers
  domain/FinanceEngine.kt# regras de negócio puras (sem Android)
  data/FinanceRepository.kt # Supabase (OkHttp) + SharedPreferences/modo visitante
  ui/MainViewModel.kt    # MainUiState em StateFlow
  ui/screens/            # telas Compose
  ui/components/         # componentes e gráficos reutilizáveis
  ui/theme/Theme.kt      # tema Obsidian Neon
  util/                  # notificações, biometria, CSV, som, update, recibos
  widget/                # AppWidgetProvider
app/src/main/res/        # layouts do widget, drawables, raw (sons), xml
app/src/test/java/...    # testes unitários JVM
```

## Comandos

Requer JDK 17+ e Android SDK (platform 35) via `ANDROID_HOME` ou `local.properties`.

```bash
./gradlew testDebugUnitTest   # testes unitários (o mesmo que o CI roda)
./gradlew assembleDebug       # build de debug
./gradlew lintDebug           # Android Lint
./gradlew assembleRelease     # APK release (CI) -> app/build/outputs/apk/release/app-release.apk
```

CI: `.github/workflows/build-apk.yml` roda `testDebugUnitTest` e `assembleRelease` em push/PR para `main`.

## Responsabilidades

Atribua a cada worker caminhos disjuntos:

| Área | Caminhos |
|---|---|
| UI / telas | `ui/screens/`, `ui/components/`, `ui/theme/` |
| Estado da UI | `ui/MainViewModel.kt` |
| Regras de negócio | `domain/FinanceEngine.kt`, `model/Models.kt` |
| Dados / rede / persistência | `data/FinanceRepository.kt` |
| Plataforma Android | `MainActivity.kt`, `util/`, `widget/`, `app/src/main/res/`, `AndroidManifest.xml` |
| Testes | `app/src/test/` |
| Build / CI | `build.gradle.kts`, `app/build.gradle.kts`, `settings.gradle.kts`, `gradle/`, `.github/` |
| PWA (Web/iPhone) | `docs/` |

`model/Models.kt` e `MainViewModel.kt` são pontos de contato compartilhados: só um worker por vez deve alterá-los.

## Pronto significa

- `./gradlew assembleDebug` compila sem erros.
- `./gradlew testDebugUnitTest` passa; regra nova em `FinanceEngine` vem com teste.
- `./gradlew lintDebug` sem novos erros.
- Diff limitado à tarefa: sem reformatação, renomeações ou arquivos não relacionados.
- Textos visíveis ao usuário em português (Brasil).

## Nunca

- Nunca commitar segredos, keystores (`*.jks`, `*.keystore`), `local.properties` ou `google-services.json`.
- Nunca alterar `applicationId`, `namespace` ou a configuração de assinatura (`signingConfig`).
- Nunca alterar `versionCode`/`versionName`, `apk/` ou `SUPABASE_URL`/`SUPABASE_ANON_KEY` sem pedido explícito.
- Nunca pular, desativar ou apagar testes para fazer o build passar.
- Nunca usar `git push --force` nem reescrever o histórico de `main`.
