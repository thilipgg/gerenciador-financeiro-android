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

const ALLOWED_IMAGE_MIME = new Set([
  "image/jpeg",
  "image/png",
  "image/webp",
]);

const MAX_BASE64_CHARS = 6_200_000;

const RECEIPT_SCHEMA = {
  type: "object",
  properties: {
    store_name: { type: "string" },
    store_cnpj: { type: ["string", "null"] },
    store_city: { type: ["string", "null"] },
    state_uf: { type: ["string", "null"] },
    access_key: { type: ["string", "null"] },
    issued_at: { type: ["string", "null"] },
    subtotal_amount: { type: "number" },
    discount_amount: { type: "number" },
    total_amount: { type: "number" },
    payment_method: { type: ["string", "null"] },
    items: {
      type: "array",
      items: {
        type: "object",
        properties: {
          raw_name: { type: "string" },
          canonical_name: { type: "string" },
          category: { type: "string", enum: [...AISLE_CATEGORIES] },
          quantity: { type: "number" },
          unit: { type: "string", enum: ["kg", "g", "L", "ml", "m", "cm", "un"] },
          unit_price: { type: "number" },
          discount: { type: "number" },
          total_price: { type: "number" },
          package_size: { type: ["number", "null"] },
          package_unit: { type: ["string", "null"] },
        },
        required: [
          "raw_name",
          "canonical_name",
          "category",
          "quantity",
          "unit",
          "unit_price",
          "discount",
          "total_price",
        ],
      },
    },
  },
  required: [
    "store_name",
    "subtotal_amount",
    "discount_amount",
    "total_amount",
    "items",
  ],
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
  if (s === "kg") return "kg";
  if (s === "g" || s === "gr") return "g";
  if (s === "l" || s === "lt") return "L";
  if (s === "ml") return "ml";
  if (s === "m") return "m";
  if (s === "cm") return "cm";
  return "un";
}

function normalizeCategory(raw: unknown): string {
  const val = String(raw || "").trim();
  return (AISLE_CATEGORIES as readonly string[]).includes(val) ? val : "Geral";
}

function extract44DigitKey(raw: unknown): string | null {
  const digits = String(raw || "").replace(/\D/g, "");
  return digits.length === 44 ? digits : null;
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
        schema: RECEIPT_SCHEMA,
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

  const rawTextInput = String(body.raw_text ?? body.rawText ?? "").trim();
  let base64 = String(body.image_base64 ?? body.imageBase64 ?? "").trim();
  const mimeType = String(body.mime_type ?? body.mimeType ?? "image/jpeg").trim().toLowerCase();
  const mode = body.mode === "text" || (!base64 && rawTextInput.length > 0) ? "text" : "image";
  const prompt = [
    "Extraia todos os dados e itens deste cupom fiscal / NFC-e brasileiro (principalmente RJ / UF 33).",
    "Regras importantes:",
    "- canonical_name: traduza siglas de cupom para nome limpo em português legível (ex: 'CARNE BOV PATIN RESF' -> 'Patinho Bovino', 'LEITE UHT INT PIRAC 1L' -> 'Leite Integral').",
    "- category: escolha exatamente uma entre Hortifruti, Açougue, Padaria, Laticínios, Mercearia, Bebidas, Limpeza, Higiene, Pet, Geral.",
    "- unit: use 'kg' ou 'g' para peso, 'L' ou 'ml' para volume, 'un' para unidade.",
    "- Valores em BRL decimais positivos. Se houver desconto no item, preencha discount e total_price já líquido.",
    "- access_key: somente os 44 dígitos se legível na imagem/texto, senão null.",
    "- state_uf: sigla UF de 2 letras (padrão 'RJ').",
    "- Retorne apenas JSON válido conforme o schema.",
  ].join("\n");

  const inputParts: Array<Record<string, unknown>> = [];

  if (mode === "text") {
    if (rawTextInput.length < 10) {
      return jsonResponse({ error: "EMPTY_TEXT", message: "Texto da nota muito curto." }, 400);
    }
    inputParts.push({ type: "text", text: `${prompt}\n\nTEXTO DO CUPOM:\n${rawTextInput.slice(0, 30000)}` });
  } else {
    if (!ALLOWED_IMAGE_MIME.has(mimeType)) {
      return jsonResponse({ error: "UNSUPPORTED_IMAGE", message: "Envie imagem JPEG, PNG ou WebP." }, 400);
    }
    const commaIdx = base64.indexOf(",");
    if (commaIdx >= 0 && base64.slice(0, 40).includes("base64")) {
      base64 = base64.slice(commaIdx + 1);
    }
    if (!base64 || base64.length > MAX_BASE64_CHARS) {
      return jsonResponse({ error: "IMAGE_TOO_LARGE", message: "Imagem inválida ou acima de 4,5 MB." }, 400);
    }
    inputParts.push({ type: "text", text: prompt });
    inputParts.push({ type: "image", data: base64, mime_type: mimeType });
  }

  const primaryModel = Deno.env.get("GEMINI_MODEL") || "gemini-4-hydrogen";
  let result = await callGeminiInteractions(geminiKey, primaryModel, inputParts);
  if (!result.ok && primaryModel !== "gemini-3.5-flash-lite") {
    result = await callGeminiInteractions(geminiKey, "gemini-3.5-flash-lite", inputParts);
  }

  if (!result.ok) {
    return jsonResponse(
      {
        error: "GEMINI_UPSTREAM_ERROR",
        message: "Não foi possível ler a imagem agora. Tente novamente ou use o QR Code.",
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
      { error: "INVALID_MODEL_JSON", message: "Falha ao interpretar retorno estruturado da nota." },
      502,
    );
  }

  const rawItems = Array.isArray(parsed.items) ? parsed.items : [];
  const items = rawItems.map((entry) => {
    const it = entry as Record<string, unknown>;
    const rawName = String(it.raw_name || it.canonical_name || "Item").trim();
    const canonicalName = String(it.canonical_name || rawName).trim();
    const qty = Number(it.quantity) > 0 ? Math.round(Number(it.quantity) * 1000) / 1000 : 1;
    const unit = normalizeUnit(it.unit);
    const discount = roundMoney(it.discount);
    let unitPrice = roundMoney(it.unit_price);
    let totalPrice = roundMoney(it.total_price);
    if (totalPrice <= 0 && unitPrice > 0) {
      const factor = unit === "g" || unit === "ml" ? 0.001 : unit === "cm" ? 0.01 : 1;
      totalPrice = Math.max(0, roundMoney(qty * factor * unitPrice - discount));
    }
    if (unitPrice <= 0 && totalPrice > 0) {
      unitPrice = roundMoney(totalPrice / qty);
    }
    const pkgSize = Number(it.package_size) > 0 ? Number(it.package_size) : null;
    const pkgUnit = pkgSize ? normalizeUnit(it.package_unit || unit) : null;
    return {
      raw_name: rawName,
      canonical_name: canonicalName,
      category: normalizeCategory(it.category),
      quantity: qty,
      unit,
      unit_price: unitPrice,
      discount,
      total_price: totalPrice,
      package_size: pkgSize,
      package_unit: pkgUnit,
    };
  });

  const computedTotal = roundMoney(items.reduce((acc, i) => acc + i.total_price, 0));
  const totalAmount = roundMoney(parsed.total_amount) || computedTotal;
  const discountAmount = roundMoney(parsed.discount_amount);
  const subtotalAmount = roundMoney(parsed.subtotal_amount) || roundMoney(totalAmount + discountAmount);
  const accessKey = extract44DigitKey(parsed.access_key);

  const receipt = {
    source: mode === "text" ? "pasted_text" : "ai_photo",
    store_name: String(parsed.store_name || "Supermercado").trim(),
    store_cnpj: parsed.store_cnpj ? String(parsed.store_cnpj).trim() : null,
    store_city: parsed.store_city ? String(parsed.store_city).trim() : null,
    state_uf: String(parsed.state_uf || "RJ").trim().toUpperCase().slice(0, 2) || "RJ",
    access_key: accessKey,
    issued_at: parsed.issued_at ? String(parsed.issued_at).trim() : null,
    subtotal_amount: subtotalAmount,
    discount_amount: discountAmount,
    total_amount: totalAmount,
    payment_method: parsed.payment_method ? String(parsed.payment_method).trim() : null,
    items,
  };

  return jsonResponse({ receipt }, 200);
});
