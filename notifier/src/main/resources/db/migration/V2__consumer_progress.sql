create table delivery_progress(payment_id uuid primary key,seq int not null);
insert into delivery_progress select payment_id,max(seq) from notification group by payment_id;
create table dead_letter (id uuid primary key default uuidv7(), topic text not null, part int not null, offset_id bigint not null,
 original text not null, reason text not null, replayed_by text, replayed_at timestamptz, unique(topic,part,offset_id));
