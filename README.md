# F.S. LTDA — Gestor Financeiro (Android Nativo)

[![Baixar APK Android](https://img.shields.io/badge/📲_Baixar_APK_Android-v1.1.0_(Download_Direto)-2563eb?style=for-the-badge)](https://github.com/thilipgg/gerenciador-financeiro-android/raw/main/apk/FS-LTDA-Gestor-Financeiro.apk)

> **Download rápido em 1 clique:** toque no botão azul acima (ou abra a pasta [`apk/FS-LTDA-Gestor-Financeiro.apk`](./apk/FS-LTDA-Gestor-Financeiro.apk) / aba [**Releases**](https://github.com/thilipgg/gerenciador-financeiro-android/releases)) para baixar o instalador direto no celular Android.

Versão **100% nativa para Android** construída em **Kotlin + Jetpack Compose (Material 3)** do gestor financeiro [thilipgg/gerenciador-financeiro](https://github.com/thilipgg/gerenciador-financeiro), compartilhando o mesmo banco de dados **Supabase** em tempo real e oferecendo **Modo Visitante** offline no aparelho.

## Funcionalidades

- **Login & Sincronização Supabase + Modo Visitante**:
  - Autenticação com o mesmo e-mail e senha da versão web (`transactions`, `budgets`, `goals`, `goal_contributions`, `notes` e `user_metadata.monthly_accounts`) com renovação automática de sessão.
  - **Modo Visitante** 100% funcional salvo localmente no celular para testes rápidos sem login.
- **Visão Geral**:
  - Seletor mensal + chip discreto de **Variação Mensal** (compara conta a conta com o mês anterior).
  - Resumo de **Saldo do Mês**, **Receitas** e **Despesas**.
  - Gráficos nativos em Canvas Compose: **Receitas vs. Despesas (6 meses)**, **Despesas por Categoria (Donut)** e **Projeção de Fluxo de Caixa (3 meses)**.
  - **Insights automáticos**, **Orçamentos por categoria** (com alertas visuais e categorias personalizadas) e **Metas Financeiras** (com histórico completo de aportes e sugestão automática de valor mensal até o prazo).
- **Lançamentos**:
  - Busca instantânea, filtros por tipo (*Receitas / Despesas*) e status (*Pagos / Pendentes / Vencidos*), ordenação por vencimento, data, valor ou descrição.
  - Alternância rápida **Pago ↔ Pendente** em um toque.
  - **Recorrências automáticas** (*Diária, Semanal, Mensal, Anual*) com exclusão inteligente (*Só este* ou *Este e próximos*).
  - **Replicar lançamentos no próximo mês** com ajuste seguro de dias (28/29/30/31).
- **Controle Mensal**:
  - Saldos editáveis por conta bancária (*Carteira, Itaú, Nubank, Merc. Pg, Inter, Bradesco* + criação/remoção de contas sincronizadas com a versão web).
  - Fechamento de **Total em Contas**, **Pendências do Mês** e **Saldo Livre**.
  - **Calculadora de Limite até o Pagamento** (escolha do dia 1 a 28, modo *Total em contas* ou *Após pendentes*, limite diário, ritmo semanal, progresso do ciclo e divisão por semanas).
- **Anotações**:
  - Criação rápida, pesquisa em tempo real, edição inline e exclusão.
- **Recursos Nativos Android**:
  - **Notificações nativas de vencimento** (`WorkManager` + `NotificationChannel`) avisando contas que vencem hoje ou amanhã.
  - **Exportação e compartilhamento CSV** nativo (compatível com Excel e Google Planilhas, com BOM UTF-8).
  - **Efeitos sonoros originais** e alternância entre **Tema Escuro (`#07152D`)** e **Tema Claro (`#EAF1FF`)**.

## Como compilar o APK

### Pelo terminal
```bash
./gradlew assembleRelease
```
O instalador `.apk` será gerado em:
`app/build/outputs/apk/release/app-release.apk`

### Pelo GitHub Actions
Todo push na branch `main` compila automaticamente o APK na aba **Actions** do repositório, disponibilizando o arquivo `FS-LTDA-Gestor-Financeiro-APK` pronto para baixar no celular.
