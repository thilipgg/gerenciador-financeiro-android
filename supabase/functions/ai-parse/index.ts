import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const CORS_HEADERS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

const AISLE_CATEGORIES = [
  "Hortifruti",
  "Açougue",
  "Padaria",
  "Laticínios",
  "Mercearia",
  "Bebidas",
  "Limpeza",
  "Higiene",
  "Pet",
  "Geral",
] as const;

const SHOPPING_UNITS = ["kg", "g", "L", "ml", "m", "cm", "un"] as const;

const FINANCE_CATEGORIES = [
  "Alimentação",
  "Moradia",
  "Transporte",
  "Lazer",
  "Salário",
  "Outros",
] as const;

const ALLOWED_STATEMENT_MIME = new Set([
  "image/jpeg",
  "image/png",
  "image/webp",
  "application/pdf",
]);

const MAX_FILES = 4;
const MAX_TOTAL_BASE64_CHARS = 7_500_000;

const SHOPPING_TEXT_SCHEMA = {
  type: "object",
  properties: {
    items: {
      type: "array",
      items: {
        type: "object",
        properties: {
          name: { type: "string" },
          category: { type: "string", enum: [...AISLE_CATEGORIES] },
          quantity: { type: "number" },
          unit: { type: "string", enum: [...SHOPPING_UNITS] },
          unit_price: { type: "number" },
          price_mode: { type: "string", enum: ["per_unit", "total"] },
          package_size: { type: ["number", "null"] },
          package_unit: { type: ["string", "null"] },
        },
        required: ["name", "category", "quantity", "unit", "unit_price", "price_mode"],
      },
    },
  },
  required: ["items"],
};

const FINANCE_TEXT_SCHEMA = {
  type: "object",
  properties: {
    transactions: {
      type: "array",
      items: {
        type: "object",
        properties: {
          description: { type: "string" },
          amount: { type: "number" },
          type: { type: "string", enum: ["expense", "income"] },
          category: { type: "string", enum: [...FINANCE_CATEGORIES] },
          date: { type: "string" },
          due_date: { type: ["string", "null"] },
          paid_status: { type: "string", enum: ["paid", "pending"] },
          installments_count: { type: "integer" },
          amount_is_total: { type: "boolean" },
          recurrence: { type: ["string", "null"] },
          installment_label: { type: ["string", "null"] },
        },
        required: ["description", "amount", "type", "category", "date", "paid_status"],
      },
    },
  },
  required: ["transactions"],
};

const STATEMENT_IMPORT_SCHEMA = {
  type: "object",
  properties: {
    issuer_bank: { type: ["string", "null"] },
    statement_due_date: { type: ["string", "null"] },
    statement_total: { type: ["number", "null"] },
    transactions: {
      type: "array",
      items: {
        type: "object",
        properties: {
          description: { type: "string" },
          raw_description: { type: ["string", "null"] },
          amount: { type: "number" },
          type: { type: "string", enum: ["expense", "income"] },
          category: { type: "string", enum: [...FINANCE_CATEGORIES] },
          date: { type: "string" },
          due_date: { type: ["string", "null"] },
          paid_status: { type: "string", enum: ["paid", "pending"] },
          installment_label: { type: ["string", "null"] },
        },
        required: ["description", "amount", "type", "category", "date", "paid_status"],
      },
    },
  },
  required: ["transactions"],
};

function jsonResponse(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...CORS_HEADERS, "Content-Type": "application/json" },
  });
}

function roundMoney(v: unknown): number {
  const n = Number(v);
  if (!Number.isFinite(n) || n < 0) return 0;
  return Math.round(n * 100 + 1e-9) / 100;
}

function normalizeUnit(raw: unknown): string {
  const s = String(raw || "").trim().toLowerCase();
  if (s === "kg" || s.startsWith("quilo")) return "kg";
  if (s === "g" || s === "gr" || s.startsWith("grama")) return "g";
  if (s === "l" || s === "lt" || s.startsWith("litro")) return "L";
  if (s === "ml") return "ml";
  if (s === "m" || s.startsWith("metro")) return "m";
  if (s === "cm") return "cm";
  return "un";
}

function normalizeAisleCategory(raw: unknown): string {
  const val = String(raw || "").trim();
  return (AISLE_CATEGORIES as readonly string[]).includes(val) ? val : "Geral";
}

function normalizeFinanceCategory(raw: unknown, type: string): string {
  const val = String(raw || "").trim();
  if ((FINANCE_CATEGORIES as readonly string[]).includes(val)) {
    if (type === "income" && val !== "Salário" && val !== "Outros") return "Outros";
    return val;
  }
  return type === "income" ? "Outros" : "Outros";
}

function normalizeIsoDate(raw: unknown, fallbackIso: string): string {
  const s = String(raw || "").trim().slice(0, 10);
  if (/^\d{4}-\d{2}-\d{2}$/.test(s)) return s;
  const br = String(raw || "").trim().match(/^(\d{2})\/(\d{2})\/(\d{4})$/);
  if (br) return `${br[3]}-${br[2]}-${br[1]}`;
  return fallbackIso;
}

function normalizeNullableIsoDate(raw: unknown): string | null {
  const s = String(raw || "").trim().slice(0, 10);
  if (/^\d{4}-\d{2}-\d{2}$/.test(s)) return s;
  const br = String(raw || "").trim().match(/^(\d{2})\/(\d{2})\/(\d{4})$/);
  if (br) return `${br[3]}-${br[2]}-${br[1]}`;
  return null;
}

function normalizeRecurrence(raw: unknown): string | null {
  const s = String(raw || "").trim().toLowerCase();
  if (s === "daily" || s === "weekly" || s === "monthly" || s === "yearly") return s;
  return null;
}

function extractTextFromInteraction(interaction: Record<string, unknown>): string {
  const steps = Array.isArray(interaction?.steps) ? interaction.steps : [];
  const chunks: string[] = [];
  for (const step of steps) {
    const s = step as Record<string, unknown>;
    if (s?.type === "model_output" && Array.isArray(s.content)) {
      for (const c of s.content) {
        const block = c as Record<string, unknown>;
        if (block?.type === "text" && typeof block.text === "string") {
          chunks.push(block.text);
        }
      }
    }
  }
  if (chunks.length === 0 && Array.isArray(interaction?.outputs)) {
    for (const out of interaction.outputs) {
      const block = out as Record<string, unknown>;
      if (block?.type === "text" && typeof block.text === "string") {
        chunks.push(block.text);
      }
    }
  }
  return chunks.join("").trim();
}

async function verifySupabaseJwt(authHeader: string, fallbackApikey = ""): Promise<boolean> {
  const supabaseUrl = Deno.env.get("SUPABASE_URL") || "";
  const supabaseKey = Deno.env.get("SUPABASE_ANON_KEY") ||
    Deno.env.get("SUPABASE_PUBLISHABLE_KEY") ||
    fallbackApikey;
  if (!supabaseUrl || !supabaseKey || !authHeader.startsWith("Bearer ")) {
    return false;
  }
  try {
    const res = await fetch(`${supabaseUrl}/auth/v1/user`, {
      method: "GET",
      headers: {
        apikey: supabaseKey,
        Authorization: authHeader,
      },
    });
    return res.ok;
  } catch {
    return false;
  }
}

async function callGeminiInteractions(
  apiKey: string,
  model: string,
  inputParts: Array<Record<string, unknown>>,
  responseSchema: Record<string, unknown>,
): Promise<{ ok: boolean; status: number; rawText: string; errorDetail?: string }> {
  const res = await fetch("https://generativelanguage.googleapis.com/v1/interactions", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "x-goog-api-key": apiKey,
      "Api-Revision": "2026-05-20",
    },
    body: JSON.stringify({
      model,
      store: false,
      input: inputParts,
      generation_config: {
        thinking_level: "low",
        max_output_tokens: 32768,
      },
      response_format: {
        type: "text",
        mime_type: "application/json",
        schema: responseSchema,
      },
    }),
  });

  if (!res.ok) {
    const errText = await res.text().catch(() => "");
    return {
      ok: false,
      status: res.status,
      rawText: "",
      errorDetail: errText.slice(0, 300),
    };
  }

  const data = await res.json();
  const outputText = extractTextFromInteraction(data);
  if (!outputText) {
    return {
      ok: false,
      status: 502,
      rawText: "",
      errorDetail: "Empty model_output from Gemini Interactions API",
    };
  }
  return { ok: true, status: 200, rawText: outputText };
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: CORS_HEADERS });
  }
  if (req.method !== "POST") {
    return jsonResponse({ error: "METHOD_NOT_ALLOWED" }, 405);
  }

  const authHeader = req.headers.get("Authorization") || "";
  const authorized = await verifySupabaseJwt(authHeader, req.headers.get("apikey") || "");
  if (!authorized) {
    return jsonResponse({ error: "UNAUTHORIZED", message: "Sessão inválida ou expirada." }, 401);
  }

  const geminiKey = Deno.env.get("GEMINI_API_KEY") || "";
  if (!geminiKey) {
    return jsonResponse(
      {
        error: "GEMINI_API_KEY_MISSING",
        message: "Configure o segredo GEMINI_API_KEY nas Edge Functions do Supabase.",
      },
      503,
    );
  }

  let body: Record<string, unknown>;
  try {
    body = await req.json();
  } catch {
    return jsonResponse({ error: "INVALID_JSON" }, 400);
  }

  const rawMode = String(body.mode || "shopping_text").trim();
  const todayIso = normalizeIsoDate(body.today, new Date().toISOString().slice(0, 10));
  const inputParts: Array<Record<string, unknown>> = [];
  let schema: Record<string, unknown> = SHOPPING_TEXT_SCHEMA;

  if (rawMode === "shopping_text") {
    const text = String(body.text ?? body.raw_text ?? body.rawText ?? "").trim();
    if (text.length < 2) {
      return jsonResponse({ error: "EMPTY_TEXT", message: "Informe os itens de compras." }, 400);
    }
    schema = SHOPPING_TEXT_SCHEMA;
    const prompt = [
      "Você é o parser inteligente de lista de supermercado do app F.S. Compras (Brasil).",
      "Separe a fala ou texto livre (ex.: mensagem de WhatsApp) em itens individuais estruturados.",
      "Regras obrigatórias:",
      "- name: nome limpo e claro do produto em português (capitalizado). Ex.: 'Patinho', 'Leite Integral', 'Sabão Líquido'.",
      "- quantity e unit: use 'kg' ou 'g' para peso (ex: '800g' -> quantity: 800, unit: 'g'), 'L' ou 'ml' para volume, 'un' para unidades/caixas/pacotes.",
      "- Se o peso/volume for parte de embalagem contada (ex: '2 pacotes de arroz 5kg'), use quantity: 2, unit: 'un', package_size: 5, package_unit: 'kg'. Caso contrário package_size: null, package_unit: null.",
      "- unit_price: preço unitário (ou por kg/L quando contínuo) se informado, senão 0. Nunca confunda quantidade/gramatura com preço.",
      "- price_mode: 'per_unit' (padrão) ou 'total' (só se explicitamente falar 'no total' ou 'tudo por').",
      "- category: escolha exatamente uma entre Hortifruti, Açougue, Padaria, Laticínios, Mercearia, Bebidas, Limpeza, Higiene, Pet, Geral.",
      "- Retorne apenas JSON válido conforme o schema.",
      "",
      `ENTRADA DO USUÁRIO:\n${text.slice(0, 8000)}`,
    ].join("\n");
    inputParts.push({ type: "text", text: prompt });
  } else if (rawMode === "finance_text") {
    const text = String(body.text ?? body.raw_text ?? body.rawText ?? "").trim();
    if (text.length < 3) {
      return jsonResponse({ error: "EMPTY_TEXT", message: "Fale ou cole o texto dos lançamentos." }, 400);
    }
    const accountsList = Array.isArray(body.accounts)
      ? body.accounts.map((a) => String(a || "").trim()).filter(Boolean).slice(0, 12)
      : [];
    schema = FINANCE_TEXT_SCHEMA;
    const prompt = [
      "Você é o assistente financeiro do app F.S. LTDA (Brasil, BRL).",
      `Data de referência de hoje: ${todayIso}.`,
      accountsList.length ? `Contas cadastradas do usuário: ${accountsList.join(", ")}.` : "",
      "Extraia todos os lançamentos financeiros citados em fala livre ou mensagem de texto.",
      "Regras obrigatórias:",
      "- Separe múltiplos gastos/receitas em itens distintos na lista transactions.",
      "- description: descrição curta e clara; se o usuário citar banco/cartão/meio (ex: Nubank, Itaú, Inter, Bradesco, Carteira, Pix), inclua de forma limpa (ex: 'Uber (Nubank)').",
      "- amount: valor decimal positivo em BRL. Se o usuário falar compra parcelada ex: '600 em 3x', use amount: 600, installments_count: 3, amount_is_total: true. Se falar '3x de 200', use amount: 200, installments_count: 3, amount_is_total: false.",
      "- installments_count: inteiro de 1 a 24 (padrão 1).",
      "- type: 'expense' para gastos/contas ou 'income' para salário/recebimentos/vendas.",
      "- category: exatamente uma entre Alimentação, Moradia, Transporte, Lazer, Salário, Outros (para income prefira Salário ou Outros).",
      "- date: formato YYYY-MM-DD (padrão hoje se não citado; 'ontem' = hoje-1 dia; 'amanhã' = hoje+1 dia).",
      "- due_date: formato YYYY-MM-DD se citar vencimento ('vence dia 15', 'para dia 20') ou null.",
      "- paid_status: 'pending' se citar 'vencendo', 'vence', 'a pagar', 'pendente', 'no cartão/fatura', 'boleto'; senão 'paid'.",
      "- recurrence: 'monthly', 'weekly', 'daily', 'yearly' apenas se explicitamente pedir recorrência (ex: 'todo mês'), senão null.",
      "- Retorne apenas JSON válido conforme o schema.",
      "",
      `TEXTO / FALA DO USUÁRIO:\n${text.slice(0, 12000)}`,
    ].filter(Boolean).join("\n");
    inputParts.push({ type: "text", text: prompt });
  } else if (rawMode === "statement_import") {
    const pastedText = String(body.text ?? body.raw_text ?? body.rawText ?? "").trim();
    const bankHint = String(body.bank_hint ?? body.bankHint ?? "").trim();
    const dueOverride = normalizeNullableIsoDate(body.due_date_override ?? body.dueDateOverride);

    const rawFiles: Array<{ base64: string; mime_type: string }> = [];
    if (Array.isArray(body.files)) {
      for (const f of body.files) {
        if (!f || typeof f !== "object") continue;
        const fo = f as Record<string, unknown>;
        let b64 = String(fo.base64 ?? fo.data ?? "").trim();
        const mime = String(fo.mime_type ?? fo.mimeType ?? "image/jpeg").trim().toLowerCase();
        const comma = b64.indexOf(",");
        if (comma >= 0 && b64.slice(0, 48).includes("base64")) {
          b64 = b64.slice(comma + 1);
        }
        if (b64) rawFiles.push({ base64: b64, mime_type: mime });
      }
    } else if (body.image_base64 || body.imageBase64) {
      let b64 = String(body.image_base64 ?? body.imageBase64 ?? "").trim();
      const mime = String(body.mime_type ?? body.mimeType ?? "image/jpeg").trim().toLowerCase();
      const comma = b64.indexOf(",");
      if (comma >= 0 && b64.slice(0, 48).includes("base64")) b64 = b64.slice(comma + 1);
      if (b64) rawFiles.push({ base64: b64, mime_type: mime });
    }

    if (rawFiles.length === 0 && pastedText.length < 10) {
      return jsonResponse(
        { error: "EMPTY_STATEMENT", message: "Envie PDF, prints ou cole o texto da fatura/extrato." },
        400,
      );
    }
    if (rawFiles.length > MAX_FILES) {
      return jsonResponse(
        { error: "TOO_MANY_FILES", message: `Envie no máximo ${MAX_FILES} arquivos por vez.` },
        400,
      );
    }

    let totalBase64Len = 0;
    for (const file of rawFiles) {
      if (!ALLOWED_STATEMENT_MIME.has(file.mime_type)) {
        return jsonResponse(
          { error: "UNSUPPORTED_FILE", message: "Envie PDF ou imagens JPEG, PNG ou WebP." },
          400,
        );
      }
      totalBase64Len += file.base64.length;
    }
    if (totalBase64Len > MAX_TOTAL_BASE64_CHARS) {
      return jsonResponse(
        { error: "FILES_TOO_LARGE", message: "Arquivos muito pesados (máximo ~5,5 MB no total)." },
        400,
      );
    }

    schema = STATEMENT_IMPORT_SCHEMA;
    const prompt = [
      "Você é o importador de faturas de cartão e extratos bancários do app F.S. LTDA (Brasil).",
      `Data de referência de hoje: ${todayIso}.`,
      bankHint ? `Banco/Cartão informado pelo usuário: ${bankHint}.` : "",
      dueOverride ? `Vencimento da fatura informado pelo usuário: ${dueOverride}.` : "",
      "Extraia TODAS as compras/lançamentos individuais do documento (ignore linhas de resumo como 'Total da fatura', 'Pagamento anterior', 'Saldo anterior', 'Limite disponível', encargos informativos).",
      "Regras obrigatórias:",
      "- description: traduza códigos crípticos de fatura para nome amigável em português (ex: 'PAG*JoseMercado' -> 'José Mercado', 'IFD*McDonalds' -> 'iFood McDonald\\'s', 'UBER *TRIP' -> 'Uber', 'AMZ*Prime' -> 'Amazon Prime'). Se houver parcela (ex: 03/10), mantenha ou preencha installment_label.",
      "- raw_description: texto original exato como aparece na fatura.",
      "- amount: valor decimal positivo desta cobrança/linha (em fatura com parcela 03/10, use o valor da parcela atual).",
      "- type: 'expense' para compras/tarifas ou 'income' para créditos/estornos/depósitos/salário.",
      "- category: exatamente uma entre Alimentação, Moradia, Transporte, Lazer, Salário, Outros.",
      "- date: data da compra no formato YYYY-MM-DD (se a fatura só tiver DD/MM, use o ano consistente com o vencimento/hoje).",
      "- due_date: data de vencimento da fatura YYYY-MM-DD se identificada (ou null).",
      "- paid_status: 'pending' se for fatura aberta/a vencer, 'paid' se for extrato já liquidado ou fatura marcada como paga.",
      "- installment_label: ex '03/10' se a linha indicar parcela, senão null.",
      "- Retorne apenas JSON válido conforme o schema.",
      pastedText ? `\nTEXTO COLADO PELO USUÁRIO:\n${pastedText.slice(0, 45000)}` : "",
    ].filter(Boolean).join("\n");

    inputParts.push({ type: "text", text: prompt });
    for (const file of rawFiles) {
      if (file.mime_type === "application/pdf") {
        inputParts.push({ type: "document", data: file.base64, mime_type: "application/pdf" });
      } else {
        inputParts.push({ type: "image", data: file.base64, mime_type: file.mime_type });
      }
    }
  } else {
    return jsonResponse({ error: "INVALID_MODE", message: "Modo de IA não suportado." }, 400);
  }

  const primaryModel = Deno.env.get("GEMINI_MODEL") || "gemini-4-hydrogen";
  let result = await callGeminiInteractions(geminiKey, primaryModel, inputParts, schema);
  if (!result.ok && primaryModel !== "gemini-3.5-flash-lite") {
    result = await callGeminiInteractions(geminiKey, "gemini-3.5-flash-lite", inputParts, schema);
  }

  if (!result.ok) {
    return jsonResponse(
      {
        error: "GEMINI_UPSTREAM_ERROR",
        message: "Não foi possível interpretar com a IA agora. Tente novamente em instantes.",
        detail: result.errorDetail,
      },
      502,
    );
  }

  let parsed: Record<string, unknown>;
  try {
    const cleaned = result.rawText.replace(/^```json\s*/i, "").replace(/```$/i, "").trim();
    parsed = JSON.parse(cleaned);
  } catch {
    return jsonResponse(
      { error: "INVALID_MODEL_JSON", message: "Falha ao interpretar retorno estruturado da IA." },
      502,
    );
  }

  if (rawMode === "shopping_text") {
    const rawItems = Array.isArray(parsed.items) ? parsed.items : [];
    const items = rawItems
      .map((entry) => {
        const it = entry as Record<string, unknown>;
        const name = String(it.name || "").trim();
        if (!name) return null;
        const unit = normalizeUnit(it.unit);
        const qtyNum = Number(it.quantity);
        const quantity = Number.isFinite(qtyNum) && qtyNum > 0 ? Math.round(qtyNum * 1000) / 1000 : 1;
        const unit_price = roundMoney(it.unit_price);
        const price_mode = it.price_mode === "total" ? "total" : "per_unit";
        const pkgNum = Number(it.package_size);
        const package_size = Number.isFinite(pkgNum) && pkgNum > 0 ? Math.round(pkgNum * 1000) / 1000 : null;
        const package_unit = package_size ? normalizeUnit(it.package_unit || unit) : null;
        return {
          name,
          category: normalizeAisleCategory(it.category),
          quantity,
          unit,
          unit_price,
          price_mode,
          package_size,
          package_unit,
        };
      })
      .filter(Boolean);

    return jsonResponse({ mode: "shopping_text", items }, 200);
  }

  if (rawMode === "finance_text") {
    const rawTx = Array.isArray(parsed.transactions) ? parsed.transactions : [];
    const transactions = rawTx
      .map((entry) => {
        const t = entry as Record<string, unknown>;
        const description = String(t.description || "").trim();
        const amount = roundMoney(t.amount);
        if (!description || amount <= 0) return null;
        const type = t.type === "income" ? "income" : "expense";
        const paid_status = t.paid_status === "pending" ? "pending" : "paid";
        const instRaw = Math.round(Number(t.installments_count) || 1);
        const installments_count = Math.min(24, Math.max(1, instRaw));
        const amount_is_total = Boolean(t.amount_is_total ?? true);
        const date = normalizeIsoDate(t.date, todayIso);
        const due_date = normalizeNullableIsoDate(t.due_date);
        return {
          description,
          amount,
          type,
          category: normalizeFinanceCategory(t.category, type),
          date,
          due_date,
          paid_status,
          installments_count,
          amount_is_total,
          recurrence: normalizeRecurrence(t.recurrence),
          installment_label: t.installment_label ? String(t.installment_label).trim() : null,
        };
      })
      .filter(Boolean);

    return jsonResponse({ mode: "finance_text", transactions }, 200);
  }

  const dueOverride = normalizeNullableIsoDate(body.due_date_override ?? body.dueDateOverride);
  const statementDueDate = dueOverride || normalizeNullableIsoDate(parsed.statement_due_date);
  const issuerBank = parsed.issuer_bank
    ? String(parsed.issuer_bank).trim()
    : body.bank_hint
    ? String(body.bank_hint).trim()
    : null;
  const rawTx = Array.isArray(parsed.transactions) ? parsed.transactions : [];
  const transactions = rawTx
    .map((entry) => {
      const t = entry as Record<string, unknown>;
      const baseDesc = String(t.description || t.raw_description || "").trim();
      const amount = roundMoney(t.amount);
      if (!baseDesc || amount <= 0) return null;
      const label = t.installment_label ? String(t.installment_label).trim() : "";
      const hasLabel = label && !baseDesc.includes(label);
      const description = hasLabel ? `${baseDesc} (${label})` : baseDesc;
      const type = t.type === "income" ? "income" : "expense";
      const due_date = normalizeNullableIsoDate(t.due_date) || statementDueDate;
      const paid_status = t.paid_status === "paid" ? "paid" : "pending";
      return {
        description,
        raw_description: t.raw_description ? String(t.raw_description).trim() : null,
        amount,
        type,
        category: normalizeFinanceCategory(t.category, type),
        date: normalizeIsoDate(t.date, todayIso),
        due_date,
        paid_status,
        installments_count: 1,
        amount_is_total: true,
        recurrence: null,
        installment_label: label || null,
      };
    })
    .filter(Boolean);

  const statementTotal = roundMoney(parsed.statement_total) ||
    roundMoney(transactions.reduce((acc, row) => acc + (row?.type === "expense" ? row.amount : 0), 0));

  return jsonResponse(
    {
      mode: "statement_import",
      issuer_bank: issuerBank,
      statement_due_date: statementDueDate,
      statement_total: statementTotal,
      transactions,
    },
    200,
  );
});
