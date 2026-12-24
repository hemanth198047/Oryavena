# Known limitations (24 December 2026)

Release blockers for any real user:
- No SMS or email provider. Without the development log sender, registration and password reset cannot complete.
- No payment provider. Online payment exists only as a development sandbox that moves no money.
- Uploaded files are not virus-scanned (shown as such in the app).
- No clinical, legal or privacy review. Emergency numbers are unverified per region.
- No automated tests yet (by owner decision, after coding is complete).
- No recovery codes for two-step sign-in: a lost authenticator locks the account.

Not yet built within Batches 1 and 2:
- Hand-over of a child's record to their own account at 18 (guardian access does end at 18).
- Duplicate patient reconciliation, data export, account deletion, retention rules.
- Notifications when access is shared or used. Invitation codes are passed on by hand.
- Hindi, Kannada, Telugu and Tamil interface text (preference is stored only).
- Guardian status is self-declared, with no evidence upload or review.
- A child has one guardian; a second parent can only be added as a caregiver.

Discovery (Batch 3):
- Registrations are checked by hand against uploaded proof; no professional or facility registry is connected.
- Specialty descriptions await clinical review. Search by symptom is deferred to the reviewed routing work.
- No map view or travel time. Distance is straight-line; facility coordinates are typed in by hand.
- No evidence upload for facilities, and no bank account, agreement or appeal workflow.
- No reminders before a registration expires; reviewers see it in the queue 60 days ahead.

Appointments (Batch 4):
- No push notifications; SMS and email are not connected. 
- Times are India time only.
- A doctor cannot book a follow-up on a patient's behalf, and walk-ins are not linked to a patient record.
- Front-desk staff see patient names in the queue without two-step sign-in being required.

Clinical records (Batch 5):
- Not clinically or legally reviewed. Which professions may legally prescribe is assumed from the registered system and must be verified.
- The allergy warning is a name match only: no drug database, brand-to-ingredient mapping, interaction or dose check.
- Prescriptions carry a check code, not a legally valid digital signature.
- Sharing covers health entries and signed visit records, not documents, and is per doctor, not per clinic.
- A doctor keeps access to visit notes they wrote. Walk-ins without an account cannot have notes.
- No clinical templates or diagnosis coding. Printing uses the browser's print of the page.

Consultations and payments (Batch 6):
- No video runs inside Oryavena: the doctor pastes a link from another service, which has its own privacy terms. No in-app chat.
- Telemedicine rules (prescribing limits by consultation type, identity checks, record of consent wording) are not reviewed.
- Home visits have no service area, travel time or location tracking.
- Refunds are not sent anywhere: the clinic returns money itself and marks it. Patient cancellations inside 2 hours are not marked for refund; this policy is an assumption to confirm.
- No invoices with tax, clinic settlement, platform commission or partial refunds.
- The mobile app books clinic visits only and cannot pay online.
- Background jobs (reminders, held-slot expiry, message sending) run inside the API process.

Pharmacy (Batch 7):
- Drug law is not implemented or reviewed. The pharmacy itself sets each product's supply category; there are no drug schedules, registers or licence checks.
- Pharmacist registration is not verified: the organization grants the role.
- Prescription items are free text. Stock matching and substitute marking compare names, not ingredients or strengths, so the pharmacist must check every line.
- Prescriptions have no expiry date, and "fully dispensed" is the pharmacist's declaration, not a quantity calculation.
- No online payment, tax invoice, purchase orders, suppliers, returns or barcode scanning. No delivery partner or tracking.
- The mobile app has no pharmacy screens.

Diagnostics (Batch 8):
- Critical alerts are in-app notifications only. A laboratory must telephone; the screen records that it did.
- A result the patient booked without a doctor's request alerts only the centre's signatories.
- The 30-minute escalation time is a placeholder. A clinical lead must set it.
- Reference and critical ranges are typed by the centre, one set per test: nothing varies them by age, sex or method.
- The organization admin assigns the report signatory role. The platform does not verify that person's pathology or radiology qualification (needed before real use).
- Files cannot be added once a report has been released, and there is no malware scan.
- No analyser (machine) integration, printed report, or barcode label printing. The custody record has no screen yet.
- Tests are paid at the centre; no online payment. A home collection request has no collector assignment or slot.
- Accreditation and legal report-format requirements have not been reviewed.

Hospital (Batch 9):
- Bed days are charged per started 24 hours at the rate of the bed held when each began. The 4-hour bed hold is also a placeholder. Each hospital needs its own rules.
- Deposits are only recorded. No online payment, tax, package rates, insurance claim or cashless approval (Batch 13).
- A patient without an Oryavena account or family profile cannot be registered or admitted.
- No inpatient progress notes, vitals, orders, medication administration or operating theatre yet (Batch 10).
- Awaited results listed to the attending doctor cover tests they asked for, unless the patient shares their record.
- The discharge summary format and legal records (consent forms, death and medico-legal documents) have not been reviewed.

Ward, theatre and operations (Batch 10). Needs review by nursing and clinical leads before any patient use:
- The medicine record is not barcode verification. No dose, interaction or allergy check on inpatient orders; allergies are shown at the top of the chart.
- Scheduled doses are listed for yesterday and today only. Older unrecorded doses disappear from the due list, and nobody is alerted to a missed dose.
- Observations are flagged only against limits the doctor set. No early-warning score.
- Urgent requests are in-app messages; the 15-minute reminder is a placeholder. Telephone and emergency-team procedures still apply.
- The consent entry records that consent was taken. It is not a signed consent document.
- Nurse access follows assignment to the patient, not the shift rota. Removing a nurse from a care team has no screen; assignments end at discharge.
- No procurement or purchase orders, waste records, dietary kitchen orders, or discharge-time reconciliation of inpatient orders.
- Visitor passes are a list; there is no printed pass or gate check.

Emergency (Batch 11):
- Dispatchers are alerted only in the app, and must keep the Dispatch page open. No phone, SMS or push alert. This must be solved before any real use.
- Search radius (30 km), answer time (90 s) and operators asked at once (3) are placeholders.
- No address lookup, maps or calculated arrival time. The estimate shown is the dispatcher's. Location sharing stops when the crew's browser is in the background.
- Request phone numbers are not verified; the only abuse control is a per-IP rate limit.
- Charges are recorded, not collected. Vehicle and crew checks are a manual review of typed details.
- Emergency departments are self-declared by facilities.
- The mobile app has no ambulance request yet. Legal and regulatory review is needed before launch.

Therapy, home care, equipment (Batch 12):
- Payments and refunds are recorded by staff; no money moves.
- Home nursing, palliative care and remote monitoring are not offered: the Bible defers them until licensed staff and staffed escalation exist.
- Incident alerts are in-app only.
- Credential checks are a manual review of typed details. Regulated-device checks are a typed note by the supplier.
- Group therapy, service ratings, clinician referral documents and equipment installation are not built.
- Delivery, maintenance schedules and overdue rentals have no automatic reminders.
- The web menu shows every staff page to every user (the pages themselves are access-checked). It needs a role-based menu.
- The mobile app has none of these screens.

Mobile app:
- Hospital stays are not in the mobile app yet.
- Tests and reports are not in the mobile app yet.
- Type-checked and bundled for Android only; never run on a device or emulator, and no store build.
- No registration, documents, family management, check-in by location or offline records.

Scaling: rate limiting is per instance, documents are on local disk, and there is one encryption key with no rotation.
