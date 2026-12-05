# Regras do projeto Android

- **Kotlin + Compose apenas.** Sem XML de layout para telas; XML em `res/layout` só para o widget (`RemoteViews`).
- **MVVM com um ViewModel:** `MainViewModel` (`AndroidViewModel`) expõe `uiState: StateFlow<MainUiState>`; telas leem com `collectAsStateWithLifecycle()` e chamam funções do ViewModel. Atualize estado com `_uiState.update { it.copy(...) }`.
- **Regras de negócio em `FinanceEngine`** (`object`, Kotlin puro, sem imports `android.*`) para serem testáveis na JVM. Cálculos novos vão lá, com teste em `app/src/test/`.
- **Rede/persistência só em `FinanceRepository`:** funções `suspend` com `withContext(Dispatchers.IO)`, OkHttp + `kotlinx.serialization` (`Json { ignoreUnknownKeys = true }`). Erros de API como `ApiException`.
- **Modelos** em `model/Models.kt` como `data class` `@Serializable`; nomes de campo seguem as colunas do Supabase.
- **Helpers de plataforma** em `util/` como `object` (`*Helper`, `*Manager`, `*Exporter`).
- **Nomes:** telas `XxxScreen`, componentes `@Composable` em PascalCase com `modifier: Modifier = Modifier`; cores via `FsTheme`/`MaterialTheme`, não hard-coded em telas novas.
- **Idioma:** textos de UI, comentários e mensagens de commit em português (Brasil); valores formatados com `FinanceEngine.LOCALE_PT_BR`.
- **Testes:** JUnit 4, nomes com crase descrevendo o comportamento (`` fun `parseAmount handles ...`() ``).
