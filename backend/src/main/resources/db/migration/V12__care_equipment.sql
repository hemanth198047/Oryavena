-- Therapy, AYUSH, home visits and equipment. Money is recorded, never moved.

create table care_worker (
    id uuid primary key,
    user_id uuid not null references app_user,
    discipline text not null check (discipline in ('PHYSIOTHERAPY','OCCUPATIONAL','SPEECH','MENTAL_HEALTH','NUTRITION',
                                                   'YOGA_NATUROPATHY','AYURVEDA','ELDER_COMPANION')),
    qualification text not null,
    licence text not null,
    status text not null default 'PENDING' check (status in ('PENDING','VERIFIED','SUSPENDED')),
    status_reason text,
    submitted_at timestamptz not null default now(),
    unique (user_id, discipline)
);

create table therapy_package (
    id uuid primary key,
    org_id uuid not null references organization,
    branch_id uuid not null,
    name text not null,
    discipline text not null,
    sessions int not null check (sessions between 1 and 100),
    validity_days int not null check (validity_days between 1 and 730),
    price_minor bigint not null check (price_minor >= 0),
    cancel_hours int not null check (cancel_hours between 0 and 168),
    active boolean not null default true,
    foreign key (org_id, branch_id) references branch (org_id, id)
);

create table enrolment (
    id uuid primary key,
    package_id uuid not null references therapy_package,
    patient_id uuid not null references patient,
    org_id uuid not null references organization,
    branch_id uuid not null,
    therapist_user_id uuid references app_user,
    status text not null default 'REQUESTED' check (status in ('REQUESTED','ACTIVE','CANCELLED')),
    referral text,
    sessions int not null,
    price_minor bigint not null,
    cancel_hours int not null,
    validity_days int not null,
    expires_at timestamptz,
    payment_method text,
    payment_reference text,
    paid_at timestamptz,
    created_by uuid not null references app_user,
    created_at timestamptz not null default now()
);

create table credit_ledger (
    id bigint generated always as identity primary key,
    enrolment_id uuid not null references enrolment,
    delta int not null,
    reason text not null check (reason in ('PURCHASE','SESSION','SESSION_RETURNED','REFUND')),
    session_id uuid,
    actor_id uuid not null references app_user,
    at timestamptz not null default now()
);
create trigger credit_ledger_append_only before update or delete or truncate on credit_ledger
    for each statement execute function reject_mutation();

create table therapy_session (
    id uuid primary key,
    enrolment_id uuid not null references enrolment,
    patient_id uuid not null references patient,
    therapist_user_id uuid not null references app_user,
    starts_at timestamptz not null,
    ends_at timestamptz not null,
    mode text not null check (mode in ('CLINIC','HOME')),
    address bytea,
    status text not null default 'BOOKED' check (status in ('BOOKED','COMPLETED','MISSED','CANCELLED')),
    constraint no_double_booked_therapist exclude using gist
        (therapist_user_id with =, tstzrange(starts_at, ends_at) with &&) where (status <> 'CANCELLED'),
    constraint no_double_booked_therapy_patient exclude using gist
        (patient_id with =, tstzrange(starts_at, ends_at) with &&) where (status <> 'CANCELLED')
);

create table care_plan_version (
    enrolment_id uuid not null references enrolment,
    version int not null,
    assessment text not null,
    precautions text,
    goals text not null,
    author_user_id uuid not null references app_user,
    created_at timestamptz not null default now(),
    primary key (enrolment_id, version)
);
create trigger care_plan_version_append_only before update or delete or truncate on care_plan_version
    for each statement execute function reject_mutation();

create table session_note (
    id uuid primary key,
    session_id uuid not null references therapy_session,
    note text not null,
    author_user_id uuid not null references app_user,
    at timestamptz not null default now()
);
create trigger session_note_append_only before update or delete or truncate on session_note
    for each statement execute function reject_mutation();

create table outcome_score (
    id uuid primary key,
    enrolment_id uuid not null references enrolment,
    measure text not null,
    score numeric(7,2) not null,
    author_user_id uuid not null references app_user,
    at timestamptz not null default now()
);
create trigger outcome_score_append_only before update or delete or truncate on outcome_score
    for each statement execute function reject_mutation();

create table exercise (
    id uuid primary key,
    enrolment_id uuid not null references enrolment,
    title text not null,
    instructions text not null,
    per_day int not null check (per_day between 1 and 10),
    prescribed_by uuid not null references app_user,
    created_at timestamptz not null default now(),
    stopped_at timestamptz
);

create table exercise_log (
    id uuid primary key,
    exercise_id uuid not null references exercise,
    done_on date not null,
    pain int not null check (pain between 0 and 10),
    note text,
    logged_by uuid not null references app_user,
    unique (exercise_id, done_on)
);

create table package_refund (
    id uuid primary key,
    enrolment_id uuid not null references enrolment,
    sessions int not null check (sessions > 0),
    amount_minor bigint not null check (amount_minor >= 0),
    reason text not null,
    status text not null default 'REQUESTED' check (status in ('REQUESTED','REFUNDED','REJECTED')),
    requested_by uuid not null references app_user,
    decided_by uuid references app_user,
    reference text,
    created_at timestamptz not null default now()
);
create unique index package_refund_open on package_refund (enrolment_id) where status = 'REQUESTED';

create table home_service (
    id uuid primary key,
    org_id uuid not null references organization,
    branch_id uuid not null,
    kind text not null check (kind in ('PHYSIOTHERAPY','OCCUPATIONAL','SPEECH','ELDER_COMPANION')),
    name text not null,
    fee_minor bigint not null check (fee_minor >= 0),
    base_lat double precision not null check (base_lat between -90 and 90),
    base_lng double precision not null check (base_lng between -180 and 180),
    radius_km int not null check (radius_km between 1 and 100),
    active boolean not null default true,
    foreign key (org_id, branch_id) references branch (org_id, id)
);

create table home_visit (
    id uuid primary key,
    service_id uuid not null references home_service,
    patient_id uuid not null references patient,
    org_id uuid not null references organization,
    branch_id uuid not null,
    address bytea not null,
    wanted_at timestamptz not null,
    note text,
    consent_at timestamptz not null,
    status text not null default 'REQUESTED'
        check (status in ('REQUESTED','ASSIGNED','CHECKED_IN','COMPLETED','DECLINED','CANCELLED')),
    worker_user_id uuid references app_user,
    code text not null,
    code_attempts int not null default 0,
    fee_minor bigint not null,
    checked_in_at timestamptz,
    checked_out_at timestamptz,
    visit_note text,
    payment_method text,
    paid_at timestamptz,
    decline_reason text,
    created_by uuid not null references app_user,
    created_at timestamptz not null default now()
);

create table visit_incident (
    id uuid primary key,
    visit_id uuid not null references home_visit,
    urgent boolean not null,
    detail text not null,
    reported_by uuid not null references app_user,
    at timestamptz not null default now(),
    resolution text,
    resolved_by uuid references app_user,
    resolved_at timestamptz
);

create table equipment_model (
    id uuid primary key,
    org_id uuid not null references organization,
    branch_id uuid not null,
    name text not null,
    category text not null check (category in ('WHEELCHAIR','HOSPITAL_BED','WALKING_AID','BP_MONITOR','GLUCOSE_MONITOR','REHABILITATION','OTHER')),
    description text,
    daily_rent_minor bigint check (daily_rent_minor > 0),
    sale_price_minor bigint check (sale_price_minor > 0),
    deposit_minor bigint not null default 0 check (deposit_minor >= 0),
    delivery_fee_minor bigint not null default 0 check (delivery_fee_minor >= 0),
    regulated boolean not null default false,
    active boolean not null default true,
    check (daily_rent_minor is not null or sale_price_minor is not null),
    foreign key (org_id, branch_id) references branch (org_id, id)
);

create table equipment_unit (
    id uuid primary key,
    model_id uuid not null references equipment_model,
    org_id uuid not null references organization,
    serial text not null,
    condition text not null default 'AVAILABLE' check (condition in ('AVAILABLE','CLEANING','MAINTENANCE','RETIRED','SOLD')),
    unique (org_id, serial)
);

create table unit_log (
    id bigint generated always as identity primary key,
    unit_id uuid not null references equipment_unit,
    action text not null,
    note text,
    actor_id uuid not null references app_user,
    at timestamptz not null default now()
);
create trigger unit_log_append_only before update or delete or truncate on unit_log
    for each statement execute function reject_mutation();

create table equipment_order (
    id uuid primary key,
    model_id uuid not null references equipment_model,
    unit_id uuid references equipment_unit,
    org_id uuid not null references organization,
    branch_id uuid not null,
    patient_id uuid not null references patient,
    kind text not null check (kind in ('RENTAL','PURCHASE')),
    from_date date not null,
    to_date date not null,
    address bytea not null,
    status text not null default 'REQUESTED'
        check (status in ('REQUESTED','CONFIRMED','DELIVERED','RETURNED','CLOSED','CANCELLED','DECLINED')),
    charge_minor bigint not null,
    deposit_minor bigint not null,
    delivery_minor bigint not null,
    check_note text,
    payment_method text,
    payment_reference text,
    paid_at timestamptz,
    damage_minor bigint,
    inspection_note text,
    refund_minor bigint,
    refund_reference text,
    refunded_at timestamptz,
    created_by uuid not null references app_user,
    created_at timestamptz not null default now(),
    check (to_date >= from_date),
    constraint no_double_rented_unit exclude using gist
        (unit_id with =, daterange(from_date, to_date, '[]') with &&)
        where (kind = 'RENTAL' and status in ('CONFIRMED','DELIVERED'))
);
create unique index unit_out_once on equipment_order (unit_id) where status = 'DELIVERED' and kind = 'RENTAL';
create unique index unit_sold_once on equipment_order (unit_id) where kind = 'PURCHASE' and status in ('CONFIRMED','DELIVERED','CLOSED');
