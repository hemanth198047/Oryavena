create table lab_test (
    id uuid primary key,
    facility_id uuid not null references facility,
    name text not null,
    kind text not null check (kind in ('LAB','IMAGING')),
    specimen text,
    preparation text,
    price_minor bigint not null check (price_minor >= 0),
    turnaround_hours int not null check (turnaround_hours between 1 and 2000),
    active boolean not null default true
);
create unique index lab_test_unique on lab_test (facility_id, lower(name));

create table lab_parameter (
    test_id uuid not null references lab_test,
    position int not null,
    name text not null,
    unit text,
    ref_low numeric,
    ref_high numeric,
    critical_low numeric,
    critical_high numeric,
    primary key (test_id, position)
);

create table test_request (
    id uuid primary key,
    encounter_id uuid not null references encounter,
    patient_id uuid not null references patient,
    practitioner_id uuid not null references practitioner,
    tests text not null,
    notes text,
    created_at timestamptz not null default now()
);

create sequence lab_accession;
create table lab_order (
    id uuid primary key,
    facility_id uuid not null references facility,
    patient_id uuid not null references patient,
    request_id uuid references test_request,
    status text not null default 'REQUESTED'
        check (status in ('REQUESTED','ACCEPTED','SAMPLE_COLLECTED','COMPLETED','REJECTED','CANCELLED')),
    status_reason text,
    home_collection boolean not null default false,
    address bytea,
    scheduled_for timestamptz,
    accession_no text unique,
    total_minor bigint not null,
    created_by uuid not null references app_user,
    idempotency_key text not null,
    created_at timestamptz not null default now(),
    unique (created_by, idempotency_key)
);
create index on lab_order (facility_id, created_at);
create index on lab_order (patient_id, created_at);

create table lab_order_item (
    id uuid primary key,
    order_id uuid not null references lab_order,
    test_id uuid not null references lab_test,
    price_minor bigint not null,
    unique (order_id, test_id)
);

-- chain of custody
create table lab_event (
    id bigint generated always as identity primary key,
    order_id uuid not null references lab_order,
    at timestamptz not null default now(),
    actor_id uuid not null references app_user,
    event text not null,
    note text
);
create trigger lab_event_append_only before update or delete or truncate on lab_event
    for each statement execute function reject_mutation();

create table lab_report (
    item_id uuid not null references lab_order_item,
    version int not null,
    status text not null check (status in ('ENTERED','RELEASED')),
    narrative text,
    conclusion text,
    entered_by uuid not null references app_user,
    released_by uuid references app_user,
    change_reason text,
    created_at timestamptz not null default now(),
    primary key (item_id, version),
    check (released_by is null or released_by <> entered_by)
);
create trigger lab_report_append_only before update or delete or truncate on lab_report
    for each statement execute function reject_mutation();

-- reference ranges are copied in, so later catalogue edits never change an old report
create table lab_value (
    item_id uuid not null,
    version int not null,
    position int not null,
    name text not null,
    unit text,
    value text not null,
    value_num numeric,
    ref_low numeric,
    ref_high numeric,
    flag text check (flag in ('LOW','HIGH','CRITICAL_LOW','CRITICAL_HIGH')),
    primary key (item_id, version, position),
    foreign key (item_id, version) references lab_report
);
create trigger lab_value_append_only before update or delete or truncate on lab_value
    for each statement execute function reject_mutation();

create table lab_attachment (
    id uuid primary key,
    item_id uuid not null references lab_order_item,
    mime text not null,
    storage_key uuid not null,
    uploaded_by uuid not null references app_user,
    uploaded_at timestamptz not null default now()
);

create table critical_alert (
    id uuid primary key,
    item_id uuid not null references lab_order_item,
    created_at timestamptz not null default now(),
    escalated_at timestamptz,
    acknowledged_by uuid references app_user,
    acknowledged_at timestamptz,
    note text
);
