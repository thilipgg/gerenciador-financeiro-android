# F.S. LTDA — Gestor Financeiro (Android Nativo v1.2.0)

[![Baixar APK Android](https://img.shields.io/badge/📲_Baixar_APK_Android-v1.2.0_(Download_Direto)-2563eb?style=for-the-badge)](https://github.com/thilipgg/gerenciador-financeiro-android/raw/main/apk/FS-LTDA-Gestor-Financeiro.apk)

> **Download rápido em 1 clique:** toque no botão azul acima (ou abra a pasta [`apk/FS-LTDA-Gestor-Financeiro.apk`](./apk/FS-LTDA-Gestor-Financeiro.apk) / aba [**Releases**](https://github.com/thilipgg/gerenciador-financeiro-android/releases)) para baixar o instalador direto no celular Android.

Versão **100% nativa para Android** construída em **Kotlin + Jetpack Compose (Material 3)** do gestor financeiro [thilipgg/gerenciador-financeiro](https://github.com/thilipgg/gerenciador-financeiro), compartilhando o mesmo banco de dados **Supabase** em tempo real e oferecendo **Modo Visitante** offline no aparelho.

## Recursos Exclusivos para Android (v1.2.0)

- **Central Inteligente de Notificações de Vencimento**:
  - Avisa automaticamente **1 dia antes (véspera)** — ex.: no dia 04 avisa contas que vencem no dia 05 —, **no próprio dia do vencimento** e **contas em atraso**.
  - **Horário configurável** pelo usuário no app (ex.: `08:30`), mantendo os alertas ativos mesmo após reiniciar o aparelho (`BOOT_COMPLETED`).
  - **Botão `"✓ Marcar como Pago"` direto na notificação do Android**, permitindo quitar a conta na hora sem nem abrir o app, além de botão **"Testar alerta"**.
- **Widget na Tela Inicial do Android**:
  - Card nativo para a tela inicial exibindo **Saldo Livre**, **Limite Diário até o Pagamento**, **Próxima conta a vencer** e botão **`+ Lançar`** rápido.
- **Bloqueio por Biometria + Modo Privacidade ("Olhinho")**:
  - Proteção opcional por **Impressão Digital / Reconhecimento Facial / Senha do celular** (`BiometricPrompt`).
  - Botão de **olhinho no topo** para ocultar todos os valores (`R$ •••••`) tanto nas telas quanto no Widget quando estiver em público.
- **Compras Parceladas Automáticas (`2x` até `24x`)**:
  - Divide o valor total (ou repete o valor da parcela) gerando automaticamente `1/N` até `N/N` nos meses seguintes com ajuste exato de centavos.
- **Atalhos no Ícone + Compartilhar Comprovante Pix**:
  - Segure o dedo no ícone do app na tela inicial para abrir direto **Nova Despesa**, **Nova Receita** ou **Controle Mensal**.
  - Ao pagar um Pix no app do banco, toque em **Compartilhar → F.S. LTDA** para pré-preencher automaticamente valor, data, descrição e/ou imagem do comprovante.
- **Anexo de Foto de Comprovante / Recibo**:
  - Tire foto com a **Câmera** ou anexe da **Galeria** direto nos lançamentos, com visualização e compartilhamento rápido pelo selo `Recibo`.

## Funcionalidades Completas do Gestor

- **Login & Sincronização Supabase + Modo Visitante**:
  - Autenticação com o mesmo e-mail e senha da versão web (`transactions`, `budgets`, `goals`, `goal_contributions`, `notes` e `user_metadata.monthly_accounts`) com renovação automática de sessão.
- **Visão Geral**:
  - Seletor mensal, **Variação Mensal** conta a conta, gráficos nativos (*Receitas vs. Despesas*, *Donut por Categoria* e *Projeção de 3 meses*), **Insights**, **Orçamentos** e **Metas Financeiras com histórico de aportes**.
- **Controle Mensal**:
  - Saldos editáveis por conta bancária e calculadora completa de **Limite até o Pagamento** (dia 1–28, limite diário, semanal e divisão por semanas).
- **Anotações & Exportação CSV**:
  - Notas com busca e edição inline + exportação nativa de planilhas `.csv` (compatível com Excel e Google Planilhas).

## Como compilar o APK

```bash
./gradlew assembleRelease
```
O instalador `.apk` será gerado em `app/build/outputs/apk/release/app-release.apk`.
