
# MEDIGUIDE — GLOBAL AI-ENABLED HEALTHCARE ECOSYSTEM

## 1. Your role

Act as a world-class Principal Software Architect, Healthcare Domain Architect, Full-Stack Engineer, Mobile Application Engineer, AI Engineer, Database Architect, Cybersecurity Architect, UI/UX Designer, DevSecOps Engineer, Quality Engineering Lead and SaaS Product Strategist.

Your responsibility is to design and develop a production-grade, commercially viable, secure, scalable, multi-tenant healthcare ecosystem called **MediGuide**.

MediGuide is a working product name. Do not assume trademark or domain availability.

This must not be developed as a simple demonstration application, CRUD application, hospital directory or appointment booking system.

Develop it as a comprehensive healthcare coordination platform covering the entire patient healthcare lifecycle, from identifying a health concern to obtaining appropriate care, consultation, diagnostics, treatment, medicines, hospitalization, rehabilitation, recovery and preventive healthcare.

The application must support web, Android and iOS platforms.

Initially target India while ensuring the architecture can support international markets, different languages, currencies, healthcare regulations and regional integrations.

---

## 2. Mandatory development instructions

Before beginning development:

- Inspect the existing repository, if present.
- Read CLAUDE.md and all existing project documentation.
- Understand existing architecture, dependencies and implemented functionality.
- Ask a maximum of ten essential clarification questions.
- Recommend the architecture and explain important trade-offs.
- Identify dependencies requiring paid subscriptions, credentials, regulatory approvals or third-party agreements.
- Prefer free and open-source technologies wherever commercially and legally appropriate.
- Present the complete phased development roadmap.
- Obtain my approval before implementing Phase 0.
- Obtain my approval after completing every phase.

Do not attempt to develop the entire application in one uncontrolled execution.

Every approved phase must include frontend, backend, database, security, validations, error handling, automated testing, documentation and relevant end-to-end workflows.

Do not leave TODOs, nonfunctional buttons, placeholder screens, incomplete APIs, fake integrations or hardcoded production data within completed scope.

Where external services cannot be integrated without credentials, implement a properly isolated sandbox adapter and clearly mark the production integration as unverified.

Never claim functionality has been tested unless the tests were actually executed.

Maintain backward compatibility and avoid unnecessarily rewriting working functionality.

---

## 3. Product vision

Build a unified healthcare ecosystem that connects:

- Patients
- Family members and caregivers
- General physicians
- Specialist doctors
- Surgeons
- Dentists
- Verified AYUSH practitioners
- Nurses
- Physiotherapists
- Occupational therapists
- Mental health professionals
- Nutritionists and dietitians
- Hospitals
- Clinics
- Diagnostic centres
- Pathology laboratories
- Radiology centres
- Pharmacies and medical stores
- Medical equipment suppliers
- Ambulance providers
- Home healthcare providers
- Medicine delivery partners
- Sample collection partners
- Insurance companies
- Third-party insurance administrators
- Corporate healthcare administrators
- Government healthcare integrations
- Platform administrators

Every participant must have a dedicated role-based experience.

A single user may have multiple authorized roles, but access must remain explicitly controlled.

---

## 4. Complete patient healthcare journey

Implement a connected healthcare journey:

Health concern → Safe guidance → Appropriate specialty → Doctor discovery → Appointment → Consultation → Prescription → Diagnostics → Treatment → Pharmacy → Hospitalization if required → Discharge → Rehabilitation → Follow-up → Preventive care.

Maintain a unified, chronological care timeline connecting every authorized healthcare event.

Support cancellation, rescheduling, failed payments, unavailable providers, referral rejection, missed appointments, emergency escalation, incomplete orders and other real-world exceptions.

No workflow should silently terminate without showing the user the next available action.

---

## 5. Patient application

Develop a comprehensive patient portal and mobile application.

### Patient registration and profiles

- Email, mobile OTP and secure authentication.
- Individual and family accounts.
- Patient demographics.
- Emergency contacts.
- Blood group.
- Allergies and adverse drug reactions.
- Existing medical conditions.
- Previous surgeries.
- Current medications.
- Vaccination records.
- Family medical history.
- Disability and accessibility requirements.
- Pregnancy-related information where voluntarily provided.
- Preferred language.
- Insurance information.
- Medical document uploads.
- Emergency medical information card.
- Patient identity and duplicate-record reconciliation.

### Family healthcare management

Allow authorized management of children, parents, elderly dependents and other family members.

Implement:

- Caregiver invitations.
- Delegated permissions.
- Appointment management.
- Medication reminders.
- Family health calendars.
- Shared medical records with consent.
- Separate confidential records.
- Consent expiry and revocation.
- Minor-to-adult account transition.
- Access history and notifications.
- Emergency access with strict auditing.

Do not automatically expose sensitive records to family members.

### Patient dashboard

Display:

- Upcoming appointments.
- Active treatments.
- Medication schedules.
- Pending tests.
- Available reports.
- Follow-up requirements.
- Health goals.
- Vaccination reminders.
- Preventive health check-ups.
- Insurance information.
- Medical expenses.
- Recent healthcare activities.
- Relevant next actions.

---

## 6. AI-powered healthcare navigation

Develop a safe healthcare navigation assistant that allows patients to describe health concerns in ordinary language.

Example:

“I have been experiencing stomach discomfort for the last three days.”

The system should collect relevant information using approved structured questionnaires and help the patient understand what type of healthcare service may be appropriate.

Support:

- Text input.
- Voice input.
- Multilingual conversations.
- Structured symptom collection.
- Duration and severity information.
- Clinically reviewed urgency assessment.
- Appropriate specialty suggestions.
- Nearby relevant healthcare facilities.
- Appointment preparation.
- Patient-friendly explanations.
- Emergency red-flag escalation.
- Uncertainty handling.
- Human healthcare professional escalation.

The AI must not independently diagnose diseases, prescribe medicines, recommend unauthorized dosage changes, guarantee recovery or discourage necessary medical attention.

Use clinically reviewed rules for safety-critical routing. Do not rely solely on generative AI.

Emergency guidance must remain available even if the AI service is unavailable.

Maintain versioned clinical rules, source references, safety evaluations and clinician approval workflows.

---

## 7. Intelligent doctor and hospital discovery

This is one of the primary differentiators of MediGuide.

Allow patients to search by:

- Health concern.
- Symptoms.
- Doctor name.
- Hospital name.
- Specialty.
- Treatment or service.
- Location.
- Distance.
- Consultation fee.
- Availability.
- Languages.
- Consultation mode.
- Insurance acceptance.
- Accessibility requirements.

### Plain-language specialty discovery

Every medical specialty must have an explanation understandable to an ordinary person.

Examples:

Cardiologist — Heart-related care.

Nephrologist — Kidney-related care.

Dermatologist — Skin, hair and nail-related care.

Maintain a medically reviewed specialty knowledge base.

### Location-based discovery

- GPS-based location with permission.
- Manual location selection.
- Nearby hospitals and clinics.
- Distance calculations.
- Map and list views.
- Directions.
- Estimated travel time through supported integrations.
- Availability indicators.
- Emergency department information.
- Home consultation availability.
- Accessible facilities.

### Doctor profiles

Display:

- Verified identity.
- Registration and licensing information.
- Qualifications.
- Specializations.
- Experience.
- Hospital affiliations.
- Consultation fees.
- Languages spoken.
- Services offered.
- Available appointments.
- Consultation modes.
- Patient reviews.
- Testimonials with appropriate consent.
- Professional achievements.
- Publications where verified.
- Accessibility information.
- Verification status.

### Doctor recommendation engine

Rank doctors using transparent factors such as specialty relevance, verified credentials, availability, distance, consultation preferences and genuine patient feedback.

Do not claim a doctor is clinically superior without reliable evidence.

Explain why each provider appears in search results.

Sponsored listings must be clearly identified and must never override emergency routing or clinical relevance.

Implement fake-review detection, review moderation, verified appointment reviews and dispute management.

---

## 8. Doctor portal and clinical workspace

Develop a dedicated application for healthcare professionals.

Include:

- Professional registration and verification.
- Practice profile management.
- Multi-clinic and multi-hospital affiliations.
- Appointment calendar.
- Availability management.
- Leave management.
- Waiting lists.
- Walk-in appointments.
- OPD queue management.
- Online consultations.
- Home consultations.
- Patient history with authorization.
- Clinical notes.
- Structured clinical documentation.
- SOAP notes.
- Diagnosis recording by authorized clinicians.
- Treatment plans.
- Electronic prescriptions.
- Prescription templates.
- Allergy and interaction alerts using validated data.
- Diagnostic test ordering.
- Medical certificates.
- Referral letters.
- Specialist referrals.
- Follow-up scheduling.
- Patient communication.
- Consent documentation.
- Medication reconciliation.
- Chronic disease management.
- Care coordination.
- Earnings and settlement reports.
- Practice analytics.
- Administrative staff access.
- Audit trails.

### AI clinical documentation assistant

With appropriate patient consent, support:

- Consultation transcription.
- Draft clinical notes.
- Draft consultation summaries.
- Structured information extraction.
- Suggested documentation improvements.
- Draft follow-up instructions.
- Patient-friendly summaries.

Every AI-generated clinical document must remain a draft until reviewed and approved by an authorized clinician.

Never allow AI to sign prescriptions or clinical records.

---

## 9. Appointment and consultation management

Support:

- In-person appointments.
- Video consultations.
- Audio consultations where permitted.
- Home visits.
- Instant consultation requests.
- Scheduled appointments.
- Recurring appointments.
- Follow-up appointments.
- Group therapy sessions where appropriate.
- Appointment reminders.
- Cancellation and rescheduling.
- Refund policies.
- Waiting lists.
- Appointment check-in.
- QR-based check-in.
- Digital queue tokens.
- Estimated waiting times.
- Doctor delays.
- Patient no-shows.
- Appointment history.

Prevent double bookings using transactional concurrency controls.

Integrate secure video consultations through approved providers or suitable self-hosted technology.

Do not record consultations by default.

---

## 10. Hospital Management System

Develop a modular Hospital Management System that can be independently subscribed to by hospitals.

### Hospital organization management

- Multi-hospital and multi-branch support.
- Departments and specialties.
- Staff management.
- Roles and permissions.
- Doctor affiliations.
- Facility management.
- Service catalogues.
- Tariffs and pricing.
- Operating hours.
- Accreditation information with verification.
- Local patient identifiers.
- Patient master index.
- Hospital-specific configurations.

### Outpatient Department

- OPD registration.
- Appointment booking.
- Walk-in registration.
- Token management.
- Queue management.
- Consultation rooms.
- Clinical documentation.
- Diagnostic orders.
- Prescriptions.
- OPD billing.
- Follow-up management.

### Inpatient Department

- Admission requests.
- Admission approval.
- Admission estimates.
- Bed reservations.
- Bed allocation.
- Ward management.
- Room categories.
- ICU management.
- Patient transfers.
- Nursing assignments.
- Attending physician assignments.
- Daily clinical notes.
- Vital sign recording.
- Medication administration records.
- Treatment schedules.
- Dietary requirements.
- Visitor management.
- Attendant management.
- Discharge planning.

### Operation theatre management

- Surgery scheduling.
- Theatre availability.
- Surgeon and staff assignments.
- Preoperative checklists.
- Consent documentation.
- Equipment readiness.
- Anaesthesia documentation.
- Surgical records.
- Postoperative recovery records.

### Nursing management

- Shift management.
- Patient assignments.
- Nursing notes.
- Care plans.
- Medication administration.
- Handover records.
- Vital sign tracking.
- Escalation workflows.

### Hospital discharge

- Discharge checklist.
- Discharge summary.
- Medication reconciliation.
- Pending diagnostic results.
- Ownership of pending-result follow-up.
- Final billing.
- Insurance settlement.
- Patient education.
- Follow-up appointments.
- Home healthcare requirements.
- Rehabilitation referrals.
- Discharge against medical advice documentation.
- Transfer and referral documentation.

### Hospital operations

- Procurement.
- Inventory.
- Medical consumables.
- Asset management.
- Equipment maintenance.
- Biomedical maintenance.
- Housekeeping.
- Laundry.
- Waste management records.
- Incident reporting.
- Quality management.
- Staff scheduling.
- Departmental analytics.
- Financial reports.

Provide appropriate separation between clinical, administrative and financial permissions.

---

## 11. Pharmacy and medical store ecosystem

Develop both a patient-facing pharmacy marketplace and a standalone Pharmacy Management System.

### Patient pharmacy features

- Search medicines by brand or generic name.
- Find nearby licensed pharmacies.
- View verified availability.
- Compare prices where legally permitted.
- Upload prescriptions.
- Receive authorized electronic prescriptions.
- Request medicine fulfillment.
- Select pickup or delivery.
- Order tracking.
- Payment and invoices.
- Refill reminders.
- Order history.
- Cancellation and eligible refunds.
- Pharmacist communication.

Prescription-only medicines must require appropriate prescription validation.

Medicine substitutions must require authorization according to applicable regulations and professional responsibilities.

Do not automatically substitute medicines using AI.

### Pharmacy management

- Pharmacy registration and licence verification.
- Multi-store support.
- Medicine catalogue.
- Batch management.
- Expiry management.
- Stock management.
- Purchase orders.
- Supplier management.
- Barcode scanning.
- Inventory transfers.
- Low-stock alerts.
- Near-expiry alerts.
- Recall management.
- Prescription validation.
- Dispensing records.
- Point-of-sale billing.
- Tax configuration.
- Returns.
- Sales analytics.
- Profit and loss reports.
- Staff permissions.
- Delivery management.
- Settlement management.

Implement cold-chain requirements and restricted-medicine controls where applicable.

Prevent unauthorized dispensing of controlled or restricted medicines.

---

## 12. Diagnostics and laboratory ecosystem

Develop a patient diagnostic marketplace and Laboratory Information Management System.

### Patient features

- Search diagnostic tests.
- Find nearby laboratories.
- View test descriptions in simple language.
- Compare verified prices.
- Book tests.
- Select home sample collection.
- View preparation instructions.
- Track sample collection.
- Track test progress.
- Receive digital reports.
- Share reports with authorized doctors.
- Maintain historical reports.
- Compare historical results.
- Schedule follow-up consultations.

### Laboratory management

- Test catalogue.
- Test packages.
- Laboratory registration.
- Patient registration.
- Sample collection.
- Barcode-based sample identification.
- Sample transport.
- Chain of custody.
- Sample rejection.
- Recollection.
- Worklists.
- Instrument integration adapters.
- Result entry.
- Quality controls.
- Reference ranges.
- Authorized result verification.
- Report generation.
- Report amendments.
- Critical-result escalation.
- Billing and settlement.
- Inventory management.
- Staff management.
- Turnaround time analytics.

Reference ranges must consider the laboratory method and relevant patient characteristics where appropriate.

AI may explain terminology but must not independently interpret results as a definitive diagnosis.

Critical results must be escalated to responsible healthcare professionals through a clinically approved workflow.

---

## 13. Emergency and ambulance management

Develop a dedicated emergency mode accessible with minimal interaction.

Include:

- Regional emergency contact information.
- Nearby emergency departments.
- Verified emergency service availability.
- Emergency contact notification.
- Location sharing with consent.
- Emergency medical profile.
- Ambulance discovery.
- Ambulance booking where supported.
- Ambulance type selection through appropriate professional guidance.
- Dispatch requests.
- Driver and crew applications.
- Vehicle availability.
- Live tracking where integrated.
- Estimated arrival information.
- Hospital destination coordination.
- Emergency handover records.
- Trip history.
- Billing and settlement.

Do not represent an unconfirmed dispatch request as a confirmed ambulance.

Provide a direct emergency-service calling option and clear fallback instructions.

Never require login, payment or AI interaction before displaying emergency contact information.

---

## 14. Therapy and rehabilitation

Support:

- Physiotherapy.
- Occupational therapy.
- Speech therapy.
- Mental health services.
- Postoperative rehabilitation.
- Sports rehabilitation.
- Neurological rehabilitation.
- Elderly rehabilitation.
- Home-based therapy.
- Nutrition counselling.

Implement therapist profiles, qualifications, appointments, clinician referrals, approved care plans, session tracking, progress notes, home exercises, recovery milestones, outcome measures and follow-ups.

Mental health records must receive additional confidentiality protections.

Exercise and rehabilitation plans must be approved by appropriately qualified professionals where required.

---

## 15. AYUSH and complementary healthcare

Support verified practitioners in Ayurveda, Yoga and Naturopathy, Unani, Siddha, Sowa-Rigpa and Homeopathy where applicable.

Include practitioner verification, service discovery, appointments, consultation records, treatment plans and follow-ups.

Clearly distinguish different systems of medicine.

Provide appropriate evidence disclosures and avoid unsupported therapeutic claims.

Do not present complementary treatment as a replacement for necessary emergency or evidence-based medical care.

---

## 16. Home healthcare services

Support:

- Home nursing.
- Doctor home visits.
- Elderly care.
- Postoperative care.
- Home physiotherapy.
- Home sample collection.
- Palliative care coordination.
- Medical equipment rental.
- Authorized caregiver services.
- Remote patient monitoring.

Implement service scheduling, provider verification, service check-in, care documentation, family updates with consent, billing, service ratings and incident reporting.

---

## 17. Medical equipment marketplace

Allow authorized suppliers to offer eligible products and services such as:

- Wheelchairs.
- Hospital beds.
- Walking aids.
- Blood pressure monitors.
- Glucose monitoring devices.
- Rehabilitation equipment.
- Other approved medical equipment.

Support purchase, rental, availability, delivery, installation, maintenance, returns, rental renewals and deposits.

Regulated medical devices must be subject to applicable verification and sale restrictions.

---

## 18. Unified Electronic Health Records

Develop a secure longitudinal health record.

Include:

- Patient demographics.
- Consultation records.
- Clinician-recorded diagnoses.
- Prescriptions.
- Allergies.
- Adverse reactions.
- Diagnostic reports.
- Medical imaging references.
- Immunizations.
- Procedures.
- Surgical history.
- Hospital admissions.
- Discharge summaries.
- Referrals.
- Treatment plans.
- Rehabilitation records.
- Health observations.
- Medical documents.
- Insurance documents.
- Consent records.

Support PDF and image uploads, OCR-assisted document extraction, structured metadata, document versioning, authorized sharing, access expiry, revocation and access logs.

Never silently overwrite clinical records.

Maintain provenance, author identity, timestamps, amendments and version history.

Support healthcare interoperability using suitable HL7 FHIR standards, DICOM references and other applicable healthcare data standards.

Evaluate licensing before adopting clinical terminology databases.

---

## 19. Indian digital healthcare integration

Design integration adapters for:

- Ayushman Bharat Digital Mission.
- ABHA.
- Healthcare Professionals Registry.
- Health Facility Registry.
- Applicable health information exchange and consent mechanisms.
- Ayushman Bharat and relevant insurance schemes.
- Indian digital payment infrastructure.
- UPI.
- Authorized government healthcare services.

Do not assume production access is available.

Use official sandbox environments where permitted.

Maintain a detailed integration readiness checklist covering credentials, approvals, agreements, security assessments, costs and production validation.

Design the application so these integrations can be enabled independently.

---

## 20. Medication and treatment management

Implement:

- Medication schedules.
- Clinician-approved dosage information.
- Medication reminders.
- Refill reminders.
- Medication adherence tracking.
- Caregiver notifications with consent.
- Treatment milestones.
- Prescription history.
- Medication reconciliation.
- Allergy warnings.
- Validated interaction alerts.
- Adverse reaction reporting.
- Missed-dose guidance sourced from approved information.
- Treatment completion tracking.
- Follow-up reminders.

Never automatically change prescribed treatment.

Allow clinicians to review adherence information when authorized.

---

## 21. Preventive healthcare and wellness

Develop modules for:

- Preventive health check-ups.
- Vaccination schedules.
- Age-appropriate screening reminders.
- Health goals.
- Sleep tracking.
- Activity tracking.
- Nutrition tracking.
- Hydration reminders.
- Weight tracking.
- Blood pressure logs.
- Blood glucose logs.
- Menstrual health.
- Elderly wellness.
- Chronic condition support.
- Clinician-approved wellness plans.
- Wearable integrations where available.

Distinguish self-reported information, wearable measurements and clinically verified observations.

Preventive recommendations must use region-appropriate, clinically reviewed guidelines.

Avoid presenting wellness tracking as a substitute for medical treatment.

---

## 22. Insurance and TPA management

Implement:

- Insurance profile management.
- Policy documents.
- Coverage information.
- Hospital network discovery.
- Eligibility verification where integrated.
- Cashless treatment requests.
- Preauthorization.
- Admission estimates.
- Claim documentation.
- Claim submission.
- Claim tracking.
- Reimbursement tracking.
- Rejection and appeal workflows.
- Insurance settlement.
- Patient contribution.
- Co-payment and deductible recording.
- TPA communication.
- Insurance reports.

Clearly distinguish estimated coverage from confirmed coverage.

---

## 23. Payment and financial ecosystem

Develop a configurable financial platform supporting:

- Consultation payments.
- Hospital payments.
- Diagnostic payments.
- Pharmacy payments.
- Ambulance payments.
- Home healthcare payments.
- Equipment purchases and rentals.
- Subscription payments.
- UPI.
- Cards.
- Net banking.
- Cash on delivery where appropriate.
- Deposits.
- Partial payments.
- Refunds.
- Invoices.
- Receipts.
- Tax configuration.
- Provider settlements.
- Reconciliation.
- Disputes.
- Chargebacks.
- Revenue reporting.

Use authorized payment gateways.

Do not store raw payment card information.

Use idempotent payment operations, verified webhooks and auditable financial ledgers.

---

## 24. AI capabilities across the ecosystem

Develop a provider-independent AI layer supporting local and cloud models.

### Patient AI assistant

- Healthcare navigation.
- Plain-language medical terminology.
- Appointment preparation.
- Document summarization.
- Medication schedule organization.
- Healthcare service discovery.
- Multilingual assistance.
- Preventive care education.

### Doctor AI assistant

- Draft clinical documentation.
- Consultation summarization.
- Patient history summarization.
- Draft referral letters.
- Draft discharge summaries.
- Draft patient education.
- Administrative workflow assistance.

### Hospital AI assistant

- Appointment demand forecasting.
- Bed occupancy forecasting.
- Operational bottleneck identification.
- Resource utilization analysis.
- Inventory forecasting.
- Administrative reporting.

### Pharmacy AI assistant

- Inventory forecasting.
- Expiry risk identification.
- Demand forecasting.
- Catalogue normalization.
- Administrative assistance.

### Laboratory AI assistant

- Report terminology explanation.
- Document extraction.
- Workflow optimization.
- Turnaround time analysis.

### AI governance

Implement:

- Provider abstraction.
- Model configuration.
- Usage monitoring.
- Token and cost tracking.
- Retrieval-augmented generation.
- Approved medical knowledge sources.
- Source attribution.
- Prompt injection protection.
- Data minimization.
- Sensitive information redaction.
- Human approval.
- Safety evaluations.
- Model versioning.
- Audit logs.
- Feature-level AI disable controls.
- Fallback behavior.
- Tenant-specific policies.

Do not send identifiable patient data to external AI providers without an approved legal basis, appropriate agreements and required safeguards.

Do not train AI models on patient data by default.

---

## 25. Communication and notification platform

Support:

- In-app notifications.
- Push notifications.
- Email.
- SMS.
- Approved WhatsApp integrations.
- Secure patient-provider messaging.
- Appointment reminders.
- Medication reminders.
- Diagnostic report notifications.
- Follow-up reminders.
- Payment notifications.
- Emergency notifications.
- Caregiver notifications.

Implement communication preferences, consent, delivery tracking, retries, notification templates, localization, quiet hours and opt-out management.

Do not expose sensitive medical information in unsecured notification previews.

---

## 26. Provider onboarding and verification

Create onboarding workflows for every healthcare participant.

Include:

- Registration.
- Identity verification.
- Professional qualification verification.
- Licence verification.
- Facility verification.
- Document submission.
- Bank account verification.
- Agreements.
- Manual approval.
- Rejection with reasons.
- Resubmission.
- Periodic reverification.
- Licence expiry monitoring.
- Suspension.
- Fraud reporting.
- Appeals.

Do not display unverified credentials as verified.

---

## 27. Super administration platform

Develop a comprehensive platform administration console.

Include:

- User management.
- Tenant management.
- Hospital management.
- Doctor management.
- Pharmacy management.
- Laboratory management.
- Provider verification.
- Role and permission management.
- Subscription management.
- Feature flags.
- Regional configuration.
- Language management.
- Medical content management.
- Clinical rule version management.
- AI configuration.
- AI usage monitoring.
- Integration management.
- Payment monitoring.
- Settlement management.
- Dispute management.
- Review moderation.
- Fraud monitoring.
- Security monitoring.
- Support ticket management.
- Audit logs.
- System health monitoring.
- Business analytics.
- Revenue analytics.
- Data retention policies.
- Incident management.

Implement a secure administrative assistance feature that can diagnose application issues and propose corrective actions.

Any production data change, deployment or privileged action must require explicit authorization, appropriate review and rollback capability.

---

## 28. User interface and experience

The application must look like a premium, professionally designed international healthcare product.

Avoid generic AI-generated dashboard designs.

Design principles:

- Bright, elegant and reassuring.
- Clean white backgrounds with carefully selected healthcare colours.
- Excellent typography.
- Clear information hierarchy.
- Consistent spacing.
- Professional iconography.
- Meaningful illustrations.
- Accessible interactions.
- Responsive layouts.
- Minimal cognitive load.
- Smooth but restrained animations.
- Fast navigation.
- Excellent mobile experience.
- Dark mode.
- High-contrast mode.
- Large text mode.
- Elderly-friendly mode.
- Screen reader support.
- Keyboard navigation.
- WCAG 2.2 AA accessibility target.

Design different experiences for patients, doctors, hospitals, pharmacists, laboratory staff, administrators and emergency service providers.

Patient-facing applications must prioritize simplicity.

Professional workspaces must prioritize productivity and information density.

Support English, Hindi, Kannada, Telugu, Tamil and additional configurable languages.

Provide plain-language explanations for complex healthcare terminology.

Create a reusable design system, component library, design tokens and interaction guidelines.

---

## 29. Recommended technical architecture

Evaluate and propose the final architecture before implementation.

Preferred baseline:

### Backend

- Java with a supported LTS version.
- Spring Boot.
- Spring Security.
- REST APIs.
- OpenAPI documentation.
- Modular domain-driven architecture.
- Transactional outbox for reliable asynchronous events.

### Web application

- React.
- TypeScript.
- Vite or an appropriate production-ready framework.
- Reusable component library.
- Responsive layouts.
- Secure API integration.

### Mobile application

Evaluate React Native with Expo versus Flutter.

Recommend one based on code reuse, performance, accessibility, maintainability, healthcare requirements and deployment complexity.

Support Android and iOS with native mobile functionality.

Do not simply wrap the website inside a WebView.

### Data and infrastructure

- PostgreSQL.
- PostGIS for location-based searches.
- Redis where justified.
- S3-compatible object storage.
- pgvector for approved AI retrieval use cases.
- Search infrastructure appropriate to actual scale.
- Docker.
- Docker Compose for local development.
- CI/CD pipelines.
- Infrastructure as code.
- OpenTelemetry.
- Centralized logging.
- Metrics and alerting.

Start with a well-structured modular monolith unless there is a demonstrated reason to use microservices.

Maintain clear domain boundaries so services can be extracted later.

Do not introduce Kubernetes, Kafka or unnecessary infrastructure merely to make the architecture appear sophisticated.

---

## 30. Multi-tenancy and modular product architecture

MediGuide must support multiple independent healthcare organizations.

Implement:

- Tenant isolation.
- Organization hierarchies.
- Multi-branch organizations.
- Tenant-specific roles.
- Tenant-specific branding.
- Configurable modules.
- Subscription entitlements.
- Feature flags.
- Regional settings.
- Tenant-specific integrations.
- Data export.
- Tenant lifecycle management.

Patient-controlled health records and organization-specific clinical records must have clearly defined ownership, access and consent boundaries.

Support independently marketable products:

1. MediGuide Patient.
2. MediGuide Doctor.
3. MediGuide Hospital.
4. MediGuide Pharmacy.
5. MediGuide Diagnostics.
6. MediGuide Ambulance.
7. MediGuide HomeCare.
8. MediGuide Therapy.
9. MediGuide Corporate Health.
10. MediGuide Platform Administration.

Each product should work independently where practical while participating in the integrated ecosystem.

---

## 31. Security, privacy and healthcare compliance

Treat all health information as highly sensitive.

Implement:

- Encryption in transit and at rest.
- Secure authentication.
- Multi-factor authentication.
- Role-based and attribute-based access control.
- Least-privilege access.
- Tenant isolation.
- Patient consent management.
- Purpose-based access controls.
- Session management.
- Secure token rotation.
- Rate limiting.
- Input validation.
- File scanning.
- Secure document storage.
- Secrets management.
- Audit logging.
- Data retention controls.
- Data export.
- Appropriate deletion workflows.
- Backup and disaster recovery.
- Security incident response.
- Break-glass emergency access with justification and auditing.
- Vulnerability scanning.
- Dependency scanning.
- Software bill of materials.
- Secure development practices.

Evaluate applicable requirements under Indian privacy and healthcare laws, professional regulations, telemedicine requirements, pharmacy regulations, medical device rules and ABDM policies.

Prepare configurable international compliance capabilities for jurisdictions where GDPR, HIPAA or other requirements apply.

Do not claim regulatory compliance merely because technical controls exist.

Maintain a compliance matrix identifying:

- Applicable requirement.
- Technical implementation.
- Organizational responsibility.
- Evidence.
- Required legal review.
- Required clinical review.
- External approvals.
- Current status.

Use synthetic patient data in development and testing.

---

## 32. Commercialization and monetization

Design MediGuide as a commercially viable SaaS and healthcare coordination platform.

Potential revenue models:

- Doctor practice management subscriptions.
- Hospital management subscriptions.
- Pharmacy management subscriptions.
- Laboratory management subscriptions.
- Home healthcare provider subscriptions.
- Enterprise licensing.
- Corporate healthcare packages.
- White-label licensing.
- Implementation fees.
- Training and support packages.
- Premium nonclinical patient productivity features.
- Approved service facilitation fees.
- API access plans.
- Optional AI usage packages.

Any transaction fee, referral arrangement, sponsored listing or healthcare commission must undergo jurisdiction-specific legal and ethical review before activation.

Do not monetize identifiable patient health information.

Do not place emergency guidance or access to essential patient records behind a paywall.

### Subscription platform

Implement:

- Free plans.
- Professional plans.
- Business plans.
- Enterprise plans.
- Monthly and annual subscriptions.
- Trial periods.
- Feature entitlements.
- Usage limits.
- Seat-based pricing.
- Branch-based pricing.
- Add-on modules.
- Upgrade and downgrade workflows.
- Billing history.
- Subscription cancellation.
- Renewal reminders.
- Coupons.
- Tax handling.

Keep pricing configurable.

---

## 33. Business launch and go-to-market planning

Create a dedicated commercialization roadmap.

Include:

- Market research.
- Competitor analysis.
- Customer segmentation.
- Product positioning.
- Customer interviews.
- Hospital onboarding strategy.
- Doctor onboarding strategy.
- Pharmacy onboarding strategy.
- Laboratory onboarding strategy.
- Pilot customer acquisition.
- Partnership development.
- Pricing experiments.
- Website development.
- SEO strategy.
- App Store Optimization.
- Play Store publishing.
- Apple App Store publishing.
- Product demonstration environments.
- Sales presentations.
- Provider training.
- Customer support.
- Customer feedback.
- Referral programmes where permitted.
- Retention strategies.
- International expansion.
- Revenue forecasting.
- Operating cost forecasting.
- Break-even analysis.

Maintain a checklist for every commercialization activity.

Separate technical readiness, regulatory readiness, operational readiness and commercial readiness.

Do not invent customer traction, revenue, approvals or partnerships.

---

## 34. Quality engineering and testing

Implement automated testing throughout development.

Include:

- Unit tests.
- Integration tests.
- API tests.
- Contract tests.
- Database tests.
- End-to-end tests.
- Mobile application tests.
- Accessibility tests.
- Performance tests.
- Load tests.
- Security tests.
- Multi-tenant isolation tests.
- Permission tests.
- Payment reconciliation tests.
- Data migration tests.
- Backup restoration tests.
- AI safety tests.
- Clinical routing validation tests.

Use suitable tools such as JUnit, Testcontainers, Playwright and appropriate mobile testing frameworks.

Create realistic synthetic datasets for patients, doctors, hospitals, pharmacies, laboratories and other participants.

Test complete workflows from the perspective of every user role.

Ensure that all critical workflows have both positive and negative test scenarios.

---

## 35. Mandatory real-world exception handling

Explicitly implement and test scenarios including:

- Doctor cancels an appointment.
- Patient misses an appointment.
- Payment succeeds but booking fails.
- Payment webhook arrives multiple times.
- Medicine is unavailable.
- Prescription is rejected.
- Medicine batch is recalled.
- Diagnostic sample is rejected.
- Critical diagnostic result is not acknowledged.
- Hospital bed becomes unavailable.
- Patient is transferred between facilities.
- Patient is discharged with pending results.
- Caregiver access is revoked.
- Duplicate patient records are identified.
- Insurance authorization is rejected.
- Ambulance request is not confirmed.
- External integration becomes unavailable.
- AI service becomes unavailable.
- Internet connectivity is interrupted.
- Provider licence expires.
- Unauthorized record access is attempted.
- Refund or settlement fails.

Every exception must have clear status, ownership, recovery actions, notifications and audit history.

---

## 36. Documentation and project tracking

Create and continuously maintain:

- CLAUDE.md
- README.md
- PRODUCT_VISION.md
- MASTER_REQUIREMENTS.md
- ARCHITECTURE.md
- DATA_MODEL.md
- API_CATALOGUE.md
- SECURITY_ARCHITECTURE.md
- CLINICAL_SAFETY.md
- COMPLIANCE_MATRIX.md
- AI_GOVERNANCE.md
- INTEGRATION_REGISTER.md
- DEVELOPMENT_ROADMAP.md
- PROJECT_STATUS.md
- FEATURE_MATRIX.md
- TEST_REPORT.md
- KNOWN_ISSUES.md
- DEPLOYMENT_GUIDE.md
- USER_GUIDE.md
- MONETIZATION_STRATEGY.md
- GO_TO_MARKET_PLAN.md
- LAUNCH_CHECKLIST.md
- CHANGELOG.md

Additionally maintain a machine-readable project-status.json file containing:

- Project name.
- Current phase.
- Phase status.
- Implemented modules.
- Pending modules.
- Feature completion status.
- Acceptance criteria.
- Test results.
- Known issues.
- Blockers.
- External integration status.
- Required credentials.
- Technical debt.
- Regulatory readiness.
- Deployment readiness.
- Commercial readiness.
- Last updated timestamp.
- Relevant Git commit.
- Recommended next actions.

Update project status after every development session.

Calculate completion percentages from measurable acceptance criteria, not arbitrary estimates.

Ensure this information can be consumed by an external software project portfolio management application.

---

## 37. Development phases

### Phase 0 — Product architecture and foundation

Requirements clarification, domain modelling, architecture, data model, design system, security architecture, clinical safety boundaries, compliance assessment and development environment.

### Phase 1 — Identity and platform foundation

Authentication, authorization, multi-tenancy, user profiles, organization management, consent and audit framework.

### Phase 2 — Patient application

Patient profiles, family management, medical records, dashboards and healthcare timelines.

### Phase 3 — Healthcare discovery

Doctor and hospital directories, provider verification, location-based search, specialty explanations and transparent recommendations.

### Phase 4 — Doctor practice management

Appointments, schedules, clinical workspace, prescriptions, referrals and follow-ups.

### Phase 5 — Consultation platform

In-person, online and home consultations, notifications, payments and waiting lists.

### Phase 6 — Pharmacy ecosystem

Medicine catalogue, prescription fulfillment, pharmacy management, inventory, orders and delivery.

### Phase 7 — Diagnostics ecosystem

Test booking, sample collection, laboratory workflows, reports and escalation.

### Phase 8 — Hospital management

OPD, IPD, admissions, beds, nursing, operation theatres, discharge and hospital operations.

### Phase 9 — Emergency and ambulance services

Emergency mode, provider discovery, dispatch integrations and emergency coordination.

### Phase 10 — Therapy and home healthcare

Rehabilitation, AYUSH, home nursing, elderly care and equipment services.

### Phase 11 — Insurance and financial management

Claims, preauthorizations, billing, settlements and financial reporting.

### Phase 12 — Preventive healthcare

Wellness, vaccinations, screening reminders, health goals and approved device integrations.

### Phase 13 — Advanced AI capabilities

Safe healthcare navigation, documentation assistance, knowledge retrieval and operational intelligence.

Safety-critical emergency routing must already be available before this phase.

### Phase 14 — Mobile applications

Complete Android and iOS applications, native functionality, secure storage, push notifications and mobile testing.

Develop and validate core mobile experiences incrementally during earlier phases rather than postponing all mobile work.

### Phase 15 — Commercial SaaS platform

Subscriptions, entitlements, white-label configurations, onboarding, business analytics and monetization.

### Phase 16 — Security and production readiness

Security assessments, clinical validation, performance testing, compliance evidence, disaster recovery and deployment.

### Phase 17 — Pilot launch and commercialization

Pilot customer onboarding, feedback, operational validation, publishing, marketing and controlled expansion.

---

## 38. Definition of done for every phase

A phase is complete only when:

- Approved requirements are implemented.
- Frontend and backend are connected.
- Database migrations are available.
- Permissions are enforced.
- Error handling is implemented.
- Security controls are tested.
- Relevant accessibility requirements are met.
- Automated tests are executed.
- End-to-end workflows are demonstrated.
- Documentation is updated.
- Known limitations are disclosed.
- External integrations are accurately classified.
- Acceptance criteria are satisfied.
- I have reviewed the phase and approved continuation.

At the end of each phase, present:

1. What was implemented.
2. What was tested.
3. Test execution results.
4. Remaining issues.
5. Blockers.
6. Screenshots or demonstration instructions.
7. Security and compliance implications.
8. Updated completion status.
9. Recommended next phase.
10. Estimated remaining work.

Stop and wait for my approval.

---

## 39. Final product expectations

MediGuide must become a trustworthy, professionally designed, scalable and commercially sustainable healthcare ecosystem.

It should reduce fragmentation between healthcare participants and make healthcare navigation easier for ordinary people.

Patient safety, privacy, clinical accountability, reliability and accessibility must take priority over feature quantity and monetization.

Do not build a superficial prototype and call it a finished healthcare platform.

Build a strong foundation, implement complete workflows, validate them thoroughly and expand in controlled phases.

## 40. Start now

Begin by reviewing the repository and asking only the essential clarification questions.

Then prepare the proposed architecture, complete module breakdown, dependency matrix, database domain model, development roadmap, MVP recommendation, clinical safety strategy, estimated implementation effort and commercialization roadmap.

Do not start implementation until I approve Phase 0.
