-- ============================================================================
-- F.S. Compras — Módulo NFC-e / Cupom Fiscal, Histórico & Finanças (Supabase)
-- Execute este script 1 única vez no Supabase -> SQL Editor (após shopping_schema.sql).
-- É idempotente (pode ser rodado novamente sem quebrar dados existentes).
-- ============================================================================

CREATE OR REPLACE FUNCTION public.touch_shopping_updated_at()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  NEW.updated_at = now();
  RETURN NEW;
END;
$$;

-- 1. Cabeçalho de Cupons / Notas Fiscais
CREATE TABLE IF NOT EXISTS public.shopping_receipts (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  list_id uuid REFERENCES public.shopping_lists(id) ON DELETE SET NULL,
  user_id uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  access_key text,
  source text NOT NULL DEFAULT 'sefaz_rj_qr'
    CHECK (source IN ('sefaz_rj_qr', 'ai_photo', 'pasted_text', 'manual')),
  store_name text NOT NULL,
  store_cnpj text,
  store_city text,
  state_uf text NOT NULL DEFAULT 'RJ',
  issued_at timestamptz NOT NULL DEFAULT now(),
  subtotal_amount numeric(12,2) NOT NULL DEFAULT 0,
  discount_amount numeric(12,2) NOT NULL DEFAULT 0,
  total_amount numeric(12,2) NOT NULL DEFAULT 0,
  payment_method text,
  raw_url text,
  exported_transaction_id text,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

-- 2. Itens detalhados de cada Cupom / Nota Fiscal
CREATE TABLE IF NOT EXISTS public.shopping_receipt_items (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  receipt_id uuid NOT NULL REFERENCES public.shopping_receipts(id) ON DELETE CASCADE,
  user_id uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  matched_shopping_item_id uuid REFERENCES public.shopping_items(id) ON DELETE SET NULL,
  raw_name text NOT NULL,
  canonical_name text NOT NULL,
  category text NOT NULL DEFAULT 'Geral',
  quantity numeric(10,3) NOT NULL DEFAULT 1,
  unit text NOT NULL DEFAULT 'un',
  unit_price numeric(12,2) NOT NULL DEFAULT 0,
  discount numeric(12,2) NOT NULL DEFAULT 0,
  total_price numeric(12,2) NOT NULL DEFAULT 0,
  normalized_unit_price numeric(12,2),
  normalized_base_unit text,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- 3. Índices de unicidade, FK e consultas de histórico/Raio-X
CREATE UNIQUE INDEX IF NOT EXISTS idx_shopping_receipts_user_access_key
  ON public.shopping_receipts (user_id, access_key)
  WHERE access_key IS NOT NULL AND length(access_key) = 44;

CREATE INDEX IF NOT EXISTS idx_shopping_receipts_user_issued
  ON public.shopping_receipts (user_id, issued_at DESC);

CREATE INDEX IF NOT EXISTS idx_shopping_receipts_list
  ON public.shopping_receipts (list_id);

CREATE INDEX IF NOT EXISTS idx_shopping_receipt_items_receipt
  ON public.shopping_receipt_items (receipt_id);

CREATE INDEX IF NOT EXISTS idx_shopping_receipt_items_user_canonical
  ON public.shopping_receipt_items (user_id, canonical_name, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_shopping_receipt_items_matched
  ON public.shopping_receipt_items (matched_shopping_item_id);

-- 4. Trigger de updated_at
DROP TRIGGER IF EXISTS trg_shopping_receipts_updated ON public.shopping_receipts;
CREATE TRIGGER trg_shopping_receipts_updated
  BEFORE UPDATE ON public.shopping_receipts
  FOR EACH ROW EXECUTE FUNCTION public.touch_shopping_updated_at();

-- 5. Permissões Data API + Row Level Security (RLS)
GRANT SELECT, INSERT, UPDATE, DELETE
  ON public.shopping_receipts, public.shopping_receipt_items
  TO authenticated;

ALTER TABLE public.shopping_receipts ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.shopping_receipt_items ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "receipts_select" ON public.shopping_receipts;
CREATE POLICY "receipts_select" ON public.shopping_receipts
  FOR SELECT TO authenticated
  USING (
    (select auth.uid()) = user_id
    OR (list_id IS NOT NULL AND public.is_shopping_list_member(list_id))
  );

DROP POLICY IF EXISTS "receipts_insert" ON public.shopping_receipts;
CREATE POLICY "receipts_insert" ON public.shopping_receipts
  FOR INSERT TO authenticated
  WITH CHECK ((select auth.uid()) = user_id);

DROP POLICY IF EXISTS "receipts_update" ON public.shopping_receipts;
CREATE POLICY "receipts_update" ON public.shopping_receipts
  FOR UPDATE TO authenticated
  USING ((select auth.uid()) = user_id)
  WITH CHECK ((select auth.uid()) = user_id);

DROP POLICY IF EXISTS "receipts_delete" ON public.shopping_receipts;
CREATE POLICY "receipts_delete" ON public.shopping_receipts
  FOR DELETE TO authenticated
  USING ((select auth.uid()) = user_id);

DROP POLICY IF EXISTS "receipt_items_select" ON public.shopping_receipt_items;
CREATE POLICY "receipt_items_select" ON public.shopping_receipt_items
  FOR SELECT TO authenticated
  USING (
    (select auth.uid()) = user_id
    OR EXISTS (
      SELECT 1 FROM public.shopping_receipts r
      WHERE r.id = receipt_id
        AND r.list_id IS NOT NULL
        AND public.is_shopping_list_member(r.list_id)
    )
  );

DROP POLICY IF EXISTS "receipt_items_insert" ON public.shopping_receipt_items;
CREATE POLICY "receipt_items_insert" ON public.shopping_receipt_items
  FOR INSERT TO authenticated
  WITH CHECK (
    (select auth.uid()) = user_id
    AND EXISTS (
      SELECT 1 FROM public.shopping_receipts r
      WHERE r.id = receipt_id AND r.user_id = (select auth.uid())
    )
  );

DROP POLICY IF EXISTS "receipt_items_update" ON public.shopping_receipt_items;
CREATE POLICY "receipt_items_update" ON public.shopping_receipt_items
  FOR UPDATE TO authenticated
  USING ((select auth.uid()) = user_id)
  WITH CHECK ((select auth.uid()) = user_id);

DROP POLICY IF EXISTS "receipt_items_delete" ON public.shopping_receipt_items;
CREATE POLICY "receipt_items_delete" ON public.shopping_receipt_items
  FOR DELETE TO authenticated
  USING ((select auth.uid()) = user_id);
