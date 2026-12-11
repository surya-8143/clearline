alter table payment add column traceparent text not null default '';
create index payment_created on payment(created_at);
create table admin_audit(id uuid primary key default uuidv7(), actor text not null, action text not null,
 payment_id uuid references payment(id), reason text not null, recorded_at timestamptz not null default now());
create function immutable_audit() returns trigger language plpgsql as $$ begin raise exception 'immutable audit'; end $$;
create trigger no_audit_changes before update or delete on admin_audit for each row execute function immutable_audit();
create trigger immutable_history before delete on payment_event for each row execute function immutable_audit();
create function preserve_event() returns trigger language plpgsql as $$
begin
 if (to_jsonb(old)-'published_at') is distinct from (to_jsonb(new)-'published_at') then raise exception 'immutable history'; end if;
 return new;
end $$;
create trigger no_rewrite before update on payment_event for each row execute function preserve_event();
