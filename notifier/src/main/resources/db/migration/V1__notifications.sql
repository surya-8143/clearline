create table notification (
    event_id uuid primary key, payment_id uuid not null, seq integer not null, status text not null,
    received_at timestamptz default now(), unique(payment_id,seq)
);
