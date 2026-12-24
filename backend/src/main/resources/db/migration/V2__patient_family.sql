create table patient (
    id uuid primary key,
    owner_user_id uuid unique references app_user,
    full_name text not null,
    date_of_birth date,
    sex text check (sex in ('FEMALE','MALE','INTERSEX','UNDISCLOSED')),
    blood_group text check (blood_group in ('A+','A-','B+','B-','AB+','AB-','O+','O-')),
    created_by uuid not null references app_user,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create table patient_guardian (
    patient_id uuid not null references patient,
    user_id uuid not null references app_user,
    relation text not null check (relation in ('PARENT','LEGAL_GUARDIAN')),
    attested_at timestamptz not null default now(),
    ended_at timestamptz,
    primary key (patient_id, user_id)
);

create table delegation (
    id uuid primary key,
    patient_id uuid not null references patient,
    grantor_user_id uuid not null references app_user,
    grantee_contact text not null,
    grantee_user_id uuid references app_user,
    scopes text[] not null,
    can_write boolean not null default false,
    purpose text not null,
    token_hash text not null unique,
    invite_expires_at timestamptz not null,
    expires_at timestamptz not null,
    accepted_at timestamptz,
    revoked_at timestamptz,
    created_at timestamptz not null default now()
);
create index on delegation (grantee_user_id, patient_id) where revoked_at is null;

create table health_entry (
    id uuid primary key,
    patient_id uuid not null references patient,
    type text not null check (type in ('ALLERGY','ADVERSE_REACTION','CONDITION','SURGERY','MEDICATION','VACCINATION',
                                       'FAMILY_HISTORY','PREGNANCY','ACCESSIBILITY')),
    confidential boolean not null default false,
    current_version int not null default 1
);
create index on health_entry (patient_id, type);

create table health_entry_version (
    entry_id uuid not null references health_entry,
    version int not null,
    title text not null,
    details text,
    event_date date,
    severity text check (severity in ('MILD','MODERATE','SEVERE')),
    status text not null check (status in ('ACTIVE','RESOLVED','ENTERED_IN_ERROR')),
    source text not null default 'SELF_REPORTED',
    author_user_id uuid not null references app_user,
    change_reason text,
    created_at timestamptz not null default now(),
    primary key (entry_id, version)
);
create trigger health_entry_version_append_only before update or delete or truncate on health_entry_version
    for each statement execute function reject_mutation();

create table emergency_contact (
    id uuid primary key,
    patient_id uuid not null references patient,
    name text not null,
    relation text not null,
    phone text not null,
    priority int not null default 1
);

create table insurance_policy (
    id uuid primary key,
    patient_id uuid not null references patient,
    insurer text not null,
    policy_number_enc bytea not null,
    policy_number_last4 text not null,
    plan_name text,
    tpa text,
    valid_from date,
    valid_to date,
    removed_at timestamptz
);

create table document (
    id uuid primary key,
    patient_id uuid not null references patient,
    category text not null check (category in ('REPORT','PRESCRIPTION','DISCHARGE_SUMMARY','INSURANCE','IMAGE','OTHER')),
    title text not null,
    mime text not null,
    size_bytes bigint not null,
    sha256 text not null,
    storage_key uuid not null unique,
    scan_status text not null default 'NOT_SCANNED',
    confidential boolean not null default false,
    document_date date,
    uploaded_by uuid not null references app_user,
    created_at timestamptz not null default now(),
    removed_at timestamptz
);
create index on document (patient_id, created_at);

create table emergency_card (
    id uuid primary key,
    patient_id uuid not null references patient,
    token_hash text not null unique,
    created_by uuid not null references app_user,
    created_at timestamptz not null default now(),
    expires_at timestamptz not null,
    revoked_at timestamptz
);
