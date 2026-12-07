create table reconciliation (
    payment_id uuid primary key, switch_status text not null, outcome text not null, checked_at timestamptz not null default now()
);
