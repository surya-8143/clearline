alter table account add column shard integer not null default 0 check(shard between 0 and 15);
drop index internal_accounts;
create unique index internal_account_shards on account(kind,shard) where kind <> 'CUSTOMER';
insert into account(kind,shard) select 'CLEARING',n from generate_series(1,15) n;
