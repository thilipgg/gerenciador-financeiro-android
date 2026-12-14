import "jsr:@supabase/functions-js/edge-runtime.d.ts";

type R = Record<string, unknown>;
const CORS: Record<string, string> = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};
const AISLE = ["Hortifruti", "Açougue", "Padaria", "Laticínios", "Mercearia", "Bebidas", "Limpeza", "Higiene", "Pet", "Geral"] as const;
const UNITS = ["kg", "g", "L", "ml", "m", "cm", "un"] as const;
const FIN_CAT = ["Alimentação", "Moradia", "Transporte", "Lazer", "Salário", "Outros"] as const;
const MIMES = new Set(["image/jpeg", "image/png", "image/webp", "application/pdf"]);
const E = (e: readonly string[]) => ({ type: "string", enum: [...e] });
const T = { S: { type: "string" }, N: { type: "number" }, I: { type: "integer" }, B: { type: "boolean" }, SN: { type: ["string", "null"] }, NN: { type: ["number", "null"] } };
const REQ_TX = ["description", "amount", "type", "category", "date", "paid_status"];
const TX_BASE = { description: T.S, amount: T.N, type: E(["expense", "income"]), category: E(FIN_CAT), date: T.S, due_date: T.SN, paid_status: E(["paid", "pending"]), installment_label: T.SN };

const S_SHOP = {
  type: "object", required: ["items"],
  properties: { items: { type: "array", items: { type: "object", required: ["name", "category", "quantity", "unit", "unit_price", "price_mode"], properties: { name: T.S, category: E(AISLE), quantity: T.N, unit: E(UNITS), unit_price: T.N, price_mode: E(["per_unit", "total"]), package_size: T.NN, package_unit: T.SN } } } },
};
const S_FIN = {
  type: "object", required: ["transactions"],
  properties: { transactions: { type: "array", items: { type: "object", required: REQ_TX, properties: { ...TX_BASE, installments_count: T.I, amount_is_total: T.B, recurrence: T.SN } } } },
};
const S_STMT = {
  type: "object", required: ["transactions"],
  properties: { issuer_bank: T.SN, statement_due_date: T.SN, statement_total: T.NN, transactions: { type: "array", items: { type: "object", required: REQ_TX, properties: { ...TX_BASE, raw_description: T.SN } } } },
};

const str = (v: unknown) => String(v || "").trim();
const resJson = (b: unknown, status = 200) => new Response(JSON.stringify(b), { status, headers: { ...CORS, "Content-Type": "application/json" } });
const money = (v: unknown) => { const n = Number(v); return Number.isFinite(n) && n >= 0 ? Math.round(n * 100 + 1e-9) / 100 : 0; };
const normUnit = (v: unknown) => {
  const s = str(v).toLowerCase();
  if (s === "kg" || s.startsWith("quilo")) return "kg";
  if (s === "g" || s === "gr" || s.startsWith("grama")) return "g";
  if (s === "l" || s === "lt" || s.startsWith("litro")) return "L";
  return s === "ml" || s === "cm" ? s : s === "m" || s.startsWith("metro") ? "m" : "un";
};
const normAisle = (v: unknown) => ((AISLE as readonly string[]).includes(str(v)) ? str(v) : "Geral");
const normCat = (v: unknown, t: string) => {
  const s = str(v);
  return (FIN_CAT as readonly string[]).includes(s) ? (t === "income" && s !== "Salário" && s !== "Outros" ? "Outros" : s) : "Outros";
};
const nullIso = (v: unknown): string | null => {
  const txt = str(v);
  if (/^\d{4}-\d{2}-\d{2}/.test(txt)) return txt.slice(0, 10);
  const br = txt.match(/^(\d{2})\/(\d{2})\/(\d{4})$/);
  return br ? `${br[3]}-${br[2]}-${br[1]}` : null;
};
const isoDate = (v: unknown, fb: string) => nullIso(v) ?? fb;
const normRec = (v: unknown) => (["daily", "weekly", "monthly", "yearly"].includes(str(v).toLowerCase()) ? str(v).toLowerCase() : null);
const stripB64 = (v: unknown) => { const s = str(v), i = s.indexOf(","); return i >= 0 && s.slice(0, 48).includes("base64") ? s.slice(i + 1) : s; };

function extractText(d: R): string {
  const out: string[] = [];
  for (const s of (Array.isArray(d?.steps) ? d.steps : []) as R[]) {
    if (s?.type === "model_output" && Array.isArray(s.content)) {
      for (const b of s.content as R[]) if (b?.type === "text" && typeof b.text === "string") out.push(b.text);
    }
  }
  if (!out.length && Array.isArray(d?.outputs)) {
    for (const b of d.outputs as R[]) if (b?.type === "text" && typeof b.text === "string") out.push(b.text);
  }
  return out.join("").trim();
}

async function verifyJwt(auth: string, fallback = ""): Promise<boolean> {
  const url = Deno.env.get("SUPABASE_URL") || "";
  const key = Deno.env.get("SUPABASE_ANON_KEY") || Deno.env.get("SUPABASE_PUBLISHABLE_KEY") || fallback;
  if (!url || !key || !auth.startsWith("Bearer ")) return false;
  try {
    return (await fetch(`${url}/auth/v1/user`, { method: "GET", headers: { apikey: key, Authorization: auth } })).ok;
  } catch { return false; }
}

async function callGemini(apiKey: string, model: string, input: R[], schema: R) {
  const r = await fetch("https://generativelanguage.googleapis.com/v1/interactions", {
    method: "POST",
    headers: { "Content-Type": "application/json", "x-goog-api-key": apiKey, "Api-Revision": "2026-05-20" },
    body: JSON.stringify({ model, store: false, input, generation_config: { thinking_level: "low", max_output_tokens: 32768 }, response_format: { type: "text", mime_type: "application/json", schema } }),
  });
  if (!r.ok) return { ok: false, rawText: "", errorDetail: (await r.text().catch(() => "")).slice(0, 300) };
  const rawText = extractText(await r.json());
  return rawText ? { ok: true, rawText } : { ok: false, rawText: "", errorDetail: "Empty model_output from Gemini Interactions API" };
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response(null, { status: 204, headers: CORS });
  if (req.method !== "POST") return resJson({ error: "METHOD_NOT_ALLOWED" }, 405);
  if (!(await verifyJwt(req.headers.get("Authorization") || "", req.headers.get("apikey") || ""))) return resJson({ error: "UNAUTHORIZED", message: "Sessão inválida ou expirada." }, 401);
  const geminiKey = Deno.env.get("GEMINI_API_KEY") || "";
  if (!geminiKey) return resJson({ error: "GEMINI_API_KEY_MISSING", message: "Configure GEMINI_API_KEY nas Edge Functions." }, 503);

  let body: R;
  try { body = await req.json(); } catch { return resJson({ error: "INVALID_JSON" }, 400); }

  const mode = str(body.mode || "shopping_text"), today = isoDate(body.today, new Date().toISOString().slice(0, 10));
  const parts: R[] = [];
  let schema: R = S_SHOP;

  if (mode === "shopping_text") {
    const text = str(body.text ?? body.raw_text ?? body.rawText);
    if (text.length < 2) return resJson({ error: "EMPTY_TEXT", message: "Informe os itens de compras." }, 400);
    schema = S_SHOP;
    parts.push({ type: "text", text: `Parser supermercado F.S. Compras (BR). Separe fala/WhatsApp em itens:\n- name: PT-BR capitalizado.\n- quantity/unit: peso (kg,g), volume (L,ml) ou un. Embalagem contada ('2 pct arroz 5kg')->quantity:2,unit:'un',package_size:5,package_unit:'kg' (senão null).\n- unit_price: preço unitário/kg/L ou 0; price_mode:'per_unit'|'total'. category:${AISLE.join("|")}. Só JSON.\nENTRADA:\n${text.slice(0, 8000)}` });
  } else if (mode === "finance_text") {
    const text = str(body.text ?? body.raw_text ?? body.rawText);
    if (text.length < 3) return resJson({ error: "EMPTY_TEXT", message: "Fale ou cole o texto dos lançamentos." }, 400);
    const acc = Array.isArray(body.accounts) ? body.accounts.map(str).filter(Boolean).slice(0, 12) : [];
    schema = S_FIN;
    parts.push({ type: "text", text: `Assistente financeiro F.S. LTDA (BRL). Hoje:${today}.${acc.length ? ` Contas:${acc.join(",")}.` : ""}\nExtraia transactions:\n- Separe múltiplos. Inclua banco/cartão na description ('Uber (Nubank)').\n- amount>0. '600 em 3x'->amount:600,installments_count:3,amount_is_total:true. '3x de 200'->amount:200,installments_count:3,amount_is_total:false (1..24).\n- type:expense|income. category:${FIN_CAT.join("|")}. date YYYY-MM-DD (ontem=-1d,amanhã=+1d). due_date YYYY-MM-DD|null.\n- paid_status:'pending' se vence/a pagar/pendente/fatura/boleto, senão 'paid'. recurrence:daily|weekly|monthly|yearly|null. Só JSON.\nTEXTO:\n${text.slice(0, 12000)}` });
  } else if (mode === "statement_import") {
    const pasted = str(body.text ?? body.raw_text ?? body.rawText), bankHint = str(body.bank_hint ?? body.bankHint), dueOv = nullIso(body.due_date_override ?? body.dueDateOverride);
    const files: Array<{ base64: string; mime_type: string }> = [];
    if (Array.isArray(body.files)) {
      for (const f of body.files) {
        if (!f || typeof f !== "object") continue;
        const fo = f as R, b64 = stripB64(fo.base64 ?? fo.data);
        if (b64) files.push({ base64: b64, mime_type: str(fo.mime_type ?? fo.mimeType ?? "image/jpeg").toLowerCase() });
      }
    } else if (body.image_base64 || body.imageBase64) {
      const b64 = stripB64(body.image_base64 ?? body.imageBase64);
      if (b64) files.push({ base64: b64, mime_type: str(body.mime_type ?? body.mimeType ?? "image/jpeg").toLowerCase() });
    }
    if (!files.length && pasted.length < 10) return resJson({ error: "EMPTY_STATEMENT", message: "Envie PDF, prints ou cole o texto da fatura/extrato." }, 400);
    if (files.length > 4) return resJson({ error: "TOO_MANY_FILES", message: "Envie no máximo 4 arquivos por vez." }, 400);
    let totalB64 = 0;
    for (const f of files) {
      if (!MIMES.has(f.mime_type)) return resJson({ error: "UNSUPPORTED_FILE", message: "Envie PDF ou imagens JPEG, PNG ou WebP." }, 400);
      totalB64 += f.base64.length;
    }
    if (totalB64 > 7_500_000) return resJson({ error: "FILES_TOO_LARGE", message: "Arquivos muito pesados (máximo ~5,5 MB no total)." }, 400);
    schema = S_STMT;
    parts.push({ type: "text", text: `Importador faturas/extratos F.S. LTDA (BRL). Hoje:${today}.${bankHint ? ` Banco:${bankHint}.` : ""}${dueOv ? ` Venc:${dueOv}.` : ""}\nExtraia compras/lançamentos (ignore totais, pagamento anterior, saldo, limite):\n- description: amigável PT-BR ('IFD*Mc'->'iFood McDonald\\'s','UBER *TRIP'->'Uber','PAG*'->nome); raw_description: exato.\n- amount: valor da parcela/linha; installment_label:'03/10'|null. type:expense|income.\n- category:${FIN_CAT.join("|")}. date/due_date YYYY-MM-DD. paid_status:pending|paid. Só JSON.${pasted ? `\nTEXTO:\n${pasted.slice(0, 45000)}` : ""}` });
    for (const f of files) parts.push({ type: f.mime_type === "application/pdf" ? "document" : "image", data: f.base64, mime_type: f.mime_type });
  } else return resJson({ error: "INVALID_MODE", message: "Modo de IA não suportado." }, 400);

  const model = Deno.env.get("GEMINI_MODEL") || "gemini-4-hydrogen";
  let res = await callGemini(geminiKey, model, parts, schema);
  if (!res.ok && model !== "gemini-3.5-flash-lite") res = await callGemini(geminiKey, "gemini-3.5-flash-lite", parts, schema);
  if (!res.ok) return resJson({ error: "GEMINI_UPSTREAM_ERROR", message: "Não foi possível interpretar com a IA agora. Tente novamente em instantes.", detail: res.errorDetail }, 502);

  let parsed: R;
  try { parsed = JSON.parse(res.rawText.replace(/^```json\s*/i, "").replace(/```$/i, "").trim()); } catch { return resJson({ error: "INVALID_MODEL_JSON", message: "Falha ao interpretar retorno estruturado da IA." }, 502); }
  const rows = (Array.isArray(parsed[mode === "shopping_text" ? "items" : "transactions"]) ? parsed[mode === "shopping_text" ? "items" : "transactions"] : []) as R[];

  if (mode === "shopping_text") {
    const items = rows.map((it) => {
      const name = str(it.name);
      if (!name) return null;
      const unit = normUnit(it.unit), q = Number(it.quantity), p = Number(it.package_size), package_size = Number.isFinite(p) && p > 0 ? Math.round(p * 1000) / 1000 : null;
      return { name, category: normAisle(it.category), quantity: Number.isFinite(q) && q > 0 ? Math.round(q * 1000) / 1000 : 1, unit, unit_price: money(it.unit_price), price_mode: it.price_mode === "total" ? "total" : "per_unit", package_size, package_unit: package_size ? normUnit(it.package_unit || unit) : null };
    }).filter(Boolean);
    return resJson({ mode, items });
  }

  if (mode === "finance_text") {
    const transactions = rows.map((t) => {
      const description = str(t.description), amount = money(t.amount);
      if (!description || amount <= 0) return null;
      const type = t.type === "income" ? "income" : "expense";
      return { description, amount, type, category: normCat(t.category, type), date: isoDate(t.date, today), due_date: nullIso(t.due_date), paid_status: t.paid_status === "pending" ? "pending" : "paid", installments_count: Math.min(24, Math.max(1, Math.round(Number(t.installments_count) || 1))), amount_is_total: Boolean(t.amount_is_total ?? true), recurrence: normRec(t.recurrence), installment_label: str(t.installment_label) || null };
    }).filter(Boolean);
    return resJson({ mode, transactions });
  }

  const dueOverride = nullIso(body.due_date_override ?? body.dueDateOverride), statement_due_date = dueOverride || nullIso(parsed.statement_due_date), issuer_bank = str(parsed.issuer_bank) || str(body.bank_hint) || null;
  const transactions = rows.map((t) => {
    const base = str(t.description || t.raw_description), amount = money(t.amount);
    if (!base || amount <= 0) return null;
    const label = str(t.installment_label), type = t.type === "income" ? "income" : "expense";
    return { description: label && !base.includes(label) ? `${base} (${label})` : base, raw_description: str(t.raw_description) || null, amount, type, category: normCat(t.category, type), date: isoDate(t.date, today), due_date: nullIso(t.due_date) || statement_due_date, paid_status: t.paid_status === "paid" ? "paid" : "pending", installments_count: 1, amount_is_total: true, recurrence: null, installment_label: label || null };
  }).filter(Boolean);
  return resJson({ mode, issuer_bank, statement_due_date, statement_total: money(parsed.statement_total) || money(transactions.reduce((acc, r) => acc + (r?.type === "expense" ? r.amount : 0), 0)), transactions });
});
