package com.oryavena.tenancy;

public enum Permission {
    ORG_READ(false), ORG_MANAGE(true), BRANCH_MANAGE(true), MEMBER_READ(false), MEMBER_MANAGE(true), AUDIT_READ(true), FACILITY_MANAGE(true),
    /** Catalogue and stock. */
    PHARMACY(true),
    /** Handing medicines to patients: pharmacists only. */
    DISPENSE(true),
    LAB_CATALOGUE(true),
    /** Samples and result entry. */
    LAB_WORK(true),
    /** Releasing reports. */
    LAB_VERIFY(true),
    HOSPITAL_SETUP(true),
    /** Registration, admissions and beds. */
    HOSPITAL_DESK(true),
    HOSPITAL_BILLING(true),
    /** A nurse's assigned patients. */
    WARD_CARE(true),
    /** Ambulance vehicles and their crew. */
    FLEET(true),
    DISPATCH(true),
    AMBULANCE_CREW_WORK(true),
    /** Packages, home services, equipment catalogue and refunds. */
    CARE_MANAGE(true),
    /** Bookings, assignments, deliveries and payments received. */
    CARE_DESK(true),
    /** A therapist's or care worker's own assignments. */
    CARE_WORK(true);

    private final boolean requiresMfa;

    Permission(boolean requiresMfa) {
        this.requiresMfa = requiresMfa;
    }

    public boolean requiresMfa() {
        return requiresMfa;
    }
}
