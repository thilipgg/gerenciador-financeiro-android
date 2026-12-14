import { insertTransactionsBatch, isDemoMode, supabase } from './db.js';
import {
  playSuccessSound,
  playUiSelectionSound,
  playUiUnselectionSound,
  showToast,
} from './ui.js';
import {
  escapeHTML,
  formatCurrency,
  formatDateBR,
  formatDateISO,
} from './utils.js';
import {
  fallbackParseFinanceText,
  normalizeAiFinanceResponse,
  expandSelectedToTransactionPayloads,
} from './ai-engine.js?v=1';

const MAX_STATEMENT_FILES = 4;
const MAX_TOTAL_BASE64_CHARS = 7_200_000;
const EXPENSE_CATEGORIES = ['Alimentação', 'Moradia', 'Transporte', 'Lazer', 'Outros'];
const INCOME_CATEGORIES = ['Salário', 'Outros'];
const BANK_CHIPS = ['Nubank', 'Itaú', 'Inter', 'Bradesco', 'Merc. Pago'];

function uid() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `att-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
}

async function compressImageToBase64(file, maxSide = 1600, quality = 0.82) {
  const objectUrl = URL.createObjectURL(file);
  try {
    const img = await new Promise((resolve, reject) => {
      const i = new Image();
      i.onload = () => resolve(i);
      i.onerror = () => reject(new Error(`Falha ao ler imagem "${file.name}".`));
      i.src = objectUrl;
    });
    const w = img.naturalWidth || img.width || 1;
    const h = img.naturalHeight || img.height || 1;
    const ratio = Math.min(1, maxSide / Math.max(w, h));
    const tw = Math.max(1, Math.round(w * ratio));
    const th = Math.max(1, Math.round(h * ratio));

    const canvas = document.createElement('canvas');
    canvas.width = tw;
    canvas.height = th;
    const ctx = canvas.getContext('2d');
    if (!ctx) throw new Error('Canvas indisponível neste navegador.');
    ctx.drawImage(img, 0, 0, tw, th);

    const dataUrl = canvas.toDataURL('image/jpeg', quality);
    const commaIdx = dataUrl.indexOf(',');
    const base64 = commaIdx >= 0 ? dataUrl.slice(commaIdx + 1) : dataUrl;
    return { mimeType: 'image/jpeg', base64 };
  } finally {
    URL.revokeObjectURL(objectUrl);
  }
}

async function readPdfToBase64(file) {
  const dataUrl = await new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result || ''));
    reader.onerror = () => reject(new Error(`Falha ao ler PDF "${file.name}".`));
    reader.readAsDataURL(file);
  });
  const commaIdx = dataUrl.indexOf(',');
  const base64 = commaIdx >= 0 ? dataUrl.slice(commaIdx + 1) : dataUrl;
  return { mimeType: 'application/pdf', base64 };
}

async function parseEdgeInvokeError(error) {
  if (!error) return { status: 0, message: '' };
  let status = Number(error?.status || error?.context?.status || 0);
  let msg = String(error?.message || '').trim();
  const ctx = error?.context;
  if (ctx && typeof ctx.clone === 'function') {
    try {
      status = Number(ctx.status || status);
      const txt = await ctx.clone().text();
      try {
        const parsed = JSON.parse(txt);
        if (parsed?.message) msg = String(parsed.message);
        else if (parsed?.error) msg = String(parsed.error);
      } catch {
        if (txt && txt.length < 240) msg = txt;
      }
    } catch { /* ignore body parse */ }
  }
  return { status, message: msg };
}

function buildDemoStatementPayload(bankHint, dueOverride, todayIso) {
  const bank = bankHint || 'Nubank (Demo)';
  return {
    issuer_bank: bank,
    statement_due_date: dueOverride || todayIso,
    statement_total: 412.75,
    transactions: [
      {
        description: `Uber *Trip (${bank})`,
        raw_description: 'UBER *TRIP HELP.UBER.COM',
        amount: 28.90,
        type: 'expense',
        category: 'Transporte',
        date: todayIso,
        due_date: dueOverride || todayIso,
        paid_status: 'pending',
      },
      {
        description: `Supermercado Guanabara (${bank})`,
        raw_description: 'SUPERM GUANABARA TIJUCA',
        amount: 214.50,
        type: 'expense',
        category: 'Alimentação',
        date: todayIso,
        due_date: dueOverride || todayIso,
        paid_status: 'pending',
      },
      {
        description: `Netflix (${bank})`,
        raw_description: 'NETFLIX ENTRETENIMENTO',
        amount: 55.90,
        type: 'expense',
        category: 'Lazer',
        date: todayIso,
        due_date: dueOverride || todayIso,
        paid_status: 'pending',
      },
      {
        description: `Farmácia Venâncio (${bank})`,
        raw_description: 'DROGARIA VENANCIO 02/03',
        amount: 113.45,
        type: 'expense',
        category: 'Outros',
        date: todayIso,
        due_date: dueOverride || todayIso,
        paid_status: 'pending',
        installment_label: '2/3',
      },
    ],
  };
}

export function initAiFinanceAssistant({ getTransactions, getAccountNames, reloadDashboard }) {
  if (typeof document === 'undefined') return;
  if (document.getElementById('ai-finance-modal')) return;

  const modalEl = document.createElement('div');
  modalEl.id = 'ai-finance-modal';
  modalEl.className = 'ai-fin-backdrop';
  modalEl.style.display = 'none';
  modalEl.setAttribute('role', 'dialog');
  modalEl.setAttribute('aria-modal', 'true');
  modalEl.setAttribute('aria-label', 'Assistente Financeiro com IA');
  document.body.appendChild(modalEl);

  const state = {
    open: false,
    activeTab: 'voice', // 'voice' | 'statement'
    textInput: '',
    statementTextInput: '',
    bankHint: '',
    dueDateOverride: '',
    attachments: [],
    showPasteStatement: false,
    isLoading: false,
    loadingLabel: '',
    isImporting: false,
    isRecording: false,
    errorMessage: '',
    reviewResult: null,
  };

  let activeRec = null;

  function stopVoiceIfRunning() {
    if (activeRec) {
      try { activeRec.abort(); } catch { /* noop */ }
      activeRec = null;
    }
    state.isRecording = false;
  }

  function closeModal() {
    stopVoiceIfRunning();
    state.open = false;
    state.isLoading = false;
    state.loadingLabel = '';
    state.isImporting = false;
    modalEl.style.display = 'none';
  }

  function openModal(initialTab = 'voice') {
    state.open = true;
    state.activeTab = initialTab;
    state.errorMessage = '';
    state.isLoading = false;
    state.isImporting = false;
    modalEl.style.display = 'flex';
    render();
  }

  function toggleVoiceRecording() {
    const Rec = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!Rec) {
      state.errorMessage = 'Ditado por voz não suportado neste navegador. Digite ou cole o texto abaixo.';
      render();
      return;
    }
    if (state.isRecording) {
      stopVoiceIfRunning();
      render();
      return;
    }
    state.errorMessage = '';
    const rec = new Rec();
    rec.lang = 'pt-BR';
    rec.interimResults = false;
    rec.maxAlternatives = 1;
    activeRec = rec;
    state.isRecording = true;
    render();

    rec.onresult = (ev) => {
      const spoken = String(ev.results?.[0]?.[0]?.transcript || '').trim();
      if (spoken) {
        state.textInput = state.textInput.trim()
          ? `${state.textInput.trim()} e ${spoken}`
          : spoken;
      }
      state.isRecording = false;
      activeRec = null;
      render();
    };
    rec.onerror = (ev) => {
      state.isRecording = false;
      activeRec = null;
      if (ev?.error && ev.error !== 'aborted' && ev.error !== 'no-speech') {
        state.errorMessage = 'Não foi possível capturar áudio do microfone.';
      }
      render();
    };
    rec.onend = () => {
      state.isRecording = false;
      activeRec = null;
      if (state.open) render();
    };
    try {
      rec.start();
    } catch {
      state.isRecording = false;
      activeRec = null;
      state.errorMessage = 'Permita o acesso ao microfone para ditar gastos.';
      render();
    }
  }

  async function handleFilesSelected(fileList) {
    const incoming = Array.from(fileList || []);
    if (!incoming.length) return;
    state.errorMessage = '';
    state.isLoading = true;
    state.loadingLabel = 'Preparando arquivos...';
    render();

    try {
      const next = [...state.attachments];
      for (const file of incoming) {
        if (next.length >= MAX_STATEMENT_FILES) {
          state.errorMessage = `Limite de ${MAX_STATEMENT_FILES} arquivos por envio.`;
          break;
        }
        const mime = String(file.type || '').toLowerCase();
        const isPdf = mime === 'application/pdf' || /\.pdf$/i.test(file.name || '');
        const isImg = mime.startsWith('image/') || /\.(png|jpe?g|webp|heic|heif)$/i.test(file.name || '');
        if (!isPdf && !isImg) {
          state.errorMessage = `Formato não suportado: ${file.name}. Use PDF ou imagens.`;
          continue;
        }
        const encoded = isPdf ? await readPdfToBase64(file) : await compressImageToBase64(file);
        const projectedLen = next.reduce((acc, a) => acc + a.base64.length, 0) + encoded.base64.length;
        if (projectedLen > MAX_TOTAL_BASE64_CHARS) {
          state.errorMessage = 'Os arquivos ultrapassam o limite total de ~5,3 MB. Envie menos páginas ou prints.';
          break;
        }
        next.push({
          id: uid(),
          fileName: file.name || (isPdf ? 'fatura.pdf' : 'print.jpg'),
          mimeType: encoded.mimeType,
          base64: encoded.base64,
        });
      }
      state.attachments = next;
    } catch (err) {
      state.errorMessage = err?.message || 'Erro ao preparar arquivos selecionados.';
    } finally {
      state.isLoading = false;
      state.loadingLabel = '';
      render();
    }
  }

  async function analyzeFinanceText() {
    const text = state.textInput.trim();
    if (text.length < 3 || state.isLoading) return;
    stopVoiceIfRunning();
    state.errorMessage = '';
    state.isLoading = true;
    state.loadingLabel = 'Interpretando texto com IA...';
    render();

    const existing = typeof getTransactions === 'function' ? getTransactions() : [];
    const accounts = typeof getAccountNames === 'function' ? getAccountNames() : [];
    const todayIso = formatDateISO(new Date());

    try {
      if (isDemoMode()) {
        const res = fallbackParseFinanceText(text, existing, todayIso);
        if (!res.items.length) {
          state.errorMessage = 'Não encontrei valor/lançamento no texto. Ex.: "Uber 42 no Nubank".';
        } else {
          state.reviewResult = res;
        }
        return;
      }

      const { data, error } = await supabase.functions.invoke('ai-parse', {
        body: {
          mode: 'finance_text',
          text,
          accounts,
          today: todayIso,
        },
      });

      if (error) {
        const parsedErr = await parseEdgeInvokeError(error);
        const canFallback = parsedErr.status === 0 || parsedErr.status === 404 || /not found|fetch|network/i.test(parsedErr.message);
        if (canFallback) {
          const localRes = fallbackParseFinanceText(text, existing, todayIso);
          if (localRes.items.length) {
            localRes.info_banner = 'Edge Function ai-parse pendente no Supabase — pré-interpretado localmente.';
            state.reviewResult = localRes;
            return;
          }
        }
        throw new Error(parsedErr.message || 'Erro ao interpretar texto com IA.');
      }

      if (data?.error) {
        throw new Error(data.message || data.error);
      }

      const normalized = normalizeAiFinanceResponse(data, 'finance_text', existing, todayIso);
      if (!normalized.items.length) {
        const fallback = fallbackParseFinanceText(text, existing, todayIso);
        if (fallback.items.length) {
          state.reviewResult = fallback;
          return;
        }
        state.errorMessage = 'Nenhum lançamento com valor válido foi identificado nesse texto.';
        return;
      }
      state.reviewResult = normalized;
    } catch (err) {
      state.errorMessage = err?.message || 'Falha ao consultar IA.';
    } finally {
      state.isLoading = false;
      state.loadingLabel = '';
      render();
    }
  }

  async function analyzeStatement() {
    if (state.isLoading) return;
    const demo = isDemoMode();
    const hasFiles = state.attachments.length > 0;
    const pasted = state.statementTextInput.trim();
    if (!demo && !hasFiles && pasted.length < 10) {
      state.errorMessage = 'Anexe PDF/prints ou cole o texto da fatura.';
      render();
      return;
    }

    state.errorMessage = '';
    state.isLoading = true;
    state.loadingLabel = hasFiles ? 'Lendo fatura / extrato com Gemini...' : 'Processando extrato...';
    render();

    const existing = typeof getTransactions === 'function' ? getTransactions() : [];
    const accounts = typeof getAccountNames === 'function' ? getAccountNames() : [];
    const todayIso = formatDateISO(new Date());
    const dueOverride = /^\d{4}-\d{2}-\d{2}$/.test(state.dueDateOverride.trim())
      ? state.dueDateOverride.trim()
      : null;

    try {
      if (demo) {
        if (pasted.length >= 10) {
          const res = fallbackParseFinanceText(pasted, existing, todayIso);
          res.mode = 'statement_import';
          res.issuer_bank = state.bankHint.trim() || 'Demo';
          res.info_banner = 'Texto interpretado localmente (Demo).';
          state.reviewResult = res;
        } else {
          const demoPayload = buildDemoStatementPayload(state.bankHint.trim(), dueOverride, todayIso);
          const res = normalizeAiFinanceResponse(demoPayload, 'statement_import', existing, todayIso);
          res.used_local_fallback = true;
          res.info_banner = 'Simulação de fatura carregada (Modo Demo).';
          state.reviewResult = res;
        }
        return;
      }

      const { data, error } = await supabase.functions.invoke('ai-parse', {
        body: {
          mode: 'statement_import',
          text: pasted,
          bank_hint: state.bankHint.trim(),
          due_date_override: dueOverride,
          accounts,
          today: todayIso,
          files: state.attachments.map((a) => ({
            base64: a.base64,
            mime_type: a.mimeType,
          })),
        },
      });

      if (error) {
        const parsedErr = await parseEdgeInvokeError(error);
        const canFallback = pasted.length >= 10 && (parsedErr.status === 0 || parsedErr.status === 404);
        if (canFallback) {
          const localRes = fallbackParseFinanceText(pasted, existing, todayIso);
          if (localRes.items.length) {
            localRes.mode = 'statement_import';
            localRes.issuer_bank = state.bankHint.trim() || null;
            localRes.info_banner = 'Edge Function ai-parse pendente — linhas do texto extraídas localmente.';
            state.reviewResult = localRes;
            return;
          }
        }
        throw new Error(parsedErr.message || 'Não foi possível ler a fatura com a IA.');
      }

      if (data?.error) {
        throw new Error(data.message || data.error);
      }

      const normalized = normalizeAiFinanceResponse(data, 'statement_import', existing, todayIso);
      if (!normalized.items.length) {
        state.errorMessage = 'Nenhum lançamento foi encontrado nos arquivos enviados. Tente outra página ou cole o texto.';
        return;
      }
      state.reviewResult = normalized;
    } catch (err) {
      state.errorMessage = err?.message || 'Falha ao ler fatura/extrato.';
    } finally {
      state.isLoading = false;
      state.loadingLabel = '';
      render();
    }
  }

  async function confirmBatchImport() {
    if (!state.reviewResult || state.isImporting) return;
    const payloads = expandSelectedToTransactionPayloads(state.reviewResult.items);
    if (!payloads.length) {
      state.errorMessage = 'Selecione ao menos 1 lançamento para importar.';
      render();
      return;
    }

    state.errorMessage = '';
    state.isImporting = true;
    render();

    try {
      const ok = await insertTransactionsBatch(payloads);
      if (!ok) {
        throw new Error('Não foi possível salvar os lançamentos no banco.');
      }
      playSuccessSound();
      showToast(`${payloads.length} lançamento(s) importado(s) com sucesso!`, 'success');
      state.reviewResult = null;
      state.textInput = '';
      state.statementTextInput = '';
      state.attachments = [];
      closeModal();
      if (typeof reloadDashboard === 'function') {
        await reloadDashboard();
      }
    } catch (err) {
      state.isImporting = false;
      state.errorMessage = err?.message || 'Erro ao importar lote.';
      render();
    }
  }

  function renderInputView() {
    const voiceSupported = typeof window !== 'undefined' && ('SpeechRecognition' in window || 'webkitSpeechRecognition' in window);
    const demo = isDemoMode();
    const canAnalyzeText = !state.isLoading && state.textInput.trim().length >= 3;
    const canAnalyzeStatement = !state.isLoading && (demo || state.attachments.length > 0 || state.statementTextInput.trim().length >= 10);

    return `
      <div class="ai-fin-tabs" role="tablist">
        <button type="button" class="ai-fin-tab ${state.activeTab === 'voice' ? 'active' : ''}" data-ai-action="tab" data-tab="voice">
          <i class="ri-mic-line"></i> Falar / Colar
        </button>
        <button type="button" class="ai-fin-tab ${state.activeTab === 'statement' ? 'active' : ''}" data-ai-action="tab" data-tab="statement">
          <i class="ri-file-text-line"></i> Fatura / Extrato
        </button>
      </div>

      ${state.activeTab === 'voice' ? `
        <div class="ai-fin-stack">
          <button type="button" class="ai-fin-voice-btn ${state.isRecording ? 'recording' : ''}" data-ai-action="toggle-voice" ${state.isLoading ? 'disabled' : ''}>
            <i class="${state.isRecording ? 'ri-stop-circle-fill' : 'ri-mic-line'}"></i>
            <span>${state.isRecording ? 'Ouvindo... toque para encerrar' : (voiceSupported ? 'Falar gastos / receitas agora' : 'Voz indisponível neste navegador')}</span>
          </button>

          <label class="ai-fin-field-label" for="ai-fin-text-input">Ou cole / digite livremente (ex.: WhatsApp)</label>
          <textarea id="ai-fin-text-input" class="ai-fin-textarea" rows="4" ${state.isLoading ? 'disabled' : ''} placeholder="Ex.: Gastei 42 de Uber no Nubank, 180 de luz no Itaú vence dia 15 e comprei tênis de 600 em 3x">${escapeHTML(state.textInput)}</textarea>

          <div class="ai-fin-chips">
            <button type="button" class="ai-fin-chip" data-ai-action="sample-text" data-sample="Gastei 42 de Uber no Nubank e 180 de luz no Itaú vence dia 15">Ex. Uber + Luz</button>
            <button type="button" class="ai-fin-chip" data-ai-action="sample-text" data-sample="Comprei tênis de 600 em 3x no cartão">Ex. Parcelado 3x</button>
            <button type="button" class="ai-fin-chip" data-ai-action="sample-text" data-sample="Recebi 1200 de freela no Inter e paguei 95 de internet">Ex. Receita + Conta</button>
          </div>

          <button type="button" class="ai-fin-primary-btn" id="ai-fin-run-text" data-ai-action="analyze-text" ${canAnalyzeText ? '' : 'disabled'}>
            ${state.isLoading ? `⏳ ${escapeHTML(state.loadingLabel || 'Interpretando...')}` : '✨ Interpretar com IA'}
          </button>
        </div>
      ` : `
        <div class="ai-fin-stack">
          <input type="file" id="ai-fin-file-input" accept="application/pdf,image/*" multiple style="display:none" />
          <button type="button" class="ai-fin-upload-btn" data-ai-action="pick-files" ${state.isLoading ? 'disabled' : ''}>
            <i class="ri-upload-cloud-2-line"></i>
            <span>Anexar PDF ou Prints da fatura (até ${MAX_STATEMENT_FILES})</span>
          </button>

          ${state.attachments.length ? `
            <div class="ai-fin-attachments">
              ${state.attachments.map((att) => `
                <div class="ai-fin-att-row">
                  <div class="ai-fin-att-name">
                    <i class="${att.mimeType === 'application/pdf' ? 'ri-file-pdf-2-line' : 'ri-image-line'}"></i>
                    <span>${escapeHTML(att.fileName)}</span>
                  </div>
                  <button type="button" class="ai-fin-att-rm" data-ai-action="remove-att" data-id="${escapeHTML(att.id)}" title="Remover arquivo">✕</button>
                </div>
              `).join('')}
            </div>
          ` : ''}

          <div class="ai-fin-field-label">Banco / Cartão (opcional)</div>
          <div class="ai-fin-chips">
            ${BANK_CHIPS.map((b) => `
              <button type="button" class="ai-fin-chip ${state.bankHint.toLowerCase() === b.toLowerCase() ? 'active' : ''}" data-ai-action="pick-bank" data-bank="${escapeHTML(b)}">${escapeHTML(b)}</button>
            `).join('')}
          </div>

          <div class="ai-fin-row-2">
            <div>
              <label class="ai-fin-field-label" for="ai-fin-bank-input">Banco</label>
              <input id="ai-fin-bank-input" class="ai-fin-input" type="text" placeholder="Ex.: Nubank" value="${escapeHTML(state.bankHint)}" />
            </div>
            <div>
              <label class="ai-fin-field-label" for="ai-fin-due-input">Vencimento (opcional)</label>
              <input id="ai-fin-due-input" class="ai-fin-input" type="date" value="${escapeHTML(state.dueDateOverride)}" />
            </div>
          </div>

          <button type="button" class="ai-fin-link-btn" data-ai-action="toggle-paste-statement">
            ${state.showPasteStatement ? 'Ocultar texto do extrato ▲' : 'Ou colar texto copiado da fatura ▼'}
          </button>

          ${state.showPasteStatement ? `
            <textarea id="ai-fin-stmt-text" class="ai-fin-textarea" rows="3" placeholder="Cole aqui as linhas copiadas da fatura ou extrato...">${escapeHTML(state.statementTextInput)}</textarea>
          ` : ''}

          <button type="button" class="ai-fin-primary-btn" id="ai-fin-run-statement" data-ai-action="analyze-statement" ${canAnalyzeStatement ? '' : 'disabled'}>
            ${state.isLoading
              ? `⏳ ${escapeHTML(state.loadingLabel || 'Lendo...')}`
              : (demo && !state.attachments.length ? '📄 Simular Fatura (Demo)' : '📄 Ler Fatura / Extrato com IA')}
          </button>
        </div>
      `}
    `;
  }

  function renderReviewView() {
    const res = state.reviewResult;
    const selectedItems = res.items.filter((i) => i.selected);
    const totalVal = selectedItems.reduce((acc, i) => acc + Number(i.amount || 0), 0);
    const dupCount = res.items.filter((i) => i.possible_duplicate).length;
    const metaParts = [];
    if (res.issuer_bank) metaParts.push(res.issuer_bank);
    if (res.statement_due_date) metaParts.push(`Venc.: ${formatDateBR(res.statement_due_date)}`);

    return `
      <div class="ai-fin-summary-box">
        <div class="ai-fin-summary-top">
          <strong>${selectedItems.length} de ${res.items.length} selecionados</strong>
          <span class="ai-fin-summary-total">${escapeHTML(formatCurrency(totalVal))}</span>
        </div>
        ${metaParts.length ? `<div class="ai-fin-summary-meta">${escapeHTML(metaParts.join(' • '))}</div>` : ''}
        ${res.info_banner ? `<div class="ai-fin-summary-info">${escapeHTML(res.info_banner)}</div>` : ''}
        ${dupCount > 0 ? `<div class="ai-fin-summary-warn">⚠ ${dupCount} possível(eis) duplicata(s) já desmarcada(s) automaticamente.</div>` : ''}
        <div class="ai-fin-chips" style="margin-top:6px;">
          <button type="button" class="ai-fin-chip" data-ai-action="select-all-non-dup">Marcar não duplicados</button>
          <button type="button" class="ai-fin-chip" data-ai-action="deselect-all">Desmarcar todos</button>
        </div>
      </div>

      <div class="ai-fin-review-list">
        ${res.items.map((item) => {
          const isIncome = item.type === 'income';
          const sign = isIncome ? '+' : '−';
          const dateBr = item.date ? formatDateBR(item.date) : '';
          const dueBr = item.due_date ? formatDateBR(item.due_date) : '';
          const dupCls = item.possible_duplicate ? 'dup' : '';
          return `
            <div class="ai-fin-draft-card ${item.selected ? 'selected' : ''} ${dupCls}" data-ai-action="toggle-item" data-id="${escapeHTML(item.id)}">
              <input type="checkbox" ${item.selected ? 'checked' : ''} aria-label="Selecionar lançamento" />
              <div class="ai-fin-draft-body">
                <div class="ai-fin-draft-top">
                  <span class="ai-fin-draft-desc">${escapeHTML(item.description)}</span>
                  <span class="ai-fin-draft-amt ${isIncome ? 'inc' : 'exp'}">${sign} ${escapeHTML(formatCurrency(item.amount))}</span>
                </div>
                ${item.raw_description && item.raw_description.toLowerCase() !== item.description.toLowerCase()
                  ? `<div class="ai-fin-draft-raw">${escapeHTML(item.raw_description)}</div>`
                  : ''}
                <div class="ai-fin-draft-tags">
                  <button type="button" class="ai-fin-pill ${isIncome ? 'inc' : 'exp'}" data-ai-action="toggle-type" data-id="${escapeHTML(item.id)}">${isIncome ? 'Receita' : 'Despesa'}</button>
                  <button type="button" class="ai-fin-pill" data-ai-action="cycle-cat" data-id="${escapeHTML(item.id)}">${escapeHTML(item.category)}</button>
                  <button type="button" class="ai-fin-pill ${item.paid_status === 'paid' ? 'paid' : 'pend'}" data-ai-action="toggle-paid" data-id="${escapeHTML(item.id)}">${item.paid_status === 'paid' ? 'Pago' : 'Pendente'}</button>
                  ${dateBr ? `<span class="ai-fin-meta-tag">${escapeHTML(dateBr)}</span>` : ''}
                  ${dueBr ? `<span class="ai-fin-meta-tag">Venc. ${escapeHTML(dueBr)}</span>` : ''}
                  ${item.installments_count > 1 ? `<span class="ai-fin-meta-tag">${item.installments_count}x</span>` : ''}
                </div>
                ${item.possible_duplicate && item.duplicate_reason
                  ? `<div class="ai-fin-dup-note">⚠ ${escapeHTML(item.duplicate_reason)}</div>`
                  : ''}
              </div>
            </div>
          `;
        }).join('')}
      </div>

      <div class="ai-fin-review-footer">
        <button type="button" class="ai-fin-sec-btn" data-ai-action="back-to-edit" ${state.isImporting ? 'disabled' : ''}>Voltar</button>
        <button type="button" class="ai-fin-primary-btn" data-ai-action="confirm-import" ${state.isImporting || !selectedItems.length ? 'disabled' : ''}>
          ${state.isImporting ? '⏳ Salvando...' : `Importar (${selectedItems.length})`}
        </button>
      </div>
    `;
  }

  function render() {
    if (!state.open) return;
    modalEl.innerHTML = `
      <div class="ai-fin-panel">
        <div class="ai-fin-header">
          <div>
            <div class="ai-fin-title">✨ Assistente IA — Finanças</div>
            <div class="ai-fin-subtitle">Fale múltiplos gastos ou importe PDF/prints de fatura</div>
          </div>
          <button type="button" class="ai-fin-close" data-ai-action="close" aria-label="Fechar">✕</button>
        </div>

        ${state.errorMessage ? `<div class="ai-fin-error">${escapeHTML(state.errorMessage)}</div>` : ''}

        <div class="ai-fin-body">
          ${state.reviewResult ? renderReviewView() : renderInputView()}
        </div>
      </div>
    `;
  }

  // Click delegation no modal
  modalEl.addEventListener('click', async (ev) => {
    if (ev.target === modalEl) {
      if (!state.isImporting) closeModal();
      return;
    }
    const trigger = ev.target.closest('[data-ai-action]');
    if (!trigger) return;
    const action = trigger.dataset.aiAction;

    if (action !== 'toggle-item') {
      ev.stopPropagation();
    }

    if (action === 'close') {
      if (!state.isImporting) closeModal();
    } else if (action === 'tab') {
      playUiSelectionSound();
      state.activeTab = trigger.dataset.tab === 'statement' ? 'statement' : 'voice';
      state.errorMessage = '';
      render();
    } else if (action === 'toggle-voice') {
      playUiSelectionSound();
      toggleVoiceRecording();
    } else if (action === 'sample-text') {
      playUiSelectionSound();
      state.textInput = trigger.dataset.sample || '';
      state.errorMessage = '';
      render();
    } else if (action === 'analyze-text') {
      playUiSelectionSound();
      await analyzeFinanceText();
    } else if (action === 'pick-files') {
      playUiSelectionSound();
      modalEl.querySelector('#ai-fin-file-input')?.click();
    } else if (action === 'remove-att') {
      playUiUnselectionSound();
      const id = trigger.dataset.id;
      state.attachments = state.attachments.filter((a) => a.id !== id);
      render();
    } else if (action === 'pick-bank') {
      playUiSelectionSound();
      const bank = trigger.dataset.bank || '';
      state.bankHint = state.bankHint.toLowerCase() === bank.toLowerCase() ? '' : bank;
      render();
    } else if (action === 'toggle-paste-statement') {
      state.showPasteStatement = !state.showPasteStatement;
      render();
    } else if (action === 'analyze-statement') {
      playUiSelectionSound();
      await analyzeStatement();
    } else if (action === 'toggle-item') {
      const id = trigger.dataset.id;
      if (!state.reviewResult) return;
      const target = state.reviewResult.items.find((i) => i.id === id);
      if (target) {
        target.selected = !target.selected;
        target.selected ? playUiSelectionSound() : playUiUnselectionSound();
        render();
      }
    } else if (action === 'toggle-type') {
      const id = trigger.dataset.id;
      if (!state.reviewResult) return;
      const target = state.reviewResult.items.find((i) => i.id === id);
      if (target) {
        playUiSelectionSound();
        target.type = target.type === 'income' ? 'expense' : 'income';
        if (target.type === 'income' && !INCOME_CATEGORIES.includes(target.category)) {
          target.category = 'Salário';
        } else if (target.type === 'expense' && target.category === 'Salário') {
          target.category = 'Outros';
        }
        render();
      }
    } else if (action === 'cycle-cat') {
      const id = trigger.dataset.id;
      if (!state.reviewResult) return;
      const target = state.reviewResult.items.find((i) => i.id === id);
      if (target) {
        playUiSelectionSound();
        const pool = target.type === 'income' ? INCOME_CATEGORIES : EXPENSE_CATEGORIES;
        const idx = pool.indexOf(target.category);
        target.category = pool[(idx + 1) % pool.length];
        render();
      }
    } else if (action === 'toggle-paid') {
      const id = trigger.dataset.id;
      if (!state.reviewResult) return;
      const target = state.reviewResult.items.find((i) => i.id === id);
      if (target) {
        playUiSelectionSound();
        target.paid_status = target.paid_status === 'paid' ? 'pending' : 'paid';
        render();
      }
    } else if (action === 'select-all-non-dup') {
      if (!state.reviewResult) return;
      playUiSelectionSound();
      state.reviewResult.items.forEach((i) => {
        if (!i.possible_duplicate) i.selected = true;
      });
      render();
    } else if (action === 'deselect-all') {
      if (!state.reviewResult) return;
      playUiUnselectionSound();
      state.reviewResult.items.forEach((i) => { i.selected = false; });
      render();
    } else if (action === 'back-to-edit') {
      playUiSelectionSound();
      state.reviewResult = null;
      state.errorMessage = '';
      render();
    } else if (action === 'confirm-import') {
      await confirmBatchImport();
    }
  });

  modalEl.addEventListener('input', (ev) => {
    const id = ev.target.id;
    if (id === 'ai-fin-text-input') {
      state.textInput = ev.target.value;
      const btn = modalEl.querySelector('#ai-fin-run-text');
      if (btn) btn.disabled = state.isLoading || state.textInput.trim().length < 3;
    } else if (id === 'ai-fin-bank-input') {
      state.bankHint = ev.target.value;
    } else if (id === 'ai-fin-due-input') {
      state.dueDateOverride = ev.target.value;
    } else if (id === 'ai-fin-stmt-text') {
      state.statementTextInput = ev.target.value;
      const btn = modalEl.querySelector('#ai-fin-run-statement');
      if (btn) {
        btn.disabled = state.isLoading || (!isDemoMode() && !state.attachments.length && state.statementTextInput.trim().length < 10);
      }
    }
  });

  modalEl.addEventListener('change', async (ev) => {
    if (ev.target.id === 'ai-fin-file-input') {
      await handleFilesSelected(ev.target.files);
    }
  });

  document.getElementById('cockpit-ai-btn')?.addEventListener('click', () => {
    playUiSelectionSound();
    openModal('voice');
  });

  document.getElementById('open-ai-finance-btn')?.addEventListener('click', () => {
    playUiSelectionSound();
    openModal('voice');
  });
}
