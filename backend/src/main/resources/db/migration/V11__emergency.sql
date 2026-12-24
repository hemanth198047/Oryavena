create table ambulance_vehicle (
    id uuid primary key,
    org_id uuid not null references organization,
    registration text not null unique,
    type text not null check (type in ('PATIENT_TRANSPORT','BASIC','ADVANCED','NEONATAL')),
    base_lat double precision not null check (base_lat between -90 and 90),
    base_lng double precision not null check (base_lng between -180 and 180),
    phone text not null,
    documents_valid_until date not null,
    crew_licences text not null,
    status text not null default 'PENDING' check (status in ('PENDING','VERIFIED','SUSPENDED')),
    status_reason text,
    available boolean not null default false,
    lat double precision,
    lng double precision,
    location_at timestamptz
);

create table vehicle_crew (
    vehicle_id uuid not null references ambulance_vehicle,
    user_id uuid not null references app_user,
    primary key (vehicle_id, user_id)
);

create table ambulance_request (
    id uuid primary key,
    token_hash text not null unique,
    patient_id uuid references patient,
    created_by uuid references app_user,
    phone bytea not null,
    phone_hash text not null,
    lat double precision not null check (lat between -90 and 90),
    lng double precision not null check (lng between -180 and 180),
    landmark bytea,
    note bytea,
    type_needed text not null check (type_needed in ('PATIENT_TRANSPORT','BASIC','ADVANCED','NEONATAL')),
    share_profile boolean not null default false,
    status text not null default 'REQUESTED' check (status in
        ('REQUESTED','ACCEPTED','EN_ROUTE','ARRIVED','TRANSPORTING','COMPLETED','CANCELLED','UNFULFILLED')),
    org_id uuid references organization,
    vehicle_id uuid references ambulance_vehicle,
    eta_minutes int,
    destination_id uuid references facility,
    charge_minor bigint check (charge_minor >= 0),
    received_by uuid references app_user,
    received_at timestamptz,
    created_at timestamptz not null default now(),
    completed_at timestamptz
);
create index on ambulance_request (status, created_at);
create unique index vehicle_one_trip on ambulance_request (vehicle_id)
    where status in ('ACCEPTED','EN_ROUTE','ARRIVED','TRANSPORTING');

create table dispatch_offer (
    request_id uuid not null references ambulance_request,
    org_id uuid not null references organization,
    offered_at timestamptz not null default now(),
    expires_at timestamptz not null,
    status text not null default 'OFFERED' check (status in ('OFFERED','ACCEPTED','DECLINED','EXPIRED')),
    primary key (request_id, org_id)
);

create table trip_event (
    id bigint generated always as identity primary key,
    request_id uuid not null references ambulance_request,
    at timestamptz not null default now(),
    actor_id uuid references app_user,
    event text not null,
    note text
);
create trigger trip_event_append_only before update or delete or truncate on trip_event
    for each statement execute function reject_mutation();
