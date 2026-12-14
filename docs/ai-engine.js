// =====================================================================
// MOTOR PURO DE AUTOMAÇÕES IA (#2 Fatura/Extrato + #6 Fala/Texto Livre)
// Espelho JS exato de AiAutomationEngine.kt (zero imports de DOM ou rede).
// =====================================================================

const VALID_SHOPPING_UNITS = new Set(['kg', 'g', 'L', 'ml', 'm', 'cm', 'un']);
const FINANCE_EXPENSE_CATEGORIES = ['Alimentação', 'Moradia', 'Transporte', 'Lazer', 'Outros'];
const FINANCE_INCOME_CATEGORIES = ['Salário', 'Outros'];
const FINANCE_NOISE_TOKENS = new Set([
  'de', 'da', 'do', 'das', 'dos', 'no', 'na', 'nos', 'nas', 'em',
  'para', 'por', 'com', 'pag', 'ifd', 'amz', 'mp', 'pix', 'ted',
  'compra', 'cartao', 'trip', 'loja', 'ltda', 'sa',
]);

function stripAccents(value) {
  return String(value || '')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '');
}

function roundMoney(value) {
  const n = Number(value);
  if (!Number.isFinite(n) || n <= 0) return 0;
  return Math.round(n * 100 + 1e-9) / 100;
}

function parseBrAmount(raw) {
  if (typeof raw === 'number') return Number.isFinite(raw) ? raw : 0;
  let str = String(raw || '').trim().replace(/[^\d,.-]/g, '');
  if (!str) return 0;
  if (str.includes(',') && str.includes('.')) {
    str = str.lastIndexOf(',') > str.lastIndexOf('.')
      ? str.replace(/\./g, '').replace(',', '.')
      : str.replace(/,/g, '');
  } else if (str.includes(',')) {
    str = str.replace(',', '.');
  }
  const n = Number(str);
  return Number.isFinite(n) ? n : 0;
}

export function normalizeShoppingUnit(raw) {
  const low = stripAccents(raw).trim().toLowerCase();
  if (low === 'kg' || low.startsWith('quilo') || low.startsWith('kilo')) return 'kg';
  if (low === 'g' || low === 'gr' || low.startsWith('grama')) return 'g';
  if (low === 'l' || low === 'lt' || low.startsWith('litro')) return 'L';
  if (low === 'ml' || low.startsWith('mililitro')) return 'ml';
  if (low === 'm' || low.startsWith('metro')) return 'm';
  if (low === 'cm' || low.startsWith('centimetro')) return 'cm';
  if (VALID_SHOPPING_UNITS.has(low)) return low;
  return 'un';
}

/**
 * Decide no Compras se a entrada única (voz ou barra rápida) vai direto para o parser
 * rápido local (R$ 0, instantâneo) ou aciona a interpretação em lote por IA.
 */
export function shouldRouteShoppingInputToAi(raw) {
  const text = String(raw || '').trim();
  if (!text) return false;
  if (/[\n\r;]/.test(text)) return true;

  const withoutDecimalComma = text.replace(/\d,\d/g, ' ');
  if (withoutDecimalComma.includes(',')) return true;

  if (/(^|\s)(?:[-•*]|\d+\))\s+\S/.test(text)) return true;

  const strippedSpokenMoney = text
    .replace(/\b\d+\s+rea(?:l|is)\s+e\s+\d{1,2}\b/gi, ' ')
    .replace(/\b\d+\s+e\s+\d{1,2}\b/g, ' ')
    .replace(/\b(?:um|uma|\d+)\s+(?:quilo|quilos|kilo|kilos|kg|litro|litros|l|metro|metros|m)?\s*e\s+mei[oa]\b/gi, ' ');

  if (/\s+(?:e|mais)\s+/i.test(strippedSpokenMoney)) return true;

  const words = text.split(/\s+/).filter(Boolean);
  const normStart = stripAccents(text).toLowerCase();
  const hasIntentPrefix = /^(?:traz|trazer|compra|comprar|pega|pegar|preciso\s+de|precisamos\s+de|adiciona|adicionar|coloca|colocar|bota|lista)\b/.test(normStart);
  if (hasIntentPrefix && words.length >= 4) return true;

  return words.length >= 9;
}

export function fallbackSplitShoppingText(raw, parseQuickItemFn) {
  const cleaned = String(raw || '')
    .trim()
    .replace(/^(?:traz|trazer|compra|comprar|pega|pegar|precis(?:o|amos)\s+de|adicion(?:a|ar)|coloc(?:a|ar)|lista(?:\s+de\s+compras)?)\s*:?\s+/im, '');

  const protectedDecimals = cleaned.replace(/(\d),(\d)/g, '$1__DEC__$2');
  const protectedMoney = protectedDecimals
    .replace(/(\d+\s+rea(?:l|is))\s+e\s+(\d{1,2}\b)/gi, '$1__EUR__$2')
    .replace(/\b(\d+)\s+e\s+(\d{1,2})\b/g, '$1__EUR__$2')
    .replace(/\b(um|uma|\d+)(\s+(?:quilo|kilo|kg|litro|l|metro|m))?\s+e\s+(mei[oa])\b/gi, '$1$2__EUR__$3');

  const segments = protectedMoney
    .split(/[\n\r;]+|\s*,\s*|\s+(?:e|mais)\s+/i)
    .map((seg) =>
      seg
        .replace(/__DEC__/g, ',')
        .replace(/__EUR__/g, ' e ')
        .replace(/^\s*(?:[-•*]|\d+[.)])\s*/, '')
        .trim()
    )
    .filter((seg) => seg.length >= 2);

  return segments
    .map((seg, idx) => {
      const parsed = typeof parseQuickItemFn === 'function'
        ? parseQuickItemFn(seg)
        : { name: seg, category: 'Geral', quantity: 1, unit: 'un', unit_price: 0, price_mode: 'per_unit', package_size: null, package_unit: null };
      if (!parsed || !String(parsed.name || '').trim()) return null;
      const qty = Number(parsed.quantity) > 0 ? Math.round(Number(parsed.quantity) * 1000) / 1000 : 1;
      const unit = normalizeShoppingUnit(parsed.unit);
      const pkgSize = Number(parsed.package_size) > 0 ? Number(parsed.package_size) : null;
      return {
        id: `ai-shop-${Date.now()}-${idx}`,
        name: String(parsed.name).trim(),
        category: parsed.category || 'Geral',
        quantity: qty,
        unit,
        unit_price: roundMoney(parsed.unit_price),
        price_mode: parsed.price_mode === 'total' ? 'total' : 'per_unit',
        package_size: pkgSize,
        package_unit: pkgSize ? normalizeShoppingUnit(parsed.package_unit || unit) : null,
        selected: true,
      };
    })
    .filter(Boolean);
}

export function normalizeAiShoppingItems(rawItems, inferCategoryFn) {
  if (!Array.isArray(rawItems)) return [];
  return rawItems
    .map((it, idx) => {
      if (!it || !String(it.name || '').trim()) return null;
      const name = String(it.name).trim();
      const unit = normalizeShoppingUnit(it.unit);
      const qtyNum = Number(it.quantity);
      const quantity = Number.isFinite(qtyNum) && qtyNum > 0 ? Math.round(qtyNum * 1000) / 1000 : 1;
      const pkgNum = Number(it.package_size);
      const package_size = Number.isFinite(pkgNum) && pkgNum > 0 ? Math.round(pkgNum * 1000) / 1000 : null;
      const package_unit = package_size ? normalizeShoppingUnit(it.package_unit || unit) : null;
      const cat = String(it.category || '').trim() || (typeof inferCategoryFn === 'function' ? inferCategoryFn(name) : 'Geral');
      return {
        id: `ai-shop-${Date.now()}-${idx}`,
        name,
        category: cat,
        quantity,
        unit,
        unit_price: roundMoney(it.unit_price),
        price_mode: it.price_mode === 'total' ? 'total' : 'per_unit',
        package_size,
        package_unit,
        selected: true,
      };
    })
    .filter(Boolean);
}

function normalizeIsoDate(raw, fallbackIso) {
  const s = String(raw || '').trim();
  if (/^\d{4}-\d{2}-\d{2}/.test(s)) return s.slice(0, 10);
  const br = s.match(/^(\d{2})\/(\d{2})\/(\d{4})$/);
  if (br) return `${br[3]}-${br[2]}-${br[1]}`;
  return fallbackIso;
}

function normalizeNullableIsoDate(raw) {
  const s = String(raw || '').trim();
  if (!s) return null;
  if (/^\d{4}-\d{2}-\d{2}/.test(s)) return s.slice(0, 10);
  const br = s.match(/^(\d{2})\/(\d{2})\/(\d{4})$/);
  if (br) return `${br[3]}-${br[2]}-${br[1]}`;
  return null;
}

function parseIsoToUtcMs(iso) {
  if (!iso || !/^\d{4}-\d{2}-\d{2}/.test(iso)) return null;
  const [y, m, d] = iso.slice(0, 10).split('-').map(Number);
  if (!y || !m || !d) return null;
  return Date.UTC(y, m - 1, d);
}

function normalizeFinanceCategory(raw, type) {
  const val = String(raw || '').trim();
  const allowed = type === 'income' ? FINANCE_INCOME_CATEGORIES : FINANCE_EXPENSE_CATEGORIES;
  return allowed.find((c) => c.toLowerCase() === val.toLowerCase()) || 'Outros';
}

function tokenizeFinanceDescription(raw) {
  return stripAccents(raw)
    .toLowerCase()
    .replace(/\(\d{1,2}\/\d{1,2}\)/g, ' ')
    .replace(/[^a-z0-9\s]/g, ' ')
    .split(/\s+/)
    .filter((t) => t.length >= 2 && !FINANCE_NOISE_TOKENS.has(t));
}

function tokenOverlapSimilarity(tokensA, tokensB) {
  if (!tokensA.length || !tokensB.length) return 0;
  let hits = 0;
  for (const ta of tokensA) {
    if (tokensB.some((tb) => tb === ta || (ta.length >= 4 && tb.length >= 4 && (ta.startsWith(tb) || tb.startsWith(ta))))) {
      hits++;
    }
  }
  return hits / Math.min(tokensA.length, tokensB.length);
}

function minDayDistance(msListA, msListB) {
  if (!msListA.length || !msListB.length) return Infinity;
  let best = Infinity;
  for (const a of msListA) {
    for (const b of msListB) {
      const diff = Math.abs(a - b) / 86400000;
      if (diff < best) best = diff;
    }
  }
  return best;
}

export function detectDuplicateTransaction(candidate, existingTransactions) {
  const list = Array.isArray(existingTransactions) ? existingTransactions : [];
  const candType = candidate.type === 'income' ? 'income' : 'expense';
  const candAmount = roundMoney(candidate.amount);
  const candTokens = tokenizeFinanceDescription(candidate.description);
  const candRawTokens = candidate.raw_description ? tokenizeFinanceDescription(candidate.raw_description) : [];
  const allCandTokens = Array.from(new Set([...candTokens, ...candRawTokens]));
  const candDates = [parseIsoToUtcMs(candidate.date), parseIsoToUtcMs(candidate.due_date)].filter((x) => x !== null);

  for (const tx of list) {
    const txType = tx.type === 'income' ? 'income' : 'expense';
    if (txType !== candType) continue;
    const amountDiff = Math.abs(candAmount - Number(tx.amount || 0));
    if (amountDiff > 0.05) continue;

    const txDates = [parseIsoToUtcMs(tx.date), parseIsoToUtcMs(tx.due_date)].filter((x) => x !== null);
    const dayDiff = minDayDistance(candDates, txDates);
    if (dayDiff > 3) continue;

    const txTokens = tokenizeFinanceDescription(tx.description);
    const sim = tokenOverlapSimilarity(allCandTokens, txTokens);
    const exactAmtSameDay = amountDiff <= 0.01 && dayDiff === 0;
    if (sim >= 0.45 || exactAmtSameDay) {
      return tx;
    }
  }
  return null;
}

function formatIsoPtBr(iso) {
  if (!iso || !/^\d{4}-\d{2}-\d{2}/.test(iso)) return String(iso || '');
  const [y, m, d] = iso.slice(0, 10).split('-');
  return `${d}/${m}/${y}`;
}

export function normalizeAiFinanceResponse(data, mode, existingTransactions, todayIso) {
  const safeToday = normalizeIsoDate(todayIso, new Date().toISOString().slice(0, 10));
  const statementDue = normalizeNullableIsoDate(data?.statement_due_date);
  const issuerBank = data?.issuer_bank ? String(data.issuer_bank).trim() : null;
  const statementTotal = Number(data?.statement_total) > 0 ? roundMoney(data.statement_total) : null;
  const rawList = Array.isArray(data?.transactions) ? data.transactions : [];

  const items = rawList
    .map((t, idx) => {
      if (!t) return null;
      const description = String(t.description || '').trim();
      const amount = roundMoney(t.amount);
      if (!description || amount <= 0) return null;

      const type = t.type === 'income' ? 'income' : 'expense';
      const category = normalizeFinanceCategory(t.category, type);
      const date = normalizeIsoDate(t.date, safeToday);
      const due_date = normalizeNullableIsoDate(t.due_date) || statementDue;
      const paid_status = (t.paid_status || (mode === 'statement_import' ? 'pending' : 'paid')) === 'pending'
        ? 'pending'
        : 'paid';
      const instCount = mode === 'statement_import'
        ? 1
        : Math.min(24, Math.max(1, Math.round(Number(t.installments_count) || 1)));
      const amount_is_total = t.amount_is_total !== undefined ? Boolean(t.amount_is_total) : true;
      const recurrence = mode === 'statement_import'
        ? null
        : ['daily', 'weekly', 'monthly', 'yearly'].includes(String(t.recurrence || '').trim())
          ? String(t.recurrence).trim()
          : null;

      const draft = {
        id: `ai-tx-${Date.now()}-${idx}`,
        description,
        raw_description: t.raw_description ? String(t.raw_description).trim() : null,
        amount,
        type,
        category,
        date,
        due_date,
        paid_status,
        installments_count: instCount,
        amount_is_total,
        recurrence,
        installment_label: t.installment_label ? String(t.installment_label).trim() : null,
        possible_duplicate: false,
        duplicate_reason: null,
        selected: true,
      };
      const dup = detectDuplicateTransaction(draft, existingTransactions);
      if (dup) {
        draft.possible_duplicate = true;
        draft.duplicate_reason = `Já existe: ${dup.description} (${formatIsoPtBr(dup.date)})`;
        draft.selected = false;
      }
      return draft;
    })
    .filter(Boolean);

  return {
    mode,
    issuer_bank: issuerBank,
    statement_due_date: statementDue,
    statement_total: statementTotal,
    items,
    used_local_fallback: false,
    info_banner: null,
  };
}

function clampDay(year, month1To12, day) {
  const days = new Date(year, month1To12, 0).getDate();
  return Math.min(Math.max(1, day), days);
}

function shiftIsoMonths(iso, addMonths) {
  const [y, m, d] = iso.slice(0, 10).split('-').map(Number);
  const dt = new Date(y, (m - 1) + addMonths, 1);
  const ty = dt.getFullYear();
  const tm = dt.getMonth() + 1;
  const cd = clampDay(ty, tm, d);
  return `${ty}-${String(tm).padStart(2, '0')}-${String(cd).padStart(2, '0')}`;
}

function shiftIsoDays(iso, addDays) {
  const [y, m, d] = iso.slice(0, 10).split('-').map(Number);
  const dt = new Date(Date.UTC(y, m - 1, d + addDays));
  return dt.toISOString().slice(0, 10);
}

export function fallbackParseFinanceText(raw, existingTransactions, todayIso) {
  const safeToday = normalizeIsoDate(todayIso, new Date().toISOString().slice(0, 10));
  const [baseY, baseM, baseD] = safeToday.split('-').map(Number);

  const protectedMoney = String(raw || '')
    .trim()
    .replace(/(\d+\s+rea(?:l|is))\s+e\s+(\d{1,2}\b)/gi, '$1__EUR__$2')
    .replace(/\b(\d+)\s+e\s+(\d{1,2})\b/g, '$1__EUR__$2');

  const clauses = protectedMoney
    .split(/[\n\r;]+|\s+(?:e(?=\s+(?:gastei|paguei|recebi|transferi|comprei|r\$|\d)))\s*/i)
    .map((c) => c.replace(/__EUR__/g, ' e ').trim())
    .filter((c) => c.length >= 3);

  const items = clauses
    .map((clause, idx) => {
      const low = stripAccents(clause).toLowerCase();
      const isIncome = /\b(recebi|recebimento|salario|pagamento recebido|freela|venda|pix recebido|entrada)\b/.test(low);
      const type = isIncome ? 'income' : 'expense';

      let installments_count = 1;
      let amount_is_total = true;
      const instPer = low.match(/(\d{1,2})\s*x\s*(?:de\s*)?(?:r\$\s*)?(\d+(?:[.,]\d{1,2})?)/i);
      const instEm = low.match(/(?:em\s+)?(\d{1,2})\s*x\b/i);
      if (instPer) {
        installments_count = Math.min(24, Math.max(1, parseInt(instPer[1], 10) || 1));
        amount_is_total = false;
      } else if (instEm) {
        installments_count = Math.min(24, Math.max(1, parseInt(instEm[1], 10) || 1));
        amount_is_total = true;
      }

      const cleanMoneyText = clause
        .replace(/\b(?:dia|venc(?:e|imento)?(?:\s+dia)?)\s+\d{1,2}(?:\/\d{1,2}(?:\/\d{2,4})?)?/gi, ' ')
        .replace(/\b(?:em\s+)?\d{1,2}\s*x(?:\s+de)?\b/gi, ' ')
        .replace(/(\d+)\s+rea(?:l|is)\s+e\s+(\d{1,2})\b/gi, '$1.$2');

      const moneyMatch = cleanMoneyText.match(/(?:r\$\s*)?(\d{1,3}(?:\.\d{3})*(?:,\d{1,2})|\d+(?:[.,]\d{1,2})?)/i);
      const amount = roundMoney(moneyMatch ? parseBrAmount(moneyMatch[1]) : 0);
      if (amount <= 0) return null;

      let date = safeToday;
      if (low.includes('ontem')) date = shiftIsoDays(safeToday, -1);
      else if (low.includes('amanha')) date = shiftIsoDays(safeToday, 1);

      let due_date = null;
      const brDate = low.match(/(\d{1,2})\/(\d{1,2})(?:\/(\d{2,4}))?/);
      const dueDay = low.match(/(?:venc(?:e|endo|imento)?(?:\s+dia)?|para(?:\s+o)?\s+dia)\s+(\d{1,2})\b/);
      if (brDate) {
        const dd = parseInt(brDate[1], 10);
        const mm = Math.min(12, Math.max(1, parseInt(brDate[2], 10)));
        const yyRaw = brDate[3] ? parseInt(brDate[3], 10) : baseY;
        const yy = yyRaw < 100 ? 2000 + yyRaw : yyRaw;
        due_date = `${yy}-${String(mm).padStart(2, '0')}-${String(clampDay(yy, mm, dd)).padStart(2, '0')}`;
      } else if (dueDay) {
        const dd = parseInt(dueDay[1], 10);
        const dt = dd < baseD ? new Date(baseY, baseM, 1) : new Date(baseY, baseM - 1, 1);
        const ty = dt.getFullYear();
        const tm = dt.getMonth() + 1;
        due_date = `${ty}-${String(tm).padStart(2, '0')}-${String(clampDay(ty, tm, dd)).padStart(2, '0')}`;
      }

      const isPending = Boolean(due_date) ||
        /\b(venc\w*|pendente|boleto|fatura|cartao|pagar)\b/.test(low) ||
        installments_count > 1;

      let category = 'Outros';
      if (isIncome) {
        category = low.includes('salario') ? 'Salário' : 'Outros';
      } else if (/uber|99|gasolina|combustivel|onibus|metro|passagem|estacionamento|pedagio/.test(low)) {
        category = 'Transporte';
      } else if (/aluguel|condominio|luz|energia|agua|internet|gas|iptu|reforma/.test(low)) {
        category = 'Moradia';
      } else if (/mercado|supermercado|acougue|padaria|lanche|ifood|restaurante|cafe|almoco|jantar|pizza/.test(low)) {
        category = 'Alimentação';
      } else if (/cinema|netflix|spotify|show|bar|viagem|lazer|jogo|academia/.test(low)) {
        category = 'Lazer';
      }

      const bankTags = [
        ['nubank', 'Nubank'],
        ['itau', 'Itaú'],
        ['inter', 'Inter'],
        ['bradesco', 'Bradesco'],
        ['mercado pago', 'Merc. Pago'],
        ['carteira', 'Carteira'],
      ];
      const foundBank = bankTags.find(([k]) => low.includes(k))?.[1] || null;

      let desc = clause
        .replace(/\b(?:gastei|paguei|recebi|comprei|lance|lancar)\b/gi, ' ')
        .replace(/r\$\s*\d+(?:[.,]\d{1,2})?/gi, ' ')
        .replace(/\b\d+\s*rea(?:l|is)(?:\s+e\s+\d{1,2})?\b/gi, ' ')
        .replace(/\b(?:venc(?:e|endo|imento)?|para(?:\s+o)?)\s+(?:dia\s+)?\d{1,2}(?:\/\d{1,2})?\b/gi, ' ')
        .replace(/\b(?:em\s+)?\d{1,2}\s*x(?:\s+de\s*\d+(?:[.,]\d{1,2})?)?\b/gi, ' ')
        .replace(/\b\d+(?:[.,]\d{1,2})?\b/g, ' ')
        .replace(/\b(?:no|na|do|da|de|em)\s*$/gi, ' ')
        .replace(/\s+/g, ' ')
        .trim();

      if (!desc) desc = category;
      desc = desc.charAt(0).toUpperCase() + desc.slice(1);
      if (foundBank && !desc.toLowerCase().includes(foundBank.toLowerCase())) {
        desc = `${desc} (${foundBank})`;
      }

      const draft = {
        id: `ai-tx-${Date.now()}-${idx}`,
        description: desc,
        raw_description: null,
        amount,
        type,
        category,
        date,
        due_date,
        paid_status: isPending ? 'pending' : 'paid',
        installments_count,
        amount_is_total,
        recurrence: null,
        installment_label: null,
        possible_duplicate: false,
        duplicate_reason: null,
        selected: true,
      };
      const dup = detectDuplicateTransaction(draft, existingTransactions);
      if (dup) {
        draft.possible_duplicate = true;
        draft.duplicate_reason = `Já existe: ${dup.description} (${formatIsoPtBr(dup.date)})`;
        draft.selected = false;
      }
      return draft;
    })
    .filter(Boolean);

  return {
    mode: 'finance_text',
    issuer_bank: null,
    statement_due_date: null,
    statement_total: null,
    items,
    used_local_fallback: true,
    info_banner: items.length ? 'Interpretado localmente (modo offline/demo).' : null,
  };
}

export function buildInstallmentPayloads(item) {
  const count = Math.min(24, Math.max(1, Math.round(Number(item.installments_count) || 1)));
  const cleanBase = {
    description: String(item.description || '').trim(),
    amount: roundMoney(item.amount),
    type: item.type === 'income' ? 'income' : 'expense',
    category: normalizeFinanceCategory(item.category, item.type),
    date: item.date,
    due_date: item.due_date || null,
    paid_status: item.paid_status === 'pending' ? 'pending' : 'paid',
    recurrence: item.recurrence || null,
    recurrence_end: null,
    parent_id: null,
  };
  if (count <= 1) return [cleanBase];

  const totalCents = Math.round(cleanBase.amount * 100);
  const amountIsTotal = item.amount_is_total !== false;
  const eachCents = amountIsTotal ? Math.floor(totalCents / count) : totalCents;
  const firstCents = amountIsTotal ? totalCents - eachCents * (count - 1) : totalCents;
  const baseDue = cleanBase.due_date || cleanBase.date;

  return Array.from({ length: count }, (_, i) => ({
    ...cleanBase,
    description: `${cleanBase.description} (${i + 1}/${count})`,
    amount: (i === 0 ? firstCents : eachCents) / 100,
    date: shiftIsoMonths(cleanBase.date, i),
    due_date: shiftIsoMonths(baseDue, i),
    paid_status: i === 0 ? cleanBase.paid_status : 'pending',
    recurrence: null,
    recurrence_end: null,
  }));
}

export function expandSelectedToTransactionPayloads(items) {
  const out = [];
  for (const item of Array.isArray(items) ? items : []) {
    if (!item?.selected || !String(item.description || '').trim() || Number(item.amount) <= 0) continue;
    out.push(...buildInstallmentPayloads(item));
  }
  return out;
}
