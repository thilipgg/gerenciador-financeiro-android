import { getCurrentUser, isDemoMode, supabase } from './db.js';

// =====================================================================
// MOTOR PURO DE REGRAS (Espelho JS do ShoppingEngine.kt)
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

const SHARE_ALPHABET = '23456789ABCDEFGHJKLMNPQRSTUVWXYZ';
const DEMO_STORE_KEY = 'fs-shopping-demo-v1';
const CACHE_STORE_KEY = 'fs-shopping-cache-v1';
const ACTIVE_LIST_KEY = 'fs-shopping-active-list-v1';
const BRL_FORMATTER = new Intl.NumberFormat('pt-BR', {
  style: 'currency',
  currency: 'BRL',
});

function aisleEmoji(cat) {
  switch ((cat || '').trim()) {
    case 'Hortifruti': return '🥬';
    case 'Açougue': return '🥩';
    case 'Padaria': return '🥖';
    case 'Laticínios': return '🧀';
    case 'Mercearia': return '🛒';
    case 'Bebidas': return '🥤';
    case 'Limpeza': return '🧼';
    case 'Higiene': return '🪥';
    case 'Pet': return '🐾';
    default: return '📦';
  }
}

function escapeHtml(value) {
  return String(value ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#39;');
}

function formatCurrency(value) {
  const num = Number(value);
  return BRL_FORMATTER.format(Number.isFinite(num) ? num : 0);
}

function roundMoney(value) {
  const num = Number(value);
  if (!Number.isFinite(num)) return 0;
  const rounded = (Math.sign(num) * Math.round(Math.abs(num) * 100 + 1e-9)) / 100;
  return Object.is(rounded, -0) ? 0 : rounded;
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

function formatRawQty(val) {
  const num = Number(val);
  if (!Number.isFinite(num) || num <= 0) return '1';
  const isWhole = Math.abs(num - Math.round(num)) < 0.001;
  if (isWhole) return String(Math.round(num));
  return Number(num.toFixed(3)).toString().replace('.', ',');
}

function formatRawDecimal(val) {
  const num = Number(val) || 0;
  if (num <= 0) return '';
  return num.toFixed(2).replace('.', ',').replace(/,00$/, '');
}

function stripAccents(input) {
  return String(input || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '');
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

function isContinuousMeasureUnit(unit) {
  const u = String(unit || '').trim().toLowerCase();
  return ['kg', 'g', 'l', 'lt', 'litro', 'litros', 'ml', 'm', 'metro', 'metros', 'cm'].includes(u);
}

function toBillingFactor(unit) {
  const u = String(unit || '').trim().toLowerCase();
  if (u === 'g' || u === 'ml') return 0.001;
  if (u === 'cm') return 0.01;
  return 1.0;
}

function pricingUnitLabel(unit) {
  const u = String(unit || '').trim().toLowerCase();
  if (u === 'kg' || u === 'g') return 'kg';
  if (u === 'l' || u === 'lt' || u === 'litro' || u === 'litros' || u === 'ml') return 'L';
  if (u === 'm' || u === 'metro' || u === 'metros' || u === 'cm') return 'm';
  return String(unit || '').trim() || 'un';
}

function effectiveBillingQuantity(quantity, unit) {
  const q = Number(quantity);
  const safeQty = Number.isFinite(q) && q > 0 ? q : 1;
  return safeQty * toBillingFactor(unit);
}

function smartConvertQuantity(quantity, fromUnit, toUnit) {
  const q = Number(quantity);
  const safeQty = Number.isFinite(q) && q > 0 ? q : 1;
  const from = String(fromUnit || '').trim().toLowerCase();
  const to = String(toUnit || '').trim().toLowerCase();
  if (from === to) return safeQty;

  let converted = safeQty;
  if ((from === 'kg' && to === 'g') || ((from === 'l' || from === 'lt') && to === 'ml')) {
    converted = safeQty < 20 ? safeQty * 1000 : safeQty;
  } else if ((from === 'g' && to === 'kg') || (from === 'ml' && (to === 'l' || to === 'lt'))) {
    converted = safeQty >= 20 ? safeQty / 1000 : safeQty;
  } else if (['m', 'metro', 'metros'].includes(from) && to === 'cm') {
    converted = safeQty < 20 ? safeQty * 100 : safeQty;
  } else if (from === 'cm' && ['m', 'metro', 'metros'].includes(to)) {
    converted = safeQty >= 20 ? safeQty / 100 : safeQty;
  } else if (['g', 'ml', 'cm'].includes(from) && to === 'un') {
    converted = safeQty >= 20 ? 1 : safeQty;
  }
  return Math.max(0.001, Math.round(converted * 1000) / 1000);
}

function canonicalizeSpokenUnit(rawUnit) {
  const norm = stripAccents(rawUnit).trim().toLowerCase();
  if (['g', 'gr', 'grs', 'grama', 'gramas'].includes(norm)) return 'g';
  if (['kg', 'kgs', 'quilo', 'quilos', 'kilo', 'kilos', 'quilograma', 'quilogramas'].includes(norm)) return 'kg';
  if (['ml', 'mls', 'mililitro', 'mililitros'].includes(norm)) return 'ml';
  if (['l', 'lt', 'lts', 'litro', 'litros'].includes(norm)) return 'L';
  if (['m', 'metro', 'metros'].includes(norm)) return 'm';
  if (['cm', 'centimetro', 'centimetros'].includes(norm)) return 'cm';
  return 'un';
}

function parseQuickNumericToken(rawNum, canonicalUnit) {
  const clean = String(rawNum || '').trim();
  if (['g', 'ml', 'un'].includes(canonicalUnit) && /^[1-9]\d{0,2}\.\d{3}$/.test(clean)) {
    return Number(clean.replace(/\./g, ''));
  }
  return Number(clean.replace(',', '.'));
}

function parseQuickItemInput(rawInput) {
  let working = String(rawInput || '').trim().replace(/\s+/g, ' ');
  if (!working) {
    return {
      name: '',
      quantity: 1,
      unit: 'un',
      unit_price: 0,
      price_mode: 'per_unit',
      package_size: null,
      package_unit: null,
      category: 'Geral',
    };
  }

  const unitPattern =
    'kg|kgs|quilos?|kilos?|quilogramas?|' +
    'gramas?|grs?|g|' +
    'mililitros?|mls?|ml|' +
    'litros?|lts?|lt|l|' +
    'cent[ií]metros?|cm|metros?|m|' +
    'unidades?|unids?|und|un|x|' +
    'caixas?|cx|pacotes?|pcts?|pct|latas?|garrafas?|bandejas?|bdj|sacos?|potes?|fardos?|pe[cç]as?|frascos?|vidros?|rolos?|barras?|d[uú]zias?|dz';

  const measureUnitPattern =
    'kg|kgs|quilos?|kilos?|quilogramas?|' +
    'gramas?|grs?|g|' +
    'mililitros?|mls?|ml|' +
    'litros?|lts?|lt|l|' +
    'cent[ií]metros?|cm|metros?|m';

  const countUnitPattern =
    'unidades?|unids?|und|un|x|' +
    'caixas?|cx|pacotes?|pcts?|pct|latas?|garrafas?|bandejas?|bdj|sacos?|potes?|fardos?|pe[cç]as?|frascos?|vidros?|rolos?|barras?|d[uú]zias?|dz';

  working = working
    .replace(/\bmeio\s+(?:quilo|kilo|kg)\b/gi, '500 g')
    .replace(/\bmeio\s+(?:litro|lt|l)\b/gi, '500 ml')
    .replace(/\bmeia\s+d[uú]zia\b/gi, '6 un');

  const spokenNumbers = {
    um: '1', uma: '1', dois: '2', duas: '2', três: '3', tres: '3',
    quatro: '4', cinco: '5', seis: '6', sete: '7', oito: '8',
    nove: '9', dez: '10', doze: '12',
  };
  const spokenBeforeUnitRegex = new RegExp(
    `\\b(${Object.keys(spokenNumbers).join('|')})\\s+(${unitPattern})\\b`,
    'gi'
  );
  working = working.replace(spokenBeforeUnitRegex, (_, word, u) => {
    const digit = spokenNumbers[word.toLowerCase()] || word;
    return `${digit} ${u}`;
  });

  let unitPrice = 0;
  let quantity = 1;
  let unit = 'un';
  let priceMode = 'per_unit';
  let packageSize = null;
  let packageUnit = null;

  const qualifierPattern =
    '(?:\\s+(?:reais|real|cada|total|etiqueta)|(?:\\s+(?:o|por|a|no|na)\\s+|\\s*/\\s*)(?:kg|quilo|kilo|litro|lt|l|un|unidade|bandeja|pacote|pct|caixa))';

  const spokenReaisCentsRegex = new RegExp(
    `(?:^|\\s)(?:(?:a|por|de|custa|custando)\\s+)?(\\d{1,5})\\s+reais?\\s+e\\s+(\\d{1,2})(?:\\s+centavos?)?(${qualifierPattern}*)\\s*$`,
    'i'
  );
  const spokenPriceMatch = working.match(spokenReaisCentsRegex);
  if (spokenPriceMatch) {
    const reais = Number(spokenPriceMatch[1]) || 0;
    const centsStr = spokenPriceMatch[2];
    const cents = Number(centsStr) || 0;
    const totalVal = roundMoney(reais + cents / 100);
    if (totalVal > 0) {
      unitPrice = totalVal;
      const qual = stripAccents(spokenPriceMatch[3] || '').toLowerCase();
      if (qual.includes('total') || qual.includes('etiqueta')) priceMode = 'total';
      working = working.slice(0, spokenPriceMatch.index).trim();
    }
  } else {
    const explicitPriceRegex = new RegExp(
      `(?:^|\\s)(?:(?:a|por|de|custa|custando)\\s+)?(?:R\\$\\s*(\\d{1,5}(?:[,.]\\d{1,2})?)|(\\d{1,5}(?:[,.]\\d{1,2})?)\\s+reais?)(${qualifierPattern}*)\\s*$`,
      'i'
    );
    const explicitMatch = working.match(explicitPriceRegex);
    if (explicitMatch) {
      const token = explicitMatch[1] || explicitMatch[2] || '';
      const parsed = parseAmount(token);
      if (parsed > 0) {
        unitPrice = roundMoney(parsed);
        const qual = stripAccents(explicitMatch[3] || '').toLowerCase();
        if (qual.includes('total') || qual.includes('etiqueta')) priceMode = 'total';
        working = working.slice(0, explicitMatch.index).trim();
      }
    } else {
      const trailingDecimalRegex = new RegExp(
        `(?:^|\\s)(?:(?:a|por|de)\\s+)?(\\d{1,5}[,.]\\d{1,2})(${qualifierPattern}*)\\s*$`,
        'i'
      );
      const decMatch = working.match(trailingDecimalRegex);
      if (decMatch) {
        const parsed = parseAmount(decMatch[1]);
        if (parsed > 0) {
          unitPrice = roundMoney(parsed);
          const qual = stripAccents(decMatch[2] || '').toLowerCase();
          if (qual.includes('total') || qual.includes('etiqueta')) priceMode = 'total';
          working = working.slice(0, decMatch.index).trim();
        }
      }
    }
  }

  working = working.replace(/\s+(?:a|por|de|custa|custando)\s*$/i, '').trim();

  const compoundTrailingRegex = new RegExp(
    `(?:^|\\s)(\\d+(?:[,.]\\d+)?)\\s*(?:${countUnitPattern})\\b(?:\\s+de)?\\s+(\\d+(?:[.,]\\d+)?)\\s*(${measureUnitPattern})\\b\\s*$`,
    'i'
  );
  const compoundLeadingRegex = new RegExp(
    `^\\s*(\\d+(?:[,.]\\d+)?)\\s*(?:${countUnitPattern})\\b(?:\\s+de)?\\s+(\\d+(?:[.,]\\d+)?)\\s*(${measureUnitPattern})\\b(?:\\s+de)?\\s+(.+)$`,
    'i'
  );

  let qtyExtracted = false;
  const compTrailMatch = working.match(compoundTrailingRegex);
  if (compTrailMatch) {
    const countNum = Number(compTrailMatch[1].replace(',', '.'));
    const pUnit = canonicalizeSpokenUnit(compTrailMatch[3]);
    const pSize = parseQuickNumericToken(compTrailMatch[2], pUnit);
    const candidateName = working.slice(0, compTrailMatch.index).trim();
    if (countNum > 0 && pSize > 0 && candidateName) {
      quantity = countNum;
      unit = 'un';
      packageSize = pSize;
      packageUnit = pUnit;
      working = candidateName;
      qtyExtracted = true;
    }
  }

  if (!qtyExtracted) {
    const compLeadMatch = working.match(compoundLeadingRegex);
    if (compLeadMatch) {
      const countNum = Number(compLeadMatch[1].replace(',', '.'));
      const pUnit = canonicalizeSpokenUnit(compLeadMatch[3]);
      const pSize = parseQuickNumericToken(compLeadMatch[2], pUnit);
      const candidateName = compLeadMatch[4].trim();
      if (countNum > 0 && pSize > 0 && candidateName) {
        quantity = countNum;
        unit = 'un';
        packageSize = pSize;
        packageUnit = pUnit;
        working = candidateName;
        qtyExtracted = true;
      }
    }
  }

  if (!qtyExtracted) {
    const qtyUnitTrailingRegex = new RegExp(
      `(?:^|\\s)(\\d+(?:[.,]\\d+)?)\\s*(${unitPattern})\\b\\s*$`,
      'i'
    );
    const qtyMatch = working.match(qtyUnitTrailingRegex);
    if (qtyMatch) {
      const canonical = canonicalizeSpokenUnit(qtyMatch[2]);
      const num = parseQuickNumericToken(qtyMatch[1], canonical);
      if (num > 0) {
        quantity = num;
        unit = canonical;
        const candidate = working.slice(0, qtyMatch.index).trim();
        if (candidate) {
          working = candidate;
          qtyExtracted = true;
        }
      }
    }
  }

  if (!qtyExtracted) {
    const qtyUnitLeadingRegex = new RegExp(
      `^\\s*(\\d+(?:[.,]\\d+)?)\\s*(${unitPattern})\\b(?:\\s+de)?\\s+(.+)$`,
      'i'
    );
    const leadMatch = working.match(qtyUnitLeadingRegex);
    if (leadMatch) {
      const canonical = canonicalizeSpokenUnit(leadMatch[2]);
      const num = parseQuickNumericToken(leadMatch[1], canonical);
      const candidate = leadMatch[3].trim();
      if (num > 0 && candidate) {
        quantity = num;
        unit = canonical;
        working = candidate;
      }
    }
  }

  working = working
    .replace(/^(?:de|do|da)\s+/i, '')
    .replace(/\s+(?:de|do|da)$/i, '')
    .trim();

  const cleanName = working.charAt(0).toUpperCase() + working.slice(1);
  return {
    name: cleanName,
    quantity,
    unit,
    unit_price: unitPrice,
    price_mode: priceMode,
    package_size: packageSize,
    package_unit: packageUnit,
    category: inferCategory(cleanName),
  };
}

function computeItemSubtotal(item) {
  const price = Number(item?.unit_price) || 0;
  if (price <= 0) return 0;
  if (String(item?.price_mode || '').toLowerCase() === 'total') {
    return roundMoney(price);
  }
  return roundMoney(effectiveBillingQuantity(item?.quantity, item?.unit) * price);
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

function computeItemNormalizedTag(item) {
  const subtotal = computeItemSubtotal(item);
  if (subtotal <= 0) return null;
  const mode = String(item?.price_mode || 'per_unit').toLowerCase();
  const safeQty = Number(item?.quantity) > 0 ? Number(item.quantity) : 1;

  if (isContinuousMeasureUnit(item?.unit)) {
    if (mode === 'per_unit') {
      const basePrice = roundMoney(Number(item?.unit_price) || 0);
      const baseLabel = pricingUnitLabel(item?.unit);
      return {
        pricePerBaseUnit: basePrice,
        baseUnitLabel: baseLabel,
        formattedTag: `${formatCurrency(basePrice)} / ${baseLabel}`,
      };
    }
    return computeNormalizedUnitPrice(subtotal, safeQty, item.unit);
  }

  const pkgSize = Number(item?.package_size);
  const pkgUnit = item?.package_unit;
  if (pkgSize > 0 && pkgUnit) {
    if (mode === 'per_unit') {
      return computeNormalizedUnitPrice(Number(item?.unit_price) || 0, pkgSize, pkgUnit);
    }
    return computeNormalizedUnitPrice(subtotal, pkgSize * safeQty, pkgUnit);
  }
  return null;
}

function compareShelfOptions(dimension, options) {
  const defUnit = dimension === 'weight' ? 'kg' : dimension === 'volume' ? 'L' : 'un';
  const valid = [];
  options.forEach((opt, idx) => {
    const price = parseAmount(opt.price);
    const amount = parseAmount(opt.amount);
    const unit = (opt.unit || defUnit).trim();
    const norm = computeNormalizedUnitPrice(price, amount, unit);
    if (norm) valid.push({ index: idx, opt: { ...opt, price, amount, unit }, norm });
  });
  if (valid.length < 2 || new Set(valid.map((v) => v.norm.baseUnitLabel)).size > 1) return null;

  const minNorm = Math.min(...valid.map((v) => v.norm.pricePerBaseUnit));
  const maxNorm = Math.max(...valid.map((v) => v.norm.pricePerBaseUnit));
  const isTie = Math.abs(maxNorm - minNorm) < 0.005;
  let winner = valid[0];
  for (const v of valid) {
    if (v.norm.pricePerBaseUnit < winner.norm.pricePerBaseUnit) winner = v;
  }
  const savingsPerBaseUnit = isTie ? 0 : roundMoney(maxNorm - minNorm);
  const savingsPercent = !isTie && maxNorm > 0
    ? Math.max(0, Math.round(((maxNorm - minNorm) / maxNorm) * 100))
    : 0;

  return {
    baseUnitLabel: winner.norm.baseUnitLabel,
    winnerIndex: winner.index,
    isTie,
    savingsPerBaseUnit,
    savingsPercent,
    options: valid.map((v) => ({
      index: v.index,
      label: v.opt.label,
      price: v.opt.price,
      amount: v.opt.amount,
      unit: v.opt.unit,
      normalizedPrice: v.norm.pricePerBaseUnit,
      baseUnitLabel: v.norm.baseUnitLabel,
      isWinner: !isTie && v.index === winner.index,
      savingsVsWorstPercent: maxNorm > 0 && v.norm.pricePerBaseUnit < maxNorm
        ? Math.round(((maxNorm - v.norm.pricePerBaseUnit) / maxNorm) * 100)
        : 0,
    })),
  };
}

function computeSummary(items, budgetLimit) {
  const safeItems = Array.isArray(items) ? items : [];
  const checkedItems = safeItems.filter((i) => Boolean(i.checked));
  const pendingItems = safeItems.filter((i) => !i.checked);
  const cartTotal = roundMoney(checkedItems.reduce((acc, i) => acc + computeItemSubtotal(i), 0));
  const remainingEstimatedTotal = roundMoney(pendingItems.reduce((acc, i) => acc + computeItemSubtotal(i), 0));
  const projectedTotal = roundMoney(cartTotal + remainingEstimatedTotal);
  const missingPriceInCartCount = checkedItems.filter((i) => !(Number(i.unit_price) > 0)).length;

  const safeBudget = Number(budgetLimit) > 0 ? Number(budgetLimit) : null;
  const budgetRemaining = safeBudget !== null ? roundMoney(safeBudget - cartTotal) : null;
  const budgetUsagePercent = safeBudget !== null
    ? Math.max(0, Math.round((cartTotal / safeBudget) * 100))
    : 0;
  let budgetStatus = 'none';
  if (safeBudget !== null) {
    if (cartTotal > safeBudget) budgetStatus = 'over';
    else if (budgetUsagePercent >= 80) budgetStatus = 'warning';
    else budgetStatus = 'ok';
  }

  const catMap = new Map();
  for (const item of safeItems) {
    const cat = item.category || 'Geral';
    if (!catMap.has(cat)) catMap.set(cat, []);
    catMap.get(cat).push(item);
  }
  const byCategory = Array.from(catMap.entries())
    .map(([category, list]) => ({
      category,
      totalCount: list.length,
      checkedCount: list.filter((i) => i.checked).length,
      checkedAmount: roundMoney(list.filter((i) => i.checked).reduce((a, i) => a + computeItemSubtotal(i), 0)),
    }))
    .sort((a, b) => b.checkedAmount - a.checkedAmount || a.category.localeCompare(b.category));

  const memberMap = new Map();
  for (const item of checkedItems) {
    const mid = item.checked_by || 'local';
    if (!memberMap.has(mid)) memberMap.set(mid, []);
    memberMap.get(mid).push(item);
  }
  const byMember = Array.from(memberMap.entries())
    .map(([memberId, list]) => ({
      memberId,
      memberName: list.find((i) => i.checked_by_name)?.checked_by_name || 'Você',
      checkedCount: list.length,
      checkedAmount: roundMoney(list.reduce((a, i) => a + computeItemSubtotal(i), 0)),
    }))
    .sort((a, b) => b.checkedAmount - a.checkedAmount);

  return {
    totalItems: safeItems.length,
    checkedCount: checkedItems.length,
    pendingCount: pendingItems.length,
    cartTotal,
    remainingEstimatedTotal,
    projectedTotal,
    missingPriceInCartCount,
    budgetLimit: safeBudget,
    budgetRemaining,
    budgetUsagePercent,
    budgetStatus,
    byCategory,
    byMember,
  };
}

function generateShareCode() {
  let suffix = '';
  for (let i = 0; i < 4; i++) {
    suffix += SHARE_ALPHABET[Math.floor(Math.random() * SHARE_ALPHABET.length)];
  }
  return `FS-${suffix}`;
}

function generateUuid() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (ch) => {
    const r = (Math.random() * 16) | 0;
    const v = ch === 'x' ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

// =====================================================================
// ESTADO & PERSISTÊNCIA DO F.S. COMPRAS
// =====================================================================

const state = {
  appMode: 'finance', // 'finance' | 'shopping'
  user: null,
  isDemo: false,
  tab: 'cart', // 'lists' | 'cart' | 'summary'
  filter: 'all', // 'all' | 'pending' | 'checked'
  lists: [],
  activeListId: localStorage.getItem(ACTIVE_LIST_KEY) || null,
  members: [],
  items: [],
  onlinePartnerNames: [],
  liveStatus: 'offline', // 'live' | 'polling' | 'offline' | 'demo'
  liveBanner: null,
  isLoading: false,
  isSubmitting: false,
  needsSqlSetup: false,
  keepScreenOn: false,
  wakeLockSentinel: null,
  quickDraft: '',
  editingItemId: null,
  modal: null, // { type, ... }
  pendingShareCodeFromUrl: null,
  toast: null,
  toastTimer: null,
  bannerTimer: null,
  channel: null,
  pollTimer: null,
  wsFailures: 0,
};

function getDisplayName(user) {
  return (
    user?.user_metadata?.full_name ||
    (user?.email ? user.email.split('@')[0] : null) ||
    'Você'
  );
}

function getActiveList() {
  return (
    state.lists.find((l) => l.id === state.activeListId) ||
    state.lists.find((l) => l.status === 'active') ||
    state.lists[0] ||
    null
  );
}

function isSqlMissingError(err) {
  const status = err?.status || err?.code;
  const msg = String(err?.message || err?.details || '').toLowerCase();
  return (
    status === 404 ||
    status === 'PGRST205' ||
    status === '42P01' ||
    msg.includes('pgrst205') ||
    msg.includes('42p01') ||
    msg.includes('could not find the table') ||
    msg.includes('does not exist')
  );
}

function readDemoStore() {
  try {
    const raw = localStorage.getItem(DEMO_STORE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (parsed && Array.isArray(parsed.lists)) return parsed;
    }
  } catch { /* ignore */ }

  const listId = 'demo-list-main';
  const now = new Date().toISOString();
  const seeded = {
    lists: [
      {
        id: listId,
        title: 'Compra do Mês (Demo)',
        created_by: 'demo-user',
        share_code: 'FS-DEMO',
        budget_limit: 500,
        status: 'active',
        created_at: now,
        updated_at: now,
      },
    ],
    members: [
      { list_id: listId, user_id: 'demo-user', role: 'owner', display_name: 'Você (Demo)', joined_at: now },
      { list_id: listId, user_id: 'demo-partner', role: 'editor', display_name: 'Parceiro(a)', joined_at: now },
    ],
    items: [
      { id: 'd1', list_id: listId, name: 'Banana Prata', category: 'Hortifruti', quantity: 1.2, unit: 'kg', unit_price: 6.49, price_mode: 'per_unit', checked: false, created_at: now, updated_at: now },
      { id: 'd2', list_id: listId, name: 'Patinho Moído', category: 'Açougue', quantity: 0.8, unit: 'kg', unit_price: 42.9, price_mode: 'per_unit', claiming_by: 'demo-partner', claiming_by_name: 'Parceiro(a)', checked: false, created_at: now, updated_at: now },
      { id: 'd3', list_id: listId, name: 'Leite Integral 1L', category: 'Laticínios', quantity: 6, unit: 'un', unit_price: 4.89, price_mode: 'per_unit', package_size: 1, package_unit: 'L', checked: false, created_at: now, updated_at: now },
      { id: 'd4', list_id: listId, name: 'Arroz 5kg', category: 'Mercearia', quantity: 1, unit: 'un', unit_price: 27.9, price_mode: 'per_unit', package_size: 5, package_unit: 'kg', checked: true, checked_by: 'demo-user', checked_by_name: 'Você (Demo)', checked_at: now, created_at: now, updated_at: now },
      { id: 'd5', list_id: listId, name: 'Café 500g', category: 'Mercearia', quantity: 1, unit: 'un', unit_price: 18.9, price_mode: 'per_unit', package_size: 500, package_unit: 'g', checked: true, checked_by: 'demo-partner', checked_by_name: 'Parceiro(a)', checked_at: now, created_at: now, updated_at: now },
    ],
  };
  writeDemoStore(seeded);
  return seeded;
}

function writeDemoStore(store) {
  try {
    localStorage.setItem(DEMO_STORE_KEY, JSON.stringify(store));
  } catch { /* ignore */ }
}

function readLocalCache() {
  try {
    const raw = localStorage.getItem(CACHE_STORE_KEY);
    return raw ? JSON.parse(raw) : { lists: [], itemsByList: {}, membersByList: {} };
  } catch {
    return { lists: [], itemsByList: {}, membersByList: {} };
  }
}

function writeLocalCache(lists, listId, members, items) {
  try {
    const prev = readLocalCache();
    prev.lists = lists;
    if (listId) {
      prev.itemsByList[listId] = items;
      prev.membersByList[listId] = members;
    }
    localStorage.setItem(CACHE_STORE_KEY, JSON.stringify(prev));
  } catch { /* ignore */ }
}

function updateSwitcherBadge() {
  const badge = document.getElementById('shop-switcher-badge');
  if (!badge) return;
  const pending = state.items.filter((i) => !i.checked).length;
  badge.textContent = String(pending);
  badge.style.display = pending > 0 ? 'inline-flex' : 'none';
}

function showShopToast(message, isError = false) {
  clearTimeout(state.toastTimer);
  state.toast = { message, isError };
  renderToastOnly();
  state.toastTimer = setTimeout(() => {
    state.toast = null;
    renderToastOnly();
  }, 2800);
}

function renderToastOnly() {
  const host = document.getElementById('shop-toast-host');
  if (!host) return;
  if (!state.toast) {
    host.innerHTML = '';
    return;
  }
  host.innerHTML = `<div class="shop-toast ${state.toast.isError ? 'error' : ''}">${escapeHtml(state.toast.message)}</div>`;
}

// =====================================================================
// CAMADA DE DADOS + SUPABASE REALTIME
// =====================================================================

function stopRealtimeAndPolling() {
  if (state.channel) {
    try { supabase.removeChannel(state.channel); } catch { /* ignore */ }
    state.channel = null;
  }
  if (state.pollTimer) {
    clearInterval(state.pollTimer);
    state.pollTimer = null;
  }
}

function ensurePollingFallback() {
  if (state.pollTimer || state.isDemo || state.appMode !== 'shopping' || document.hidden) return;
  state.pollTimer = setInterval(() => {
    if (state.appMode === 'shopping' && !document.hidden) {
      reconcileActiveListOnly();
    }
  }, 5000);
}

function connectRealtime(listId) {
  if (state.isDemo || !listId || !state.user || state.appMode !== 'shopping' || document.hidden) {
    return;
  }
  stopRealtimeAndPolling();

  const myId = state.user.id;
  const myName = getDisplayName(state.user);
  const channel = supabase.channel(`shopping-items-${listId}`, {
    config: { presence: { key: myId } },
  });

  channel
    .on(
      'postgres_changes',
      { event: '*', schema: 'public', table: 'shopping_items', filter: `list_id=eq.${listId}` },
      (payload) => {
        if (payload.eventType === 'DELETE') {
          const oldId = payload.old?.id;
          if (!oldId || oldId === state.editingItemId) return;
          state.items = state.items.filter((i) => i.id !== oldId);
          renderShoppingApp();
          return;
        }
        const incoming = payload.new;
        if (!incoming || incoming.id === state.editingItemId) return;
        const idx = state.items.findIndex((i) => i.id === incoming.id);
        const prev = idx >= 0 ? state.items[idx] : null;
        if (idx >= 0) state.items[idx] = incoming;
        else state.items.push(incoming);

        const actorId = incoming.updated_by || incoming.checked_by || incoming.claiming_by;
        if (actorId && actorId !== myId) {
          if (!prev) {
            triggerLiveBanner(`+ ${incoming.name} adicionado na lista`);
          } else if (!prev.checked && incoming.checked) {
            triggerLiveBanner(`${incoming.checked_by_name || 'Parceiro(a)'} colocou ${incoming.name} no carrinho`);
          } else if (!prev.claiming_by && incoming.claiming_by) {
            triggerLiveBanner(`${incoming.claiming_by_name || 'Parceiro(a)'} está pegando ${incoming.name}`);
          } else if (prev.unit_price !== incoming.unit_price && incoming.unit_price > 0) {
            triggerLiveBanner(`${incoming.name} atualizado para ${formatCurrency(incoming.unit_price)}`);
          }
        }
        writeLocalCache(state.lists, listId, state.members, state.items);
        renderShoppingApp();
      }
    )
    .on('presence', { event: 'sync' }, () => {
      const ps = channel.presenceState();
      const online = [];
      Object.entries(ps || {}).forEach(([uid, metas]) => {
        if (uid === myId) return;
        const firstMeta = Array.isArray(metas) ? metas[0] : null;
        const memberName =
          firstMeta?.name ||
          state.members.find((m) => m.user_id === uid)?.display_name ||
          'Parceiro(a)';
        if (!online.includes(memberName)) online.push(memberName);
      });
      state.onlinePartnerNames = online;
      renderShoppingApp();
    })
    .subscribe((status) => {
      if (status === 'SUBSCRIBED') {
        state.wsFailures = 0;
        if (state.pollTimer) {
          clearInterval(state.pollTimer);
          state.pollTimer = null;
        }
        state.liveStatus = 'live';
        channel.track({ user_id: myId, name: myName });
        reconcileActiveListOnly();
        renderShoppingApp();
      } else if (status === 'CHANNEL_ERROR' || status === 'TIMED_OUT' || status === 'CLOSED') {
        state.wsFailures += 1;
        state.liveStatus = state.wsFailures >= 2 ? 'polling' : 'offline';
        ensurePollingFallback();
        renderShoppingApp();
      }
    });

  state.channel = channel;
}

function triggerLiveBanner(msg) {
  clearTimeout(state.bannerTimer);
  state.liveBanner = msg;
  state.bannerTimer = setTimeout(() => {
    state.liveBanner = null;
    renderShoppingApp();
  }, 4000);
}

async function reconcileActiveListOnly() {
  const listId = getActiveList()?.id;
  if (!listId || state.isDemo) return;
  try {
    const [{ data: items, error: itemErr }, { data: members }] = await Promise.all([
      supabase.from('shopping_items').select('*').eq('list_id', listId).order('created_at', { ascending: true }),
      supabase.from('shopping_list_members').select('*').eq('list_id', listId),
    ]);
    if (itemErr) throw itemErr;
    const editingKeep = state.editingItemId ? state.items.find((i) => i.id === state.editingItemId) : null;
    state.items = (items || []).map((row) => (editingKeep && row.id === editingKeep.id ? editingKeep : row));
    if (members) state.members = members;
    writeLocalCache(state.lists, listId, state.members, state.items);
    renderShoppingApp();
  } catch { /* fallback silencioso */ }
}

async function loadShoppingAll() {
  if (!state.user && !state.isDemo) return;
  state.isLoading = true;
  renderShoppingApp();

  if (state.isDemo) {
    const store = readDemoStore();
    state.lists = store.lists.filter((l) => l.status !== 'archived');
    const chosenId = (state.activeListId && state.lists.some((l) => l.id === state.activeListId))
      ? state.activeListId
      : (state.lists.find((l) => l.status === 'active')?.id || state.lists[0]?.id || null);
    state.activeListId = chosenId;
    if (chosenId) localStorage.setItem(ACTIVE_LIST_KEY, chosenId);
    state.items = chosenId ? store.items.filter((i) => i.list_id === chosenId) : [];
    state.members = chosenId ? store.members.filter((m) => m.list_id === chosenId) : [];
    state.liveStatus = 'demo';
    state.needsSqlSetup = false;
    state.isLoading = false;
    renderShoppingApp();
    return;
  }

  try {
    if (state.pendingShareCodeFromUrl) {
      const code = state.pendingShareCodeFromUrl;
      state.pendingShareCodeFromUrl = null;
      await joinListByCode(code, true);
    }

    const { data: lists, error: listErr } = await supabase
      .from('shopping_lists')
      .select('*')
      .order('updated_at', { ascending: false });
    if (listErr) throw listErr;

    const visibleLists = (lists || []).filter((l) => l.status !== 'archived');
    state.lists = visibleLists;
    const chosenId = (state.activeListId && visibleLists.some((l) => l.id === state.activeListId))
      ? state.activeListId
      : (visibleLists.find((l) => l.status === 'active')?.id || visibleLists[0]?.id || null);
    state.activeListId = chosenId;
    if (chosenId) localStorage.setItem(ACTIVE_LIST_KEY, chosenId);

    if (chosenId) {
      const [{ data: items, error: itemsErr }, { data: members, error: memErr }] = await Promise.all([
        supabase.from('shopping_items').select('*').eq('list_id', chosenId).order('created_at', { ascending: true }),
        supabase.from('shopping_list_members').select('*').eq('list_id', chosenId),
      ]);
      if (itemsErr) throw itemsErr;
      if (memErr) throw memErr;
      state.items = items || [];
      state.members = members || [];
      writeLocalCache(visibleLists, chosenId, state.members, state.items);
      connectRealtime(chosenId);
    } else {
      state.items = [];
      state.members = [];
    }
    state.needsSqlSetup = false;
  } catch (err) {
    console.error('Erro F.S. Compras:', err);
    if (isSqlMissingError(err)) {
      state.needsSqlSetup = true;
      state.liveStatus = 'offline';
    } else {
      const cache = readLocalCache();
      if (cache.lists?.length) {
        state.lists = cache.lists;
        const cid = state.activeListId || cache.lists[0]?.id;
        state.activeListId = cid;
        state.items = cache.itemsByList?.[cid] || [];
        state.members = cache.membersByList?.[cid] || [];
      }
      state.liveStatus = 'offline';
      showShopToast('Sem conexão: exibindo cache local.', true);
    }
  } finally {
    state.isLoading = false;
    renderShoppingApp();
  }
}

// =====================================================================
// MUTAÇÕES OTIMISTAS & AÇÕES DO USUÁRIO
// =====================================================================

async function createShoppingList(title, budgetLimit) {
  const cleanTitle = String(title || '').trim() || 'Compra do Mês';
  const safeBudget = Number(budgetLimit) > 0 ? roundMoney(budgetLimit) : null;
  const now = new Date().toISOString();

  if (state.isDemo) {
    const store = readDemoStore();
    const created = {
      id: generateUuid(),
      title: cleanTitle,
      created_by: state.user?.id || 'demo-user',
      share_code: generateShareCode(),
      budget_limit: safeBudget,
      status: 'active',
      created_at: now,
      updated_at: now,
    };
    store.lists.unshift(created);
    store.members.push({
      list_id: created.id,
      user_id: state.user?.id || 'demo-user',
      role: 'owner',
      display_name: 'Você (Demo)',
      joined_at: now,
    });
    writeDemoStore(store);
    state.activeListId = created.id;
    state.tab = 'cart';
    localStorage.setItem(ACTIVE_LIST_KEY, created.id);
    await loadShoppingAll();
    showShopToast(`Lista "${created.title}" criada! Código: ${created.share_code}`);
    return created;
  }

  state.isSubmitting = true;
  renderModalHost();
  try {
    const uid = state.user?.id;
    const shareCode = generateShareCode();
    const { data: created, error } = await supabase
      .from('shopping_lists')
      .insert([{
        title: cleanTitle,
        created_by: uid,
        share_code: shareCode,
        budget_limit: safeBudget,
        status: 'active',
      }])
      .select()
      .single();
    if (error) throw error;

    state.activeListId = created.id;
    state.tab = 'cart';
    state.modal = null;
    localStorage.setItem(ACTIVE_LIST_KEY, created.id);
    showShopToast(`Lista "${created.title}" criada! Código: ${created.share_code}`);
    await loadShoppingAll();
    return created;
  } catch (err) {
    if (isSqlMissingError(err)) state.needsSqlSetup = true;
    showShopToast(err?.message || 'Erro ao criar lista.', true);
    return null;
  } finally {
    state.isSubmitting = false;
    renderShoppingApp();
  }
}

async function updateShoppingListMeta(listId, title, budgetLimit) {
  const cleanTitle = String(title || '').trim() || 'Compra do Mês';
  const safeBudget = Number(budgetLimit) > 0 ? roundMoney(budgetLimit) : null;
  if (state.isDemo) {
    const store = readDemoStore();
    store.lists = store.lists.map((l) => (
      l.id === listId ? { ...l, title: cleanTitle, budget_limit: safeBudget, updated_at: new Date().toISOString() } : l
    ));
    writeDemoStore(store);
    state.modal = null;
    await loadShoppingAll();
    showShopToast('Lista atualizada!');
    return;
  }
  state.isSubmitting = true;
  renderModalHost();
  try {
    const { error } = await supabase
      .from('shopping_lists')
      .update({ title: cleanTitle, budget_limit: safeBudget })
      .eq('id', listId);
    if (error) throw error;
    state.modal = null;
    showShopToast('Lista atualizada!');
    await loadShoppingAll();
  } catch (err) {
    showShopToast(err?.message || 'Erro ao atualizar lista.', true);
  } finally {
    state.isSubmitting = false;
    renderShoppingApp();
  }
}

async function joinListByCode(rawCode, silent = false) {
  const clean = String(rawCode || '').trim().toUpperCase();
  if (clean.length < 4) {
    if (!silent) showShopToast('Informe o código de convite (ex.: FS-7K9M).', true);
    return false;
  }
  if (state.isDemo) {
    if (!silent) showShopToast('Entre com sua conta real para sincronizar listas com seu marido/esposa.', true);
    return false;
  }
  state.isSubmitting = true;
  renderModalHost();
  try {
    const { data, error } = await supabase.rpc('join_shopping_list_by_code', {
      p_code: clean,
      p_display_name: getDisplayName(state.user),
    });
    if (error) throw error;
    const row = Array.isArray(data) ? data[0] : data;
    if (!row?.id) throw new Error('Código não encontrado.');
    state.activeListId = row.id;
    state.tab = 'cart';
    state.modal = null;
    localStorage.setItem(ACTIVE_LIST_KEY, row.id);
    showShopToast(`Conectado à lista "${row.title}"!`);
    await loadShoppingAll();
    return true;
  } catch (err) {
    if (isSqlMissingError(err)) state.needsSqlSetup = true;
    if (!silent) showShopToast(err?.message || 'Código inválido ou lista não encontrada.', true);
    return false;
  } finally {
    state.isSubmitting = false;
    renderShoppingApp();
  }
}

async function repeatList(sourceList) {
  let itemsToCopy = [];
  if (sourceList.id === state.activeListId) {
    itemsToCopy = state.items;
  } else if (state.isDemo) {
    itemsToCopy = readDemoStore().items.filter((i) => i.list_id === sourceList.id);
  } else {
    const { data } = await supabase.from('shopping_items').select('*').eq('list_id', sourceList.id);
    itemsToCopy = data || [];
  }
  const created = await createShoppingList(sourceList.title, sourceList.budget_limit);
  if (!created || !itemsToCopy.length) return;
  const uid = state.user?.id || null;
  const now = new Date().toISOString();
  const cloned = itemsToCopy.map((it) => ({
    id: generateUuid(),
    list_id: created.id,
    name: it.name,
    category: it.category || 'Geral',
    quantity: it.quantity || 1,
    unit: it.unit || 'un',
    unit_price: it.unit_price || 0,
    price_mode: it.price_mode || 'per_unit',
    package_size: it.package_size || null,
    package_unit: it.package_unit || null,
    last_unit_price: it.unit_price > 0 ? it.unit_price : (it.last_unit_price || null),
    checked: false,
    notes: it.notes || null,
    created_by: uid,
    updated_by: uid,
    created_at: now,
    updated_at: now,
  }));
  if (state.isDemo) {
    const store = readDemoStore();
    store.items.push(...cloned);
    writeDemoStore(store);
  } else {
    await supabase.from('shopping_items').insert(cloned);
  }
  await loadShoppingAll();
  showShopToast(`Lista "${created.title}" pronta com ${cloned.length} itens!`);
}

async function finishTrip(carryUnchecked) {
  const active = getActiveList();
  if (!active) return;
  const summary = computeSummary(state.items, active.budget_limit);
  const unchecked = state.items.filter((i) => !i.checked);
  const now = new Date().toISOString();

  if (state.isDemo) {
    const store = readDemoStore();
    store.lists = store.lists.map((l) => (
      l.id === active.id ? { ...l, status: 'completed', completed_at: now, final_total: summary.cartTotal } : l
    ));
    writeDemoStore(store);
  } else {
    await supabase
      .from('shopping_lists')
      .update({ status: 'completed', completed_at: now, final_total: summary.cartTotal })
      .eq('id', active.id);
  }

  state.modal = null;
  if (carryUnchecked && unchecked.length > 0) {
    const next = await createShoppingList(`${active.title} (Restante)`, active.budget_limit);
    if (next) {
      const uid = state.user?.id || null;
      const cloned = unchecked.map((it) => ({
        id: generateUuid(),
        list_id: next.id,
        name: it.name,
        category: it.category || 'Geral',
        quantity: it.quantity || 1,
        unit: it.unit || 'un',
        unit_price: it.unit_price || 0,
        price_mode: it.price_mode || 'per_unit',
        package_size: it.package_size || null,
        package_unit: it.package_unit || null,
        checked: false,
        notes: it.notes || null,
        created_by: uid,
        updated_by: uid,
      }));
      if (state.isDemo) {
        const s = readDemoStore();
        s.items.push(...cloned);
        writeDemoStore(s);
      } else {
        await supabase.from('shopping_items').insert(cloned);
      }
    }
  }
  showShopToast('Compra encerrada e salva no histórico interno!');
  await loadShoppingAll();
}

async function deleteList(listId) {
  if (!confirm('Deseja excluir esta lista e todos os itens dela?')) return;
  if (state.isDemo) {
    const store = readDemoStore();
    store.lists = store.lists.filter((l) => l.id !== listId);
    store.items = store.items.filter((i) => i.list_id !== listId);
    writeDemoStore(store);
  } else {
    await supabase.from('shopping_lists').delete().eq('id', listId);
  }
  if (state.activeListId === listId) {
    state.activeListId = null;
    localStorage.removeItem(ACTIVE_LIST_KEY);
  }
  showShopToast('Lista removida.');
  await loadShoppingAll();
}

async function addItem(fields) {
  let active = getActiveList();
  if (!active) {
    active = await createShoppingList('Compra do Mês', null);
    if (!active) return;
  }
  const uid = state.user?.id || null;
  const now = new Date().toISOString();
  const newItem = {
    id: generateUuid(),
    list_id: active.id,
    name: String(fields.name || '').trim(),
    category: fields.category || 'Geral',
    quantity: Number(fields.quantity) > 0 ? Number(fields.quantity) : 1,
    unit: fields.unit || 'un',
    unit_price: Number(fields.unit_price) > 0 ? roundMoney(fields.unit_price) : 0,
    price_mode: fields.price_mode || 'per_unit',
    package_size: Number(fields.package_size) > 0 ? Number(fields.package_size) : null,
    package_unit: fields.package_size > 0 && fields.package_unit ? fields.package_unit : null,
    checked: false,
    notes: fields.notes || null,
    created_by: uid,
    updated_by: uid,
    created_at: now,
    updated_at: now,
  };

  state.items = [...state.items, newItem];
  renderShoppingApp();

  if (state.isDemo) {
    const store = readDemoStore();
    store.items.push(newItem);
    writeDemoStore(store);
    return;
  }

  try {
    const { error } = await supabase.from('shopping_items').insert([newItem]);
    if (error) throw error;
    writeLocalCache(state.lists, active.id, state.members, state.items);
  } catch (err) {
    showShopToast(err?.message || 'Erro ao salvar item no servidor.', true);
  }
}

async function patchItemFields(itemId, patch) {
  const now = new Date().toISOString();
  const uid = state.user?.id || null;
  const fullPatch = { ...patch, updated_by: uid, updated_at: now };
  state.items = state.items.map((it) => (it.id === itemId ? { ...it, ...fullPatch } : it));
  renderShoppingApp();

  if (state.isDemo) {
    const store = readDemoStore();
    store.items = store.items.map((it) => (it.id === itemId ? { ...it, ...fullPatch } : it));
    writeDemoStore(store);
    return;
  }

  try {
    const { error } = await supabase.from('shopping_items').update(fullPatch).eq('id', itemId);
    if (error) throw error;
    const active = getActiveList();
    if (active) writeLocalCache(state.lists, active.id, state.members, state.items);
  } catch (err) {
    showShopToast(err?.message || 'Erro ao sincronizar item.', true);
  }
}

async function deleteItem(itemId) {
  state.items = state.items.filter((i) => i.id !== itemId);
  state.modal = null;
  state.editingItemId = null;
  renderShoppingApp();

  if (state.isDemo) {
    const store = readDemoStore();
    store.items = store.items.filter((i) => i.id !== itemId);
    writeDemoStore(store);
    return;
  }
  await supabase.from('shopping_items').delete().eq('id', itemId);
}

// =====================================================================
// RENDERIZAÇÃO DA INTERFACE (iPhone 16 1-Mão + Tablet Master-Detail)
// =====================================================================

function buildCorridorSections(items, filter) {
  const pending = items.filter((i) => !i.checked);
  const checked = items.filter((i) => i.checked);
  const sections = [];

  if (filter === 'all' || filter === 'pending') {
    const byCat = new Map();
    pending.forEach((it) => {
      const cat = it.category || 'Geral';
      if (!byCat.has(cat)) byCat.set(cat, []);
      byCat.get(cat).push(it);
    });
    const sortedCats = Array.from(byCat.keys()).sort((a, b) => {
      const ia = AISLE_CATEGORIES.indexOf(a);
      const ib = AISLE_CATEGORIES.indexOf(b);
      return (ia < 0 ? 999 : ia) - (ib < 0 ? 999 : ib);
    });
    sortedCats.forEach((cat) => {
      sections.push({
        title: `${aisleEmoji(cat)} ${cat}`,
        isCheckedBucket: false,
        items: byCat.get(cat).slice().sort((a, b) => a.name.localeCompare(b.name)),
      });
    });
  }

  if ((filter === 'all' || filter === 'checked') && checked.length > 0) {
    sections.push({
      title: '✓ No Carrinho',
      isCheckedBucket: true,
      items: checked.slice().sort((a, b) => String(b.checked_at || '').localeCompare(String(a.checked_at || ''))),
    });
  }
  return sections;
}

function renderItemCardHtml(item) {
  const myId = state.user?.id || '';
  const subtotal = computeItemSubtotal(item);
  const norm = computeItemNormalizedTag(item);
  const claimed = !item.checked && Boolean(item.claiming_by);
  const claimedByMe = claimed && item.claiming_by === myId;
  const cls = item.checked ? 'checked' : claimedByMe ? 'claimed-me' : claimed ? 'claimed-partner' : '';

  const claimLabel = claimedByMe
    ? 'Pegando ✓'
    : claimed
      ? `🔒 ${String(item.claiming_by_name || 'Em uso').split(' ')[0]}`
      : '🔒 Pegando';

  return `
    <article class="shop-item-card ${cls}" data-item-id="${escapeHtml(item.id)}">
      <button type="button" class="shop-check-circle" data-action="toggle-check" data-id="${escapeHtml(item.id)}" aria-label="${item.checked ? 'Desmarcar' : 'Por no carrinho'}">
        ${item.checked ? '✓' : ''}
      </button>
      <div class="shop-item-body" data-action="open-price" data-id="${escapeHtml(item.id)}">
        <div class="shop-item-name">${escapeHtml(item.name)}</div>
        <div class="shop-item-tags">
          <span class="shop-tag">${escapeHtml(formatQty(item.quantity, item.unit))}</span>
          ${norm ? `<span class="shop-tag norm">${escapeHtml(norm.formattedTag)}</span>` : ''}
          ${item.checked && item.checked_by_name ? `<span class="shop-tag">✓ ${escapeHtml(item.checked_by_name)}</span>` : ''}
          ${claimed ? `<span class="shop-tag claim ${claimedByMe ? '' : 'partner'}">🔒 ${claimedByMe ? 'Você pegando' : `${escapeHtml(item.claiming_by_name || 'Parceiro')} pegando`}</span>` : ''}
        </div>
        ${item.notes ? `<div class="shop-item-note">${escapeHtml(item.notes)}</div>` : ''}
      </div>
      <div class="shop-item-right">
        <button type="button" class="shop-price-pill ${subtotal > 0 ? '' : 'missing'}" data-action="open-price" data-id="${escapeHtml(item.id)}">
          <div class="shop-price-main">${subtotal > 0 ? escapeHtml(formatCurrency(subtotal)) : '+ Preço'}</div>
          ${subtotal > 0 && item.price_mode !== 'total' && (isContinuousMeasureUnit(item.unit) || Number(item.quantity) > 1)
            ? `<div class="shop-price-sub">${escapeHtml(formatCurrency(item.unit_price))}/${escapeHtml(pricingUnitLabel(item.unit))}</div>`
            : ''}
        </button>
        ${!item.checked ? `<button type="button" class="shop-claim-btn ${claimedByMe ? 'mine' : claimed ? 'partner' : ''}" data-action="toggle-claim" data-id="${escapeHtml(item.id)}">${escapeHtml(claimLabel)}</button>` : ''}
      </div>
    </article>
  `;
}

function renderHudCardHtml(activeList, summary) {
  const budget = summary.budgetLimit;
  const pct = Math.min(100, summary.budgetUsagePercent);
  const fillColor = summary.budgetStatus === 'over'
    ? 'var(--shop-danger)'
    : summary.budgetStatus === 'warning'
      ? 'var(--shop-accent)'
      : 'var(--shop-green)';

  return `
    <div class="shop-card accent-border">
      <div class="shop-hud-top">
        <button type="button" class="shop-hud-list-btn" data-action="go-lists">
          <div class="shop-hud-title">${escapeHtml(activeList ? activeList.title : 'Nenhuma lista ativa')}</div>
          <div class="shop-hud-sub ${state.onlinePartnerNames.length ? 'online' : ''}">
            ${state.onlinePartnerNames.length
              ? `● ${escapeHtml(state.onlinePartnerNames.join(', '))} comprando junto`
              : activeList
                ? `${summary.checkedCount}/${summary.totalItems} no carrinho • Toque p/ trocar lista`
                : 'Crie ou entre com o código do casal'}
          </div>
        </button>
        ${activeList?.share_code ? `<button type="button" class="shop-share-pill" data-action="open-share">${escapeHtml(activeList.share_code)}</button>` : ''}
      </div>
      <div class="shop-hud-money">
        <div>
          <div class="shop-hud-label">NO CARRINHO</div>
          <div class="shop-hud-total">${escapeHtml(formatCurrency(summary.cartTotal))}</div>
        </div>
        <div class="shop-hud-right">
          ${budget !== null
            ? `<div style="color: var(--shop-muted); font-size: 0.68rem;">${summary.budgetRemaining < 0 ? 'Acima da meta' : 'Sobra da meta'}</div>
               <div style="font-weight: 800; color: ${summary.budgetRemaining < 0 ? 'var(--shop-danger)' : 'var(--shop-green)'};">${escapeHtml(formatCurrency(Math.abs(summary.budgetRemaining)))}</div>`
            : `<div style="color: var(--shop-muted);">Faltam ${summary.pendingCount}</div>
               ${summary.remainingEstimatedTotal > 0 ? `<div style="font-weight: 700;">Projeção: ${escapeHtml(formatCurrency(summary.projectedTotal))}</div>` : ''}`}
        </div>
      </div>
      ${budget !== null ? `
        <div class="shop-progress-track"><div class="shop-progress-fill" style="width: ${pct}%; background: ${fillColor};"></div></div>
        <div style="display:flex; justify-content:space-between; margin-top:4px; font-size:0.68rem; color:var(--shop-muted);">
          <span>${summary.budgetUsagePercent}% da meta (${escapeHtml(formatCurrency(budget))})</span>
          <span>Faltam ${summary.pendingCount}</span>
        </div>
      ` : ''}
      ${summary.missingPriceInCartCount > 0 ? `<div style="margin-top:8px; font-size:0.72rem; color:var(--shop-accent); font-weight:600;">⚠ ${summary.missingPriceInCartCount} item(ns) no carrinho sem preço</div>` : ''}
    </div>
  `;
}

function renderListsCardsHtml(lists, activeListId) {
  return `
    <div class="shop-card accent-border">
      <div style="font-weight:800; color:var(--shop-accent); margin-bottom:4px;">Casal Sincronizado</div>
      <div style="font-size:0.76rem; color:var(--shop-muted); margin-bottom:10px;">
        Suas contas financeiras ficam 100% separadas, mas a lista sincroniza ao vivo entre iPhone / Web, Android e Tablet.
      </div>
      <div style="display:flex; gap:8px;">
        <button type="button" class="shop-btn primary" style="flex:1" data-action="open-share">Convidar / Código</button>
        <button type="button" class="shop-btn" data-action="open-list-form">+ Nova Lista</button>
      </div>
    </div>
    ${lists.map((l) => {
      const isActive = l.id === activeListId;
      return `
        <div class="shop-card" style="${isActive ? 'border-color: var(--shop-accent); background: color-mix(in srgb, var(--shop-accent) 9%, var(--shop-card));' : ''}">
          <div style="display:flex; justify-content:space-between; align-items:flex-start; gap:8px;">
            <div>
              <div style="font-weight:800; font-size:0.95rem; color:${isActive ? 'var(--shop-accent)' : 'var(--shop-text)'};">${escapeHtml(l.title)}</div>
              <div style="font-size:0.72rem; color:var(--shop-muted); margin-top:2px;">
                ${l.status === 'completed'
                  ? `Concluída • Total ${escapeHtml(formatCurrency(l.final_total || 0))}`
                  : `Código ${escapeHtml(l.share_code)}${l.budget_limit ? ` • Meta ${escapeHtml(formatCurrency(l.budget_limit))}` : ''}`}
              </div>
            </div>
            ${l.share_code ? `<button type="button" class="shop-share-pill" data-action="copy-code" data-code="${escapeHtml(l.share_code)}">Copiar</button>` : ''}
          </div>
          <div style="display:flex; gap:6px; flex-wrap:wrap; margin-top:10px;">
            <button type="button" class="shop-btn" data-action="select-list" data-id="${escapeHtml(l.id)}">Abrir</button>
            <button type="button" class="shop-btn" data-action="repeat-list" data-id="${escapeHtml(l.id)}">Repetir</button>
            <button type="button" class="shop-btn" data-action="edit-list" data-id="${escapeHtml(l.id)}">Editar</button>
            <button type="button" class="shop-btn" style="color:var(--shop-danger);" data-action="delete-list" data-id="${escapeHtml(l.id)}">Excluir</button>
          </div>
        </div>
      `;
    }).join('')}
  `;
}

function renderSummaryCardsHtml(activeList, summary) {
  const myId = state.user?.id || '';
  return `
    <div class="shop-card" style="background:var(--shop-green-soft); border-color:color-mix(in srgb, var(--shop-green) 42%, transparent); color:var(--shop-green); font-size:0.76rem; font-weight:700;">
      Contabilidade interna do supermercado — separada do Gestor Financeiro.
    </div>
    <div class="shop-card">
      <div style="font-weight:800; font-size:0.95rem; margin-bottom:10px;">${escapeHtml(activeList?.title || 'Resumo da Compra')}</div>
      <div style="display:grid; grid-template-columns:1fr 1fr; gap:8px; margin-bottom:10px;">
        <div style="background:var(--shop-elevated); padding:10px; border-radius:12px;">
          <div style="font-size:0.68rem; color:var(--shop-muted);">No Carrinho</div>
          <div style="font-size:1rem; font-weight:800; color:var(--shop-accent);">${escapeHtml(formatCurrency(summary.cartTotal))}</div>
        </div>
        <div style="background:var(--shop-elevated); padding:10px; border-radius:12px;">
          <div style="font-size:0.68rem; color:var(--shop-muted);">Projeção Total</div>
          <div style="font-size:1rem; font-weight:800;">${escapeHtml(formatCurrency(summary.projectedTotal))}</div>
        </div>
      </div>
      ${activeList?.status === 'active' ? `<button type="button" class="shop-btn primary" style="width:100%;" data-action="open-finish">Encerrar Compra e Salvar ✓</button>` : ''}
    </div>
    ${summary.byMember.length ? `
      <div class="shop-card">
        <div style="font-weight:800; font-size:0.88rem; margin-bottom:8px;">Quem Pegou / Subtotal</div>
        ${summary.byMember.map((m) => {
          const pct = summary.cartTotal > 0 ? Math.min(100, Math.round((m.checkedAmount / summary.cartTotal) * 100)) : 0;
          const color = m.memberId === myId ? 'var(--shop-cyan)' : 'var(--shop-accent)';
          return `
            <div style="margin-bottom:8px;">
              <div style="display:flex; justify-content:space-between; font-size:0.78rem; font-weight:700;">
                <span>${escapeHtml(m.memberName)} (${m.checkedCount})</span>
                <span style="color:${color};">${escapeHtml(formatCurrency(m.checkedAmount))}</span>
              </div>
              <div class="shop-progress-track" style="height:5px; margin-top:4px;"><div class="shop-progress-fill" style="width:${pct}%; background:${color};"></div></div>
            </div>
          `;
        }).join('')}
      </div>
    ` : ''}
    ${summary.byCategory.length ? `
      <div class="shop-card">
        <div style="font-weight:800; font-size:0.88rem; margin-bottom:8px;">Por Corredor</div>
        ${summary.byCategory.map((c) => `
          <div style="display:flex; justify-content:space-between; font-size:0.78rem; padding:4px 0;">
            <span>${aisleEmoji(c.category)} ${escapeHtml(c.category)} (${c.checkedCount}/${c.totalCount})</span>
            <strong style="color:var(--shop-accent);">${escapeHtml(formatCurrency(c.checkedAmount))}</strong>
          </div>
        `).join('')}
      </div>
    ` : ''}
  `;
}

function renderShoppingApp() {
  const root = document.getElementById('shopping-app-root');
  if (!root) return;

  updateSwitcherBadge();
  if (state.appMode !== 'shopping') return;

  const activeEl = document.activeElement;
  const focusedQuickId = activeEl?.classList?.contains('shop-quick-input') ? activeEl.id : null;
  const quickDraftVal = focusedQuickId ? activeEl.value : state.quickDraft;
  state.quickDraft = quickDraftVal;

  const activeList = getActiveList();
  const summary = computeSummary(state.items, activeList?.budget_limit);
  const sections = buildCorridorSections(state.items, state.filter);
  const isDark = document.documentElement.classList.contains('dark');
  const statusDotCls = state.liveStatus;
  const statusText = state.liveStatus === 'live'
    ? (state.onlinePartnerNames.length ? `Ao vivo • ${state.onlinePartnerNames.join(', ')} online` : 'Ao vivo')
    : state.liveStatus === 'polling'
      ? 'Sync 5s'
      : state.liveStatus === 'demo'
        ? 'Modo Demonstração'
        : 'Offline (cache local)';

  const filtersHtml = `
    <div class="shop-filters-bar">
      <div class="shop-filters-group">
        <button type="button" class="shop-chip ${state.filter === 'all' ? 'active' : ''}" data-action="set-filter" data-filter="all">Todos (${summary.totalItems})</button>
        <button type="button" class="shop-chip ${state.filter === 'pending' ? 'active' : ''}" data-action="set-filter" data-filter="pending">Faltam (${summary.pendingCount})</button>
        <button type="button" class="shop-chip ${state.filter === 'checked' ? 'active' : ''}" data-action="set-filter" data-filter="checked">No Carrinho (${summary.checkedCount})</button>
      </div>
      ${summary.checkedCount > 0 && activeList?.status === 'active'
        ? `<button type="button" class="shop-chip finish" data-action="open-finish">Encerrar ✓</button>`
        : ''}
    </div>
  `;

  const corridorsHtml = sections.length
    ? `<div class="shop-corridor-grid">
        ${sections.map((sec) => `
          <div class="shop-section-header ${sec.isCheckedBucket ? 'checked' : ''}">
            <span>${escapeHtml(sec.title)}</span>
            <span>${sec.items.length} ${sec.items.length === 1 ? 'item' : 'itens'}</span>
          </div>
          ${sec.items.map(renderItemCardHtml).join('')}
        `).join('')}
      </div>`
    : `<div class="shop-card" style="text-align:center; padding:24px 16px;">
        <div style="font-size:1.7rem; margin-bottom:6px;">${activeList ? '✨' : '🛒'}</div>
        <div style="font-weight:800; margin-bottom:4px;">${activeList ? (state.filter === 'pending' ? 'Tudo no carrinho!' : 'Lista pronta para começar') : 'Nenhuma lista selecionada'}</div>
        <div style="font-size:0.78rem; color:var(--shop-muted);">${activeList ? 'Digite ou fale na barra abaixo (ex.: "Patinho 800g 34,90") ou toque em ⚖ Kg/L.' : 'Crie uma nova lista ou entre com o código do casal.'}</div>
      </div>`;

  const speechSupported = 'SpeechRecognition' in window || 'webkitSpeechRecognition' in window;
  const renderQuickBar = (variant) => `
    <form class="shop-quick-bar shop-quick-form" data-variant="${variant}">
      <input id="shop-quick-input-${variant}" class="shop-quick-input" type="text" placeholder="Ex.: Leite 6x 4,89 ou Patinho 0,8kg" value="${escapeHtml(quickDraftVal)}" autocomplete="off" />
      ${speechSupported ? `<button type="button" class="shop-round-btn" data-action="voice-add" title="Falar item"><i class="ri-mic-line"></i></button>` : ''}
      <button type="submit" class="shop-round-btn primary" title="Adicionar item"><i class="ri-add-line"></i></button>
    </form>
  `;

  root.innerHTML = `
    <div id="shop-toast-host"></div>
    <header class="shop-header">
      <div class="shop-header-top">
        <div class="shop-brand">
          <div class="shop-logo-badge"><i class="ri-shopping-cart-2-fill"></i></div>
          <div style="min-width:0;">
            <div class="shop-brand-title">
              <span>F.S. Compras</span>
              ${state.isDemo ? '<span class="shop-demo-pill">DEMO</span>' : ''}
            </div>
            <div class="shop-status-line">
              <span class="shop-status-dot ${statusDotCls}"></span>
              <span>${escapeHtml(statusText)}</span>
            </div>
          </div>
        </div>
        <div class="shop-header-actions">
          <button type="button" class="shop-kgl-trigger" data-action="open-comparator">⚖ Kg/L</button>
          <button type="button" class="shop-icon-btn ${state.keepScreenOn ? 'active' : ''}" data-action="toggle-wake" title="Manter tela acesa"><i class="ri-lightbulb-line"></i></button>
          <button type="button" class="shop-icon-btn" data-action="toggle-theme" title="Alternar tema"><i class="${isDark ? 'ri-sun-line' : 'ri-moon-line'}"></i></button>
        </div>
      </div>
      <div class="shop-switcher-row">
        <div class="fs-app-switcher" role="tablist" aria-label="Alternar aplicativo">
          <button type="button" class="fs-switcher-pill" data-fs-app="finance"><i class="ri-wallet-3-line"></i><span>Finanças</span></button>
          <button type="button" class="fs-switcher-pill active" data-fs-app="shopping"><i class="ri-shopping-cart-2-line"></i><span>Compras</span>${summary.pendingCount > 0 ? `<span class="shop-switcher-badge">${summary.pendingCount}</span>` : ''}</button>
        </div>
        <button type="button" class="shop-icon-btn" data-action="open-share" title="Casal sincronizado"><i class="ri-group-line"></i></button>
        <button type="button" class="shop-icon-btn" data-action="refresh" title="Atualizar"><i class="ri-refresh-line ${state.isLoading ? 'ri-spin' : ''}"></i></button>
      </div>
    </header>

    ${state.liveBanner ? `
      <div class="shop-live-banner">
        <span>● ${escapeHtml(state.liveBanner)}</span>
        <button type="button" class="shop-icon-btn" style="width:24px;height:24px;border:0;background:transparent;" data-action="dismiss-banner">✕</button>
      </div>
    ` : ''}

    ${state.needsSqlSetup ? `
      <div class="shop-card accent-border" style="margin:10px 14px 0;">
        <div style="font-weight:800; color:var(--shop-accent); margin-bottom:6px;">Ativar Lista Compartilhada no Supabase (1 vez)</div>
        <div style="font-size:0.78rem; color:var(--shop-text); margin-bottom:10px;">
          Execute o arquivo <code>supabase/shopping_schema.sql</code> no Supabase → SQL Editor para habilitar a sincronização ao vivo do casal.
        </div>
        <button type="button" class="shop-btn primary" data-action="refresh">Já executei o SQL, tentar novamente</button>
      </div>
    ` : ''}

    <div class="shop-workspace">
      <!-- Rail esquerdo no Tablet / Aba Listas + Resumo integrados -->
      <div class="shop-left-rail shop-tablet-only">
        ${renderHudCardHtml(activeList, summary)}
        ${renderSummaryCardsHtml(activeList, summary)}
        ${renderListsCardsHtml(state.lists, activeList?.id)}
      </div>

      <!-- Conteúdo principal -->
      <div>
        <div class="shop-tablet-only" style="flex-direction:column;">
          ${filtersHtml}
          ${corridorsHtml}
          <div class="shop-bottom-sticky">${renderQuickBar('tablet')}</div>
        </div>

        <div class="shop-mobile-only">
          ${state.tab === 'lists'
            ? `<div style="display:flex;flex-direction:column;gap:10px;">${renderListsCardsHtml(state.lists, activeList?.id)}</div>`
            : state.tab === 'summary'
              ? `<div style="display:flex;flex-direction:column;gap:10px;">${renderSummaryCardsHtml(activeList, summary)}</div>`
              : `<div style="display:flex;flex-direction:column;gap:10px;">${renderHudCardHtml(activeList, summary)}${filtersHtml}${corridorsHtml}</div>`}
        </div>
      </div>
    </div>

    <!-- Zona fixa 1-mão no celular -->
    <div class="shop-bottom-sticky shop-mobile-only">
      ${state.tab === 'cart' ? renderQuickBar('mobile') : ''}
      <nav class="shop-dock" aria-label="Navegação F.S. Compras">
        <button type="button" class="shop-dock-btn ${state.tab === 'lists' ? 'active' : ''}" data-action="set-tab" data-tab="lists">
          <i class="ri-list-check-2"></i>
          <span>${state.lists.length ? `Listas (${state.lists.length})` : 'Listas'}</span>
        </button>
        <button type="button" class="shop-dock-btn ${state.tab === 'cart' ? 'active' : ''}" data-action="set-tab" data-tab="cart">
          <i class="ri-shopping-cart-2-line"></i>
          <span>${summary.pendingCount ? `Carrinho (${summary.pendingCount})` : 'Carrinho'}</span>
        </button>
        <button type="button" class="shop-dock-btn ${state.tab === 'summary' ? 'active' : ''}" data-action="set-tab" data-tab="summary">
          <i class="ri-pie-chart-2-line"></i>
          <span>Resumo</span>
        </button>
      </nav>
    </div>

    <div id="shop-modal-host"></div>
  `;

  renderToastOnly();
  renderModalHost();

  if (focusedQuickId) {
    const inp = document.getElementById(focusedQuickId);
    if (inp) {
      inp.focus();
      const len = inp.value.length;
      inp.setSelectionRange(len, len);
    }
  }
}

function renderModalHost() {
  const host = document.getElementById('shop-modal-host');
  if (!host) return;
  const m = state.modal;
  if (!m) {
    host.innerHTML = '';
    return;
  }

  if (m.type === 'price') {
    const liveItem = state.items.find((i) => i.id === m.itemId);
    if (!liveItem) {
      state.modal = null;
      host.innerHTML = '';
      return;
    }
    const parsedQty = parseAmount(m.qtyStr);
    const effectiveQty = parsedQty > 0 ? parsedQty : 0.001;
    const isCont = isContinuousMeasureUnit(m.unit);
    const pkgNum = isCont ? 0 : parseAmount(m.pkgSizeStr);
    const previewItem = {
      quantity: effectiveQty,
      unit: m.unit,
      unit_price: parseAmount(m.priceStr),
      price_mode: m.priceMode,
      package_size: pkgNum > 0 ? pkgNum : null,
      package_unit: pkgNum > 0 ? m.pkgUnit : null,
    };
    const subtotal = (parsedQty <= 0 && m.priceMode === 'per_unit')
      ? 0
      : computeItemSubtotal(previewItem);
    const norm = subtotal > 0 ? computeItemNormalizedTag(previewItem) : null;
    const pricePlaceholder = m.priceMode === 'total'
      ? 'Total da etiqueta R$'
      : `Preço / ${pricingUnitLabel(m.unit)} R$ (ex: 14,90)`;

    host.innerHTML = `
      <div class="shop-modal-backdrop" data-action="close-modal-backdrop">
        <div class="shop-modal-panel">
          <div style="display:flex; justify-content:space-between; align-items:center;">
            <div>
              <div style="font-weight:800; font-size:1.05rem;">${escapeHtml(liveItem.name)}</div>
              <div style="font-size:0.74rem; color:var(--shop-muted);">${aisleEmoji(liveItem.category)} ${escapeHtml(liveItem.category)}</div>
            </div>
            <div style="display:flex; gap:6px;">
              <button type="button" class="shop-btn" data-action="open-details" data-id="${escapeHtml(liveItem.id)}">Detalhes</button>
              <button type="button" class="shop-icon-btn" data-action="close-modal">✕</button>
            </div>
          </div>

          <div class="shop-seg-row">
            <button type="button" class="shop-chip ${m.priceMode === 'per_unit' ? 'active' : ''}" data-action="price-mode" data-mode="per_unit">Preço por ${escapeHtml(pricingUnitLabel(m.unit))}</button>
            <button type="button" class="shop-chip ${m.priceMode === 'total' ? 'active' : ''}" data-action="price-mode" data-mode="total">Total da etiqueta</button>
          </div>

          <div style="display:grid; grid-template-columns:auto 1fr auto; gap:8px; align-items:center;">
            <div class="shop-calc-qty-wrap">
              <button type="button" class="shop-icon-btn" style="width:28px;height:28px;" data-action="qty-step" data-delta="-1" aria-label="Diminuir quantidade">−</button>
              <input id="shop-calc-qty-input" class="shop-calc-qty-input" inputmode="decimal" value="${escapeHtml(m.qtyStr)}" aria-label="Quantidade" />
              <span style="font-size:0.76rem; font-weight:800; color:var(--shop-muted); padding:0 2px;">${escapeHtml(m.unit)}</span>
              <button type="button" class="shop-icon-btn" style="width:28px;height:28px;" data-action="qty-step" data-delta="1" aria-label="Aumentar quantidade">+</button>
            </div>
            <input id="shop-calc-price" class="shop-input" inputmode="decimal" placeholder="${escapeHtml(pricePlaceholder)}" value="${escapeHtml(m.priceStr)}" />
            <div style="text-align:right;">
              <div style="font-size:0.64rem; color:var(--shop-muted); font-weight:700;">SUBTOTAL</div>
              <div id="shop-calc-subtotal" style="font-weight:900; color:var(--shop-accent);">${escapeHtml(formatCurrency(subtotal))}</div>
            </div>
          </div>

          <div id="shop-calc-sanity-host">${renderSanityWarnHtml(m)}</div>

          <div class="shop-seg-row">
            ${['un', 'kg', 'g', 'L', 'ml'].map((u) => `
              <button type="button" class="shop-chip ${m.unit === u ? 'active' : ''}" data-action="price-unit" data-unit="${u}">${u}</button>
            `).join('')}
          </div>

          <div style="background:var(--shop-elevated); padding:10px; border-radius:12px; display:flex; flex-direction:column; gap:8px;">
            <div style="display:flex; justify-content:space-between; align-items:center; gap:8px; flex-wrap:wrap;">
              <span style="font-size:0.74rem; color:var(--shop-muted); font-weight:700;">${isCont ? 'Média normalizada por peso/volume' : 'Tamanho da embalagem (p/ média kg/L)'}</span>
              <button type="button" class="shop-kgl-trigger" data-action="compare-from-item">⚖ Comparar opções</button>
            </div>
            ${!isCont ? `
              <div style="display:grid; grid-template-columns:1fr auto; gap:6px;">
                <input id="shop-calc-pkgsize" class="shop-input" inputmode="decimal" placeholder="Ex.: 500 (g/ml) ou 1 (kg/L)" value="${escapeHtml(m.pkgSizeStr)}" />
                <div class="shop-seg-row">
                  ${['g', 'kg', 'ml', 'L'].map((pu) => `
                    <button type="button" class="shop-chip ${m.pkgUnit === pu ? 'active' : ''}" data-action="pkg-unit" data-unit="${pu}">${pu}</button>
                  `).join('')}
                </div>
              </div>
            ` : ''}
            <div id="shop-calc-norm-live" style="font-size:0.78rem; font-weight:800; color:var(--shop-green);">
              ${norm ? `≈ ${escapeHtml(norm.formattedTag)}` : 'Informe preço e peso/volume para ver R$/kg ou R$/L'}
            </div>
          </div>

          <div style="display:flex; gap:8px;">
            <button type="button" class="shop-btn" style="flex:1;" data-action="save-price" data-check="keep">Salvar Preço</button>
            <button type="button" class="shop-btn green" style="flex:1.4;" data-action="save-price" data-check="true">${liveItem.checked ? 'Atualizar no Carrinho ✓' : 'Salvar & No Carrinho ✓'}</button>
          </div>
        </div>
      </div>
    `;
  } else if (m.type === 'compare') {
    const dim = m.dimension;
    const activeSlots = m.showThird ? m.slots : m.slots.slice(0, 2);
    const res = compareShelfOptions(dim, activeSlots);
    const units = dim === 'weight' ? ['g', 'kg'] : dim === 'volume' ? ['ml', 'L'] : ['un', 'm'];
    const presets = dim === 'weight'
      ? [['250', 'g'], ['500', 'g'], ['1', 'kg'], ['2', 'kg'], ['5', 'kg']]
      : dim === 'volume'
        ? [['350', 'ml'], ['500', 'ml'], ['1', 'L'], ['1,5', 'L'], ['2', 'L']]
        : [['6', 'un'], ['12', 'un'], ['24', 'un'], ['30', 'm'], ['60', 'm']];

    host.innerHTML = `
      <div class="shop-modal-backdrop" data-action="close-modal-backdrop">
        <div class="shop-modal-panel">
          <div style="display:flex; justify-content:space-between; align-items:center;">
            <div>
              <div style="font-weight:900; font-size:1.08rem;">⚖ Comparador Kg / Litro</div>
              <div style="font-size:0.74rem; color:var(--shop-muted);">Descubra qual embalagem sai mais barata de verdade</div>
            </div>
            <button type="button" class="shop-icon-btn" data-action="close-modal">✕</button>
          </div>

          <div class="shop-seg-row">
            <button type="button" class="shop-chip ${dim === 'weight' ? 'active' : ''}" data-action="cmp-dim" data-dim="weight">Peso (g/kg)</button>
            <button type="button" class="shop-chip ${dim === 'volume' ? 'active' : ''}" data-action="cmp-dim" data-dim="volume">Volume (ml/L)</button>
            <button type="button" class="shop-chip ${dim === 'unit' ? 'active' : ''}" data-action="cmp-dim" data-dim="unit">Un / Metros</button>
          </div>

          ${activeSlots.map((slot, idx) => {
            const optRes = res?.options.find((o) => o.index === idx);
            return `
              <div class="shop-compare-slot ${optRes?.isWinner ? 'winner' : ''}">
                <div style="display:flex; justify-content:space-between; align-items:center;">
                  <strong style="font-size:0.84rem;">${escapeHtml(slot.label)} ${optRes?.isWinner ? '🏆 MAIS BARATO' : ''}</strong>
                  ${optRes ? `<span style="font-size:0.78rem; font-weight:800; color:${optRes.isWinner ? 'var(--shop-green)' : 'var(--shop-muted)'};">${escapeHtml(formatCurrency(optRes.normalizedPrice))}/${escapeHtml(optRes.baseUnitLabel)}</span>` : ''}
                </div>
                <div class="shop-compare-grid">
                  <input class="shop-input" data-cmp-field="price" data-idx="${idx}" inputmode="decimal" placeholder="Preço R$" value="${escapeHtml(slot.price)}" />
                  <input class="shop-input" data-cmp-field="amount" data-idx="${idx}" inputmode="decimal" placeholder="Qtd (${units.join('/')})" value="${escapeHtml(slot.amount)}" />
                  <div class="shop-seg-row">
                    ${units.map((u) => `
                      <button type="button" class="shop-chip ${slot.unit === u ? 'active' : ''}" data-action="cmp-unit" data-idx="${idx}" data-unit="${u}">${u}</button>
                    `).join('')}
                  </div>
                </div>
              </div>
            `;
          }).join('')}

          <div class="shop-seg-row">
            ${presets.map(([amt, u]) => `
              <button type="button" class="shop-chip" data-action="cmp-preset" data-amount="${amt}" data-unit="${u}">${amt}${u}</button>
            `).join('')}
            <button type="button" class="shop-chip" data-action="cmp-toggle-third">${m.showThird ? '− Remover Opção C' : '+ 3ª Opção (C)'}</button>
          </div>

          <div id="shop-cmp-result">
            ${renderCompareResultHtml(m, activeSlots, res)}
          </div>
        </div>
      </div>
    `;
  } else if (m.type === 'share') {
    const active = getActiveList();
    host.innerHTML = `
      <div class="shop-modal-backdrop" data-action="close-modal-backdrop">
        <div class="shop-modal-panel">
          <div style="display:flex; justify-content:space-between; align-items:center;">
            <div style="font-weight:800; font-size:1.05rem;">Casal Sincronizado</div>
            <button type="button" class="shop-icon-btn" data-action="close-modal">✕</button>
          </div>
          ${active?.share_code ? `
            <div style="background:var(--shop-elevated); border:1px solid color-mix(in srgb, var(--shop-accent) 45%, transparent); border-radius:16px; padding:14px; text-align:center;">
              <div style="font-size:0.68rem; font-weight:800; color:var(--shop-muted);">CÓDIGO DESTA LISTA</div>
              <div style="font-size:1.6rem; font-weight:900; color:var(--shop-accent); letter-spacing:2px; margin:6px 0;">${escapeHtml(active.share_code)}</div>
              <div style="font-size:0.74rem; color:var(--shop-muted); margin-bottom:10px;">Compartilhe com seu parceiro(a) para sincronizarem na mesma lista em contas separadas.</div>
              <div style="display:flex; gap:8px; justify-content:center;">
                <button type="button" class="shop-btn" data-action="copy-code" data-code="${escapeHtml(active.share_code)}">Copiar Código</button>
                <button type="button" class="shop-btn green" data-action="invite-share" data-code="${escapeHtml(active.share_code)}">Enviar Convite</button>
              </div>
            </div>
          ` : ''}
          <div style="font-weight:700; font-size:0.86rem;">Entrar na lista do parceiro(a)</div>
          <input id="shop-join-code-input" class="shop-input" placeholder="Código (ex.: FS-7K9M)" style="text-transform:uppercase;" />
          <button type="button" class="shop-btn primary" data-action="submit-join">Conectar na Lista</button>
        </div>
      </div>
    `;
  } else if (m.type === 'list-form') {
    host.innerHTML = `
      <div class="shop-modal-backdrop" data-action="close-modal-backdrop">
        <div class="shop-modal-panel">
          <div style="display:flex; justify-content:space-between; align-items:center;">
            <div style="font-weight:800; font-size:1.05rem;">${m.editingList ? 'Editar Lista' : 'Nova Lista Compartilhada'}</div>
            <button type="button" class="shop-icon-btn" data-action="close-modal">✕</button>
          </div>
          <input id="shop-list-title" class="shop-input" placeholder="Ex.: Compra do Mês — Atacadão" value="${escapeHtml(m.editingList?.title || '')}" />
          <input id="shop-list-budget" class="shop-input" inputmode="decimal" placeholder="Meta de gasto opcional (ex.: 450,00)" value="${escapeHtml(m.editingList?.budget_limit ? formatRawDecimal(m.editingList.budget_limit) : '')}" />
          <button type="button" class="shop-btn primary" data-action="save-list-form">Salvar Lista</button>
        </div>
      </div>
    `;
  } else if (m.type === 'finish') {
    const active = getActiveList();
    const summary = computeSummary(state.items, active?.budget_limit);
    host.innerHTML = `
      <div class="shop-modal-backdrop" data-action="close-modal-backdrop">
        <div class="shop-modal-panel">
          <div style="font-weight:800; font-size:1.05rem;">Encerrar Compra</div>
          <div style="font-size:0.85rem;">Salvar <strong>${escapeHtml(active?.title || '')}</strong> no histórico interno com total de <strong>${escapeHtml(formatCurrency(summary.cartTotal))}</strong>.</div>
          <div style="font-size:0.75rem; color:var(--shop-muted);">Este total permanece separado das transações do Gestor Financeiro.</div>
          ${summary.pendingCount > 0 ? `
            <label style="display:flex; align-items:center; gap:8px; background:var(--shop-elevated); padding:10px; border-radius:12px; font-size:0.8rem;">
              <input type="checkbox" id="shop-carry-unchecked" checked />
              Levar ${summary.pendingCount} itens restantes para nova lista ativa
            </label>
          ` : ''}
          <div style="display:flex; gap:8px;">
            <button type="button" class="shop-btn" style="flex:1;" data-action="close-modal">Cancelar</button>
            <button type="button" class="shop-btn primary" style="flex:1;" data-action="confirm-finish">Encerrar ✓</button>
          </div>
        </div>
      </div>
    `;
  } else if (m.type === 'details') {
    const liveItem = state.items.find((i) => i.id === m.itemId);
    if (!liveItem) {
      state.modal = null;
      host.innerHTML = '';
      return;
    }
    host.innerHTML = `
      <div class="shop-modal-backdrop" data-action="close-modal-backdrop">
        <div class="shop-modal-panel">
          <div style="display:flex; justify-content:space-between; align-items:center;">
            <div style="font-weight:800; font-size:1.05rem;">Editar Produto</div>
            <button type="button" class="shop-icon-btn" data-action="close-modal">✕</button>
          </div>
          <input id="shop-det-name" class="shop-input" value="${escapeHtml(liveItem.name)}" placeholder="Nome" />
          <div class="shop-seg-row">
            ${AISLE_CATEGORIES.map((cat) => `
              <button type="button" class="shop-chip ${m.category === cat ? 'active' : ''}" data-action="det-cat" data-cat="${escapeHtml(cat)}">${aisleEmoji(cat)} ${escapeHtml(cat)}</button>
            `).join('')}
          </div>
          <input id="shop-det-notes" class="shop-input" value="${escapeHtml(liveItem.notes || '')}" placeholder="Observação (marca, corte, etc.)" />
          <div style="display:flex; gap:8px;">
            <button type="button" class="shop-btn danger" data-action="det-delete" data-id="${escapeHtml(liveItem.id)}">Excluir</button>
            <button type="button" class="shop-btn primary" style="flex:1;" data-action="det-save" data-id="${escapeHtml(liveItem.id)}">Salvar</button>
          </div>
        </div>
      </div>
    `;
  }
}

// =====================================================================
// CONTROLE DE EVENTOS & INTEGRAÇÃO SUPER-APP DUAL
// =====================================================================

function renderSanityWarnHtml(m) {
  if (!m || m.type !== 'price') return '';
  const unitLow = String(m.unit || '').toLowerCase();
  const parsedQty = parseAmount(m.qtyStr);
  if (m.priceMode !== 'per_unit' || !['kg', 'l', 'lt'].includes(unitLow) || parsedQty < 50) {
    return '';
  }
  const target = unitLow === 'kg' ? 'g' : 'ml';
  return `<button type="button" class="shop-sanity-warn" data-action="sanity-convert-unit" data-unit="${target}">⚠️ ${escapeHtml(formatQty(parsedQty, m.unit))} parece alto — tocar para trocar para ${escapeHtml(formatRawQty(parsedQty))} ${target}</button>`;
}

function renderCompareResultHtml(m, activeSlots, res) {
  if (res) {
    return `
      <div style="background:var(--shop-green-soft); border:1px solid var(--shop-green); color:var(--shop-green); padding:10px 12px; border-radius:12px; font-weight:800; font-size:0.82rem; margin-bottom:8px;">
        ${res.isTie
          ? `Empate exato no preço por ${escapeHtml(res.baseUnitLabel)}!`
          : `🏆 ${escapeHtml(activeSlots[res.winnerIndex].label)} compensa mais! Economize ${escapeHtml(formatCurrency(res.savingsPerBaseUnit))}/${escapeHtml(res.baseUnitLabel)} (${res.savingsPercent}%)`}
      </div>
      ${!m.fromItemCalc ? `<input id="shop-cmp-name" class="shop-input" placeholder="Nome do produto (p/ adicionar à lista)" value="${escapeHtml(m.productName || '')}" style="margin-bottom:8px;" />` : ''}
      <button type="button" class="shop-btn primary" style="width:100%;" data-action="cmp-apply">
        ${m.fromItemCalc ? `Usar ${escapeHtml(activeSlots[res.winnerIndex].label)} neste item ✓` : '+ Adicionar vencedor à lista'}
      </button>
    `;
  }
  const filled = activeSlots.filter((s) => parseAmount(s.price) > 0 && parseAmount(s.amount) > 0);
  if (m.dimension === 'unit' && filled.length >= 2 && new Set(filled.map((s) => pricingUnitLabel(s.unit))).size > 1) {
    return `<div style="font-size:0.78rem; color:var(--shop-accent); font-weight:700; text-align:center;">Use a mesma unidade (un ou m) nas opções comparadas para calcular o vencedor.</div>`;
  }
  return `<div style="font-size:0.78rem; color:var(--shop-muted); text-align:center;">Digite preço e quantidade em pelo menos 2 opções para ver qual compensa mais.</div>`;
}

function openPriceCalculator(itemId) {
  const item = state.items.find((i) => i.id === itemId);
  if (!item) return;
  const qty = Number(item.quantity) > 0 ? Number(item.quantity) : 1;
  const unit = item.unit || 'un';
  const isCont = isContinuousMeasureUnit(unit);
  state.editingItemId = itemId;
  state.modal = {
    type: 'price',
    itemId,
    qty,
    qtyStr: formatRawQty(qty),
    unit,
    priceMode: item.price_mode || 'per_unit',
    priceStr: formatRawDecimal(item.unit_price),
    pkgSizeStr: !isCont && item.package_size > 0 ? formatRawQty(item.package_size) : '',
    pkgSize: !isCont ? (Number(item.package_size) || 0) : 0,
    pkgUnit: item.package_unit || 'g',
  };
  renderModalHost();
}

function openShelfComparator(initialOpt = null, fromItemCalc = false) {
  const unitLow = (initialOpt?.unit || '').toLowerCase();
  const dim = ['ml', 'l', 'lt'].includes(unitLow)
    ? 'volume'
    : ['un', 'm', 'cm'].includes(unitLow)
      ? 'unit'
      : 'weight';

  state.modal = {
    type: 'compare',
    fromItemCalc,
    returnPriceModal: fromItemCalc ? { ...state.modal } : null,
    dimension: dim,
    productName: initialOpt?.label || '',
    focusedIdx: initialOpt?.price > 0 ? 1 : 0,
    showThird: false,
    slots: [
      {
        label: 'Opção A',
        price: initialOpt?.price > 0 ? formatRawDecimal(initialOpt.price) : '',
        amount: initialOpt?.amount > 0 ? formatRawQty(initialOpt.amount) : (dim === 'weight' ? '500' : dim === 'volume' ? '500' : '6'),
        unit: initialOpt?.unit || (dim === 'weight' ? 'g' : dim === 'volume' ? 'ml' : 'un'),
      },
      {
        label: 'Opção B',
        price: '',
        amount: dim === 'unit' ? '12' : '1',
        unit: dim === 'weight' ? 'kg' : dim === 'volume' ? 'L' : 'un',
      },
      {
        label: 'Opção C',
        price: '',
        amount: dim === 'unit' ? '24' : '2',
        unit: dim === 'weight' ? 'kg' : dim === 'volume' ? 'L' : 'un',
      },
    ],
  };
  renderModalHost();
}

function switchSuperApp(mode) {
  state.appMode = mode === 'shopping' ? 'shopping' : 'finance';
  document.body.classList.toggle('fs-mode-shopping', state.appMode === 'shopping');

  document.querySelectorAll('#fs-app-switcher .fs-switcher-pill').forEach((btn) => {
    const isTarget = btn.dataset.fsApp === state.appMode;
    btn.classList.toggle('active', isTarget);
    btn.setAttribute('aria-selected', isTarget ? 'true' : 'false');
  });

  if (state.appMode === 'shopping') {
    loadShoppingAll();
  } else {
    stopRealtimeAndPolling();
  }
}

async function copyShareCode(code) {
  try {
    await navigator.clipboard.writeText(code);
    showShopToast(`Código ${code} copiado!`);
  } catch {
    showShopToast(`Código: ${code}`);
  }
}

function updateLivePriceCalcReadout() {
  const m = state.modal;
  if (!m || m.type !== 'price') return;
  const subEl = document.getElementById('shop-calc-subtotal');
  const normEl = document.getElementById('shop-calc-norm-live');
  const sanityHost = document.getElementById('shop-calc-sanity-host');

  const parsedQty = parseAmount(m.qtyStr);
  if (parsedQty > 0) m.qty = parsedQty;
  const isCont = isContinuousMeasureUnit(m.unit);
  const pkgNum = isCont ? 0 : parseAmount(m.pkgSizeStr);
  m.pkgSize = pkgNum;

  const previewItem = {
    quantity: parsedQty > 0 ? parsedQty : 0.001,
    unit: m.unit,
    unit_price: parseAmount(m.priceStr),
    price_mode: m.priceMode,
    package_size: pkgNum > 0 ? pkgNum : null,
    package_unit: pkgNum > 0 ? m.pkgUnit : null,
  };
  const subtotal = (parsedQty <= 0 && m.priceMode === 'per_unit')
    ? 0
    : computeItemSubtotal(previewItem);
  if (subEl) subEl.textContent = formatCurrency(subtotal);

  const norm = subtotal > 0 ? computeItemNormalizedTag(previewItem) : null;
  if (normEl) {
    normEl.textContent = norm
      ? `≈ ${norm.formattedTag}`
      : 'Informe preço e peso/volume para ver R$/kg ou R$/L';
  }
  if (sanityHost) {
    sanityHost.innerHTML = renderSanityWarnHtml(m);
  }
}

document.addEventListener('DOMContentLoaded', async () => {
  const params = new URLSearchParams(window.location.search);
  const urlCode = params.get('code')?.trim().toUpperCase();
  if (urlCode && urlCode.length >= 4) {
    state.pendingShareCodeFromUrl = urlCode;
  }

  document.addEventListener('click', async (e) => {
    const switchBtn = e.target.closest('[data-fs-app]');
    if (switchBtn) {
      switchSuperApp(switchBtn.dataset.fsApp);
      return;
    }

    const root = document.getElementById('shopping-app-root');
    if (!root || !root.contains(e.target)) return;

    if (e.target.dataset.action === 'close-modal-backdrop') {
      state.modal = null;
      state.editingItemId = null;
      renderModalHost();
      return;
    }

    const el = e.target.closest('[data-action]');
    if (!el) return;
    const action = el.dataset.action;

    if (action === 'close-modal') {
      state.modal = null;
      state.editingItemId = null;
      renderModalHost();
    } else if (action === 'set-tab') {
      state.tab = el.dataset.tab || 'cart';
      renderShoppingApp();
    } else if (action === 'go-lists') {
      state.tab = 'lists';
      renderShoppingApp();
    } else if (action === 'set-filter') {
      state.filter = el.dataset.filter || 'all';
      renderShoppingApp();
    } else if (action === 'refresh') {
      loadShoppingAll();
    } else if (action === 'dismiss-banner') {
      state.liveBanner = null;
      renderShoppingApp();
    } else if (action === 'toggle-theme') {
      document.getElementById('theme-toggle')?.click();
      setTimeout(renderShoppingApp, 60);
    } else if (action === 'toggle-wake') {
      if (state.wakeLockSentinel) {
        try { await state.wakeLockSentinel.release(); } catch { /* ignore */ }
        state.wakeLockSentinel = null;
        state.keepScreenOn = false;
        showShopToast('Tela liberada normalmente.');
      } else if ('wakeLock' in navigator) {
        try {
          state.wakeLockSentinel = await navigator.wakeLock.request('screen');
          state.keepScreenOn = true;
          showShopToast('Modo Mercado: tela mantida acesa.');
        } catch {
          showShopToast('O iOS/navegador bloqueou o bloqueio de tela agora.', true);
        }
      } else {
        showShopToast('Manter tela acesa indisponível neste navegador.', true);
      }
      renderShoppingApp();
    } else if (action === 'toggle-check') {
      const it = state.items.find((i) => i.id === el.dataset.id);
      if (!it) return;
      const nextChecked = !it.checked;
      await patchItemFields(it.id, {
        checked: nextChecked,
        checked_by: nextChecked ? (state.user?.id || 'local') : null,
        checked_by_name: nextChecked ? getDisplayName(state.user) : null,
        checked_at: nextChecked ? new Date().toISOString() : null,
        ...(nextChecked ? { claiming_by: null, claiming_by_name: null } : {}),
      });
    } else if (action === 'toggle-claim') {
      const it = state.items.find((i) => i.id === el.dataset.id);
      if (!it || it.checked) return;
      const uid = state.user?.id || 'local';
      const mine = it.claiming_by === uid;
      await patchItemFields(it.id, {
        claiming_by: mine ? null : uid,
        claiming_by_name: mine ? null : getDisplayName(state.user),
      });
    } else if (action === 'open-price') {
      openPriceCalculator(el.dataset.id);
    } else if (action === 'open-comparator') {
      openShelfComparator(null, false);
    } else if (action === 'open-share') {
      state.modal = { type: 'share' };
      renderModalHost();
    } else if (action === 'open-list-form') {
      state.modal = { type: 'list-form', editingList: null };
      renderModalHost();
    } else if (action === 'edit-list') {
      const l = state.lists.find((x) => x.id === el.dataset.id) || null;
      state.modal = { type: 'list-form', editingList: l };
      renderModalHost();
    } else if (action === 'select-list') {
      state.activeListId = el.dataset.id;
      state.tab = 'cart';
      localStorage.setItem(ACTIVE_LIST_KEY, state.activeListId);
      await loadShoppingAll();
    } else if (action === 'repeat-list') {
      const l = state.lists.find((x) => x.id === el.dataset.id);
      if (l) await repeatList(l);
    } else if (action === 'delete-list') {
      await deleteList(el.dataset.id);
    } else if (action === 'copy-code') {
      await copyShareCode(el.dataset.code);
    } else if (action === 'invite-share') {
      const code = el.dataset.code;
      const url = `${window.location.origin}${window.location.pathname}?code=${encodeURIComponent(code)}`;
      const text = `Entre na nossa lista no F.S. Compras com o código ${code}:\n${url}`;
      if (navigator.share) {
        try { await navigator.share({ title: 'F.S. Compras', text, url }); } catch { /* cancel */ }
      } else {
        await copyShareCode(`${code} — ${url}`);
      }
    } else if (action === 'submit-join') {
      const code = document.getElementById('shop-join-code-input')?.value || '';
      await joinListByCode(code);
    } else if (action === 'save-list-form') {
      const title = document.getElementById('shop-list-title')?.value || '';
      const budget = parseAmount(document.getElementById('shop-list-budget')?.value || '');
      if (state.modal?.editingList) {
        await updateShoppingListMeta(state.modal.editingList.id, title, budget);
      } else {
        await createShoppingList(title, budget);
      }
    } else if (action === 'open-finish') {
      state.modal = { type: 'finish' };
      renderModalHost();
    } else if (action === 'confirm-finish') {
      const carry = Boolean(document.getElementById('shop-carry-unchecked')?.checked);
      await finishTrip(carry);
    } else if (action === 'open-details') {
      const it = state.items.find((i) => i.id === el.dataset.id);
      if (it) {
        state.modal = { type: 'details', itemId: it.id, category: it.category || 'Geral' };
        renderModalHost();
      }
    } else if (action === 'det-cat' && state.modal?.type === 'details') {
      state.modal.category = el.dataset.cat;
      renderModalHost();
    } else if (action === 'det-save') {
      const name = document.getElementById('shop-det-name')?.value?.trim();
      const notes = document.getElementById('shop-det-notes')?.value?.trim() || null;
      if (name && state.modal?.type === 'details') {
        await patchItemFields(el.dataset.id, { name, category: state.modal.category, notes });
        state.modal = null;
        state.editingItemId = null;
        renderModalHost();
      }
    } else if (action === 'det-delete') {
      await deleteItem(el.dataset.id);
    } else if (action === 'price-mode' && state.modal?.type === 'price') {
      state.modal.priceMode = el.dataset.mode;
      renderModalHost();
    } else if (action === 'price-unit' && state.modal?.type === 'price') {
      const m = state.modal;
      const nextUnit = el.dataset.unit;
      const parsedQty = parseAmount(m.qtyStr);
      const currentQty = parsedQty > 0 ? parsedQty : m.qty;
      const converted = smartConvertQuantity(currentQty, m.unit, nextUnit);
      m.unit = nextUnit;
      m.qty = converted;
      m.qtyStr = formatRawQty(converted);
      if (isContinuousMeasureUnit(nextUnit)) {
        m.pkgSizeStr = '';
        m.pkgSize = 0;
      }
      renderModalHost();
    } else if (action === 'sanity-convert-unit' && state.modal?.type === 'price') {
      const m = state.modal;
      const nextUnit = el.dataset.unit || 'g';
      const parsedQty = parseAmount(m.qtyStr);
      const currentQty = parsedQty > 0 ? parsedQty : m.qty;
      const converted = smartConvertQuantity(currentQty, m.unit, nextUnit);
      m.unit = nextUnit;
      m.qty = converted;
      m.qtyStr = formatRawQty(converted);
      m.pkgSizeStr = '';
      m.pkgSize = 0;
      renderModalHost();
    } else if (action === 'pkg-unit' && state.modal?.type === 'price') {
      state.modal.pkgUnit = el.dataset.unit;
      renderModalHost();
    } else if (action === 'qty-step' && state.modal?.type === 'price') {
      const m = state.modal;
      const delta = Number(el.dataset.delta) || 0;
      const unitLow = String(m.unit || '').toLowerCase();
      const step = ['kg', 'l', 'lt'].includes(unitLow) ? 0.1 : ['g', 'ml'].includes(unitLow) ? 50 : 1;
      const minQty = ['kg', 'l', 'lt'].includes(unitLow) ? 0.05 : 1;
      const parsed = parseAmount(m.qtyStr);
      const base = parsed > 0 ? parsed : (delta > 0 ? 0 : minQty);
      const next = Math.max(minQty, Math.round((base + delta * step) * 1000) / 1000);
      m.qty = next;
      m.qtyStr = formatRawQty(next);
      renderModalHost();
    } else if (action === 'save-price' && state.modal?.type === 'price') {
      const m = state.modal;
      const checkOpt = el.dataset.check === 'true';
      const parsedQty = parseAmount(m.qtyStr);
      const cleanQty = Math.max(0.001, parsedQty > 0 ? parsedQty : (Number(m.qty) > 0 ? Number(m.qty) : 1));
      const isCont = isContinuousMeasureUnit(m.unit);
      const priceVal = roundMoney(parseAmount(m.priceStr));
      const pkgVal = isCont ? 0 : parseAmount(m.pkgSizeStr);
      const patch = {
        quantity: cleanQty,
        unit: m.unit,
        unit_price: priceVal,
        price_mode: m.priceMode,
        package_size: pkgVal > 0 ? pkgVal : null,
        package_unit: pkgVal > 0 ? m.pkgUnit : null,
      };
      if (checkOpt) {
        patch.checked = true;
        patch.checked_by = state.user?.id || 'local';
        patch.checked_by_name = getDisplayName(state.user);
        patch.checked_at = new Date().toISOString();
        patch.claiming_by = null;
        patch.claiming_by_name = null;
      }
      state.modal = null;
      state.editingItemId = null;
      renderModalHost();
      await patchItemFields(m.itemId, patch);
    } else if (action === 'compare-from-item' && state.modal?.type === 'price') {
      const liveItem = state.items.find((i) => i.id === state.modal.itemId);
      const m = state.modal;
      const parsedQty = parseAmount(m.qtyStr);
      const effectiveQty = parsedQty > 0 ? parsedQty : (Number(m.qty) > 0 ? Number(m.qty) : 1);
      m.qty = effectiveQty;
      const isCont = isContinuousMeasureUnit(m.unit);
      const pkgVal = isCont ? 0 : parseAmount(m.pkgSizeStr);
      const subtotal = computeItemSubtotal({
        quantity: effectiveQty,
        unit: m.unit,
        unit_price: parseAmount(m.priceStr),
        price_mode: m.priceMode,
      });
      let optPrice;
      let optAmount;
      let optUnit;
      if (!isCont && pkgVal > 0) {
        optPrice = m.priceMode === 'total' ? subtotal : parseAmount(m.priceStr);
        optAmount = m.priceMode === 'total' ? pkgVal * effectiveQty : pkgVal;
        optUnit = m.pkgUnit || 'g';
      } else if (isCont) {
        optPrice = subtotal;
        optAmount = effectiveQty;
        optUnit = m.unit;
      } else {
        optPrice = parseAmount(m.priceStr);
        optAmount = 1;
        optUnit = 'kg';
      }
      openShelfComparator({
        label: liveItem?.name || 'Opção A',
        price: optPrice,
        amount: optAmount,
        unit: optUnit,
      }, true);
    } else if (action === 'cmp-dim' && state.modal?.type === 'compare') {
      state.modal.dimension = el.dataset.dim;
      const defU = el.dataset.dim === 'weight' ? 'g' : el.dataset.dim === 'volume' ? 'ml' : 'un';
      state.modal.slots = state.modal.slots.map((s) => ({ ...s, unit: defU }));
      renderModalHost();
    } else if (action === 'cmp-unit' && state.modal?.type === 'compare') {
      const idx = Number(el.dataset.idx);
      state.modal.slots[idx].unit = el.dataset.unit;
      state.modal.focusedIdx = idx;
      renderModalHost();
    } else if (action === 'cmp-preset' && state.modal?.type === 'compare') {
      const idx = state.modal.focusedIdx || 0;
      state.modal.slots[idx].amount = el.dataset.amount;
      state.modal.slots[idx].unit = el.dataset.unit;
      renderModalHost();
    } else if (action === 'cmp-toggle-third' && state.modal?.type === 'compare') {
      state.modal.showThird = !state.modal.showThird;
      renderModalHost();
    } else if (action === 'cmp-apply' && state.modal?.type === 'compare') {
      const m = state.modal;
      const activeSlots = m.showThird ? m.slots : m.slots.slice(0, 2);
      const res = compareShelfOptions(m.dimension, activeSlots);
      if (!res) return;
      const win = activeSlots[res.winnerIndex];
      const winPrice = roundMoney(parseAmount(win.price));
      const winAmt = parseAmount(win.amount);
      if (m.fromItemCalc && m.returnPriceModal) {
        const ret = m.returnPriceModal;
        ret.priceMode = 'per_unit';
        ret.unit = 'un';
        ret.qty = 1;
        ret.qtyStr = '1';
        ret.priceStr = formatRawDecimal(winPrice);
        ret.pkgSize = winAmt > 0 ? winAmt : 0;
        ret.pkgSizeStr = winAmt > 0 ? formatRawQty(winAmt) : '';
        ret.pkgUnit = win.unit || 'un';
        state.modal = ret;
        renderModalHost();
      } else {
        const name = (document.getElementById('shop-cmp-name')?.value || '').trim() || `Produto (${win.amount}${win.unit})`;
        state.modal = null;
        renderModalHost();
        await addItem({
          name,
          category: inferCategory(name),
          quantity: 1,
          unit: 'un',
          unit_price: winPrice,
          price_mode: 'per_unit',
          package_size: winAmt > 0 ? winAmt : null,
          package_unit: winAmt > 0 ? (win.unit || 'un') : null,
        });
        state.tab = 'cart';
        renderShoppingApp();
      }
    } else if (action === 'voice-add') {
      const Rec = window.SpeechRecognition || window.webkitSpeechRecognition;
      if (!Rec) return;
      const rec = new Rec();
      rec.lang = 'pt-BR';
      rec.onresult = async (ev) => {
        const txt = ev.results?.[0]?.[0]?.transcript || '';
        if (txt.trim()) {
          const parsed = parseQuickItemInput(txt);
          if (parsed.name) await addItem(parsed);
        }
      };
      rec.start();
    }
  });

  document.addEventListener('submit', async (e) => {
    if (e.target.classList?.contains('shop-quick-form')) {
      e.preventDefault();
      const input = e.target.querySelector('.shop-quick-input');
      const raw = input?.value.trim() || '';
      if (!raw) return;
      state.quickDraft = '';
      if (input) input.value = '';
      const parsed = parseQuickItemInput(raw);
      if (parsed.name) await addItem(parsed);
    }
  });

  document.addEventListener('input', (e) => {
    if (e.target.classList?.contains('shop-quick-input')) {
      state.quickDraft = e.target.value;
    } else if (e.target.id === 'shop-calc-qty-input' && state.modal?.type === 'price') {
      state.modal.qtyStr = e.target.value;
      updateLivePriceCalcReadout();
    } else if (e.target.id === 'shop-calc-price' && state.modal?.type === 'price') {
      state.modal.priceStr = e.target.value;
      updateLivePriceCalcReadout();
    } else if (e.target.id === 'shop-calc-pkgsize' && state.modal?.type === 'price') {
      state.modal.pkgSizeStr = e.target.value;
      updateLivePriceCalcReadout();
    } else if (e.target.dataset?.cmpField && state.modal?.type === 'compare') {
      const idx = Number(e.target.dataset.idx);
      state.modal.focusedIdx = idx;
      state.modal.slots[idx][e.target.dataset.cmpField] = e.target.value;
      const activeSlots = state.modal.showThird ? state.modal.slots : state.modal.slots.slice(0, 2);
      const res = compareShelfOptions(state.modal.dimension, activeSlots);
      const resBox = document.getElementById('shop-cmp-result');
      if (resBox) {
        resBox.innerHTML = renderCompareResultHtml(state.modal, activeSlots, res);
      }
    } else if (e.target.id === 'shop-cmp-name' && state.modal?.type === 'compare') {
      state.modal.productName = e.target.value;
    }
  });

  document.addEventListener('visibilitychange', () => {
    if (document.hidden) {
      stopRealtimeAndPolling();
    } else if (state.appMode === 'shopping' && (state.user || state.isDemo)) {
      loadShoppingAll();
    }
  });

  window.addEventListener('fs-auth-state', async (e) => {
    state.user = e.detail?.user || null;
    state.isDemo = Boolean(e.detail?.isDemo);
    if (!state.user && !state.isDemo) {
      stopRealtimeAndPolling();
      switchSuperApp('finance');
      return;
    }
    if (state.pendingShareCodeFromUrl) {
      switchSuperApp('shopping');
    } else if (state.appMode === 'shopping') {
      await loadShoppingAll();
    } else {
      // Atualiza contador do alternador [ Finanças | Compras (N) ] em segundo plano
      const cache = readLocalCache();
      const cid = state.activeListId || cache.lists?.[0]?.id;
      state.items = cid ? (cache.itemsByList?.[cid] || []) : [];
      updateSwitcherBadge();
    }
  });

  // Bootstrap inicial caso a sessão já estivesse pronta antes deste módulo carregar
  const existingUser = await getCurrentUser();
  if (existingUser) {
    state.user = existingUser;
    state.isDemo = isDemoMode();
    if (state.pendingShareCodeFromUrl) {
      switchSuperApp('shopping');
    } else {
      const cache = readLocalCache();
      const cid = state.activeListId || cache.lists?.[0]?.id;
      state.items = cid ? (cache.itemsByList?.[cid] || []) : [];
      updateSwitcherBadge();
    }
  }
});
