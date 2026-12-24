create table specialty (
    code text primary key,
    name text not null,
    plain_text text not null,
    keywords text not null,
    practice_system text not null,
    review_status text not null default 'PENDING_CLINICAL_REVIEW'
);
insert into specialty(code, name, plain_text, keywords, practice_system) values
('GENERAL_PRACTICE','General physician','First point of care for most health concerns; refers you onward if needed.','fever cold cough general family doctor checkup','ALLOPATHY'),
('PAEDIATRICS','Paediatrician','Care for babies, children and teenagers.','child baby kids vaccination growth','ALLOPATHY'),
('CARDIOLOGY','Cardiologist','Heart-related care.','heart blood pressure','ALLOPATHY'),
('NEPHROLOGY','Nephrologist','Kidney-related care.','kidney dialysis','ALLOPATHY'),
('UROLOGY','Urologist','Care for the urinary system and male reproductive organs.','urine bladder prostate','ALLOPATHY'),
('DERMATOLOGY','Dermatologist','Skin, hair and nail-related care.','skin hair nail rash acne','ALLOPATHY'),
('ORTHOPAEDICS','Orthopaedic surgeon','Bones, joints and muscles.','bone joint knee back fracture','ALLOPATHY'),
('GASTROENTEROLOGY','Gastroenterologist','Stomach, gut and liver-related care.','stomach digestion liver gut','ALLOPATHY'),
('NEUROLOGY','Neurologist','Brain, spinal cord and nerve-related care.','brain nerve headache seizure','ALLOPATHY'),
('PULMONOLOGY','Pulmonologist','Lung and breathing-related care.','lung breathing asthma chest','ALLOPATHY'),
('ENDOCRINOLOGY','Endocrinologist','Hormone-related care, including diabetes and thyroid.','diabetes thyroid hormone sugar','ALLOPATHY'),
('ENT','ENT specialist','Ear, nose and throat care.','ear nose throat hearing sinus','ALLOPATHY'),
('OPHTHALMOLOGY','Eye specialist','Eye and vision care.','eye vision sight','ALLOPATHY'),
('OBGYN','Gynaecologist and obstetrician','Women''s reproductive health, pregnancy and childbirth.','pregnancy periods women','ALLOPATHY'),
('PSYCHIATRY','Psychiatrist','Medical care for mental health.','mental mood anxiety sleep','ALLOPATHY'),
('ONCOLOGY','Oncologist','Cancer-related care.','cancer tumour','ALLOPATHY'),
('RHEUMATOLOGY','Rheumatologist','Arthritis and immune conditions affecting joints.','arthritis joint swelling autoimmune','ALLOPATHY'),
('GENERAL_SURGERY','General surgeon','Operations, commonly on the abdomen.','surgery operation hernia','ALLOPATHY'),
('DENTISTRY','Dentist','Teeth and gum care.','tooth teeth gum dental','DENTISTRY'),
('PHYSIOTHERAPY','Physiotherapist','Restoring movement and strength through exercise and physical methods.','exercise movement rehabilitation','ALLIED'),
('PSYCHOLOGY','Psychologist','Counselling and therapy for mental wellbeing.','counselling therapy stress','ALLIED'),
('NUTRITION','Nutritionist or dietitian','Food and diet guidance for health.','diet food nutrition weight','ALLIED'),
('AYURVEDA','Ayurveda practitioner','The Ayurveda system of medicine.','ayurveda ayush','AYURVEDA'),
('HOMOEOPATHY','Homoeopathy practitioner','The homoeopathy system of medicine.','homeopathy ayush','HOMOEOPATHY'),
('YOGA_NATUROPATHY','Yoga and naturopathy practitioner','Yoga and naturopathy.','yoga naturopathy ayush','YOGA_NATUROPATHY'),
('UNANI','Unani practitioner','The Unani system of medicine.','unani ayush','UNANI'),
('SIDDHA','Siddha practitioner','The Siddha system of medicine.','siddha ayush','SIDDHA'),
('SOWA_RIGPA','Sowa-Rigpa practitioner','The Sowa-Rigpa system of medicine.','sowa rigpa ayush','SOWA_RIGPA');

create table practitioner (
    id uuid primary key,
    user_id uuid not null unique references app_user,
    display_name text not null,
    practice_system text not null,
    registration_council text not null,
    registration_number text not null,
    registration_valid_until date,
    qualifications text not null,
    practising_since int,
    bio text,
    languages text[] not null default '{}',
    listed boolean not null default true,
    status text not null default 'DRAFT' check (status in ('DRAFT','SUBMITTED','VERIFIED','REJECTED','SUSPENDED')),
    status_reason text,
    submitted_at timestamptz,
    verified_at timestamptz,
    updated_at timestamptz not null default now()
);
create unique index practitioner_verified_registration on practitioner
    (lower(registration_council), lower(registration_number)) where status = 'VERIFIED';

create table practitioner_specialty (
    practitioner_id uuid not null references practitioner,
    specialty_code text not null references specialty,
    primary key (practitioner_id, specialty_code)
);

create table credential_document (
    id uuid primary key,
    practitioner_id uuid not null references practitioner,
    kind text not null check (kind in ('IDENTITY','REGISTRATION','QUALIFICATION')),
    mime text not null,
    sha256 text not null,
    storage_key uuid not null unique,
    uploaded_at timestamptz not null default now(),
    removed_at timestamptz
);

create table facility (
    id uuid primary key,
    org_id uuid not null references organization,
    branch_id uuid not null unique,
    name text not null,
    type text not null check (type in ('CLINIC','HOSPITAL','PHARMACY','LABORATORY','RADIOLOGY','THERAPY_CENTRE')),
    address text not null,
    city text not null,
    lat double precision not null check (lat between -90 and 90),
    lng double precision not null check (lng between -180 and 180),
    phone text not null,
    opening_hours text,
    has_emergency boolean not null default false,
    emergency_confirmed_at timestamptz,
    accessibility text[] not null default '{}',
    insurers text[] not null default '{}',
    status text not null default 'SUBMITTED' check (status in ('SUBMITTED','VERIFIED','REJECTED','SUSPENDED')),
    status_reason text,
    verified_at timestamptz,
    updated_at timestamptz not null default now(),
    foreign key (org_id, branch_id) references branch (org_id, id)
);
create index on facility (lat, lng);

create table facility_service (
    id uuid primary key,
    facility_id uuid not null references facility,
    name text not null,
    fee_minor bigint check (fee_minor >= 0),
    updated_at timestamptz not null default now(),
    removed_at timestamptz
);

create table affiliation (
    id uuid primary key,
    practitioner_id uuid not null references practitioner,
    facility_id uuid not null references facility,
    status text not null default 'REQUESTED' check (status in ('REQUESTED','ACTIVE','DECLINED','ENDED')),
    fee_minor bigint check (fee_minor >= 0),
    modes text[] not null,
    requested_at timestamptz not null default now(),
    decided_at timestamptz
);
create unique index affiliation_open on affiliation (practitioner_id, facility_id) where status in ('REQUESTED','ACTIVE');

create table credential_review (
    id bigint generated always as identity primary key,
    subject_type text not null check (subject_type in ('PRACTITIONER','FACILITY')),
    subject_id uuid not null,
    decision text not null,
    reason text not null,
    reviewer_id uuid not null references app_user,
    at timestamptz not null default now()
);
create trigger credential_review_append_only before update or delete or truncate on credential_review
    for each statement execute function reject_mutation();

create table saved_provider (
    user_id uuid not null references app_user,
    kind text not null check (kind in ('PRACTITIONER','FACILITY')),
    provider_id uuid not null,
    saved_at timestamptz not null default now(),
    primary key (user_id, kind, provider_id)
);

create table listing_report (
    id uuid primary key,
    kind text not null check (kind in ('PRACTITIONER','FACILITY')),
    provider_id uuid not null,
    reporter_id uuid not null references app_user,
    reason text not null,
    status text not null default 'OPEN' check (status in ('OPEN','RESOLVED','DISMISSED')),
    resolution text,
    created_at timestamptz not null default now(),
    resolved_at timestamptz
);

-- The only definition of "may be shown and booked". Expiry and suspension apply immediately.
create view listed_practitioner as
    select p.* from practitioner p join app_user u on u.id = p.user_id
    where p.status = 'VERIFIED' and p.listed and u.status = 'ACTIVE'
      and (p.registration_valid_until is null
           or p.registration_valid_until >= (now() at time zone 'Asia/Kolkata')::date);

create view listed_facility as
    select f.* from facility f join organization o on o.id = f.org_id join branch b on b.id = f.branch_id
    where f.status = 'VERIFIED' and o.status = 'ACTIVE' and b.active;
