alter table appointment
    add column mode text not null default 'IN_PERSON' check (mode in ('IN_PERSON','VIDEO','AUDIO','HOME_VISIT')),
    add column visit_detail bytea,               -- encrypted home address or call-back number
    add column meeting_url text,
    add column remote_consent_at timestamptz,
    add column on_the_way_at timestamptz;

alter table waitlist drop constraint waitlist_status_check;
drop index waitlist_open;
update waitlist set status = 'EXPIRED' where status = 'NOTIFIED';
update waitlist set status = 'BOOKED' where status = 'CLOSED';
alter table waitlist
    add constraint waitlist_status_check check (status in ('WAITING','OFFERED','BOOKED','EXPIRED','LEFT')),
    add column offered_starts_at timestamptz,
    add column offered_ends_at timestamptz,
    add column offer_expires_at timestamptz;
create unique index waitlist_open on waitlist (patient_id, affiliation_id, day) where status in ('WAITING','OFFERED');

create sequence receipt_number;
create table payment (
    id uuid primary key,
    appointment_id uuid not null references appointment,
    amount_minor bigint not null check (amount_minor > 0),
    currency text not null default 'INR',
    method text not null check (method in ('ONLINE','CASH','UPI_AT_CLINIC','CARD_AT_CLINIC')),
    provider text,
    provider_ref text unique,
    status text not null check (status in ('PENDING','PAID','FAILED','REFUND_DUE','REFUNDED')),
    receipt_no bigint unique,
    recorded_by uuid not null references app_user,
    created_at timestamptz not null default now(),
    paid_at timestamptz,
    refunded_at timestamptz
);
-- one live payment per appointment
create unique index payment_live on payment (appointment_id) where status in ('PENDING','PAID','REFUND_DUE');

create table payment_event (
    provider text not null,
    event_id text not null,
    received_at timestamptz not null default now(),
    primary key (provider, event_id)
);

create table notification_preference (
    user_id uuid primary key references app_user,
    external boolean not null default false,
    reminders boolean not null default true
);
create table outbox (
    id uuid primary key,
    user_id uuid not null references app_user,
    channel text not null check (channel in ('EMAIL','SMS')),
    message text not null,
    status text not null default 'QUEUED' check (status in ('QUEUED','SENT','FAILED')),
    attempts int not null default 0,
    next_attempt_at timestamptz not null default now(),
    created_at timestamptz not null default now(),
    sent_at timestamptz
);
create index on outbox (next_attempt_at) where status = 'QUEUED';

create table reminder_sent (
    appointment_id uuid not null references appointment,
    kind text not null,
    primary key (appointment_id, kind)
);
