create table daily_run (business_date date primary key, checked_at timestamptz not null, result jsonb not null);
create table recon_action (id uuid primary key default uuidv7(), actor text not null, action text not null, target text not null, at timestamptz default now());
create function immutable_action() returns trigger language plpgsql as $$ begin raise exception 'immutable audit'; end $$;
create trigger preserve_recon_audit before update or delete on recon_action for each row execute function immutable_action();
