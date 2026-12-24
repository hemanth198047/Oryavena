create table ward_shift (
    id uuid primary key,
    ward_id uuid not null references ward,
    user_id uuid not null references app_user,
    starts_at timestamptz not null,
    ends_at timestamptz not null,
    check (ends_at > starts_at and ends_at - starts_at <= interval '24 hours'),
    constraint one_shift_at_a_time exclude using gist (user_id with =, tstzrange(starts_at, ends_at) with &&)
);

create table vital_observation (
    id uuid primary key,
    admission_id uuid not null references admission,
    at timestamptz not null default now(),
    recorded_by uuid not null references app_user,
    bp_systolic int check (bp_systolic between 40 and 300),
    bp_diastolic int check (bp_diastolic between 20 and 200),
    pulse int check (pulse between 20 and 300),
    temperature_c numeric(4,1) check (temperature_c between 25 and 45),
    respiratory_rate int check (respiratory_rate between 4 and 90),
    spo2 int check (spo2 between 40 and 100),
    note text
);
create trigger vital_append_only before update or delete or truncate on vital_observation
    for each statement execute function reject_mutation();

-- limits are chosen by the doctor for this patient; the system has no defaults of its own
create table vital_limit (
    admission_id uuid not null references admission,
    measure text not null check (measure in ('bp_systolic','bp_diastolic','pulse','temperature_c','respiratory_rate','spo2')),
    low numeric,
    high numeric,
    set_by uuid not null references app_user,
    primary key (admission_id, measure)
);

create table inpatient_note (
    id uuid primary key,
    admission_id uuid not null references admission,
    kind text not null check (kind in ('NURSING','PROGRESS','DIET','RECOVERY')),
    body text not null,
    author_id uuid not null references app_user,
    at timestamptz not null default now()
);
create trigger note_append_only before update or delete or truncate on inpatient_note
    for each statement execute function reject_mutation();

create table care_task (
    id uuid primary key,
    admission_id uuid not null references admission,
    title text not null,
    due_at timestamptz not null,
    status text not null default 'OPEN' check (status in ('OPEN','DONE','SKIPPED')),
    outcome_note text,
    created_by uuid not null references app_user,
    completed_by uuid references app_user,
    completed_at timestamptz
);

create table handover (
    id uuid primary key,
    admission_id uuid not null references admission,
    situation text not null,
    background text,
    assessment text,
    recommendation text not null,
    from_user uuid not null references app_user,
    at timestamptz not null default now(),
    acknowledged_by uuid references app_user,
    acknowledged_at timestamptz
);

create table escalation (
    id uuid primary key,
    admission_id uuid not null references admission,
    reason text not null,
    raised_by uuid not null references app_user,
    at timestamptz not null default now(),
    reminded_at timestamptz,
    acknowledged_by uuid references app_user,
    acknowledged_at timestamptz,
    response text
);

create table med_order (
    id uuid primary key,
    admission_id uuid not null references admission,
    medicine text not null,
    dose text not null,
    route text not null,
    times time[] not null,
    as_needed boolean not null,
    instructions text,
    ordered_by uuid not null references app_user,
    ordered_at timestamptz not null default now(),
    stopped_at timestamptz,
    stopped_by uuid references app_user,
    stop_reason text,
    check (as_needed = (cardinality(times) = 0))
);

create table med_administration (
    id uuid primary key,
    order_id uuid not null references med_order,
    due_at timestamptz,
    status text not null check (status in ('GIVEN','HELD','REFUSED')),
    note text,
    recorded_by uuid not null references app_user,
    at timestamptz not null default now()
);
create unique index one_record_per_dose on med_administration (order_id, due_at) where due_at is not null;
create trigger administration_append_only before update or delete or truncate on med_administration
    for each statement execute function reject_mutation();

create table visitor_pass (
    id uuid primary key,
    admission_id uuid not null references admission,
    name text not null,
    relation text not null,
    attendant boolean not null,
    valid_until timestamptz not null,
    issued_by uuid not null references app_user,
    revoked_at timestamptz
);

create table theatre (
    id uuid primary key,
    facility_id uuid not null references facility,
    name text not null,
    unique (facility_id, name)
);

create table procedure_case (
    id uuid primary key,
    admission_id uuid not null references admission,
    theatre_id uuid not null references theatre,
    surgeon_id uuid not null references practitioner,
    anaesthetist_id uuid references practitioner,
    name text not null,
    starts_at timestamptz not null,
    ends_at timestamptz not null,
    status text not null default 'SCHEDULED' check (status in ('SCHEDULED','IN_PROGRESS','COMPLETED','CANCELLED')),
    consent_by text,
    consent_relation text,
    consent_recorded_by uuid references app_user,
    consent_at timestamptz,
    identity_checked boolean not null default false,
    site_checked boolean not null default false,
    fasting_checked boolean not null default false,
    allergies_checked boolean not null default false,
    checklist_by uuid references app_user,
    emergency_reason text,
    status_reason text,
    check (ends_at > starts_at),
    constraint theatre_free exclude using gist (theatre_id with =, tstzrange(starts_at, ends_at) with &&) where (status <> 'CANCELLED'),
    constraint surgeon_free exclude using gist (surgeon_id with =, tstzrange(starts_at, ends_at) with &&) where (status <> 'CANCELLED'),
    constraint anaesthetist_free exclude using gist (anaesthetist_id with =, tstzrange(starts_at, ends_at) with &&) where (status <> 'CANCELLED')
);

create table procedure_record (
    id uuid primary key,
    case_id uuid not null references procedure_case,
    kind text not null check (kind in ('ANAESTHESIA','SURGICAL')),
    body text not null,
    author_id uuid not null references app_user,
    at timestamptz not null default now()
);
create trigger procedure_record_append_only before update or delete or truncate on procedure_record
    for each statement execute function reject_mutation();

create table stock_item (
    id uuid primary key,
    facility_id uuid not null references facility,
    name text not null,
    unit text not null,
    reorder_level int not null check (reorder_level >= 0)
);
create unique index stock_item_name on stock_item (facility_id, lower(name));
create table stock_entry (
    id bigint generated always as identity primary key,
    item_id uuid not null references stock_item,
    delta int not null check (delta <> 0),
    reason text not null,
    actor_id uuid not null references app_user,
    at timestamptz not null default now()
);
create trigger stock_entry_append_only before update or delete or truncate on stock_entry
    for each statement execute function reject_mutation();

create table equipment (
    id uuid primary key,
    facility_id uuid not null references facility,
    name text not null,
    serial_no text not null,
    in_service boolean not null default true,
    service_due date,
    unique (facility_id, serial_no)
);
create table equipment_log (
    id bigint generated always as identity primary key,
    equipment_id uuid not null references equipment,
    note text not null,
    actor_id uuid not null references app_user,
    at timestamptz not null default now()
);
create trigger equipment_log_append_only before update or delete or truncate on equipment_log
    for each statement execute function reject_mutation();

create table housekeeping_task (
    id uuid primary key default gen_random_uuid(),
    facility_id uuid not null references facility,
    bed_id uuid references bed,
    description text not null,
    status text not null default 'OPEN' check (status in ('OPEN','DONE')),
    created_at timestamptz not null default now(),
    done_by uuid references app_user,
    done_at timestamptz
);
create unique index one_open_cleaning on housekeeping_task (bed_id) where status = 'OPEN';

create function bed_needs_cleaning() returns trigger language plpgsql as $$
begin
    if new.state = 'CLEANING' and old.state <> 'CLEANING' then
        insert into housekeeping_task(facility_id, bed_id, description)
        select w.facility_id, new.id, 'Clean bed ' || w.name || ' ' || new.label from ward w where w.id = new.ward_id
        on conflict do nothing;
    elsif new.state <> 'CLEANING' and old.state = 'CLEANING' then
        update housekeeping_task set status = 'DONE', done_at = now() where bed_id = new.id and status = 'OPEN';
    end if;
    return new;
end $$;
create trigger bed_cleaning after update of state on bed for each row execute function bed_needs_cleaning();

create table incident (
    id uuid primary key,
    facility_id uuid not null references facility,
    category text not null check (category in ('PATIENT_SAFETY','MEDICATION','FALL','INFECTION','EQUIPMENT','SECURITY','OTHER')),
    severity text not null check (severity in ('NEAR_MISS','MINOR','MODERATE','SEVERE')),
    description text not null,
    reported_by uuid not null references app_user,
    at timestamptz not null default now(),
    review_note text,
    closed_by uuid references app_user,
    closed_at timestamptz
);
