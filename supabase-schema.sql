-- Rota: uma cópia sincronizada do estado do app por usuário autenticado.
-- Execute este arquivo uma vez no SQL Editor do projeto Supabase.
create table if not exists public.driver_data (
  user_id uuid primary key references auth.users (id) on delete cascade,
  data jsonb not null default '{"shifts":[],"expenses":[],"settings":{}}'::jsonb,
  updated_at timestamptz not null default now(),
  constraint driver_data_data_is_object check (jsonb_typeof(data) = 'object')
);

alter table public.driver_data enable row level security;

drop policy if exists "Users can read their own driver data" on public.driver_data;
create policy "Users can read their own driver data"
  on public.driver_data for select to authenticated
  using ((select auth.uid()) = user_id);

drop policy if exists "Users can create their own driver data" on public.driver_data;
create policy "Users can create their own driver data"
  on public.driver_data for insert to authenticated
  with check ((select auth.uid()) = user_id);

drop policy if exists "Users can update their own driver data" on public.driver_data;
create policy "Users can update their own driver data"
  on public.driver_data for update to authenticated
  using ((select auth.uid()) = user_id)
  with check ((select auth.uid()) = user_id);

drop policy if exists "Users can delete their own driver data" on public.driver_data;
create policy "Users can delete their own driver data"
  on public.driver_data for delete to authenticated
  using ((select auth.uid()) = user_id);

grant select, insert, update, delete on public.driver_data to authenticated;
revoke all on public.driver_data from anon;
