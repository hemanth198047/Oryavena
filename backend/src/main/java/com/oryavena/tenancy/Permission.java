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
    LAB_VERIFY(true);

    private final boolean requiresMfa;

    Permission(boolean requiresMfa) {
        this.requiresMfa = requiresMfa;
    }

    public boolean requiresMfa() {
        return requiresMfa;
    }
}
