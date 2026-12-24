alter table prescription add column dispense_status text not null default 'NONE' check (dispense_status in ('NONE','PARTIAL','FULL'));

create table product (
    id uuid primary key,
    facility_id uuid not null references facility,
    name text not null,
    generic_name text not null,
    strength text not null default '',
    form text not null,
    category text not null check (category in ('OTC','PRESCRIPTION','RESTRICTED')),
    price_minor bigint not null check (price_minor >= 0),
    reorder_level int not null default 0 check (reorder_level >= 0),
    active boolean not null default true
);
create unique index product_unique on product (facility_id, lower(name), lower(strength), lower(form));

create table stock_batch (
    id uuid primary key,
    product_id uuid not null references product,
    batch_no text not null,
    expires_on date not null,
    quantity int not null check (quantity >= 0),
    reserved int not null default 0,
    recalled_at timestamptz,
    recall_reason text,
    unique (product_id, batch_no),
    check (reserved >= 0 and reserved <= quantity)
);

create table pharmacy_order (
    id uuid primary key,
    facility_id uuid not null references facility,
    patient_id uuid not null references patient,
    prescription_id uuid references prescription,
    at_counter boolean not null default false,
    status text not null check (status in ('REQUESTED','QUOTED','CONFIRMED','READY','OUT_FOR_DELIVERY','COMPLETED','REJECTED','CANCELLED')),
    delivery boolean not null default false,
    address bytea,
    handover_code text,
    total_minor bigint,
    status_reason text,
    created_by uuid not null references app_user,
    idempotency_key text not null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (created_by, idempotency_key)
);
-- one open order per prescription, so two pharmacies cannot dispense it at once
create unique index pharmacy_order_open_prescription on pharmacy_order (prescription_id)
    where status not in ('COMPLETED','REJECTED','CANCELLED');
create index on pharmacy_order (facility_id, created_at);
create index on pharmacy_order (patient_id, created_at);

create table order_line (
    order_id uuid not null references pharmacy_order,
    product_id uuid not null references product,
    quantity int not null check (quantity between 1 and 10000),
    unit_price_minor bigint not null,
    substitute boolean not null default false,
    note text,
    primary key (order_id, product_id)
);

create table order_reservation (
    order_id uuid not null references pharmacy_order,
    batch_id uuid not null references stock_batch,
    quantity int not null check (quantity > 0),
    primary key (order_id, batch_id)
);

create table stock_movement (
    id bigint generated always as identity primary key,
    batch_id uuid not null references stock_batch,
    kind text not null check (kind in ('RECEIVE','DISPENSE','ADJUST','RECALL')),
    quantity int not null,
    order_id uuid references pharmacy_order,
    actor_id uuid not null references app_user,
    note text,
    at timestamptz not null default now()
);
create trigger stock_movement_append_only before update or delete or truncate on stock_movement
    for each statement execute function reject_mutation();
