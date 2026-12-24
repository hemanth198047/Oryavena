create table clinical_consent (
    id uuid primary key,
    patient_id uuid not null references patient,
    practitioner_id uuid not null references practitioner,
    status text not null check (status in ('REQUESTED','GRANTED','DECLINED','REVOKED')),
    purpose text not null,
    expires_at timestamptz,
    decided_by uuid references app_user,
    created_at timestamptz not null default now(),
    decided_at timestamptz,
    check (status <> 'GRANTED' or expires_at is not null)
);
create unique index clinical_consent_open on clinical_consent (patient_id, practitioner_id) where status in ('REQUESTED','GRANTED');

create table encounter (
    id uuid primary key,
    appointment_id uuid not null unique references appointment,
    patient_id uuid not null references patient,
    practitioner_id uuid not null references practitioner,
    current_version int not null default 1,
    signed_version int,
    confidential boolean not null default false,
    created_at timestamptz not null default now()
);
create index on encounter (patient_id, created_at);

create table encounter_version (
    encounter_id uuid not null references encounter,
    version int not null,
    status text not null check (status in ('DRAFT','SIGNED')),
    complaint text,
    findings text,
    assessment text,
    plan text,
    advice text,
    bp_systolic int check (bp_systolic between 40 and 300),
    bp_diastolic int check (bp_diastolic between 20 and 200),
    pulse int check (pulse between 20 and 300),
    temperature_c numeric(4,1) check (temperature_c between 25 and 45),
    spo2 int check (spo2 between 40 and 100),
    weight_kg numeric(5,2) check (weight_kg between 0.2 and 500),
    follow_up_on date,
    change_reason text,
    author_user_id uuid not null references app_user,
    created_at timestamptz not null default now(),
    primary key (encounter_id, version)
);
create trigger encounter_version_append_only before update or delete or truncate on encounter_version
    for each statement execute function reject_mutation();

create table prescription (
    id uuid primary key,
    encounter_id uuid not null references encounter,
    patient_id uuid not null references patient,
    practitioner_id uuid not null references practitioner,
    status text not null default 'ISSUED' check (status in ('ISSUED','CANCELLED')),
    verification_code text not null unique,
    allergy_check text not null check (allergy_check in ('NO_NAME_MATCH','OVERRIDDEN','NOT_PERFORMED')),
    cancel_reason text,
    idempotency_key text not null,
    issued_at timestamptz not null default now(),
    unique (encounter_id, idempotency_key)
);

create table prescription_item (
    prescription_id uuid not null references prescription,
    position int not null,
    medicine text not null,
    strength text,
    dose text not null,
    frequency text not null,
    duration text not null,
    instructions text,
    primary key (prescription_id, position)
);
create trigger prescription_item_immutable before update or delete or truncate on prescription_item
    for each statement execute function reject_mutation();

create table referral (
    id uuid primary key,
    encounter_id uuid not null references encounter,
    patient_id uuid not null references patient,
    specialty_code text not null references specialty(code),
    to_practitioner_id uuid references practitioner,
    reason text not null,
    urgency text not null check (urgency in ('ROUTINE','SOON','URGENT')),
    created_at timestamptz not null default now()
);
