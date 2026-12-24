create table app_user (
    id uuid primary key,
    email text unique,
    phone text unique,
    display_name text not null,
    password_hash text,
    status text not null default 'PENDING' check (status in ('PENDING','ACTIVE','SUSPENDED')),
    platform_admin boolean not null default false,
    preferred_language text not null default 'en',
    large_text boolean not null default false,
    high_contrast boolean not null default false,
    elderly_mode boolean not null default false,
    mfa_enabled boolean not null default false,
    mfa_secret bytea,
    mfa_last_step bigint,
    failed_attempts int not null default 0,
    locked_until timestamptz,
    created_at timestamptz not null default now(),
    check (email is not null or phone is not null)
);

create table otp_challenge (
    id uuid primary key,
    user_id uuid not null references app_user,
    purpose text not null check (purpose in ('VERIFY','RESET')),
    code_hash text not null,
    pending_password_hash text,
    attempts int not null default 0,
    expires_at timestamptz not null,
    consumed_at timestamptz,
    created_at timestamptz not null default now()
);
create index on otp_challenge (user_id, created_at);

create table user_session (
    id uuid primary key,
    user_id uuid not null references app_user,
    refresh_hash text not null,
    previous_hash text,
    user_agent text,
    mfa_passed boolean not null default false,
    created_at timestamptz not null default now(),
    last_used_at timestamptz not null default now(),
    expires_at timestamptz not null,
    revoked_at timestamptz,
    revoke_reason text
);
create index on user_session (user_id) where revoked_at is null;

create table organization (
    id uuid primary key,
    name text not null,
    type text not null,
    status text not null default 'PENDING' check (status in ('PENDING','ACTIVE','SUSPENDED','CLOSED')),
    status_reason text,
    country text not null default 'IN',
    currency text not null default 'INR',
    timezone text not null default 'Asia/Kolkata',
    created_by uuid not null references app_user,
    created_at timestamptz not null default now()
);

create table branch (
    id uuid primary key,
    org_id uuid not null references organization,
    name text not null,
    city text not null,
    address text,
    active boolean not null default true,
    unique (org_id, name),
    unique (org_id, id)
);

create table membership (
    id uuid primary key,
    org_id uuid not null references organization,
    branch_id uuid,
    user_id uuid not null references app_user,
    role text not null,
    status text not null default 'ACTIVE' check (status in ('ACTIVE','REMOVED')),
    created_at timestamptz not null default now(),
    removed_at timestamptz,
    foreign key (org_id, branch_id) references branch (org_id, id)
);
create unique index membership_active on membership
    (org_id, user_id, role, coalesce(branch_id, '00000000-0000-0000-0000-000000000000')) where status = 'ACTIVE';

create table invitation (
    id uuid primary key,
    org_id uuid not null references organization,
    branch_id uuid,
    contact text not null,
    role text not null,
    token_hash text not null unique,
    invited_by uuid not null references app_user,
    expires_at timestamptz not null,
    accepted_at timestamptz,
    revoked_at timestamptz,
    foreign key (org_id, branch_id) references branch (org_id, id)
);

create table feature_flag (
    key text primary key,
    enabled boolean not null default false,
    description text,
    updated_by uuid references app_user,
    updated_at timestamptz not null default now()
);

create table audit_event (
    id bigint generated always as identity primary key,
    at timestamptz not null default now(),
    actor_id uuid,
    action text not null,
    resource_type text not null,
    resource_id text,
    subject_user_id uuid,
    org_id uuid,
    outcome text not null check (outcome in ('SUCCESS','DENIED')),
    correlation_id text
);
create index on audit_event (subject_user_id, id desc);
create index on audit_event (actor_id, id desc);
create index on audit_event (org_id, id desc);

create function reject_mutation() returns trigger language plpgsql as $$
begin
    raise exception '% is append-only', tg_table_name;
end $$;

create trigger audit_event_append_only before update or delete or truncate on audit_event
    for each statement execute function reject_mutation();
