-- ============================================================================
-- F.S. Compras — Schema compartilhado para Casal em Tempo Real (Supabase)
-- Cole e execute este script inteiro uma única vez no Supabase SQL Editor.
-- Ele é idempotente (pode ser rodado novamente sem quebrar dados existentes).
-- As tabelas financeiras existentes permanecem 100% isoladas por usuário.
-- ============================================================================

-- 1. Tabelas principais
CREATE TABLE IF NOT EXISTS public.shopping_lists (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  title text NOT NULL,
  created_by uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  share_code text NOT NULL UNIQUE,
  budget_limit numeric(12,2),
  status text NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'completed', 'archived')),
  completed_at timestamptz,
  final_total numeric(12,2),
  exported_transaction_id text,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.shopping_list_members (
  list_id uuid NOT NULL REFERENCES public.shopping_lists(id) ON DELETE CASCADE,
  user_id uuid NOT NULL REFERENCES auth.users(id) ON DELETE CASCADE,
  role text NOT NULL DEFAULT 'editor' CHECK (role IN ('owner', 'editor')),
  display_name text NOT NULL DEFAULT '',
  joined_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (list_id, user_id)
);

CREATE TABLE IF NOT EXISTS public.shopping_items (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  list_id uuid NOT NULL REFERENCES public.shopping_lists(id) ON DELETE CASCADE,
  name text NOT NULL,
  category text NOT NULL DEFAULT 'Geral',
  quantity numeric(10,3) NOT NULL DEFAULT 1,
  unit text NOT NULL DEFAULT 'un',
  unit_price numeric(12,2) NOT NULL DEFAULT 0,
  price_mode text NOT NULL DEFAULT 'per_unit' CHECK (price_mode IN ('per_unit', 'total')),
  package_size numeric(10,3),
  package_unit text,
  last_unit_price numeric(12,2),
  checked boolean NOT NULL DEFAULT false,
  checked_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
  checked_by_name text,
  checked_at timestamptz,
  claiming_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
  claiming_by_name text,
  notes text,
  created_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
  updated_by uuid REFERENCES auth.users(id) ON DELETE SET NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS idx_shopping_members_user ON public.shopping_list_members(user_id);
CREATE INDEX IF NOT EXISTS idx_shopping_items_list ON public.shopping_items(list_id, created_at);

-- 2. Triggers: updated_at autoritativo no servidor + auto-inserção do criador como membro
CREATE OR REPLACE FUNCTION public.touch_shopping_updated_at()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  NEW.updated_at = now();
  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_shopping_lists_updated ON public.shopping_lists;
CREATE TRIGGER trg_shopping_lists_updated
  BEFORE UPDATE ON public.shopping_lists
  FOR EACH ROW EXECUTE FUNCTION public.touch_shopping_updated_at();

DROP TRIGGER IF EXISTS trg_shopping_items_updated ON public.shopping_items;
CREATE TRIGGER trg_shopping_items_updated
  BEFORE UPDATE ON public.shopping_items
  FOR EACH ROW EXECUTE FUNCTION public.touch_shopping_updated_at();

CREATE OR REPLACE FUNCTION public.add_shopping_list_owner()
RETURNS trigger LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_name text;
BEGIN
  SELECT COALESCE(NULLIF(raw_user_meta_data->>'full_name', ''), split_part(email, '@', 1), 'Organizador')
    INTO v_name FROM auth.users WHERE id = NEW.created_by;
  INSERT INTO public.shopping_list_members (list_id, user_id, role, display_name)
  VALUES (NEW.id, NEW.created_by, 'owner', COALESCE(v_name, 'Organizador'))
  ON CONFLICT (list_id, user_id) DO NOTHING;
  RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS trg_shopping_lists_owner ON public.shopping_lists;
CREATE TRIGGER trg_shopping_lists_owner
  AFTER INSERT ON public.shopping_lists
  FOR EACH ROW EXECUTE FUNCTION public.add_shopping_list_owner();

-- 3. Função helper anti-recursão de RLS + RPC segura para entrar por código (ex.: FS-7K9M)
CREATE OR REPLACE FUNCTION public.is_shopping_list_member(target_list_id uuid)
RETURNS boolean LANGUAGE sql SECURITY DEFINER STABLE SET search_path = public AS $$
  SELECT EXISTS (
    SELECT 1 FROM public.shopping_list_members
    WHERE list_id = target_list_id AND user_id = auth.uid()
  );
$$;

CREATE OR REPLACE FUNCTION public.join_shopping_list_by_code(
  p_code text,
  p_display_name text DEFAULT NULL
)
RETURNS public.shopping_lists
LANGUAGE plpgsql SECURITY DEFINER SET search_path = public AS $$
DECLARE
  v_list public.shopping_lists;
  v_uid uuid := auth.uid();
  v_name text;
BEGIN
  IF v_uid IS NULL THEN
    RAISE EXCEPTION 'Usuário não autenticado';
  END IF;

  SELECT * INTO v_list
  FROM public.shopping_lists
  WHERE upper(trim(share_code)) = upper(trim(p_code))
    AND status <> 'archived'
  LIMIT 1;

  IF v_list.id IS NULL THEN
    RAISE EXCEPTION 'Código de lista inválido ou lista arquivada';
  END IF;

  IF NULLIF(trim(COALESCE(p_display_name, '')), '') IS NOT NULL THEN
    v_name := trim(p_display_name);
  ELSE
    SELECT COALESCE(NULLIF(raw_user_meta_data->>'full_name', ''), split_part(email, '@', 1), 'Membro')
      INTO v_name FROM auth.users WHERE id = v_uid;
  END IF;

  INSERT INTO public.shopping_list_members (list_id, user_id, role, display_name)
  VALUES (v_list.id, v_uid, 'editor', COALESCE(v_name, 'Membro'))
  ON CONFLICT (list_id, user_id) DO UPDATE
    SET display_name = EXCLUDED.display_name;

  RETURN v_list;
END;
$$;

GRANT EXECUTE ON FUNCTION public.join_shopping_list_by_code(text, text) TO authenticated;

-- 4. Row Level Security (RLS)
ALTER TABLE public.shopping_lists ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.shopping_list_members ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.shopping_items ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "lists_select" ON public.shopping_lists;
CREATE POLICY "lists_select" ON public.shopping_lists FOR SELECT
  USING (created_by = auth.uid() OR public.is_shopping_list_member(id));

DROP POLICY IF EXISTS "lists_insert" ON public.shopping_lists;
CREATE POLICY "lists_insert" ON public.shopping_lists FOR INSERT
  WITH CHECK (created_by = auth.uid());

DROP POLICY IF EXISTS "lists_update" ON public.shopping_lists;
CREATE POLICY "lists_update" ON public.shopping_lists FOR UPDATE
  USING (public.is_shopping_list_member(id));

DROP POLICY IF EXISTS "lists_delete" ON public.shopping_lists;
CREATE POLICY "lists_delete" ON public.shopping_lists FOR DELETE
  USING (created_by = auth.uid());

DROP POLICY IF EXISTS "members_select" ON public.shopping_list_members;
CREATE POLICY "members_select" ON public.shopping_list_members FOR SELECT
  USING (public.is_shopping_list_member(list_id));

DROP POLICY IF EXISTS "members_delete" ON public.shopping_list_members;
CREATE POLICY "members_delete" ON public.shopping_list_members FOR DELETE
  USING (
    user_id = auth.uid() OR EXISTS (
      SELECT 1 FROM public.shopping_lists l WHERE l.id = list_id AND l.created_by = auth.uid()
    )
  );

DROP POLICY IF EXISTS "items_all" ON public.shopping_items;
CREATE POLICY "items_all" ON public.shopping_items FOR ALL
  USING (public.is_shopping_list_member(list_id))
  WITH CHECK (public.is_shopping_list_member(list_id));

-- 5. Realtime: REPLICA IDENTITY FULL (propaga DELETE filtrados por list_id) + Publication
ALTER TABLE public.shopping_lists REPLICA IDENTITY FULL;
ALTER TABLE public.shopping_items REPLICA IDENTITY FULL;

DO $$
BEGIN
  ALTER PUBLICATION supabase_realtime ADD TABLE public.shopping_lists;
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$
BEGIN
  ALTER PUBLICATION supabase_realtime ADD TABLE public.shopping_items;
EXCEPTION WHEN duplicate_object THEN NULL; END $$;

DO $$
BEGIN
  ALTER PUBLICATION supabase_realtime ADD TABLE public.shopping_list_members;
EXCEPTION WHEN duplicate_object THEN NULL; END $$;
