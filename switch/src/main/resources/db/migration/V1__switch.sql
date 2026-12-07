create table payment (
    id uuid primary key default uuidv7(), client_id text not null, idem_key text not null,
    body_hash text not null, client_reference text not null,
    payer_bank text not null, payer_account uuid not null, payee_bank text not null, payee_account uuid not null,
    amount_minor bigint not null check (amount_minor>0), currency text not null check (currency='USD'),
    status text not null default 'RECEIVED' check (status in ('RECEIVED','DEBIT_PENDING','DEBIT_UNKNOWN','CREDIT_PENDING',
        'CREDIT_UNKNOWN','REVERSAL_PENDING','COMPLETED','DECLINED','REVERSED','MANUAL_REVIEW')),
    seq integer not null default 1, failures integer not null default 0, failure_code text,
    due_at timestamptz default now(), deadline timestamptz not null default now()+interval '15 minutes',
    lease uuid, lease_until timestamptz, created_at timestamptz not null default now(),
    unique(client_id,idem_key), unique(client_id,client_reference)
);
create index due_payments on payment(due_at) where due_at is not null;
create table payment_event (
    event_id uuid primary key default uuidv7(), payment_id uuid not null references payment(id), seq integer not null,
    from_status text, to_status text not null, occurred_at timestamptz not null default now(),
    published_at timestamptz, unique(payment_id,seq)
);
create index unsent_events on payment_event(occurred_at) where published_at is null;
