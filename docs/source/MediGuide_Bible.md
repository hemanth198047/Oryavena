MEDIGUIDE

MediGuide Master Product Development Bible

Healthcare coordination platform — product requirements, architecture, engineering execution and commercialization

Prepared for Hemanth Kumar, Principal Architect

24 December 2026 — Version 1.0 — Decision draft

## Purpose

Use this document as the durable specification for Claude Code and as the owner’s checklist for planning, implementation, approval and launch. Begin with a narrow India-first pilot; expand only once clinical, technical and commercial evidence supports the next release.

## Requirement provenance

| **Label** | **Meaning** |
| --- | --- |
| R — Recovered core | Present in the archived 3 October 2026 MediGuide development prompt; not necessarily in the earliest conversation. |
| S — Recovered stretch | Explicitly optional or advanced in the archived prompt. |
| E — Expanded scope | Introduced or materially expanded in the December conversation. |
| P — Proposed decision | New execution recommendation or assumption; requires owner approval. |

The archive itself already combined the earliest patient marketplace with October clinical and operational additions. No independent transcript of the earliest discussion was used. This guide distinguishes archive-confirmed requirements from later additions, not absolute historical invention dates.

Important: This is a development plan, not clinical advice, legal certification, a live service or authorization to process real patient data.

# 1. Reading map and immediate decisions

| **Part** | **Contents** |
| --- | --- |
| Product (pp. 3–6) | Vision, scope reconciliation, personas, launch cut |
| Architecture (pp. 7–8) | Stack, boundaries, contracts, tenancy, integrations (p. 46) |
| Features (pp. 9–17) | Patient, care team, hospital, marketplace, administration; UX (p. 45) |
| Data (pp. 18–24) | Entity catalogue, relationships, constraints and transitions |
| Assurance (pp. 25–30) | Clinical safety, AI, privacy, regulatory and testing |
| Delivery (pp. 31–36, 43) | Phases, gates, change tracking, Claude kickoff |
| Commercial (pp. 37–42) | Cost model, subscriptions, pilot, sales, GTM and launch gates |

## First owner actions

☐ Confirm India / Bangalore pilot, operating entity, clinical lead and legal reviewer.

☐ Authorize the MVP boundary; keep unsupported modules private.

☐ Resolve TypeScript versus Spring Boot architecture, mobile priority and budget.

☐ Interview five clinicians and five prospective patient/administrative users.

☐ Approve Phase 0 artifacts before authorizing implementation.

## Working rules for this Bible

All checkboxes begin unchecked. A completed requirement has traceable acceptance evidence, not just UI screenshots. Archive source: October master prompt, pages 1–19. December additions are from this conversation. Cost and performance numbers are illustrative planning targets, not quotations or promises.

[Archived MediGuide development master prompt (3 October 2026)](https://chatgpt.com/library?file_id=libfile_cf023b563de88191a8ff8ede09f214ad&account_id=personal)

# 2. Product vision and boundaries

*R: patient journey and connected marketplace; E: independently marketable vertical SaaS products.*

MediGuide helps an ordinary person answer: What kind of care may I need, where can I access it, what will it cost, and what must I do next? It connects people, providers and records without replacing professional judgment.

## The coordinated journey

Concern → reviewed navigation → specialty → verified provider → booking → encounter → orders and prescription → tests and dispensing → hospital if needed → discharge → rehabilitation → follow-up and prevention.

## Market proposition

| **User problem** | **Product response** |
| --- | --- |
| Medical terms are confusing | Plain-language specialty descriptions, local language search and manual browsing. |
| Fragmented appointments and records | Consent-scoped timeline, referral and result worklists. |
| Unclear affordability | Comparable total fees, inclusions, timestamps and eligibility. |
| Providers lose operational context | Practice queues, documented handovers and accountable tasks. |
| Families coordinate multiple people | Guardianship, adult delegation, separate confidentiality. |

## Non-goals and guardrails

* No AI diagnosis, independent prescription, guaranteed recovery or autonomous dispatch.
* No sale of identifiable health data; no unrestricted access to records by platform staff.
* Do not present unknown availability, unverified licences or sandbox results as real.
* Build original interface and product workflows, not a replica of competitors.

# 3. Archive-to-expansion traceability

*R = archived core; S = archived stretch; E = December expansion; P = new recommended choice.*

| **Capability** | **Origin and implementation disposition** |
| --- | --- |
| Marketplace, plain-language specialty search | R — P01–P06 and discovery; foundational MVP. |
| Family, consent, private vault | R — P01/P06 and phase 2/9; required before live data. |
| AI navigation, emergency calls, dispatch | R — P03 and phase 4/6; clinically reviewed, dispatch separate. |
| Doctor encounters, prescription, referrals | R — C01, phase 5; full provenance and closure. |
| Pharmacy, inventory, order delivery | R — domain engine and phase 7; E — standalone POS/procurement SaaS. |
| Diagnostics and home collection | R — phase 8; E — deeper LIMS automation/instrument adapters. |
| Hospital OPD/admission/discharge | R — phase 12/13; S — procedure and medication administration; E — broader ERP, ICU, OT and nursing. |
| Therapy, AYUSH, prevention, equipment | R — phase 10/11/14; S — nursing marketplace, wearables, genetics, OCR. |
| Insurance and interoperability | R — claim packets, FHIR export; S — live insurer/ABDM; E — subscriptions and deeper TPA flows. |
| Architecture and governance | R — TypeScript modular monolith proposal, approvals, safety. E — Java/Spring alternative, portfolio tracking, full SaaS. |
| Commercial plan and rollout | E — vertical products, marketing, pricing. P — pilot scope, cost model, evidence gates. |

Where the December scope promotes an archive stretch feature into a full-product requirement, do not make it mandatory for the MVP. Explicitly approve it in Phase 17 or a separately planned workstream.

# 4. Personas, roles and authorization

*R: multiple memberships per human, not a single global role. E: additional operational and corporate roles.*

| **Role** | **Allowed work; scope boundary** |
| --- | --- |
| Patient / guardian | Own profile; child access only with policy-backed authority; authorized sharing. |
| Adult caregiver | Time-, purpose- and data-limited delegation; no automatic family record access. |
| Doctor / AYUSH clinician | Verified professional scope; assigned encounter; sign own notes/orders/prescriptions only where authorized. |
| Therapist / nutrition professional | Credentials and assigned session; care plans within qualification. |
| Receptionist / care coordinator | Scheduling, queue and assigned task; minimum necessary context. |
| Nurse / ward staff | Assigned ward/patient worklists; clinical actions require approved privileges. |
| Pharmacist / store operator | Licensed dispensing review; stock and orders; no unrelated diagnoses. |
| Lab technician / report authorizer | Assigned specimens; separate result entry and authorized release. |
| Ambulance dispatcher / crew | Dispatch offers, operational status, minimal handover; location only while assigned. |
| Delivery / collection partner | Confirmed task, address, delivery proof; collection requires qualification. |
| Hospital / branch admin | Facility staff and operations; no blanket chart access. |
| Billing / insurer / TPA | Only claim and payment records needed for authorized case. |
| Platform admin / support | Tenant configuration or case-specific help; privileged access audited; no clinical signing. |
| Clinical safety lead / auditor | Review versioned rules or logs under scoped authority; cannot bypass consent by title. |

# 5. MVP and release boundaries

*P: recommended pilot; R: mandatory safety foundations.*

Choose a single outpatient practice and a small group of verified local providers before building enterprise hospital ERP. The pilot should prove a care journey, not every possible healthcare service.

| **Release** | **Scope and external dependencies** |
| --- | --- |
| Private prototype | Synthetic identities, manual directory, consent vault, appointment, encounter and verified-role demo. No live clinical or pharmacy use. |
| Controlled B2B pilot | One clinic, opted-in doctors; schedule, queue, invoice, basic records, clinician-reviewed content, support and access logs. Clinical lead and privacy/legal sign-off required before real data. |
| Patient discovery | Verified providers and pricing; manual booking/support; vetted routing only after validation. Keep emergency contact available without login. |
| Marketplace expansion | Add one licensed pharmacy and one qualified lab; verified stock, dispensing and specimen workflows. Require signed partner contracts and actual integrations. |
| Enterprise | Hospital admission/discharge, insurance and interoperability. Add clinical inpatient and ERP stretch modules only with funded partners. |

## Pilot exit criteria (proposed)

☐ At least two independently tested end-to-end journeys; no open severity-1 or severity-2 safety/security issue.

☐ A named clinic sponsor and trained staff can perform day-to-day work without developer intervention.

☐ At least four weeks of monitored pilot operation with known incident owner, rollback and patient support.

☐ Owner reviews actual retention, willingness to pay, workflow time saved and support cost before scaling.

# 6. Architecture decisions

*R: TypeScript modular monolith proposed; E: Spring Boot alternative; P: choose one after Phase 0.*

| **Option** | **Assessment** |
| --- | --- |
| A. TypeScript | Next.js web, NestJS/Fastify backend, Prisma, React Native/Expo, Redis/BullMQ. Archive preference; shared runtime contracts and language across apps. |
| B. Java | Spring Boot, Spring Security, JPA/jOOQ, React/TypeScript Vite, React Native/Expo. Fits Hemanth’s existing Java/React experience; stronger alignment with his other projects but separate client/server languages. |
| Recommendation | Adopt B only if codebase/team leverage justifies it; otherwise preserve A. Both use independently runnable API, PostgreSQL, private object storage and typed OpenAPI clients. Document ADR-001 before coding. |

## Deployment topology

Web and mobile → edge/TLS → API gateway or reverse proxy → modular API → PostgreSQL; private documents → object storage. Transactional outbox → worker queue → notifications, payment, reports and integrations. Operational metrics and security audit streams are separate from clinical records.

## Bounded contexts

Identity & tenancy; patient context & consent; provider directory; scheduling; clinical encounters; pharmacy; diagnostics; hospital; emergency; therapy; equipment; payments; communications; interoperability; compliance & admin.

## Technical direction

* Each module owns its schema access and invariants; call module interfaces rather than direct cross-module table mutation.
* Use modular monolith first; extract services only for measured scaling, security or reliability needs.
* Use PostGIS when radius and location queries require it; distinguish distance estimates from route distance.
* Keep feature flags region- and tenant-specific, versioned, audited and default-off for unapproved capabilities.

# 7. Architecture contracts and repository

| **Area** | **Design contract (P unless archive-specific)** |
| --- | --- |
| apps/web, apps/mobile | Original independent responsive web and native mobile; no WebView-only product. |
| apps/api or backend/ | Domain modules, application services, API DTOs, policy enforcement, repositories; no frontend DB access. |
| apps/worker | Async notifications, expiry, integration retry and report jobs; least-privilege service identity. |
| packages/contracts / api-spec | Versioned OpenAPI and JSON schema; generated mobile/web clients; compatibility tests. |
| infra/ scripts/ docs/ tests/ | Compose, cloud IaC, Windows PowerShell and Linux start/stop, fixtures, ADRs and evidence. |
| Provider adapters | Auth, Triage, Maps, Video, Payments, Messaging, Storage, Registry, FHIR, Insurance; sandbox vs live status. |
| API conventions | /api/v1; cursor paging, correlation ID, consistent errors, idempotency header, tenant context derived server-side. |
| Events | AppointmentBooked, EncounterSigned, RxAuthorized, StockReserved, ReportReleased, AlertAcknowledged, AdmissionDischarged, ConsentRevoked. |

## Reliability

Transaction commits aggregate update and outbox event together. Consumers use unique event IDs and bounded retry. Dead-letter events carry redacted context, ownership and a safe replay action. External requests record attempt, correlation key, callback integrity and reconciliation status.

## Security boundary

API uses short-lived tokens and rotated sessions; privileged MFA; web secure cookies and CSRF protection as appropriate; native encrypted credential storage. Tenant, role, consent, encounter, purpose and record-level policy must all pass. Never trust organization IDs sent by a client.

# 8. Functional requirements: patient and family

*R: P01–P06; E: enhanced dashboard and accessibility.*

## PAT-01 Identity and record context

* Register verified contact; separate login, patient and facility-local identifiers. Capture language, accessibility, addresses, allergies, medicines and emergency contacts only as needed.
* Create child/dependent profile with guardian evidence; invite adult relative, explicitly consent, expire and revoke; handle transition to adulthood. Resolve duplicate identities manually with audit, never automatic destructive merges.
* Patient dashboard shows upcoming visits, active medicines, pending tests, reports, care tasks, health expenses and relevant follow-up. Do not infer clinical facts from missing data.

## PAT-02 Find and understand care

* Search concerns, symptoms, specialties, doctors, hospitals, tests, therapies, pharmacies, medicines, equipment and home services. Support spelling variants, local language and manual location.
* Compare total payable fee, inclusions, timestamp, distance type, languages, accessibility, insurance and eligibility; ads clearly labeled. Rank by suitability and verification before commercial factors.
* Explain specialties in plain terms without diagnosing. Use a general-physician fallback and manual specialty browsing.

## PAT-03 Care continuity

* Book, reschedule, cancel, check in, waitlist, attach selected documents and receive clinician-approved visit notes. Secure messaging states response expectation and is not an emergency channel.
* Timeline links encounters, orders, reports, prescriptions, referrals, discharge and prevention; export chosen records; share scoped link and revoke future access.

## Acceptance checks

☐ Adult invite shows no records before explicit consent; guardian scope correct; revoke access across API and UI.

☐ Three provider comparisons include total fees, fresh/stale state and no misleading verified badge.

☐ Patient can view a complete care episode; another patient cannot read the same report.

# 9. Functional requirements: discovery and safe routing

*R: P02/P03, archived TriageProvider; E: multilingual voice and administrative AI.*

## DIR-01 Provider directory and verification

Capture identity, issuing body, licence number, qualification, practice system, speciality, branches, accreditation scope, review evidence, expiry and suspension. Separate operational availability from verification status. Seed unverified/expired profiles for negative testing. Providers without required credentials cannot transact.

## NAV-01 Reviewed routing

Structured symptom intake allows duration, severity, age and clinically relevant context. Deterministic reviewed red-flag checks precede optional AI. Missing context cannot imply safety. Return routing explanation, primary and alternate specialties, urgency and uncertainty, clarification, care mode, ruleset and fallback status. AI outputs are validated against allowlisted codes.

## NAV-02 Emergency access

Emergency control works before login, payment, location consent or AI. Display locally verified official emergency contact and call action; separate private ambulance request status. Do not imply a call connected or that an ambulance is assigned before acknowledgment.

## DIR-02 Reviews and search

Use completed-transaction verified reviews, moderation and disputes. Show verified facility services, fee, payment methods, location, opening hours and freshness. Beds/blood availability is an assertion requiring confirmation.

☐ Unknown language, negated symptoms, vague inputs, outage and red flag show approved safe routes.

☐ Expired provider cannot create booking; moderated review retains evidence.

☐ Emergency UI reachable in two taps from at least five screens.

# 10. Functional requirements: clinical practice

*R: C01, Phase 5; E: AI drafting and practice SaaS reporting.*

## CLN-01 Appointment and queue

Multi-site schedules, availability exceptions, room buffers, mode-specific restrictions, visit reason, patient selection, booking holds, waitlist, check-in, queue tokens, cancellation and no-show. Reserve slot transactionally; clinic/video/home encounter is distinct from booking.

## CLN-02 Encounter and prescribing

Authorized clinician opens consent-scoped history, records SOAP notes, observations, conditions, orders, patient education and treatment. Draft → signed → amended, linked to author and encounter. Prescription records medicine, strength, form, dose, route, frequency, duration, quantity, instructions and refill limits. Only appropriate clinician may sign; pharmacist validation does not replace prescriber authority.

## CLN-03 Referral and follow-up

Referral sent → accepted → booked → attended → feedback received, or declined/cancelled; track accountable follow-up, overdue worklist and escalation. Reconcile medication at visits, admission and discharge. Orders distinguish authorized clinician decisions from draft suggestions.

## CLN-04 Remote consultation

Device/network check, private waiting room, identity/consent, reconnect and approved fallback. No recording by default; optional recording or transcription requires separate consent and retention controls. AI notes remain draft until signed.

☐ Concurrent hold attempts allocate one slot.

☐ Signed note amendment preserves prior version and signer; unauthorized sign is denied.

☐ Cancel appointment suppresses reminders; failed video does not imply completed consultation.

# 11. Functional requirements: hospital operations

*R: core OPD/admission/discharge; S/E: advanced clinical inpatient and ERP.*

## HOS-01 Core facility and admission

Organization, branches, departments, rooms, doctor privileges, local patient IDs, staff membership, walk-in reception, queue, encounter, estimates, admission request, confirmed reservation, ward/bed assignment, team task and transfer history. Prevent two active assignments for one bed. Scope staff by branch and assignment.

## HOS-02 Safe discharge

Checklist requires signed discharge summary, start/continue/change/stop medicine reconciliation, outstanding result owner and due time, follow-up, instructions, warning signs, equipment or rehabilitation referrals, itemized charges, deposits and claim packet. Patient receives approved copy; pending results remain visible to assigned care team.

## HOS-03 Advanced inpatient (S/E)

Separate approvals for ICU/OT scheduling, anaesthesia and procedure records, nursing shift/handover, clinical medication administration, clinical observations and escalation. Build specialized workflows with clinical reviewers and hospital partner; a task checklist is not a medication administration system.

## HOS-04 Enterprise ERP (E)

Procurement, consumables, pharmacy linkage, inventory, biomedical asset maintenance, housekeeping/laundry, waste records, quality incidents, workforce scheduling, cash/billing and operational analytics. Integrate HIS/EMR/LIS/PACS when a customer already uses them.

☐ Walk-in → encounter → admission → transfer → discharge; one bed assigned under competing requests.

☐ Discharge cannot close until pending-result responsibility and approved instructions recorded.

☐ Advance OT/medication administration only after formal module safety review.

# 12. Functional requirements: pharmacy and medical stores

*R: Phase 7, prescription commerce; E: standalone store management.*

## PHM-01 Catalogue and compliant fulfillment

Normalize ingredient, branded product, form, strength and pack. Show licensed store, price, stock timestamp and eligible pickup/delivery. Uploaded or electronic prescription receives authorized pharmacist review of patient, prescriber, validity and remaining quantity. Rules block restricted sale where required; refill request does not renew a prescription.

## PHM-02 Stock and transactions

One pharmacy per order. Reserve specific nonexpired, nonrecalled batches atomically; release on cancellation; decrement at approved fulfillment. Record prescription redemption with unique order linkage. Substitute only after required pharmacist/prescriber approval and patient agreement. Payment state independent of order state.

## PHM-03 Delivery

Confirmed worker only sees required address and task. Proof of delivery, expiring hashed recipient OTP, attempt limits and exception review. Failed delivery, cancellation, eligible returns, COD collection and refund flows reconcile against ledger.

## PHM-04 Store SaaS (E)

Multi-store POS, barcode, supplier purchase orders/receipts, transfers, batch expiry, recall, replenishment, returns, staff roles, cold-chain controls, tax invoice and sales reports. Keep regulated items gated by verified pharmacist privileges.

☐ Competing last-stock orders cannot oversell.

☐ Expired prescription, recalled batch and over-redemption blocked server-side.

☐ Duplicate payment webhook and delivery proof result in one settlement; partial stock can be cancelled safely.

# 13. Functional requirements: diagnostics and laboratories

*R: Phase 8; S/E: instrument interfaces, radiology and full LIMS expansion.*

## LAB-01 Marketplace and booking

Test definitions, components, specimen, method, preparation, eligibility, turnaround time, comparable offering and package inclusions. Home collection only for eligible tests. Imaging/invasive orders require professional review as applicable. Show complete fee and accreditation source/scope, not blanket badges.

## LAB-02 Specimen chain of custody

Booking → qualified collector → labeled sample → collected → transported → received → processing → release. Rejection and recollection are explicit paths. Imaging uses appointment, check-in, performed and report lifecycle rather than specimen state. Assign responsibility for every custody handover.

## LAB-03 Results and critical alert

Result entry distinct from authorized sign-off. Record structured observation, units, lab-specific reference interval, authorizer, time and version. Patient receives released report; approved clinical recipients get parallel critical-result alerts with acknowledgment deadline, retry and escalation. Corrected report supersedes prior views and notifies recipients.

## LAB-04 Expanded LIMS

Worklists, controls, instrument adapter, lab inventory, report templates, turnaround analytics, billing and role separation. Do not assume analyzer or PACS integration without hardware access, vendor contract and verification.

☐ Compare three equivalent offerings and show total cost, method and included components.

☐ Trace a synthetic sample; reject/recollect without losing custody events.

☐ Critical result remains open until authorized acknowledgement; amendment retains superseded report.

# 14. Functional requirements: emergency, therapy and home care

*R: ambulance, therapy, AYUSH, equipment; S/E: nursing marketplace and advanced remote care.*

## EMS-01 Ambulance

Request → offers → accept → assign → en route → arrived → transport → complete, plus failure/cancel. Verify crew and vehicle eligibility, offer timeout, reassignment, stale location and destination handover. Emergency contact remains accessible if dispatch unavailable; request is not confirmation.

## THR-01 Therapy and AYUSH

Verified practitioner capability; clinic/home session, referral, assessment, precautions, goals, session notes, outcome metrics, approved exercises and follow-up. Packages track credits, validity, cancellation and refund ledger; concurrent redemption cannot overspend. AYUSH stays within practice scope and is never represented as equivalent to required emergency care.

## HOME-01 Equipment and home care

Serial equipment units, maintenance and cleaning status, calendar, rental/purchase, deposit, delivery, extension, return inspection and refund approval. Home visit radius, fee, identity, check-in/out, consent and incident escalation. Nursing, palliative and monitoring services added only with accountable licensed staff and staffed escalation.

## Safety acceptance

☐ Dispatcher/crew accept request before confirmation; no fleet triggers call fallback.

☐ Stale location shows last timestamp and text fallback.

☐ Ten-session package concurrent redemption, cancellation and refund tested.

☐ Rental unit cannot be double-booked; deposit not refunded until inspection.

# 15. Functional requirements: records, prevention and finance

*R: vault, prevention, insurance documents and billing; S/E: OCR, wearables and live claims.*

## EHR-01 Records

Source reference, author, patient, care context, version, provenance and access policy for every record. Private files are encrypted, scanned and served via short-lived authenticated URLs. Share link is random, hashed, expiring and revocable; explicitly state whether future items are included. Already downloaded copies cannot be recalled.

## PRE-01 Preventive and chronic care

Versioned medically reviewed vaccination and screening rules with jurisdiction, authority, exceptions, relevant clinical context and clinician approval. Reminders for follow-up/refill, self-recorded measurements and adherence; distinguish self-reported, device and verified observations. Do not imply continuous monitoring without a staffed service. OCR, genetics and wearables are optional.

## FIN-01 Payments and insurance

Immutable price snapshots and invoice lines; payment attempt, captured payment, allocation, refund, COD, settlement and ledger. Verify signed idempotent webhooks. Claim document packet, estimate, preauthorization, insurer status, rejection/appeal and patient contribution. Coverage estimate is not guaranteed. Live insurer and payment integration require approval.

## COM-01 Communication

In-app, push, SMS, email and optional approved WhatsApp through adapters; notification consent, localization, quiet hours, retries and revoked/cancelled reminder suppression. No secrets or diagnoses in push previews.

☐ Share one report, revoke access, verify audit.

☐ Reconcile invoice, partial refund and payment failure; insurer pending displayed accurately.

# 16. Functional requirements: administration and business SaaS

*R: moderation, credentials, support, audit and dashboards; E: subscriptions and corporate/white-label.*

## ADM-01 Platform and tenant control

Onboard organization/branch/staff, review credentials, suspend expired capability, record decision and appeal, manage catalogues, support, incidents, review moderation, regional configuration, feature flags and administrative workflows. Support case access is purpose limited; admin does not confer clinical privileges.

## B2B-01 Commercial products

Patient app, doctor/practice, hospital, pharmacy, diagnostics, ambulance, therapy, home care, corporate and platform console. Each tenant can subscribe independently where practical; maintain module entitlements, branch and seat limits, trials, renewal, billing, cancellation and usage limits. Never paywall emergency contacts or essential patient records.

## ADM-02 Analytics

Dashboards feature actionable worklists: overdue referral, pending critical alert, expired credentials, queue, unresolved order, failed settlement and support case. Aggregate business metrics with appropriate minimization; no patient-data resale.

## ADM-03 Self-repair (E)

Admin describes incident in ordinary language; assistant reviews redacted telemetry and suggests troubleshooting, test plan and rollback. Production deploy or data change requires explicit approval, separation of duties and audit. No autonomous privileged changes.

☐ Support resolves delivery complaint without clinical-record access.

☐ Subscription entitlement cannot bypass verified capability, clinical policy or authorization.

☐ Expired credential suspension propagates to search and transaction entry points.

# 17. Data catalogue — identity, tenancy and providers

*Logical entity catalogue — proposed field details; names principally recovered from the October specification.*

Common fields are omitted below: UUID primary key, tenant/owner where applicable, created/updated timestamps, actor, version and lifecycle state. FK means foreign key; all protected reads require authorization.

| **Entity or closely coupled tables** | **Key fields, relationships and constraints** |
| --- | --- |
| User, AuthIdentity, Session, OTPChallenge | Verified contact, auth subject, token hash, expiry, attempts; unique identity and revoked sessions. |
| Organization, Branch, Membership | Parent organization, region, branch scope, user FK; membership unique by scope and actor. |
| Role, Permission, RolePermission | Named permission, role scope and join; deny by default. |
| Patient, PatientAccountLink, PatientIdentifier | Stable patient ID, user link and identifier namespace; facility ID unique per origin. |
| GuardianRelationship, Delegation | Grantor, dependent, authority evidence, permitted action, expiry and revocation. |
| Address, EmergencyContact | Patient or organization FK, type, locality, coordinate source, contact priority. |
| Practitioner, PractitionerQualification | User/profile link; qualification, issuer, evidence and verified status. |
| License, CredentialReview, PracticeSystem | Profession, issuer, jurisdiction, validity period, reviewer decision, modality. |
| Specialty, PractitionerSpecialty | Versioned specialty code, plain-language localized label, qualification mapping. |
| Facility, FacilityService | Branch FK, capability, hours, fee, location, availability assertion. |
| TherapistCapability, PharmacyProfile | Provider FK, credential scope, service tags, licence and permitted activities. |
| DiagnosticCenterProfile, Accreditation, AccreditationScope | Center FK, certifying body, valid dates, test/method scope. |
| EquipmentProviderProfile, AmbulanceProvider, Vehicle, WorkerQualification | Capability, serial/registration, vehicle class, eligibility, staff qualifications and expiry. |

# 18. Data catalogue — clinical records and privacy

*Logical entity catalogue — proposed field details; names principally recovered from the October specification.*

Common fields are omitted below: UUID primary key, tenant/owner where applicable, created/updated timestamps, actor, version and lifecycle state. FK means foreign key; all protected reads require authorization.

| **Entity or closely coupled tables** | **Key fields, relationships and constraints** |
| --- | --- |
| Encounter, ClinicalNote, NoteAmendment | Appointment/patient/clinician FK, mode, status, signed version; amendment parent. |
| Condition, Allergy, MedicationStatement | Patient FK, concept, clinical source, status, observed/reported date. |
| VitalObservation | Encounter FK, code, value, unit, observed time and author/source. |
| Prescription, PrescriptionItem | Encounter, signer, issue status; drug, dose, route, frequency, duration, quantity and refills. |
| PrescriptionVerification, DispenseAuthorization | Rx FK, pharmacist, validation decision, allowed quantity, expiry. |
| Referral, ReferralEvent | Sender, destination, reason, consent, current stage, actor/time events. |
| ClinicalOrder, OrderItem | Ordering clinician, encounter, test/service code, eligibility, state. |
| CarePlan, CarePlanTask, FollowUpTask, EducationAssignment | Patient, approving clinician, goal, action, due, owner, outcome. |
| ConsentGrant, ConsentScope, ConsentEvent | Grantor authority, grantee, purpose, resource/action, effective/expiry, revoked event. |
| HealthRecord, RecordVersion, FileObject | Patient/source FK, provenance, object key, hash, MIME, encryption, revision. |
| AccessLog, ShareToken, RetentionPolicy, PrivacyRequest | Who/purpose/resource/time; hashed token, expiry, data disposition and request outcome. |

# 19. Data catalogue — scheduling and pharmacy

*Logical entity catalogue — proposed field details; names principally recovered from the October specification.*

Common fields are omitted below: UUID primary key, tenant/owner where applicable, created/updated timestamps, actor, version and lifecycle state. FK means foreign key; all protected reads require authorization.

| **Entity or closely coupled tables** | **Key fields, relationships and constraints** |
| --- | --- |
| AvailabilityRule, ScheduleException, Slot | Practitioner/facility, mode, local timezone, intervals, exceptions, slot version. |
| BookingHold, Appointment, AppointmentEvent | Slot, patient, expires, price snapshot, idempotency, actor, cancellation reason. |
| RoomReservation, QueueEntry, VideoSession | Room interval exclusion; queue sequence/updated time; provider session ID and consent. |
| TherapyPackage, PackagePurchase, TherapySession, PackageCreditLedger | Credits purchased, expiry, session status, immutable debit/reversal, nonnegative balance. |
| MedicationIngredient, MedicineProduct, ProductIngredient | Ingredient codes, brand, strength, form, dosage, pack and join. |
| StockBatch, StockReservation | Pharmacy/product, batch, expiry, recall, on-hand/reserved, unique hold with expiry. |
| MedicineOrder, MedicineOrderItem | Patient/pharmacy, immutable price, quantity, eligibility, fulfillment status and order items. |
| PrescriptionRedemption, SubstitutionRequest | Prescription item/dispense FK, redeemed qty, proposed approved alternative, patient consent. |
| DeliveryTask, DeliveryEvent | Order FK, assignment, status, location timestamps, failure reason. |
| HandoverChallenge, DeliveryProof | Hashed OTP, expiration, attempts, exception, proof object and recipient confirmation. |
| PurchaseOrder, Receipt, Supplier, Transfer (E) | Store, supplier, items, approved quantity, lot trace, inventory movement ledger. |

# 20. Data catalogue — diagnostics and hospitals

*Logical entity catalogue — proposed field details; names principally recovered from the October specification.*

Common fields are omitted below: UUID primary key, tenant/owner where applicable, created/updated timestamps, actor, version and lifecycle state. FK means foreign key; all protected reads require authorization.

| **Entity or closely coupled tables** | **Key fields, relationships and constraints** |
| --- | --- |
| TestDefinition, TestComponent | Code, specimen, method, preparation, component and unit. |
| CenterOffering, PackageDefinition, PackageItem | Center/test FK, price version, eligibility, TAT, collection mode; join components. |
| CollectionWindow, DiagnosticBooking, DiagnosticBookingItem | Capacity window, patient, order/offer FK, appointment state. |
| Specimen, SpecimenCustodyEvent | Unique barcode, booking item, collector, collection time, custody handovers, rejection. |
| DiagnosticReport, ReportVersion, Observation | Booking item FK, authorizer, released/corrected version, code/value/unit/reference interval. |
| CriticalResultAlert | Report/observation, assigned recipient, urgency, deadline, acknowledgment, escalation attempts. |
| LocalPatientIdentifier, AdmissionRequest, Admission | Hospital branch plus namespace, patient, estimates, admission/discharge status. |
| Ward, Bed, BedReservation, BedAssignment | Branch, room/ward, occupancy interval, reservation expiry; exclusion constraints. |
| TransferEvent, TeamAssignment, NursingTask | Admission FK, from/to bed, role, patient task, owner and deadline. |
| DischargeChecklist, DischargeSummary, PostDischargeTask | Admission, checklist status, signed summary, reconciliation, pending result owner and follow-up. |
| ProcedureSchedule, MedicationAdministration (S/E) | Procedure, theatre, clinician, consent; approved order, administering actor/time, exception. |

# 21. Data catalogue — prevention, utility and finance

*Logical entity catalogue — proposed field details; names principally recovered from the October specification.*

Common fields are omitted below: UUID primary key, tenant/owner where applicable, created/updated timestamps, actor, version and lifecycle state. FK means foreign key; all protected reads require authorization.

| **Entity or closely coupled tables** | **Key fields, relationships and constraints** |
| --- | --- |
| GuidelineSource, ScheduleVersion, Vaccine, VaccineScheduleRule | Jurisdiction, authority, revision, clinical reviewer, vaccine sequence and intervals. |
| ImmunizationRecord, VaccineBooking, ScreeningRule | Patient, verified source, vaccine event, eligibility version and clinician override. |
| ReminderSchedule, Measurement, AdherenceLog | Patient, due cadence, source/type/unit, timestamp, consent, stop status. |
| DispatchRequest, DispatchOffer, DispatchAssignment, LocationEvent | Patient service request, vehicle, dispatcher, offer expiry, crew acceptance, event/time. |
| BloodAvailabilityAssertion | Facility, category, availability assertion, freshness, contact/verification. |
| EquipmentModel, EquipmentUnit, EquipmentBooking, Rental | Serial unit, capability, dates, availability, maintenance, rental status. |
| Inspection, MaintenanceEvent, PickupTask, DepositLedger | Unit/inspection condition, evidence, work status, pickup and deposit entries. |
| PriceVersion, Invoice, InvoiceLine | Currency, minor units, tax, price effective time, invoice immutable lines. |
| PaymentAttempt, Payment, Refund, PaymentAllocation | Gateway/idempotency, event status, capture/refund, allocation by invoice. |
| CODCollection, Settlement, LedgerEntry | Collector, reconciliation, payee, amount, balanced debit/credit and source transaction. |
| InsurancePolicy, Preauthorization, ClaimDocument | Patient, insurer, eligibility timestamp, claim packet, explicit confirmation state. |

# 22. Data catalogue — platform and optional capabilities

*Logical entity catalogue — proposed field details; names principally recovered from the October specification.*

Common fields are omitted below: UUID primary key, tenant/owner where applicable, created/updated timestamps, actor, version and lifecycle state. FK means foreign key; all protected reads require authorization.

| **Entity or closely coupled tables** | **Key fields, relationships and constraints** |
| --- | --- |
| Notification, NotificationPreference | Recipient, category, template/version, channel, delivery state, quiet hours and opt-out. |
| OutboxEvent, JobExecution | Aggregate FK, unique event ID, payload minimized, retry, dead-letter, idempotency record. |
| Review, ReviewModeration | Completed transaction FK, score, text, moderation decision, reason, appeal. |
| SupportCase, Incident, AuditEvent | Owner, purpose, severity, response timeline, actor/action, immutable evidence. |
| TriageSession, ClinicalRuleVersion | Minimal input, outcome, language, review/sign-off, ruleset hash, fallback; restrict retention. |
| Subscription, Plan, Entitlement (E) | Tenant, billing period, seats/branch, module limits, renewals and immutable price. |
| FeatureFlag, CountryConfiguration (E) | Tenant/region, state, revision, approver, policy references. |
| NurseService, HomeCareBooking (S/E) | Verified service worker, location, consent, scheduled time, incident ownership. |
| GeneticConsent, OCRExtraction, DeviceConnection (S) | Explicit sensitive consent, source document, draft extraction or device linkage. |
| ExternalSystemMapping (S) | Tenant/partner, FHIR artifact, external ID, version, mapping validation. |
| Asset, AssetMaintenance, ProcurementOrder (E) | Hospital asset/stock, supplier, maintenance owner, approved purchasing workflow. |

# 23. Data integrity, lifecycle and API mapping

*P: implementation details supplement archive data-model requirements.*

## Key relationships

User 1→many Membership; Organization 1→many Branch; Patient 1→many Encounter; Appointment 0→1 Encounter; Encounter 1→many Note, Prescription, ClinicalOrder, Referral; DiagnosticBookingItem 1→many Specimen or imaging events; Report 1→many Version; Admission 1→many BedAssignment; Invoice 1→many Line and Allocation; Consent links patient, grantee, purpose and scoped resources.

| **Aggregate** | **Invariant / example endpoint** |
| --- | --- |
| Appointment | Exclusion/unique active slot; POST /appointments/holds; POST /appointments/{id}/confirm. |
| Consent | Revocation effective before next authorized read; POST /consents/{id}/revoke. |
| Prescription | Signed immutable version; POST /encounters/{id}/prescriptions/{id}/sign. |
| Stock | Reserved ≤ on-hand, quantity redemption ≤ valid limit; POST /medicine-orders. |
| Report | Only authorized release, immutable revision; POST /reports/{id}/release. |
| Bed assignment | Nonoverlapping active intervals; POST /admissions/{id}/transfers. |
| Payment | Unique gateway event ID and balanced ledger; POST /payments/webhooks/{provider}. |
| Dispatch | One active accepted assignment per request; POST /dispatch/offers/{id}/accept. |

## Database decisions

Use normalized relational aggregates; FK checks, validated enums, unique indices and transactional constraints. Patient-sharing and tenant scope require more than an organization\_id filter. Use UTC timestamps plus IANA timezone; clinical calendar dates separate. Money in exact decimal or integer minor units with currency. Clinical data never silently overwritten. Retention overrides account deletion as approved.

# 24. End-to-end workflows and recovery

| **Flow / accountable actor** | **Normal path → exception and recovery** |
| --- | --- |
| Booking / receptionist | Hold → payment if required → confirm → check-in → encounter. Expired hold releases slot; captured payment with failed booking enters refund/reconciliation. |
| Lab / report authorizer | Order → eligible booking → specimen custody → verified release → critical alert acknowledged. Rejected sample creates recollection; corrected result notifies affected recipients. |
| Pharmacy / pharmacist | Prescription review → reserve → approve dispense → deliver → settle. Unavailable/recall blocks batch; approved replacement and partial refund or cancellation. |
| Hospital / care team | Request → reserve bed → admit → transfer → discharge checklist → signed summary → follow-up. Last bed race fails one request; pending-result responsibility persists. |
| Referral / referring clinician | Send scoped record → accept → schedule → attended → feedback. Overdue/declined enters worklist for alternative arrangement. |
| Ambulance / dispatcher | Request → offer → accept → assign → transport → handover. No vehicle or stale signal shows fallback, not successful dispatch. |
| Family / patient | Invite → verify authority → grant scope → access → expire/revoke. Unapproved or expired grant denies reads including direct API. |
| Finance / billing lead | Invoice → capture → allocate → settle. Duplicate or out-of-order webhook reconciles without double charge; failed refund remains open. |

Every recovery action records actor, timestamp, reason, correlation ID, state, notification result and assigned owner. Never expose clinical details to a worker who does not need them.

# 25. Clinical safety and AI governance

*R: reviewed rules, clinical approval and AI limits; E/P: model governance controls.*

The product is not a medical device classification determination, clinical decision approval or diagnosis engine. Clinical governance must decide intended use and scope before implementation and each release.

| **Risk** | **Control and release evidence** |
| --- | --- |
| Urgency missed or delayed | Reviewed deterministic rules precede AI; missing data escalates or clarifies; emergency calling available offline/logged out where possible. Case validation and clinician sign-off. |
| Invalid medicine or dose | Authorized prescribing plus dispensing validation, trusted drug data, reconciliation and provenance. No AI dose or autonomous substitution. |
| Critical result unacknowledged | Assigned recipient, deadline, retries, staffed escalation, acknowledgment audit and out-of-hours plan. |
| Unverified practitioner | Evidence, expiry, review and transaction gating; periodic renewal and negative test. |
| Wrong patient or report | Separate identifiers, confirmation, duplicate review, scan/specimen checks, amend and notify. |
| False AI certainty | Allowlisted structured outputs; show uncertainty and source; human-reviewed drafts; no diagnosis, orders or clinical signing. |
| Privacy or harmful content | Minimize/redact data, model agreement, prompt injection defense, output validation, safe logging, opt-out and disable. |

## Safety operating model

Appoint licensed clinical lead, safety issue owner and support coverage. Track hazard ID, severity, probability, mitigations, test evidence, residual risk and reviewer decision. Stop affected service on suspected serious defect; preserve audit evidence and follow reviewed incident policy.

# 26. AI routing contract and clinical validation

*R: archived TriageProvider and minimum 35 reviewed cases; P: safer simplified contract.*

Input: locale, free text, optional validated context, consent and request correlation. Do not collect unnecessary identifiers. Return schema: emergency flag and message; red-flag codes; primary and alternate specialty codes; urgency (immediate/same-day/routine/insufficient information); clarification questions; recommended care mode; plain-language explanation; ruleset version; uncertainty and fallback indicator. No diagnostic labels or unsupported probability.

## Control sequence

* 1. Validate locale and context. Execute clinically reviewed deterministic safety checks. If possible emergency, show reviewed escalation immediately.
* 2. If allowed, retrieve approved content and call provider with minimized input; validate schema and allowable specialties.
* 3. On uncertainty, unsupported language, malformed output or outage, use reviewed manual/general-physician fallback; do not silently return “safe”.
* 4. Record rule/model version, case category, fallback and approval status; log minimal data. Changes require review and regression before activation.

## Validation suite

At least 35 clinician-authored synthetic cases spanning urgent symptoms, vague text, negation, historical symptoms, pediatric and pregnancy contexts, severe allergic reactions, mental health crisis, unsupported languages, ambiguous severity, conflicting input, injected instructions and provider failure. For each: expected urgency and escalation, allowed specialty set, prohibited claims, actual result, reviewer and version.

## AI elsewhere

Optional transcription and summaries, clinician-note drafts, report terminology explanations and inventory/occupancy forecasting. Clinical drafts require clinician review and signing. AI cannot execute payment, dispatch, orders or production repair autonomously.

# 27. Privacy, security and regulatory readiness

*R: approval-led compliance matrix. P: specific owner assignments and controls.*

| **Review area** | **Evidence / accountable reviewer** |
| --- | --- |
| India DPDP Act and rules | Legal counsel maps current applicability, staged commencement, notices, rights, processor contracts and required controls. |
| Telemedicine / professional practice | Clinical and legal lead verify operative guidance, identity, consent, mode, prescriptions and permitted scope. |
| Medicines and pharmacy | Licensed partner and counsel verify sale, storage, records, delivery and jurisdiction controls. |
| ABDM / ABHA / FHIR | Interoperability lead confirms current profiles, sandbox, consent, production onboarding and partner agreements. |
| Facility / lab / AYUSH / ambulance | Verify licences, accreditation scope, professional credentials, local requirements, emergency contacts and dispatch insurance. |
| Minors / sensitive records | Legal and clinical leads approve authority, parental access, transition and heightened confidentiality. |
| Payment / tax / insurance | Finance and legal verify gateway contracts, settlement, refund, tax and claims obligations. |
| International expansion | Country-level privacy, licensing, data residency, telemedicine, medical device and emergency rules before enablement. |

Do not equate ISO certification with medical laboratory accreditation or a successful FHIR export with ABDM approval. Regulatory applicability and effective dates can change; obtain current counsel review.

## Official reference starting points (checked 24 December 2026)

[MeitY: DPDP Rules 2025 notification and commencement provisions](https://www.meity.gov.in/static/uploads/2025/11/53450e6e5dc0bfa85ebd78686cadad39.pdf)

[NRCeS: Indian FHIR implementation guide (verify current approved version)](https://nrces.in/ndhm/fhir/r4/2.0/index.html)

[CDSCO: Drugs Rules compilation (verify amendments and applicability)](https://cdsco.gov.in/opencms/resources/UploadCDSCOWeb/2022/drug_rules/Drugs%20Rules%201945_2024%2009.09.2024.pdf)

[NMC: professional guidance source (verify currently operative telemedicine rules)](https://nmc.org.in/whats-new/download/572)

# 28. Security, operations and deployment checklist

*P: proposed operational targets; approve in Phase 0.*

| **Threat / operational need** | **Engineering and test action** |
| --- | --- |
| Unauthorized access | RBAC/ABAC plus consent, scope and assignment; MFA, server enforcement, deny tests for cross-patient and tenant ID guessing. |
| Credential/session theft | Secure password hashing if applicable, rate-limit OTP, token rotation, expiry, reset and revocation. |
| File exposure | Encrypted private storage, malware scanning, content limits, expiring authorized URLs; no public bucket. |
| Data leak in logs | Redaction, structured audit, no clinical payload in tracing, secure retention and access review. |
| Supply chain | Dependency/SBOM, secret scanning, code review, patch policy; independent security assessment before live. |
| Downtime / data loss | Backups, recovery drills, incident escalation and rollback; verify restore with reconciliation. |

## Initial service objectives (not promises)

Pilot target: 99.5% monthly API availability, p95 under 750 ms for ordinary reads excluding external providers, alert acknowledgment monitoring, RPO 24 hours and RTO 8 hours for nonemergency pilot data. Critical features require separately approved stricter service design and staffed fallback; do not launch dispatch relying on these targets.

☐ Separate synthetic dev, staging and controlled production; least-privilege secrets and network boundaries.

☐ Test backup restore, migration rollback or forward repair and outbox recovery.

☐ Operational alerts define on-call owner, severity and escalation.

☐ Record incident and privacy request procedures, response drills and support contact.

# 29. Testing strategy and evidence

| **Layer** | **Representative acceptance evidence** |
| --- | --- |
| Unit / schema | State machine transitions, price calculations, scope evaluator, validated AI output, clinical-rule cases. |
| Integration / DB | Actual Postgres transactions; concurrent slot/bed/stock allocation; tenant isolation; migration and rollback. |
| API / contract | Generated client compatibility, errors, idempotency, auth expiry, validation and callback signatures. |
| End-to-end | Patient to appointment to signed encounter; authorized pharmacy dispense; sample to report; admission to discharge. |
| Security / privacy | Cross-tenant reads, object access, revoked share, replay, forged webhook, upload malware and privilege escalation. |
| Mobile / accessibility | Android/iOS on supported devices, screen reader, keyboard, text scaling, contrast, offline/error/loading states. |
| Performance / resilience | Synthetic load, slow network, dependency failure, duplicate queue delivery, restore and stale location. |
| Clinical validation | Reviewed synthetic urgency cases; approved ruleset; prescription gate; critical alert closed loop; residual risk approval. |

## Evidence pack

Record requirement ID, test case, environment, build/commit, fixture, expected/actual result, command, time, screenshot/log and reviewer. No unexecuted test labeled passing. Seed only synthetic information: archive target 30 practitioners including AYUSH, 10 therapists, 3 hospitals, 3 labs and 60 test definitions, 4 packages, 3 pharmacies, 2 equipment and ambulance providers, 3 qualified partners.

## Release stop conditions

Any unmitigated serious clinical risk, authorization bypass, unsafe incorrect record, unresolved financial mismatch or unsupported live integration blocks launch of the affected capability.

# 30. Delivery gates — Phases 0–3

*R: preserve archived ordering; P: explicit artifacts and checks.*

## 0 — Discovery and architecture

Approve questions, product scope, stack ADR, schema, ERD, permissions, state machines, threat/hazard register, cost and integration map. No runnable code.

☐ Implement approved scope and automated tests.

☐ Gate: Owner, clinical lead and architecture reviewers approve; track unmapped requirements.

## 1 — Runnable foundation and identity

Repository, web/mobile shells, API/worker, Compose, migrations, contracts, authentication, tenant memberships, MFA, verification and audit.

☐ Implement approved scope and automated tests.

☐ Gate: Reproducible start/stop; deny cross-tenant scope and privilege changes; mobile and web login.

## 2 — Patient, consent and record foundation

Family, guardian/delegation, private file, auditable timeline primitives and emergency contact utility.

☐ Implement approved scope and automated tests.

☐ Gate: Adult invitation with no exposure, revoke grant, deny another patient and private upload test.

## 3 — Directories and catalogues

Verified providers, specialties, facilities, test offers, medicines, therapy, vehicles and accreditation.

☐ Implement approved scope and automated tests.

☐ Gate: Compare three clinically equivalent synthetic offerings; expired provider prevented from transacting.

# 31. Delivery gates — Phases 4–7

*R: safety, encounter and prescriptions precede dependent transactions.*

## 4 — Symptom navigation

Clinician-reviewed rules, validated adapter, clarifications, fallback, manual specialty and emergency accessibility.

☐ Implement approved scope and automated tests.

☐ Gate: 35+ reviewed cases; outage/negation/crisis tested; emergency before login.

## 5 — Consultations and prescribing

Slots, queue, visit modes, scoped history, signed notes, clinician test orders, referral and prescription.

☐ Implement approved scope and automated tests.

☐ Gate: Concurrent slot only allocated once; unauthorized sign denied; encounter and amendment demonstrated.

## 6 — Ambulance

Qualified provider and vehicle, offer acceptance, dispatch status, timeout, stale location, fallback and handover.

☐ Implement approved scope and automated tests.

☐ Gate: Unavailable fleet and connection loss safely handled; no false dispatch confirmation.

## 7 — Pharmacy and delivery

Verified prescription ordering, licensed review, stock reservation, substitution, payment, COD and audited delivery.

☐ Implement approved scope and automated tests.

☐ Gate: No oversell/over-redemption; duplicate webhook safe; failed order/refund reconciled.

# 32. Delivery gates — Phases 8–11

*R: diagnostics, record sharing, therapy and prevention.*

## 8 — Diagnostics

Eligibility, tests, collection, custody, result authorization, corrected reports and critical alert.

☐ Implement approved scope and automated tests.

☐ Gate: Sample rejection/recollection and acknowledgment/escalation tested.

## 9 — Records vault

Unified timeline, document sources, selective/whole sharing, expiry, revocation and export.

☐ Implement approved scope and automated tests.

☐ Gate: Test report-only grant, unrelated denial, expired link and no public URL.

## 10 — Therapy and AYUSH

Clinic/home sessions, package, credit ledger, recovery goals, qualified practice and referrals.

☐ Implement approved scope and automated tests.

☐ Gate: Ten-session package concurrency/cancel/expiry and reviewed continuity workflow.

## 11 — Preventive and chronic care

Versioned guideline sources, vaccines, screening, reminders, clinician-approved goals, pediatric/maternal/older care coordination.

☐ Implement approved scope and automated tests.

☐ Gate: Intervals, timezone, rule exceptions and suppressed cancelled reminder validated.

# 33. Delivery gates — Phases 12–15

*R: native hospital coordination, equipment and interoperability.*

## 12 — Hospital OPD and admission

Walk-in, queue, branch scope, estimates, bed allocation, transfers and care-team tasks.

☐ Implement approved scope and automated tests.

☐ Gate: Complete admission transfer; last bed cannot be double assigned.

## 13 — Hospital discharge and insurance

Reconciliation, summary, result ownership, follow-up, itemized bill, deposit and claim packet.

☐ Implement approved scope and automated tests.

☐ Gate: Discharge safety and refund reconcile; insurer state shown as pending.

## 14 — Equipment and care utilities

Rental serial units, maintenance, deposits, inspection, pickup and freshness of availability assertions.

☐ Implement approved scope and automated tests.

☐ Gate: Prevent double booking; extend, inspect and approve deposit refund.

## 15 — Admin and interoperability

Support, credentials, moderation, exceptions, settlements, approved FHIR artifact export.

☐ Implement approved scope and automated tests.

☐ Gate: No support clinical access by default; FHIR validation is not certification.

# 34. Delivery gates — Phases 16–17 and commercial track

*R: production hardening and separately approved stretch; E/P: parallel commercial preparation.*

## 16 — Production readiness and controlled deployment

Threat review, clinical safety approval, privacy checks, dependency and security tests, accessibility, supported builds, live integration validation, restore drill, monitoring, incident runbooks, mobile release readiness.

☐ Owner demonstrates consult-to-prescription-to-delivery, home test-to-report, and admission-to-discharge using synthetic scenarios.

☐ Live vendor access, legal and clinical blockers resolved for each enabled service; independently review production configuration.

☐ Rollback, alert ownership and incident support tested.

## 17 — Individually approved advanced modules

Nursing and home care marketplace; medication administration and procedure/OT workflows; deeper hospital ERP; OCR; genetics; wearables; DICOM; live ABDM and insurers. Each has separate evidence, specialist review, contracts and data policy.

☐ Approve only one scope at a time; isolate disabled modules.

☐ Complete end-to-end workflow and verify sandbox versus live state.

☐ Do not mark all stretch features complete because one is delivered.

## Commercial workstream (E/P)

Run discovery, pricing interviews, contracts, onboarding, training, support model, packaging, website and publishing preparations alongside engineering. Commercial launch is a separate release gate, rather than permission to bypass Phase 16.

# 35. Project control, Claude workflow and acceptance

## Repository truth and progress tracking

Maintain CLAUDE.md, AGENTS.md, README.md, REQUIREMENTS.md, ARCHITECTURE.md, DATA\_MODEL.md, DECISIONS.md, PHASES.md, PROJECT\_STATE.md, FEATURE\_MATRIX.md, API\_CATALOGUE.md, CLINICAL\_SAFETY.md, COMPLIANCE\_MATRIX.md, AI\_GOVERNANCE.md, INTEGRATION\_REGISTER.md, TEST\_EVIDENCE.md, RUNBOOK.md, KNOWN\_ISSUES.md, CHANGELOG.md, MONETIZATION\_STRATEGY.md and LAUNCH\_CHECKLIST.md.

| **Tracker field** | **Expected value / rule** |
| --- | --- |
| project-status.json | schemaVersion, projectId, name, approvedPhase, status, commit, updatedAt, nextAction |
| requirement entries | id, provenance R/S/E/P, phase, module, priority, acceptanceCriteria, owner, state, testEvidence |
| integrations | provider, environment, adapter state, credentials needed, verification result, releaseBlocker |
| risk and readiness | issue ID, severity, mitigation, owner, due date, technical, clinical, regulatory and commercial gate |
| progress calculation | Accepted applicable criteria / total approved applicable criteria × 100. Report scope changes and never count blocked, pending or sandbox-only integration as live. |

## Phase completion checklist

☐ Changed files and migration impact recorded; no unrelated changes.

☐ Exact startup/test commands, seeded demo accounts, executed results, UI walkthrough and limitations.

☐ Security, privacy and clinical safety checks with evidence; blockers remain explicit.

☐ Update project-status.json and commit; request explicit approval of the next phase.

# 36. Monetization and packaging

*E/P: indicative pricing hypotheses, not market research or revenue guarantees.*

Prioritize practice management subscriptions: recurring B2B value is more controllable than consumer downloads. Sell a workflow outcome (less administrative time and fewer missed follow-ups), not access to patients’ sensitive data.

| **Offer** | **Hypothesis / monthly price (INR)** |
| --- | --- |
| Patient basic | Free: essential records, discovery, emergency access and account controls. |
| Patient premium | ₹99–299: nonclinical organization and productivity extras, subject to policy. |
| Doctor professional | ₹499–1,999: schedule, encounter administration and practice worklist. |
| Clinic | ₹1,499–4,999: team roles, queue, billing, reporting and branch add-ons. |
| Pharmacy | ₹999–2,999: batch/expiry inventory, POS and licensed fulfillment. |
| Diagnostics | ₹1,999–7,999: test catalogue, booking, reporting and custody. |
| Hospital | ₹4,999–49,999+: tier by deployment, modules, branches and service obligations. |
| Enterprise/white-label | Negotiated implementation, hosting, training, support and SLA costs. |

## Pricing rules

Validate via 10–20 customer interviews and willingness-to-pay pilots. Keep a transparent trial and cancellation process. Any facilitation fee, paid placement or referral commission must pass legal and ethical review first. Separate software fees from clinical service invoices; avoid ranking distortion. Track churn, collections and gross contribution by module.

## Commercial readiness check

☐ Approved pricing, entitlement matrix, trial terms, invoices and refund policy.

☐ Service and vendor agreements reviewed; no unsupported claim of accreditation.

☐ Document support hours, scope, onboarding effort and recurring cost.

# 37. Cost assumptions and staffing model

*P: illustrative INR budget ranges, not vendor quotations; re-estimate after Phase 0.*

| **Monthly recurring cost** | **Private prototype** | **Controlled pilot** |
| --- | --- | --- |
| Compute, DB, backup, storage | ₹1k–4k | ₹8k–25k |
| Notifications, maps, video, integrations | ₹0–2k | ₹3k–15k |
| AI inference and monitoring | ₹0–3k | ₹3k–15k |
| Operational support / clinical review | Founder time / synthetic only | ₹25k–75k |
| Security / privacy / operations reserve | ₹0–3k | ₹5k–20k |
| Total planning range | ₹1k–12k | ₹44k–150k |

Excluded: founder salary, production insurance, partner clinical service fees, taxes, developer contractors, large enterprise hosting, independent security review and legal setup. Real cost varies with consultation volume, message/AI usage, record retention, location, staff coverage and integration contracts.

## One-off pilot reserve (assumption)

| **Cost category** | **Illustrative reserve** |
| --- | --- |
| Clinical/legal/privacy review | ₹50k–200k |
| Independent security review and remediation | ₹50k–200k |
| Design, onboarding, training, test devices and contingency | ₹50k–150k |
| Total excluding engineering salaries | ₹150k–550k |

Staffing: owner/product architect; senior full-stack contributor; mobile/QA support; named clinical safety lead; privacy/legal reviewer; partner clinic sponsor; operational support owner. Initial private development may be solo, but live clinical services cannot rely on Claude or one unstaffed founder. Check employer IP, outside-business policy and operating entity with qualified counsel.

# 38. Revenue scenarios and unit economics

*P: illustrative monthly recurring revenue (MRR) from active paid subscriptions.*

| **Customers × monthly price** | **Small pilot** | **Early growth** | **Regional scale** |
| --- | --- | --- | --- |
| Doctors × ₹999 | 10 = ₹9,990 | 100 = ₹99,900 | 300 = ₹299,700 |
| Clinics × ₹2,499 | 3 = ₹7,497 | 30 = ₹74,970 | 75 = ₹187,425 |
| Pharmacies × ₹1,499 | 0 | 20 = ₹29,980 | 60 = ₹89,940 |
| Labs × ₹3,999 | 0 | 10 = ₹39,990 | 30 = ₹119,970 |
| Hospitals × ₹9,999 | 0 | 5 = ₹49,995 | 15 = ₹149,985 |
| Patients × ₹149 | 0 | 500 = ₹74,500 | 2,000 = ₹298,000 |
| Gross MRR | ₹17,487 | ₹369,335 | ₹1,145,020 |
| Annualized run rate | ₹209,844 | ₹4,432,020 | ₹13,740,240 |

Counts are hypothetical steady-state paid subscribers, not forecasts; annualized run rate is MRR × 12 and is not realized first-year revenue. Excludes taxes, gateway fees, refunds, acquisition, churn, salaries and service obligations. Do not sum transactions where one tenant buys a bundle.

## Break-even example

If fixed monthly costs equal ₹75,000, average net monthly contribution per paying practice is ₹1,500 after variable costs, then 50 paying equivalent practices cover fixed cost. At ₹1,000 contribution, 75 are needed. Acquisition and one-time expenses must still be recovered.

## Track actual metrics

MRR and collected revenue, churn, acquisition cost (sales/marketing spend divided by new paying customers), gross contribution, onboarding time, support hours, practice utilization and renewals. Change pricing only after evidence.

# 39. Go-to-market: 90-day execution plan

*P: Bommasandra / Bangalore outpatient pilot; timings are targets contingent on safety and readiness.*

| **Time / owner** | **Action and usable evidence** |
| --- | --- |
| Days 1–14 / Founder | Interview 5 clinicians, 5 clinic administrators and 10 patients/caregivers with consent; document pain, existing software, willingness to pay and switching costs. No patient record collection in interviews. |
| Days 15–30 / Founder + clinical reviewer | Pick one clinic workflow and sponsor. Create synthetic demo, decision log, approved requirements, business entity review, branding/name check and draft partner terms. |
| Days 31–60 / Engineering | Implement approved foundation and clinic slice; reproduce demos, role tests and safety evidence. Publish simple landing page with accurate feature availability; start consent-based lead tracking. |
| Days 61–75 / Pilot sponsor | Train staff on synthetic data. Conduct acceptance and security review, confirm operating policies and support. Start live pilot only if approvals complete. |
| Days 76–90 / Founder and sponsor | Monitor pilot retention, appointment completion, admin time and support load. Request feedback, test pricing, document go/no-go. Plan next ten prospects only after evidence. |

## Interview questions

* What is your most time-consuming administrative step? How often does a referral or follow-up get missed?
* Which clinic tools do you use today, and which steps remain manual?
* Which reports, credentials, data exports and integrations are non-negotiable?
* What would convince you to pay each month? Who approves purchase and privacy terms?

# 40. Sales, marketing and distribution

*P: execution list; actual launch requires separate regulatory and operational approval.*

## B2B funnel

Create verified prospect list; offer short discovery call; demonstrate a realistic synthetic scenario; document decision-maker and pain; offer controlled pilot; train staff; measure value; convert to paid agreement; schedule quarterly account review. Do not cold-message patient lists or make unverified cure/accuracy claims.

## Marketing and support

☐ Original brand, domain and trademark review; accurate website, FAQs, privacy notice, terms, support email and contact process.

☐ Product demo video with synthetic content; case study only with written consent and verified metrics.

☐ Content explaining healthcare navigation and clinic workflows, reviewed by relevant professionals.

☐ Local clinic networking, transparent invitations, provider partnerships and opt-in communication.

☐ Support portal with incident routing, response commitments, trained staff and escalation contacts.

## App distribution and launch

☐ Verify current Google Play and Apple requirements, business identity, data safety/privacy declarations and permitted health features.

☐ Prepare store assets, permission disclosures, account-deletion route and device compatibility testing.

☐ Run internal/closed testing with synthetic accounts; no real patient records until approved.

☐ Regional launch flags and documented rollback; publish accurate feature status.

☐ Monitor reviews, crash rate, support, pricing and renewal; expand to pharmacies/labs after B2B validation.

# 41. Master launch approval checklist

*P: initial release register. No box is complete until evidence is reviewed.*

☐ Product: approved intended use, patient/clinic MVP boundary, requirements traceability and feature flags.

☐ Clinical: responsible licensed lead, reviewed routing, approved patient content, incident and critical-result escalation; validated emergency contact coverage.

☐ Provider: verified credentials and contracts, renewals, staff training and named workflow owners.

☐ Legal: privacy notices, consent/guardian, processor agreements, jurisdiction review, retention and data requests; entity, brand, employer and insurance review.

☐ Technical: actual integration contracts and credential verification, signed callbacks, migration, isolation, accessibility and mobile acceptance.

☐ Security: threat review, independent assessment, vulnerabilities closed, backup restore evidence, monitoring and rollback drill.

☐ Operations: staffed support/escalation, partner incident procedures, communication and complaint handling.

☐ Financial: verified payment, refund, reconciliation, invoicing/tax, subscription entitlements, sustainable cost assumptions.

☐ Marketing: credible positioning, store disclosures, consent for testimonials, approved pricing and onboarding guide.

☐ Owner: named approver records go/no-go, open risks, enabled capabilities and release date.

## Release decision record

| **Field** | **To be completed by owner** |
| --- | --- |
| Release/build and enabled regions | \_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_ |
| Approving clinical / legal / technical leads | \_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_ |
| Unresolved blockers and scope exclusions | \_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_ |
| Go / no-go and date | \_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_\_ |

# 42. Claude Code kickoff prompt

Copy this section into Claude with this Word document exported or attached as the source specification. Keep the archive available for cross-checking. This prompt intentionally requests planning before implementation.

Act as MediGuide’s principal product architect, engineering lead, clinical-safety engineering coordinator and quality lead. Read this Bible, the archived October specification, CLAUDE.md, AGENTS.md, repository documents and git status. Treat R as archive-confirmed full-product core, S as individually approved stretch, E as December expansions and P as unapproved recommendations. Never silently drop core scope or expand the MVP.

## Ask at most ten questions and stop

* 1. Confirm launch jurisdiction, pilot city, languages, currency, timezone and hosting.
* 2. Who operates platform versus clinical services? Name clinical and legal reviewers.
* 3. Choose the stack and repository; budget, developer OS and hosting.
* 4. Android/iOS priorities and role-based mobile requirements.
* 5. Provider employment, licensing, dispatch and insurance responsibility.
* 6. Payment, settlement, tax, COD, refunds and insurer scope.
* 7. Video, SMS, maps, storage, AI vendors and data restrictions.
* 8. Hospital native workflows versus integrations and partner systems.
* 9. MVP core and separately funded stretch priorities.
* 10. Applicable privacy, telemedicine, medicines, lab, ambulance, minors, accessibility and synthetic-data restrictions.

## After answers

Deliver Phase 0 package: requirements traceability, ADRs, ER diagrams, state machines, permission matrix, contracts, design system, clinical hazards, compliance and integration registers, cost estimates, phased roadmap, test criteria and operating assumptions. Wait for explicit approval. Implement only one accepted phase at a time. Keep unverified functionality disabled, test real persistence and denial paths, update project-status.json, give evidence and stop for approval.

# 43. Reference register and provenance notes

Primary project source: MediGuide Master Development Prompt, 3 October 2026, 19 pages. Pages 1–3 define working agreement and roles; 3–7 patient and professional flows; 7–10 safety and operational contracts; 10–12 architecture and entity families; 13–16 phases and evidence; 18–19 research context. December conversation expands the commercial SaaS scope, alternative stack and enterprise modules.

[Archived October specification (saved file)](https://chatgpt.com/library?file_id=libfile_cf023b563de88191a8ff8ede09f214ad&account_id=personal)

Additional source starting points reproduced from the archived research notes, not freshly validated in this handbook. They are references for specialists to retrieve and review, not evidence that MediGuide is approved or compliant.

[WHO: integrated people-centred care](https://www.who.int/health-topics/integrated-people-centered-care)

[WHO: medication safety in transitions of care](https://www.who.int/publications/i/item/WHO-UHC-SDS-2019.9)

[OpenEMR: feature documentation](https://www.open-emr.org/wiki/index.php/OpenEMR_Features)

[Bahmni: feature documentation](https://www.bahmni.org/feature-list)

[NABL: accreditation information and scope](https://nabl-india.org/nabl-accreditation-process-scope/)

[MoHFW: national immunization schedule reference](https://mohfw.gov.in/sites/default/files/Unit2NationalImmunizationSchedule.pdf)

## Document maintenance

At Phase 0, replace proposed cost and performance assumptions with approved values, reconcile every requirement against original source IDs, generate a detailed ERD and physical migration plan, and version this document alongside the repository. Preserve original archive as historical evidence. Do not edit history to imply a later enhancement was part of the earliest idea.

# 44. Experience design and mobile screen catalogue

*R: accessibility and patient journey; E/P: additional UI acceptance detail.*

| **Experience** | **Primary screens and design needs** |
| --- | --- |
| Patient / family | Find Care, My Care, Orders, Records, Family; emergency reachable with minimal interaction. |
| Patient journey | Specialty explainer, filters/map, comparison, provider profile, slot, intake, checkout, visit, follow-up. |
| Professional | Today worklist, queue, encounter, prescription/orders, result/referral tasks, schedule, credentials and settlement. |
| Hospital and laboratory | Branch worklists, admission/bed board, custody, report release, discharge, exceptions and billing. |
| Pharmacy / field partner | Stock, verification, orders, batch scan, packing, delivery proof or collection tasks; minimum accessible data. |
| Admin | Credential queue, incidents, reviews, entitlement, billing reconciliation, access audit and feature readiness. |

## Design and accessibility requirements

Original calm bright visual system, clear typography and readable prices. Red reserved for errors and emergencies. Use sentence case, predictable navigation, large controls, keyboard focus, screen reader labels, high contrast, larger-text and reduced-motion settings. WCAG 2.2 AA target with tested evidence. Do not rely on color alone for severity.

Start with English and configurable Hindi, Kannada, Telugu, Tamil; translate approved clinical content with human review. Distinguish language-specific clinical content and AI-generated explanation. Responsive web and native Android/iOS: no public cache or offline clinical files until secure storage and deletion policy is approved.

☐ Each screen supports loading, empty, permission denied, slow/offline, recoverable failure and confirmed success.

☐ Validate narrow devices, high text zoom, focus, screen reader and emergency reachability.

# 45. Integration and dependency register

*R: adapter design and honest sandbox states; P: readiness template.*

| **Adapter** | **Production release dependency** |
| --- | --- |
| Auth / SMS / email / push | Approved identity, message vendor, secret store, delivery and anti-abuse tests; minimal information. |
| Payments / settlement | Gateway merchant account, callback signature, idempotency, reconciliation, refund and contracts. |
| Video | Approved provider or self-hosted agreement, identity/consent, private sessions, outage fallback. |
| Maps / geocoding | Permission, regional coverage, verified pricing, manual area fallback and location retention. |
| AI / voice / OCR | Model terms, reliable region, privacy impact, consent, clinical tests and provider-independent fallback. |
| ABDM / FHIR | Approved current profile versions, sandbox, registry/identity/consent flows and production onboarding. |
| HIS / LIS / PACS | Written partner access, API/specimen mapping, DICOM permissions, test environment and reconciliation. |
| Insurance / TPA | Insurer agreement, eligibility/preauth/claim state mapping, audit, no false confirmation. |
| Dispatch / delivery | Verified fleet/worker contracts, permissions, local emergency fallback, stale status and human escalation. |

## Integration state machine

Not started → contract designed → deterministic sandbox → vendor sandbox verified → production credentials configured → live workflow verified → approved for selected release. A disabled state, expired credential or outage must visible in operations without a fabricated successful clinical or financial transaction.

For each adapter maintain owner, provider, version, environments, data categories, legal terms, limits, estimated cost, required credentials, test evidence, operational fallback and release-blocking status.
