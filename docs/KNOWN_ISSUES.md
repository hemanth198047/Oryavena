# Known limitations (24 December 2026)

Release blockers for any real user:
- No SMS or email provider. Without the development log sender, registration and password reset cannot complete.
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

Scaling: rate limiting is per instance, documents are on local disk, and there is one encryption key with no rotation.
