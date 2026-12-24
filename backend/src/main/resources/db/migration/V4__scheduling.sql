create extension if not exists btree_gist;

create table availability_rule (
    id uuid primary key,
    affiliation_id uuid not null references affiliation,
    day_of_week int not null check (day_of_week between 1 and 7),
    start_time time not null,
    end_time time not null,
    slot_minutes int not null check (slot_minutes between 5 and 180),
    removed_at timestamptz,
    check (end_time > start_time)
);
create index on availability_rule (affiliation_id) where removed_at is null;

create table schedule_leave (
    id uuid primary key,
    practitioner_id uuid not null references practitioner,
    starts_on date not null,
    ends_on date not null,
    removed_at timestamptz,
    check (ends_on >= starts_on)
);

create table appointment (
    id uuid primary key,
    patient_id uuid references patient,
    walk_in_name text,
    affiliation_id uuid not null references affiliation,
    practitioner_id uuid not null references practitioner,
    facility_id uuid not null references facility,
    starts_at timestamptz not null,
    ends_at timestamptz not null,
    walk_in boolean not null default false,
    status text not null check (status in ('BOOKED','CHECKED_IN','IN_CONSULTATION','COMPLETED','CANCELLED','NO_SHOW')),
    reason text,
    fee_minor bigint,
    token int,
    queue_date date,
    booked_by uuid not null references app_user,
    idempotency_key text not null,
    rescheduled_from uuid references appointment,
    cancelled_by text check (cancelled_by in ('PATIENT','PROVIDER')),
    cancel_reason text,
    created_at timestamptz not null default now(),
    check (ends_at > starts_at),
    check (patient_id is not null or walk_in_name is not null),
    unique (booked_by, idempotency_key),
    -- the database, not application code, prevents double booking
    constraint no_double_booked_doctor exclude using gist
        (practitioner_id with =, tstzrange(starts_at, ends_at) with &&) where (status <> 'CANCELLED' and not walk_in),
    constraint no_double_booked_patient exclude using gist
        (patient_id with =, tstzrange(starts_at, ends_at) with &&) where (status <> 'CANCELLED' and not walk_in)
);
create index on appointment (patient_id, starts_at);
create index on appointment (affiliation_id, starts_at);

create table appointment_event (
    id bigint generated always as identity primary key,
    appointment_id uuid not null references appointment,
    at timestamptz not null default now(),
    actor_id uuid not null references app_user,
    event text not null
);
create trigger appointment_event_append_only before update or delete or truncate on appointment_event
    for each statement execute function reject_mutation();

create table queue_counter (
    affiliation_id uuid not null references affiliation,
    day date not null,
    last_token int not null,
    delay_minutes int not null default 0,
    primary key (affiliation_id, day)
);

create table waitlist (
    id uuid primary key,
    patient_id uuid not null references patient,
    affiliation_id uuid not null references affiliation,
    day date not null,
    created_by uuid not null references app_user,
    status text not null default 'WAITING' check (status in ('WAITING','NOTIFIED','CLOSED')),
    created_at timestamptz not null default now()
);
create unique index waitlist_open on waitlist (patient_id, affiliation_id, day) where status = 'WAITING';

create table review (
    id uuid primary key,
    appointment_id uuid not null unique references appointment,
    practitioner_id uuid not null references practitioner,
    author_user_id uuid not null references app_user,
    rating int not null check (rating between 1 and 5),
    comment text,
    status text not null default 'PENDING' check (status in ('PENDING','PUBLISHED','HIDDEN','DISPUTED')),
    moderation_reason text,
    dispute_reason text,
    created_at timestamptz not null default now()
);
create index on review (practitioner_id, status);

create table notification (
    id uuid primary key,
    user_id uuid not null references app_user,
    message text not null,
    link text,
    created_at timestamptz not null default now(),
    read_at timestamptz
);
create index on notification (user_id, created_at desc);
