# Project status (24 December 2026)

Batches 1 to 12 are coded. Next: Batch 13 (see `DEVELOPMENT_ROADMAP.md`).

**Verification so far:** backend and web compile; the mobile app type-checks and bundles for Android but has not run on a device or emulator; the API was started against a local PostgreSQL and the main allow and deny flows walked through by script; web pages opened once in a headless browser. This is a startup check, **not testing**. No test suite exists.

## Batch 1 (16)
Registration · contact verification · sign-in with lockout and rate limit · rotating sessions · device sign-out · password change and reset · two-step sign-in · accessibility preferences · organizations with platform approval · branches · role-based memberships · staff invitations · audit log and access history · user suspension · feature flags · public emergency page

## Batch 2 (11)
Patient profile · versioned health history · dashboard · care timeline · child profiles · scoped caregiver sharing with expiry and revocation · private items · encrypted document vault · insurance details · emergency contacts · shareable emergency card

## Batch 3 (16)
Specialty guide in plain language · professional profile · credential upload · verification queue with recorded decisions · suspension and expiry handling · facility listings · services and fees · doctor affiliations · doctor search · hospital and clinic search · distance and directions · stated ordering with "why shown" · public provider pages · compare · saved providers · listing reports

## Batch 4 (17)
Weekly bookable hours · doctor leave that cancels and notifies only on request · open-time calculation · booking with database-enforced no double booking and safe retry · rescheduling · cancellation by patient or clinic · check-in and queue tokens · clinic desk with walk-ins · consultation start, complete and no-show · running-late notices · waiting list alerts · in-app notifications · appointment access for caregivers · verified-visit reviews · review moderation and dispute · automatic cancellation when a provider is suspended or leaves · first mobile app (sign-in, records summary, search, booking, offline emergency screen)

## Batch 5 (17)
Record-sharing requests and grants with expiry · revocation · doctor view of the shared record · consultation notes with version history · vitals · signing and reasoned amendments · sensitive visits · prescriptions that cannot be edited · allergy name warning · prescription cancellation · public prescription check · referrals · follow-up reminders on the dashboard · patient visit records with printing · copy medicines to current list · visits and prescriptions on the timeline and mobile · clinic told when a patient cancels

## Batch 6 (18)
Video, phone and home-visit booking · remote-consultation consent · encrypted home address and call-back number · doctor-supplied video link shown near the visit time · home visit "on the way" · consultation type on records and prescription check · online payment adapter with signed, repeat-safe webhook (sandbox only) · receipts · payments recorded at the clinic · day's collections · refund-due tracking · waiting list with a 30-minute held slot passed to the next person · view and leave the waiting list · visit and follow-up reminders · notification preferences · SMS/email outbox with retries (log sender only) · unread count · clinic waiting-list view

## Batch 7 (18)
Pharmacy catalogue with supply category · batch and expiry stock · append-only stock movements · expiry and low-stock alerts · medicine search · pharmacies matching a prescription · prescription and over-the-counter orders · pharmacist quote with marked substitutes · customer acceptance with first-expiry-first reservation · counter dispensing by prescription code · delivery with handover code · full or partial dispensing state · protection against dispensing twice · rejection and cancellation releasing stock · order stopped when a prescription is cancelled · batch recall telling recipients · restricted medicines blocked · pharmacist-only dispensing role

## Batch 8 (20)
Laboratory and imaging test list with reference and critical ranges · public test search with price and preparation · doctor's test request from a visit · patient booking · home collection request with encrypted address · accept, reject and cancel · numbered sample labels · unusable sample and recollection · append-only custody record · measured results with abnormal and critical flags · written imaging reports · encrypted report files · report signatory role · release only by a second person · versioned corrections with a reason · critical-result alerts that need acknowledgement · reminder when unacknowledged · patient reports and one-measure history · doctor's results view · reports on the timeline

## Batch 9 (20)
Departments · wards with type and daily charge · beds and bed states · bed board · registration by one-time patient code · hospital patient numbers · doctor's admission request · direct and emergency admission · cost estimate, accept and decline · bed hold that expires · admission with one person per bed · transfers with history · nurse assignment and assigned-patient view · discharge summary with versions and signing · medicine start, continue, change, stop · owner and date for awaited results · discharge checks (including against advice, transfer, death) · charges, deposits and itemised bill · patient view of stay, summary and bill · discharge on the timeline

## Batch 10 (22)
Inpatient chart with assigned access · observations · doctor-set limits and alerts · nursing, progress, diet and recovery notes · care tasks · nurse handover and receipt · urgent request to the doctor with reminder · inpatient medicine orders · record of doses given, held or refused · nursing shift rota · theatres · procedure booking without clashes · surgeon and anaesthetist assignment · consent record · pre-procedure checklist with emergency override · anaesthesia and surgical records · visitor and attendant passes · ward supplies · equipment service register · housekeeping and automatic bed-cleaning tasks · incident reporting · incident review

## Batch 11 (12)
Nearby emergency departments by location or city, without sign-in · Ambulance request without sign-in · Request for a patient, sharing blood group, allergies, conditions, medicines and contacts · Operator vehicle registry with crew · Platform check of vehicle and crew before dispatch · Offers to the nearest suitable operators with a time limit · Accept or decline by dispatcher · Crew trip status and live position · Private tracking by token, with cancel · Hospital notice of incoming patient, handover notes and acknowledgement · Release and timeout fallback to 108/112 · Text emergency contacts with location from the user's own phone

## Batch 12 (13)
Therapist and care worker credentials with platform check · Therapy and AYUSH packages · Append-only session credit ledger · Session booking without double booking, with cancellation notice rule · Package refunds with administrator approval · Care plans, precautions, session notes and outcome measures · Home exercises with daily pain log · Home visits with radius, consent and assignment · Door-code check-in, check-out and incident reporting · Equipment catalogue and serial units with cleaning and maintenance log · Rent or buy, extend, deliver and return without double booking · Return inspection and deposit refund · AYUSH disclosure on practitioner profiles
