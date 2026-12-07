create table account (
    id uuid primary key default uuidv7(),
    kind text not null check (kind in ('CUSTOMER','CLEARING','MINT')),
    active boolean not null default true,
    balance_minor bigint not null default 0,
    check (kind <> 'CUSTOMER' or balance_minor >= 0)
);
create unique index internal_accounts on account(kind) where kind <> 'CUSTOMER';
insert into account(kind) values ('CLEARING'), ('MINT');

create table journal (
    id uuid primary key default uuidv7(),
    txn_ref uuid not null,
    leg text not null check (leg in ('SEED','DEBIT','CREDIT','DEBIT_REVERSAL')),
    recorded_at timestamptz not null default now(),
    unique(txn_ref, leg)
);
create table posting (
    journal_id uuid not null references journal(id),
    account_id uuid not null references account(id),
    delta_minor bigint not null check (delta_minor <> 0),
    primary key (journal_id, account_id)
);
create table attempt (
    txn_ref uuid not null, leg text not null,
    account_id uuid, amount_minor bigint, currency text,
    status text not null check (status in ('PENDING','APPLIED','DECLINED','VOIDED')),
    decline_code text,
    primary key (txn_ref,leg)
);

create function verify_entry() returns trigger language plpgsql as $$
declare target uuid;
begin
    if tg_table_name = 'journal' then target := new.id; else target := new.journal_id; end if;
    if (select count(*) <> 2 or sum(delta_minor) <> 0 from posting where journal_id=target) then
        raise exception 'Unbalanced journal %', target;
    end if;
    return null;
end $$;
create constraint trigger balanced_header after insert on journal
    deferrable initially deferred for each row execute function verify_entry();
create constraint trigger balanced_postings after insert on posting
    deferrable initially deferred for each row execute function verify_entry();
create function immutable_entry() returns trigger language plpgsql as $$
begin raise exception 'Ledger history is immutable'; end $$;
create trigger immutable_journal before update or delete on journal for each row execute function immutable_entry();
create trigger immutable_posting before update or delete on posting for each row execute function immutable_entry();
