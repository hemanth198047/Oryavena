create table department (
    id uuid primary key,
    facility_id uuid not null references facility,
    name text not null
);
create unique index department_name on department (facility_id, lower(name));

create table ward (
    id uuid primary key,
    facility_id uuid not null references facility,
    department_id uuid references department,
    name text not null,
    category text not null check (category in ('GENERAL','SEMI_PRIVATE','PRIVATE','HDU','ICU')),
    daily_rate_minor bigint not null check (daily_rate_minor >= 0)
);
create unique index ward_name on ward (facility_id, lower(name));

create table bed (
    id uuid primary key,
    ward_id uuid not null references ward,
    label text not null,
    state text not null default 'AVAILABLE' check (state in ('AVAILABLE','CLEANING','OUT_OF_SERVICE')),
    unique (ward_id, label)
);

create sequence hospital_patient_no;
create table hospital_patient (
    facility_id uuid not null references facility,
    patient_id uuid not null references patient,
    local_no text not null,
    registered_by uuid not null references app_user,
    registered_at timestamptz not null default now(),
    primary key (facility_id, patient_id),
    unique (facility_id, local_no)
);

create table registration_code (
    code_hash text primary key,
    patient_id uuid not null references patient,
    created_by uuid not null references app_user,
    expires_at timestamptz not null,
    used_at timestamptz
);

create table admission (
    id uuid primary key,
    facility_id uuid not null references facility,
    patient_id uuid not null references patient,
    attending_id uuid not null references practitioner,
    priority text not null check (priority in ('ROUTINE','URGENT','EMERGENCY')),
    category text not null check (category in ('GENERAL','SEMI_PRIVATE','PRIVATE','HDU','ICU')),
    expected_days int not null check (expected_days between 1 and 365),
    reason text,
    confidential boolean not null default false,
    status text not null default 'REQUESTED'
        check (status in ('REQUESTED','APPROVED','ADMITTED','DISCHARGED','DECLINED','CANCELLED')),
    status_reason text,
    estimate_minor bigint check (estimate_minor >= 0),
    estimate_note text,
    admitted_at timestamptz,
    discharged_at timestamptz,
    created_by uuid not null references app_user,
    created_at timestamptz not null default now()
);
create unique index admission_open on admission (patient_id, facility_id) where status in ('REQUESTED','APPROVED','ADMITTED');
create unique index admission_one_stay on admission (patient_id) where status = 'ADMITTED';
create index on admission (facility_id, created_at);

-- closed rows are the transfer history; the indexes stop two people holding one bed
create table bed_assignment (
    id uuid primary key,
    admission_id uuid not null references admission,
    bed_id uuid not null references bed,
    kind text not null check (kind in ('RESERVED','OCCUPIED')),
    daily_rate_minor bigint not null,
    from_at timestamptz not null default now(),
    reserved_until timestamptz,
    to_at timestamptz
);
create unique index bed_one_holder on bed_assignment (bed_id) where to_at is null;
create unique index admission_one_bed on bed_assignment (admission_id) where to_at is null;

create table care_team (
    admission_id uuid not null references admission,
    user_id uuid not null references app_user,
    added_by uuid not null references app_user,
    added_at timestamptz not null default now(),
    primary key (admission_id, user_id)
);

create table admission_ledger (
    id bigint generated always as identity primary key,
    admission_id uuid not null references admission,
    at timestamptz not null default now(),
    kind text not null check (kind in ('CHARGE','DEPOSIT','ADJUSTMENT')),
    description text not null,
    amount_minor bigint not null,
    actor_id uuid not null references app_user,
    check (kind = 'ADJUSTMENT' or amount_minor > 0)
);
create trigger admission_ledger_append_only before update or delete or truncate on admission_ledger
    for each statement execute function reject_mutation();

create table admission_event (
    id bigint generated always as identity primary key,
    admission_id uuid not null references admission,
    at timestamptz not null default now(),
    actor_id uuid not null references app_user,
    event text not null,
    note text
);
create trigger admission_event_append_only before update or delete or truncate on admission_event
    for each statement execute function reject_mutation();

create table discharge_summary (
    admission_id uuid not null references admission,
    version int not null,
    signed boolean not null,
    outcome text not null check (outcome in ('ROUTINE','AGAINST_ADVICE','TRANSFER','DIED')),
    outcome_note text,
    diagnosis text,
    course text,
    instructions text,
    warning_signs text,
    referrals text,
    follow_up_on date,
    no_medicines boolean not null,
    pending_owner text,
    pending_due date,
    change_reason text,
    author_id uuid not null references app_user,
    created_at timestamptz not null default now(),
    primary key (admission_id, version)
);
create trigger discharge_summary_append_only before update or delete or truncate on discharge_summary
    for each statement execute function reject_mutation();

create table discharge_medicine (
    admission_id uuid not null,
    version int not null,
    position int not null,
    action text not null check (action in ('START','CONTINUE','CHANGE','STOP')),
    medicine text not null,
    directions text,
    reason text,
    primary key (admission_id, version, position),
    foreign key (admission_id, version) references discharge_summary
);
create trigger discharge_medicine_append_only before update or delete or truncate on discharge_medicine
    for each statement execute function reject_mutation();
