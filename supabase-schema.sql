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

-- Corridas capturadas automaticamente pelo app Android (Rota Copiloto).
-- Mantida em tabela própria para evitar conflito de sobrescrita com driver_data.
create table if not exists public.auto_rides (
  id uuid primary key,
  user_id uuid not null references auth.users (id) on delete cascade,
  source_app text not null default 'uber',
  status text not null default 'accepted' check (status in ('accepted', 'completed', 'confirmed', 'discarded')),
  ride_date date not null,
  accepted_at timestamptz not null default now(),
  completed_at timestamptz,
  category text,
  pickup_address text,
  destination_address text,
  offered_fare numeric(10, 2) not null default 0,
  final_fare numeric(10, 2) not null default 0,
  tips numeric(10, 2) not null default 0,
  tolls numeric(10, 2) not null default 0,
  pickup_km numeric(8, 2) not null default 0,
  trip_km numeric(8, 2) not null default 0,
  total_km numeric(8, 2) not null default 0,
  duration_minutes numeric(8, 2) not null default 0,
  estimated_cost numeric(10, 2) not null default 0,
  net_profit numeric(10, 2) not null default 0,
  rating text not null default 'YELLOW' check (rating in ('GREEN', 'YELLOW', 'RED')),
  notes text,
  fingerprint text,
  updated_at timestamptz not null default now()
);

create index if not exists auto_rides_user_date_idx
  on public.auto_rides (user_id, ride_date desc);

alter table public.auto_rides enable row level security;

drop policy if exists "Users can read their own auto rides" on public.auto_rides;
create policy "Users can read their own auto rides"
  on public.auto_rides for select to authenticated
  using ((select auth.uid()) = user_id);

drop policy if exists "Users can insert their own auto rides" on public.auto_rides;
create policy "Users can insert their own auto rides"
  on public.auto_rides for insert to authenticated
  with check ((select auth.uid()) = user_id);

drop policy if exists "Users can update their own auto rides" on public.auto_rides;
create policy "Users can update their own auto rides"
  on public.auto_rides for update to authenticated
  using ((select auth.uid()) = user_id)
  with check ((select auth.uid()) = user_id);

drop policy if exists "Users can delete their own auto rides" on public.auto_rides;
create policy "Users can delete their own auto rides"
  on public.auto_rides for delete to authenticated
  using ((select auth.uid()) = user_id);

grant select, insert, update, delete on public.auto_rides to authenticated;
revoke all on public.auto_rides from anon;
