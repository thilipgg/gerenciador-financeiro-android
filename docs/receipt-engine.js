// =====================================================================
// MOTOR PURO DE CUPOM FISCAL NFC-e RJ / FOTO IA / AUDITORIA / HISTÓRICO
// Espelho ES Module puro do ReceiptEngine.kt (zero dependências DOM).
// =====================================================================

const AISLE_CATEGORIES = [
  'Hortifruti',
  'Açougue',
  'Padaria',
  'Laticínios',
  'Mercearia',
  'Bebidas',
  'Limpeza',
  'Higiene',
  'Pet',
  'Geral',
];

const UF_CODES = {
  '11': 'RO', '12': 'AC', '13': 'AM', '14': 'RR', '15': 'PA', '16': 'AP',
  '17': 'TO', '21': 'MA', '22': 'PI', '23': 'CE', '24': 'RN', '25': 'PB',
  '26': 'PE', '27': 'AL', '28': 'SE', '29': 'BA', '31': 'MG', '32': 'ES',
  '33': 'RJ', '35': 'SP', '41': 'PR', '42': 'SC', '43': 'RS', '50': 'MS',
  '51': 'MT', '52': 'GO', '53': 'DF',
};

const BRL_FORMATTER = new Intl.NumberFormat('pt-BR', {
  style: 'currency',
  currency: 'BRL',
});

function stripAccents(input) {
  return String(input || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '');
}

function roundMoney(value) {
  const num = Number(value);
  if (!Number.isFinite(num)) return 0;
  const rounded = (Math.sign(num) * Math.round(Math.abs(num) * 100 + 1e-9)) / 100;
  return Object.is(rounded, -0) ? 0 : rounded;
}

function formatCurrency(value) {
  const num = Math.abs(Number(value));
  return BRL_FORMATTER.format(Number.isFinite(num) ? num : 0);
}

function parseAmount(raw) {
  if (typeof raw === 'number') return Number.isFinite(raw) ? raw : 0;
  const str = String(raw || '').trim().replace(/[R$\s]/g, '');
  if (!str) return 0;
  let normalized = str;
  if (str.includes(',') && str.includes('.')) {
    normalized = str.lastIndexOf(',') > str.lastIndexOf('.')
      ? str.replace(/\./g, '').replace(',', '.')
      : str.replace(/,/g, '');
  } else if (str.includes(',')) {
    normalized = str.replace(',', '.');
  }
  const parsed = Number(normalized);
  return Number.isFinite(parsed) ? parsed : 0;
}

function formatQty(qty, unit) {
  const cleanUnit = unit || 'un';
  const num = Number(qty) || 1;
  const isWhole = Math.abs(num - Math.round(num)) < 0.001;
  const numStr = isWhole
    ? String(Math.round(num))
    : num.toLocaleString('pt-BR', { maximumFractionDigits: 3 });
  return `${numStr} ${cleanUnit}`;
}

function isContinuousMeasureUnit(unit) {
  const u = String(unit || '').trim().toLowerCase();
  return ['kg', 'g', 'l', 'lt', 'litro', 'litros', 'ml', 'm', 'metro', 'metros', 'cm'].includes(u);
}

function effectiveBillingQuantity(quantity, unit) {
  const q = Number(quantity);
  const safeQty = Number.isFinite(q) && q > 0 ? q : 1;
  const u = String(unit || '').trim().toLowerCase();
  const factor = (u === 'g' || u === 'ml') ? 0.001 : u === 'cm' ? 0.01 : 1.0;
  return safeQty * factor;
}

function pricingUnitLabel(unit) {
  const u = String(unit || '').trim().toLowerCase();
  if (u === 'kg' || u === 'g') return 'kg';
  if (u === 'l' || u === 'lt' || u === 'litro' || u === 'litros' || u === 'ml') return 'L';
  if (u === 'm' || u === 'metro' || u === 'metros' || u === 'cm') return 'm';
  return String(unit || '').trim() || 'un';
}

function computeNormalizedUnitPrice(price, amount, unit) {
  const p = Number(price);
  const a = Number(amount);
  if (!Number.isFinite(p) || !Number.isFinite(a) || p <= 0 || a <= 0) return null;
  const u = String(unit || '').trim().toLowerCase();
  let baseAmount = a;
  let baseLabel = 'un';
  if (u === 'kg') {
    baseLabel = 'kg';
  } else if (u === 'g') {
    baseAmount = a / 1000;
    baseLabel = 'kg';
  } else if (u === 'l' || u === 'lt' || u === 'litro' || u === 'litros') {
    baseLabel = 'L';
  } else if (u === 'ml') {
    baseAmount = a / 1000;
    baseLabel = 'L';
  } else if (u === 'm' || u === 'metro' || u === 'metros') {
    baseLabel = 'm';
  } else if (u === 'cm') {
    baseAmount = a / 100;
    baseLabel = 'm';
  }
  if (baseAmount <= 0) return null;
  const perBase = roundMoney(p / baseAmount);
  return {
    pricePerBaseUnit: perBase,
    baseUnitLabel: baseLabel,
    formattedTag: `${formatCurrency(perBase)} / ${baseLabel}`,
  };
}

function computeItemSubtotalLocal(item) {
  const price = Number(item?.unit_price) || 0;
  if (price <= 0) return 0;
  if (String(item?.price_mode || '').toLowerCase() === 'total') return roundMoney(price);
  return roundMoney(effectiveBillingQuantity(item?.quantity, item?.unit) * price);
}

function computeItemNormLocal(item) {
  const subtotal = computeItemSubtotalLocal(item);
  if (subtotal <= 0) return null;
  const mode = String(item?.price_mode || 'per_unit').toLowerCase();
  const safeQty = Number(item?.quantity) > 0 ? Number(item.quantity) : 1;
  if (isContinuousMeasureUnit(item?.unit)) {
    if (mode === 'per_unit') {
      const basePrice = roundMoney(Number(item?.unit_price) || 0);
      const baseLabel = pricingUnitLabel(item?.unit);
      return { pricePerBaseUnit: basePrice, baseUnitLabel: baseLabel };
    }
    return computeNormalizedUnitPrice(subtotal, safeQty, item.unit);
  }
  const pkgSize = Number(item?.package_size);
  const pkgUnit = item?.package_unit;
  if (pkgSize > 0 && pkgUnit) {
    return mode === 'per_unit'
      ? computeNormalizedUnitPrice(Number(item?.unit_price) || 0, pkgSize, pkgUnit)
      : computeNormalizedUnitPrice(subtotal, pkgSize * safeQty, pkgUnit);
  }
  return null;
}

function inferCategory(name) {
  const norm = stripAccents(name).toLowerCase();
  const hasAny = (...kws) => kws.some((k) => norm.includes(k));
  if (hasAny('patinho', 'alcatra', 'picanha', 'carne', 'frango', 'file', 'bife', 'linguica', 'salsicha', 'porco', 'peixe', 'tilapia', 'bacon', 'costela', 'acem')) return 'Açougue';
  if (hasAny('banana', 'maca', 'uva', 'laranja', 'limao', 'tomate', 'cebola', 'alho', 'batata', 'alface', 'cenoura', 'abobrinha', 'morango', 'mamao', 'abacate', 'cheiro verde', 'hortifruti')) return 'Hortifruti';
  if (hasAny('leite', 'queijo', 'mussarela', 'prato', 'requeijao', 'manteiga', 'iogurte', 'creme de leite', 'presunto', 'nata')) return 'Laticínios';
  if (hasAny('pao', 'bisnaguinha', 'bolo', 'torrada', 'croissant', 'tapioca', 'pao de forma')) return 'Padaria';
  if (hasAny('detergente', 'sabao', 'amaciante', 'agua sanitaria', 'desinfetante', 'esponja', 'limpa', 'multiuso', 'saco de lixo', 'alcool', 'veja', 'omo')) return 'Limpeza';
  if (hasAny('sabonete', 'shampoo', 'condicionador', 'pasta de dente', 'creme dental', 'escova', 'desodorante', 'papel higienico', 'absorvente', 'fralda', 'fio dental')) return 'Higiene';
  if (hasAny('agua', 'refrigerante', 'coca', 'guarana', 'suco', 'cerveja', 'vinho', 'energetico', 'cha', 'mate')) return 'Bebidas';
  if (hasAny('racao', 'petisco', 'areia gato', 'tapete higienico')) return 'Pet';
  if (hasAny('arroz', 'feijao', 'cafe', 'acucar', 'sal', 'oleo', 'azeite', 'macarrao', 'molho', 'farinha', 'aveia', 'biscoito', 'bolacha', 'chocolate', 'achocolatado')) return 'Mercearia';
  return 'Geral';
}

export function extractAccessKey(input) {
  if (!input) return null;
  const s = String(input);
  const urlMatch = s.match(/[?&]p=(\d{44})/);
  if (urlMatch) return urlMatch[1];

  const contiguous = s.match(/\b(\d{44})\b/);
  if (contiguous) return contiguous[1];

  const grouped = s.match(/(?:\d[\s.-]*){44}/g) || [];
  for (const g of grouped) {
    const digits = g.replace(/\D/g, '');
    if (digits.length === 44) return digits;
  }

  const allDigits = s.replace(/\D/g, '');
  return allDigits.length === 44 ? allDigits : null;
}

export function extractStateUfFromAccessKey(accessKey) {
  const digits = String(accessKey || '').replace(/\D/g, '');
  if (digits.length < 2) return null;
  return UF_CODES[digits.slice(0, 2)] || null;
}

export function resolveSefazUrl(rawInput) {
  const cleaned = String(rawInput || '').trim().replace(/[\r\n]+/g, '');
  if (!cleaned) return null;
  let withScheme = null;
  if (/^https?:\/\//i.test(cleaned)) {
    withScheme = cleaned.replace(/^http:\/\//i, 'https://');
  } else if (/^(?:www4|nfce|consultadfe)\.fazenda\.rj\.gov\.br/i.test(cleaned)) {
    withScheme = `https://${cleaned}`;
  }
  if (withScheme) {
    return withScheme.replace(
      /^https:\/\/(?:www4|nfce)\.fazenda\.rj\.gov\.br/i,
      'https://consultadfe.fazenda.rj.gov.br',
    );
  }
  const key = extractAccessKey(cleaned);
  if (!key) return null;
  return 'https://consultadfe.fazenda.rj.gov.br/consultaDFe/paginas/consultaChaveAcesso.faces';
}

export function normalizeReceiptUnit(raw) {
  const clean = stripAccents(raw || '')
    .toLowerCase()
    .replace(/un:|unid|\./g, '')
    .trim();
  if (['kg', 'kilo', 'quilo', 'kgs'].includes(clean)) return 'kg';
  if (['g', 'gr', 'grama', 'gramas'].includes(clean)) return 'g';
  if (['l', 'lt', 'lts', 'litro', 'litros'].includes(clean)) return 'L';
  if (['ml', 'mls'].includes(clean)) return 'ml';
  if (['m', 'mt', 'metro', 'metros'].includes(clean)) return 'm';
  if (clean === 'cm') return 'cm';
  return 'un';
}

export function cleanReceiptProductName(rawName) {
  let working = String(rawName || '')
    .trim()
    .replace(/\(?\s*C[oó]digo:\s*[^)]+\)?/gi, '')
    .replace(/\s+/g, ' ')
    .trim();

  if (!working) return '';

  const replacements = [
    [/\bCARNE\s+BOV(?:INA)?\s+PATIN(?:HO)?\b/gi, 'Patinho Bovino'],
    [/\bPATIN\b/gi, 'Patinho'],
    [/\bFILE\s+FRANG(?:O)?\b/gi, 'Filé de Frango'],
    [/\bLEITE\s+UHT\s+INT(?:EGRAL)?\b/gi, 'Leite Integral'],
    [/\bLEITE\s+UHT\s+DESN(?:ATADO)?\b/gi, 'Leite Desnatado'],
    [/\bAZ(?:EITE)?\s+E\.?V\.?\b/gi, 'Azeite Extra Virgem'],
    [/\bDET(?:ERGENTE)?\s+LIQ(?:UIDO)?\b/gi, 'Detergente Líquido'],
    [/\bSAB(?:AO)?\s+PO\b/gi, 'Sabão em Pó'],
    [/\bPAP(?:EL)?\s+HIG(?:IENICO)?\b/gi, 'Papel Higiênico'],
    [/\bCAFE\s+TORR?(?:ADO)?(?:\s+MOI(?:DO)?)?\b/gi, 'Café Torrado'],
    [/\bARR(?:OZ)?\s+TP\s*1\b/gi, 'Arroz Tipo 1'],
    [/\bMUSSAR(?:ELA)?\b/gi, 'Queijo Mussarela'],
    [/\b(?:QJO|QUEIJ)\b/gi, 'Queijo'],
    [/\bREFRIG\b/gi, 'Refrigerante'],
    [/\bACUC\b/gi, 'Açúcar'],
    [/\bFEIJ\b/gi, 'Feijão'],
    [/\bMACARR\b/gi, 'Macarrão'],
    [/\bMANTEIG\b/gi, 'Manteiga'],
    [/\bMARG\b/gi, 'Margarina'],
    [/\bIOG\b/gi, 'Iogurte'],
    [/\bLING\b/gi, 'Linguiça'],
    [/\bBISC\b/gi, 'Biscoito'],
    [/\bCHOC\b/gi, 'Chocolate'],
    [/\bCERV\b/gi, 'Cerveja'],
    [/\bRESF(?:RIADA|RIADO)?\b/gi, ''],
    [/\bCONG(?:ELADA|ELADO)?\b/gi, ''],
    [/\bBOV\b/gi, 'Bovino'],
    [/\bINT\b/gi, 'Integral'],
    [/\bPCT\b/gi, ''],
    [/\bVD\b/gi, ''],
    [/\bKG\s*$/gi, ''],
    [/\bUN\s*$/gi, ''],
  ];

  for (const [regex, rep] of replacements) {
    working = working.replace(regex, rep);
  }
  working = working.replace(/\s+/g, ' ').replace(/^[\s\-/.]+|[\s\-/.]+$/g, '');
  if (!working) working = String(rawName || '').trim();

  const lowerWords = new Set(['de', 'do', 'da', 'dos', 'das', 'e', 'em', 'com', 'para', 'por']);
  return working
    .toLowerCase()
    .split(' ')
    .filter(Boolean)
    .map((word, idx) => {
      if (/^\d+(?:[,.]\d+)?(?:g|kg|ml|l|m|cm|un)$/i.test(word)) {
        return word.replace(/l$/i, (m) => (word.endsWith('l') && !word.endsWith('ml') ? 'L' : m));
      }
      if (idx > 0 && lowerWords.has(word)) return word;
      return word.charAt(0).toUpperCase() + word.slice(1);
    })
    .join(' ');
}

export function normalizeProductKey(name) {
  const cleaned = cleanReceiptProductName(name);
  const ascii = stripAccents(cleaned || name).toLowerCase();
  const stopWords = new Set([
    'de', 'do', 'da', 'dos', 'das', 'e', 'com', 'para', 'sem',
    'tipo', 'tp', 'bovino', 'bov', 'resf', 'cong', 'uht', 'pirac',
    'gallo', 'italac', 'parmalat', 'eleg', 'liquido', 'liq', 'po',
    'vidro', 'lata', 'fardo', 'saco', 'pct', 'cx', 'pote', 'frasco',
    'fatiado', 'fatiada', 'fat', 'bandeja', 'bdj', 'peca', 'pedaco',
    'lanche', 'tradicional', 'trad', 'unid', 'emb', 'pack',
    'kg', 'g', 'gr', 'ml', 'l', 'lt', 'un',
  ]);
  const tokens = Array.from(
    new Set(
      ascii
        .replace(/\b\d+(?:[.,]\d+)?\s*(?:kg|g|gr|ml|l|lt|m|cm|un)?\b/g, ' ')
        .replace(/[^a-z0-9\s]/g, ' ')
        .split(/\s+/)
        .filter((t) => t.length >= 2 && !stopWords.has(t))
    )
  );
  return tokens.length ? tokens.join(' ') : ascii.replace(/[^a-z0-9]/g, '');
}

function buildReceiptItemDraft({
  raw_name,
  canonical_name = null,
  category = null,
  quantity = 1,
  unit = 'un',
  unit_price = 0,
  discount = 0,
  total_price = 0,
  package_size = null,
  package_unit = null,
}) {
  const canonical = canonical_name && String(canonical_name).trim()
    ? String(canonical_name).trim()
    : cleanReceiptProductName(raw_name);
  const cleanCat = AISLE_CATEGORIES.includes(category)
    ? category
    : inferCategory(canonical);
  const cleanQty = Number(quantity) > 0 ? Number(quantity) : 1;
  const cleanUnit = normalizeReceiptUnit(unit);
  const cleanTotal = roundMoney(Math.max(0, Number(total_price) || 0));

  let norm = null;
  if (cleanTotal > 0) {
    if (!isContinuousMeasureUnit(cleanUnit) && Number(package_size) > 0 && package_unit) {
      norm = computeNormalizedUnitPrice(cleanTotal, Number(package_size) * cleanQty, package_unit);
    } else {
      norm = computeNormalizedUnitPrice(cleanTotal, cleanQty, cleanUnit);
    }
  }

  return {
    raw_name: String(raw_name || canonical).trim(),
    canonical_name: canonical || String(raw_name || '').trim(),
    category: cleanCat,
    quantity: cleanQty,
    unit: cleanUnit,
    unit_price: roundMoney(Math.max(0, Number(unit_price) || 0)),
    discount: roundMoney(Math.max(0, Number(discount) || 0)),
    total_price: cleanTotal,
    package_size: Number(package_size) > 0 ? Number(package_size) : null,
    package_unit: package_size > 0 && package_unit ? normalizeReceiptUnit(package_unit) : null,
    normalized_unit_price: norm ? norm.pricePerBaseUnit : null,
    normalized_base_unit: norm ? norm.baseUnitLabel : null,
  };
}

function extractReceiptMetaFromText(text) {
  const lines = String(text || '')
    .split(/\r?\n/)
    .map((l) => l.replace(/\s+/g, ' ').trim())
    .filter(Boolean);

  const store_name = lines.find((line) =>
    /[A-Za-zÀ-ÿ]/.test(line) &&
    !/^(?:DOCUMENTO\s+AUXILIAR|DANFE|NFC-?E|CNPJ|Chave|Protocolo)/i.test(line)
  ) || '';

  const cnpjMatch = text.match(/\d{2}\.\d{3}\.\d{3}\/\d{4}-\d{2}/);
  const cityMatch = text.match(/-\s*([A-Za-zÀ-ÿ\s]{3,30})\s*-\s*RJ\b/i);
  const dateMatch = text.match(/(\d{2})\/(\d{2})\/(\d{4})(?:\s+(\d{2}:\d{2}(?::\d{2})?))?/);
  let issued_at = '';
  if (dateMatch) {
    const [, dd, mm, yyyy, tRaw] = dateMatch;
    const tFull = tRaw ? (tRaw.length === 5 ? `${tRaw}:00` : tRaw) : '12:00:00';
    issued_at = `${yyyy}-${mm}-${dd}T${tFull}-03:00`;
    const ms = Date.parse(issued_at);
    if (Number.isFinite(ms)) issued_at = new Date(ms).toISOString();
  }

  const subtotalMatch = text.match(/(?:Valor\s+total|Subtotal)\s*(?:dos\s+itens)?\s*(?:R\$)?\s*:?\s*([\d.,]+)/i);
  const discountMatch = text.match(/Descontos?\s*(?:R\$)?\s*:?\s*([\d.,]+)/i);
  const totalMatch = text.match(/(?:Valor\s+a\s+pagar|Total\s+a\s+pagar|Valor\s+pago)\s*(?:R\$)?\s*:?\s*([\d.,]+)/i);
  const paymentMatch = text.match(/(?:Forma\s+de\s+pagamento\s*:?\s*\n?\s*|Pagamento\s*:?\s*)(Cart[aã]o[^\n\r]*|PIX[^\n\r]*|Dinheiro[^\n\r]*|D[eé]bito[^\n\r]*|Cr[eé]dito[^\n\r]*)/i);

  const subtotal_amount = roundMoney(subtotalMatch ? parseAmount(subtotalMatch[1]) : 0);
  const discount_amount = roundMoney(discountMatch ? parseAmount(discountMatch[1]) : 0);
  const total_amount = roundMoney(totalMatch ? parseAmount(totalMatch[1]) : subtotal_amount);

  return {
    store_name,
    store_cnpj: cnpjMatch ? cnpjMatch[0] : null,
    store_city: cityMatch ? cityMatch[1].trim() : null,
    issued_at,
    subtotal_amount,
    discount_amount,
    total_amount,
    payment_method: paymentMatch ? paymentMatch[1].trim() : null,
  };
}

function parsePureMoneyLine(line) {
  const clean = String(line || '').replace(/R\$/g, '').trim();
  return /^\d{1,5}[,.]\d{2}$/.test(clean) ? parseAmount(clean) : 0;
}

export function parseSefazPlainText(rawText, sourceUrl = null, source = 'pasted_text') {
  const text = String(rawText || '').trim();
  if (text.length < 12) return null;

  const lines = text.split(/\r?\n/).map((l) => l.replace(/\s+/g, ' ').trim());
  const access_key = extractAccessKey(text) || extractAccessKey(sourceUrl);
  const state_uf = extractStateUfFromAccessKey(access_key) || 'RJ';
  const meta = extractReceiptMetaFromText(text);

  const itemMetaLineRegex = /Qtde\.?\s*:?\s*([\d.,]+)\s*(?:UN\s*:?\s*([A-Za-zÀ-ÿ]{1,8}))?(?:.*?(?:Vl\.?\s*Unit\.?|V\.?\s*Unit)\s*:?\s*(?:R\$\s*)?([\d.,]+))?(?:.*?(?:Vl\.?\s*Total|Valor\s+Total|Total)\s*:?\s*(?:R\$\s*)?([\d.,]+)?)?/i;

  const items = [];
  let lastCandidateName = '';

  for (let idx = 0; idx < lines.length; idx++) {
    const line = lines[idx];
    if (!line) continue;

    const metaMatch = line.match(itemMetaLineRegex);
    if (metaMatch && lastCandidateName) {
      const qty = parseAmount(metaMatch[1]) > 0 ? parseAmount(metaMatch[1]) : 1;
      const unit = normalizeReceiptUnit(metaMatch[2] || 'un');
      let unitPrice = parseAmount(metaMatch[3] || 0);
      let totalPrice = parseAmount(metaMatch[4] || 0);

      if (totalPrice <= 0 && idx + 1 < lines.length) {
        const nextNum = parsePureMoneyLine(lines[idx + 1]);
        if (nextNum > 0) {
          totalPrice = nextNum;
          idx++;
        }
      }
      if (totalPrice <= 0) {
        const trailing = line.match(/(\d+[,.]\d{2})\s*$/);
        if (trailing) totalPrice = parseAmount(trailing[1]);
      }
      if (unitPrice <= 0 && totalPrice > 0) {
        const bill = isContinuousMeasureUnit(unit) ? effectiveBillingQuantity(qty, unit) : qty;
        unitPrice = roundMoney(totalPrice / Math.max(0.001, bill));
      }
      if (totalPrice <= 0 && unitPrice > 0) {
        const bill = isContinuousMeasureUnit(unit) ? effectiveBillingQuantity(qty, unit) : qty;
        totalPrice = roundMoney(bill * unitPrice);
      }

      items.push(buildReceiptItemDraft({
        raw_name: lastCandidateName,
        quantity: qty,
        unit,
        unit_price: unitPrice,
        discount: 0,
        total_price: totalPrice,
      }));
      lastCandidateName = '';
      continue;
    }

    const isHeaderOrFooter = /^(?:DOCUMENTO\s+AUXILIAR|DANFE|CNPJ|IE:|Qtd\.?\s+total|Valor\s+total|Valor\s+a\s+pagar|Desconto|Forma\s+de\s+pagamento|Troco|Consulte\s+pela|Chave\s+de\s+acesso|Protocolo|Consumidor|Emiss[aã]o|\d{44}$|(?:\d{4}\s+){5,})/i.test(line);
    if (!isHeaderOrFooter && /[A-Za-zÀ-ÿ]/.test(line) && parsePureMoneyLine(line) === 0) {
      lastCandidateName = line;
    }
  }

  if (items.length === 0 && meta.total_amount <= 0) return null;

  const itemsSum = roundMoney(items.reduce((a, b) => a + b.total_price, 0));
  const total_amount = meta.total_amount > 0 ? meta.total_amount : itemsSum;
  const discount_amount = meta.discount_amount;
  const subtotal_amount = meta.subtotal_amount > 0
    ? meta.subtotal_amount
    : roundMoney(total_amount + discount_amount);

  return {
    source,
    store_name: meta.store_name || 'Supermercado (NFC-e RJ)',
    store_cnpj: meta.store_cnpj,
    store_city: meta.store_city,
    state_uf,
    access_key,
    issued_at: meta.issued_at || new Date().toISOString(),
    subtotal_amount,
    discount_amount,
    total_amount,
    payment_method: meta.payment_method,
    raw_url: sourceUrl,
    items,
  };
}

export function parseReceiptFromEdgeResponse(data) {
  const rec = data?.receipt || data;
  if (!rec || !Array.isArray(rec.items)) return null;

  const items = rec.items
    .filter((it) => it && (it.raw_name || it.canonical_name))
    .map((it) => buildReceiptItemDraft({
      raw_name: it.raw_name || it.canonical_name,
      canonical_name: it.canonical_name,
      category: it.category,
      quantity: it.quantity,
      unit: it.unit,
      unit_price: it.unit_price,
      discount: it.discount,
      total_price: it.total_price,
      package_size: it.package_size,
      package_unit: it.package_unit,
    }));

  const itemsSum = roundMoney(items.reduce((a, b) => a + b.total_price, 0));
  const total_amount = roundMoney(Number(rec.total_amount) > 0 ? Number(rec.total_amount) : itemsSum);
  const discount_amount = roundMoney(Math.max(0, Number(rec.discount_amount) || 0));
  const subtotal_amount = roundMoney(
    Number(rec.subtotal_amount) > 0 ? Number(rec.subtotal_amount) : total_amount + discount_amount
  );
  const access_key = extractAccessKey(rec.access_key);

  let issued_at = String(rec.issued_at || '').trim();
  if (!issued_at || Number.isNaN(Date.parse(issued_at))) {
    issued_at = /^\d{4}-\d{2}-\d{2}/.test(issued_at)
      ? `${issued_at.slice(0, 10)}T12:00:00Z`
      : new Date().toISOString();
  }

  return {
    source: rec.source || 'ai_photo',
    store_name: String(rec.store_name || 'Supermercado').trim(),
    store_cnpj: rec.store_cnpj ? String(rec.store_cnpj).trim() : null,
    store_city: rec.store_city ? String(rec.store_city).trim() : null,
    state_uf: String(rec.state_uf || extractStateUfFromAccessKey(access_key) || 'RJ').trim().toUpperCase().slice(0, 2),
    access_key,
    issued_at,
    subtotal_amount,
    discount_amount,
    total_amount,
    payment_method: rec.payment_method ? String(rec.payment_method).trim() : null,
    raw_url: null,
    items,
  };
}

function tokenizeProductKey(name) {
  return normalizeProductKey(name).split(' ').filter(Boolean);
}

export function productMatchScore(tokensA, tokensB) {
  if (!tokensA.length || !tokensB.length) return 0;
  const shorter = tokensA.length <= tokensB.length ? tokensA : tokensB;
  const longer = tokensA.length <= tokensB.length ? tokensB : tokensA;

  let hits = 0;
  let maxMatchedLen = 0;
  for (const a of shorter) {
    const matched = longer.some((b) =>
      a === b || (a.length >= 3 && b.length >= 3 && (a.startsWith(b) || b.startsWith(a)))
    );
    if (matched) {
      hits += 1;
      if (a.length > maxMatchedLen) maxMatchedLen = a.length;
    }
  }
  if (hits === 0) return 0;

  const containment = hits / shorter.length;
  const overlap = hits / longer.length;

  if (hits === shorter.length && (shorter.length >= 2 || maxMatchedLen >= 3)) {
    return 0.60 + 0.40 * overlap;
  }
  if (hits >= 2 && containment >= 0.65) {
    return 0.50 * containment + 0.50 * overlap;
  }
  return overlap * containment;
}

function buildHistoricalComparison(recItem, historicalInsights) {
  if (!Array.isArray(historicalInsights) || !historicalInsights.length || Number(recItem.total_price) <= 0) {
    return null;
  }
  const recTokens = tokenizeProductKey(recItem.canonical_name || recItem.raw_name);
  if (!recTokens.length) return null;

  let recNormPrice = Number(recItem.normalized_unit_price) || 0;
  let recBaseUnit = recItem.normalized_base_unit || '';
  if (recNormPrice <= 0 || !recBaseUnit) {
    const calc = computeNormalizedUnitPrice(recItem.total_price, recItem.quantity, recItem.unit);
    if (!calc || calc.pricePerBaseUnit <= 0) return null;
    recNormPrice = calc.pricePerBaseUnit;
    recBaseUnit = calc.baseUnitLabel;
  }

  const compatible = historicalInsights.filter((ins) => ins.baseUnitLabel === recBaseUnit);
  const pool = compatible.length ? compatible : historicalInsights;

  let bestScore = 0;
  let matched = null;
  for (const ins of pool) {
    const insTokens = String(ins.productKey || '').split(' ').filter(Boolean);
    const score = productMatchScore(recTokens, insTokens);
    if (score > bestScore) {
      bestScore = score;
      matched = ins;
    }
  }
  if (!matched || bestScore < 0.55) return null;

  if (matched.baseUnitLabel !== recBaseUnit) {
    return {
      deltaPercent: null,
      badgeLabel: `Histórico (${matched.cheapestStore})`,
      detailText: `Menor registrado: ${formatCurrency(matched.minPrice)}/${matched.baseUnitLabel} em ${matched.cheapestStore}.`,
      isHigher: false,
      isLower: false,
    };
  }

  const baseRef = matched.latestPrice > 0 ? matched.latestPrice : matched.averagePrice;
  const pctDiff = baseRef > 0
    ? Math.round(((recNormPrice - baseRef) / baseRef) * 100)
    : 0;
  const isNewRecordLow = matched.minPrice > 0 && recNormPrice < matched.minPrice * 0.985;

  if (isNewRecordLow) {
    const pctTag = pctDiff < 0 ? `↓ ${Math.abs(pctDiff)}%` : 'recorde';
    return {
      deltaPercent: pctDiff,
      badgeLabel: `Menor preço (${pctTag})`,
      detailText: `Novo menor preço! Antes: ${formatCurrency(matched.minPrice)}/${matched.baseUnitLabel} (${matched.cheapestStore}).`,
      isHigher: false,
      isLower: true,
    };
  }
  if (pctDiff <= -4) {
    return {
      deltaPercent: pctDiff,
      badgeLabel: `↓ ${Math.abs(pctDiff)}% vs última nota`,
      detailText: `Última: ${formatCurrency(matched.latestPrice)}/${matched.baseUnitLabel} (${matched.latestStore}) • Menor: ${formatCurrency(matched.minPrice)} (${matched.cheapestStore}).`,
      isHigher: false,
      isLower: true,
    };
  }
  if (pctDiff >= 4) {
    return {
      deltaPercent: pctDiff,
      badgeLabel: `↑ ${pctDiff}% vs última nota`,
      detailText: `Última: ${formatCurrency(matched.latestPrice)}/${matched.baseUnitLabel} (${matched.latestStore}) • Menor: ${formatCurrency(matched.minPrice)} (${matched.cheapestStore}).`,
      isHigher: true,
      isLower: false,
    };
  }
  return {
    deltaPercent: pctDiff,
    badgeLabel: 'Na média histórica',
    detailText: `Menor registrado: ${formatCurrency(matched.minPrice)}/${matched.baseUnitLabel} (${matched.cheapestStore}).`,
    isHigher: false,
    isLower: false,
  };
}

export function auditCartAgainstReceipt(cartItems, draft, historicalInsights = []) {
  const safeCart = Array.isArray(cartItems) ? cartItems : [];
  const rows = [];
  const recItems = draft?.items || [];

  // Emparelhamento global ótimo (maior pontuação primeiro, priorizando itens com preço/marcados)
  const allPairs = [];
  recItems.forEach((recItem, idx) => {
    const recTokens = tokenizeProductKey(recItem.canonical_name || recItem.raw_name);
    if (!recTokens.length) return;
    for (const c of safeCart) {
      const cTokens = tokenizeProductKey(c.name);
      const score = productMatchScore(recTokens, cTokens);
      if (score >= 0.50) {
        allPairs.push({
          recIndex: idx,
          cartItem: c,
          score,
          hasPrice: Number(c.unit_price) > 0 ? 1 : 0,
          checked: c.checked ? 1 : 0,
        });
      }
    }
  });

  allPairs.sort((a, b) =>
    (b.score - a.score) || (b.hasPrice - a.hasPrice) || (b.checked - a.checked)
  );

  const matchedByRecIndex = new Map();
  const usedCartIds = new Set();
  for (const pair of allPairs) {
    if (!matchedByRecIndex.has(pair.recIndex) && !usedCartIds.has(pair.cartItem.id)) {
      matchedByRecIndex.set(pair.recIndex, pair.cartItem);
      usedCartIds.add(pair.cartItem.id);
    }
  }

  recItems.forEach((recItem, idx) => {
    const matchedCart = matchedByRecIndex.get(idx) || null;
    const hist = buildHistoricalComparison(recItem, historicalInsights);
    if (matchedCart) {
      const cartSub = computeItemSubtotalLocal(matchedCart);
      const receiptTot = roundMoney(recItem.total_price);
      const delta = roundMoney(receiptTot - cartSub);
      const hasCartPrice = Number(matchedCart.unit_price) > 0;

      let status = 'ok';
      if (hasCartPrice) {
        if (delta > 0.05) status = 'overcharged';
        else if (delta < -0.05) status = 'discounted';
      }

      const badgeLabel = !hasCartPrice
        ? 'Preço importado'
        : status === 'overcharged'
          ? `+${formatCurrency(delta)} acima`
          : status === 'discounted'
            ? `Desconto ${formatCurrency(Math.abs(delta))}`
            : 'Conferido ✓';

      const cartRefSuffix = String(matchedCart.name || '').toLowerCase() !== String(recItem.canonical_name || '').toLowerCase()
        ? ` (lista: "${matchedCart.name}")`
        : '';

      const detailText = !hasCartPrice
        ? `Item da lista${cartRefSuffix} sem preço; atualizado para ${formatCurrency(receiptTot)} da nota.`
        : status === 'overcharged'
          ? `No caixa passou ${formatCurrency(receiptTot)} vs ${formatCurrency(cartSub)} anotado${cartRefSuffix}.`
          : status === 'discounted'
            ? `Economia na nota em relação a ${formatCurrency(cartSub)} anotado${cartRefSuffix}.`
            : `Valor conferido 100% com o carrinho${cartRefSuffix}.`;

      rows.push({
        id: `row_${idx}_${matchedCart.id}`,
        displayName: `${recItem.canonical_name} (${formatQty(recItem.quantity, recItem.unit)})`,
        category: recItem.category,
        status,
        cartItem: matchedCart,
        receiptItem: recItem,
        cartSubtotal: cartSub,
        receiptTotal: receiptTot,
        deltaAmount: delta,
        badgeLabel,
        detailText,
        historyDeltaPercent: hist ? hist.deltaPercent : null,
        historyBadgeLabel: hist ? hist.badgeLabel : null,
        historyDetailText: hist ? hist.detailText : null,
        historyIsHigher: Boolean(hist?.isHigher),
        historyIsLower: Boolean(hist?.isLower),
      });
    } else {
      const receiptTot = roundMoney(recItem.total_price);
      rows.push({
        id: `extra_${idx}`,
        displayName: `${recItem.canonical_name} (${formatQty(recItem.quantity, recItem.unit)})`,
        category: recItem.category,
        status: 'extra',
        cartItem: null,
        receiptItem: recItem,
        cartSubtotal: 0,
        receiptTotal: receiptTot,
        deltaAmount: receiptTot,
        badgeLabel: `Extra +${formatCurrency(receiptTot)}`,
        detailText: 'Item no cupom que não estava na lista.',
        historyDeltaPercent: hist ? hist.deltaPercent : null,
        historyBadgeLabel: hist ? hist.badgeLabel : null,
        historyDetailText: hist ? hist.detailText : null,
        historyIsHigher: Boolean(hist?.isHigher),
        historyIsLower: Boolean(hist?.isLower),
      });
    }
  });

  for (const missing of safeCart.filter((i) => i.checked && !usedCartIds.has(i.id))) {
    const cartSub = computeItemSubtotalLocal(missing);
    rows.push({
      id: `miss_${missing.id}`,
      displayName: `${missing.name} (${formatQty(missing.quantity, missing.unit)})`,
      category: missing.category || 'Geral',
      status: 'missing',
      cartItem: missing,
      receiptItem: null,
      cartSubtotal: cartSub,
      receiptTotal: 0,
      deltaAmount: roundMoney(-cartSub),
      badgeLabel: 'Fora da nota',
      detailText: 'Estava no carrinho, mas não apareceu no cupom.',
      historyDeltaPercent: null,
      historyBadgeLabel: null,
      historyDetailText: null,
      historyIsHigher: false,
      historyIsLower: false,
    });
  }

  const checkedSum = roundMoney(safeCart.filter((i) => i.checked).reduce((a, i) => a + computeItemSubtotalLocal(i), 0));
  const cartTotal = checkedSum > 0
    ? checkedSum
    : roundMoney(safeCart.reduce((a, i) => a + computeItemSubtotalLocal(i), 0));
  const receiptTotal = roundMoney(draft?.total_amount || 0);

  const order = { overcharged: 0, discounted: 1, extra: 2, missing: 3, ok: 4 };
  rows.sort((a, b) => (order[a.status] - order[b.status]) || a.displayName.localeCompare(b.displayName));

  return {
    draft,
    cartTotal,
    receiptTotal,
    discountTotal: roundMoney(draft?.discount_amount || 0),
    netDelta: roundMoney(receiptTotal - cartTotal),
    overchargedCount: rows.filter((r) => r.status === 'overcharged').length,
    discountedCount: rows.filter((r) => r.status === 'discounted').length,
    matchedOkCount: rows.filter((r) => r.status === 'ok').length,
    extraCount: rows.filter((r) => r.status === 'extra').length,
    missingCount: rows.filter((r) => r.status === 'missing').length,
    historyMatchedCount: rows.filter((r) => Boolean(r.historyBadgeLabel)).length,
    historyCheaperCount: rows.filter((r) => r.historyIsLower).length,
    historyMoreExpensiveCount: rows.filter((r) => r.historyIsHigher).length,
    rows,
  };
}

function parseEpochMs(iso) {
  const ms = Date.parse(String(iso || ''));
  return Number.isFinite(ms) ? ms : 0;
}

export function computeProductPriceInsights(receipts, receiptItems) {
  if (!Array.isArray(receipts) || !receipts.length || !Array.isArray(receiptItems) || !receiptItems.length) {
    return [];
  }
  const receiptMap = new Map(receipts.map((r) => [r.id, r]));
  const entries = [];

  for (const it of receiptItems) {
    const rec = receiptMap.get(it.receipt_id);
    if (!rec) continue;
    let normPrice = Number(it.normalized_unit_price) || 0;
    let baseUnit = it.normalized_base_unit || '';
    if (normPrice <= 0 || !baseUnit) {
      const calc = computeNormalizedUnitPrice(it.total_price, it.quantity, it.unit);
      if (!calc) continue;
      normPrice = calc.pricePerBaseUnit;
      baseUnit = calc.baseUnitLabel;
    }
    const productKey = normalizeProductKey(it.canonical_name || it.raw_name);
    const tokens = productKey.split(' ').filter(Boolean);
    if (!productKey || !tokens.length) continue;
    entries.push({
      item: it,
      receipt: rec,
      epochMs: parseEpochMs(rec.issued_at),
      normPrice,
      baseUnit,
      productKey,
      tokens,
    });
  }

  const orderedEntries = [...entries].sort((a, b) =>
    (b.tokens.length - a.tokens.length) || (b.epochMs - a.epochMs)
  );
  const clusters = [];

  for (const entry of orderedEntries) {
    let bestCluster = null;
    let bestScore = 0;
    for (const cluster of clusters) {
      if (cluster.baseUnit !== entry.baseUnit) continue;
      const score = productMatchScore(entry.tokens, cluster.representativeTokens);
      if (score > bestScore) {
        bestScore = score;
        bestCluster = cluster;
      }
    }
    if (bestCluster && bestScore >= 0.65) {
      bestCluster.items.push(entry);
    } else {
      clusters.push({
        representativeKey: entry.productKey,
        representativeTokens: entry.tokens,
        baseUnit: entry.baseUnit,
        items: [entry],
      });
    }
  }

  const out = [];
  for (const cluster of clusters) {
    const sorted = [...cluster.items].sort((a, b) => a.epochMs - b.epochMs);
    const latest = sorted[sorted.length - 1];
    const displayEntry = sorted.reduce((best, cur) =>
      cur.tokens.length > best.tokens.length || (cur.tokens.length === best.tokens.length && cur.epochMs >= best.epochMs)
        ? cur
        : best
    , latest);
    const avg = roundMoney(sorted.reduce((a, b) => a + b.normPrice, 0) / sorted.length);
    let minEntry = sorted[0];
    for (const s of sorted) {
      if (s.normPrice < minEntry.normPrice) minEntry = s;
    }

    const byStore = new Map();
    for (const s of sorted) {
      const st = (s.receipt.store_name || 'Mercado').trim();
      if (!byStore.has(st)) byStore.set(st, []);
      byStore.get(st).push(s);
    }
    const minAcross = Math.min(...Array.from(byStore.values()).map((sl) => Math.min(...sl.map((x) => x.normPrice))));
    const marketRanking = Array.from(byStore.entries())
      .map(([storeName, sList]) => {
        let best = sList[0];
        for (const s of sList) {
          if (s.normPrice < best.normPrice) best = s;
        }
        return {
          storeName,
          bestPrice: roundMoney(best.normPrice),
          baseUnitLabel: cluster.baseUnit,
          lastSeenIso: best.receipt.issued_at,
          isCheapest: Math.abs(best.normPrice - minAcross) < 0.01,
        };
      })
      .sort((a, b) => a.bestPrice - b.bestPrice);

    out.push({
      productKey: cluster.representativeKey,
      displayName: displayEntry.item.canonical_name || displayEntry.item.raw_name,
      category: displayEntry.item.category || 'Geral',
      baseUnitLabel: cluster.baseUnit,
      averagePrice: avg,
      minPrice: roundMoney(minEntry.normPrice),
      cheapestStore: (minEntry.receipt.store_name || 'Mercado').trim(),
      latestPrice: roundMoney(latest.normPrice),
      latestStore: (latest.receipt.store_name || 'Mercado').trim(),
      latestEpochMs: latest.epochMs,
      points: sorted.slice(-8).map((p) => ({
        issuedAtIso: p.receipt.issued_at,
        epochMs: p.epochMs,
        storeName: (p.receipt.store_name || 'Mercado').trim(),
        unitPrice: roundMoney(p.normPrice),
        baseUnitLabel: p.baseUnit,
      })),
      marketRanking,
    });
  }

  return out.sort((a, b) => b.latestEpochMs - a.latestEpochMs);
}

export function computeItemPriceHints(items, insights, nowEpochMs = Date.now()) {
  const map = {};
  if (!Array.isArray(items) || !items.length || !Array.isArray(insights) || !insights.length) {
    return map;
  }

  for (const item of items) {
    const itemTokens = tokenizeProductKey(item.name);
    if (!itemTokens.length) continue;

    let bestScore = 0;
    let matched = null;
    for (const ins of insights) {
      const score = productMatchScore(itemTokens, String(ins.productKey || '').split(' ').filter(Boolean));
      if (score > bestScore) {
        bestScore = score;
        matched = ins;
      }
    }
    if (!matched || bestScore < 0.50) continue;

    const currentNorm = computeItemNormLocal(item);
    const daysAgo = Math.floor(Math.max(0, nowEpochMs - matched.latestEpochMs) / 86_400_000);
    const whenText = daysAgo <= 0 ? 'hoje' : daysAgo === 1 ? 'ontem' : `há ${daysAgo} dias`;

    if (!currentNorm || currentNorm.baseUnitLabel !== matched.baseUnitLabel) {
      map[item.id] = {
        itemId: item.id,
        text: `Menor: ${formatCurrency(matched.minPrice)}/${matched.baseUnitLabel} (${matched.cheapestStore})`,
        isHigherThanHistory: false,
        isLowerThanHistory: false,
      };
    } else {
      const baseRef = matched.latestPrice > 0 ? matched.latestPrice : matched.averagePrice;
      const pctDiff = baseRef > 0
        ? Math.round(((currentNorm.pricePerBaseUnit - baseRef) / baseRef) * 100)
        : 0;
      const text = pctDiff >= 4
        ? `↑ ${pctDiff}% vs ${whenText} • Menor: ${formatCurrency(matched.minPrice)}/${matched.baseUnitLabel} (${matched.cheapestStore})`
        : pctDiff <= -4
          ? `↓ ${Math.abs(pctDiff)}% abaixo de ${whenText}`
          : `Na média • Menor: ${formatCurrency(matched.minPrice)}/${matched.baseUnitLabel}`;
      map[item.id] = {
        itemId: item.id,
        text,
        isHigherThanHistory: pctDiff >= 4,
        isLowerThanHistory: pctDiff <= -4,
      };
    }
  }
  return map;
}

export function computeCorridorXRay(receipts, receiptItems, daysWindow = 30, nowEpochMs = Date.now()) {
  const cutoffMs = nowEpochMs - daysWindow * 86_400_000;
  const windowReceipts = (receipts || []).filter((r) => parseEpochMs(r.issued_at) >= cutoffMs);
  const receiptIds = new Set(windowReceipts.map((r) => r.id));
  const windowItems = (receiptItems || []).filter((i) => receiptIds.has(i.receipt_id));
  const itemsSum = roundMoney(windowItems.reduce((a, b) => a + (Number(b.total_price) || 0), 0));
  const totalSpent = itemsSum > 0
    ? itemsSum
    : roundMoney(windowReceipts.reduce((a, b) => a + (Number(b.total_amount) || 0), 0));

  const byCat = new Map();
  for (const it of windowItems) {
    const cat = it.category || 'Geral';
    byCat.set(cat, (byCat.get(cat) || 0) + (Number(it.total_price) || 0));
  }

  const rows = Array.from(byCat.entries())
    .map(([category, rawVal]) => {
      const totalAmount = roundMoney(rawVal);
      const percent = totalSpent > 0 ? Math.min(100, Math.max(0, Math.round((totalAmount / totalSpent) * 100))) : 0;
      return { category, totalAmount, percent };
    })
    .sort((a, b) => b.totalAmount - a.totalAmount);

  return {
    daysWindow,
    receiptCount: windowReceipts.length,
    totalSpent,
    rows,
  };
}

export function computeReplenishmentSuggestions(receipts, receiptItems, activeItems = [], nowEpochMs = Date.now()) {
  if (!Array.isArray(receipts) || !receipts.length || !Array.isArray(receiptItems) || !receiptItems.length) {
    return [];
  }
  const receiptMap = new Map(receipts.map((r) => [r.id, r]));
  const activeKeys = (activeItems || []).map((i) => normalizeProductKey(i.name)).filter(Boolean);

  const grouped = new Map();
  for (const it of receiptItems) {
    const rec = receiptMap.get(it.receipt_id);
    if (!rec) continue;
    const key = normalizeProductKey(it.canonical_name || it.raw_name);
    if (!key) continue;
    if (!grouped.has(key)) grouped.set(key, []);
    grouped.get(key).push({ item: it, epochMs: parseEpochMs(rec.issued_at), key });
  }

  const suggestions = [];
  for (const [key, list] of grouped.entries()) {
    const keyTokens = key.split(' ').filter(Boolean);
    if (activeKeys.some((ak) => ak === key || productMatchScore(ak.split(' ').filter(Boolean), keyTokens) >= 0.70)) {
      continue;
    }
    const sorted = [...list].sort((a, b) => a.epochMs - b.epochMs);
    if (sorted.length < 2) continue;

    const first = sorted[0];
    const last = sorted[sorted.length - 1];
    const spanDays = Math.max(1, Math.floor((last.epochMs - first.epochMs) / 86_400_000));
    const avgCycleDays = Math.min(90, Math.max(3, Math.round(spanDays / (sorted.length - 1))));
    const daysSinceLast = Math.floor(Math.max(0, nowEpochMs - last.epochMs) / 86_400_000);
    const isDue = daysSinceLast >= Math.round(avgCycleDays * 0.75);

    suggestions.push({
      productKey: key,
      name: last.item.canonical_name || last.item.raw_name,
      category: last.item.category || inferCategory(last.item.canonical_name || last.item.raw_name),
      suggestedQuantity: Number(last.item.quantity) > 0 ? Number(last.item.quantity) : 1,
      suggestedUnit: last.item.unit || 'un',
      estimatedUnitPrice: roundMoney(last.item.unit_price),
      avgCycleDays,
      daysSinceLast,
      isDue,
    });
  }

  return suggestions
    .sort((a, b) => (Number(b.isDue) - Number(a.isDue)) || ((b.daysSinceLast - b.avgCycleDays) - (a.daysSinceLast - a.avgCycleDays)))
    .slice(0, 12);
}
