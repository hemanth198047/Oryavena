package com.oryavena.tenancy;

import java.util.Set;

import static com.oryavena.tenancy.Permission.*;

/** Deny by default. Administrative roles grant no access to clinical records. */
public enum Role {
    ORG_ADMIN(Set.of(ORG_READ, ORG_MANAGE, BRANCH_MANAGE, MEMBER_READ, MEMBER_MANAGE, AUDIT_READ, FACILITY_MANAGE, PHARMACY, LAB_CATALOGUE,
            HOSPITAL_SETUP, HOSPITAL_DESK, HOSPITAL_BILLING,
            FLEET, DISPATCH, CARE_MANAGE, CARE_DESK)),
    BRANCH_ADMIN(Set.of(ORG_READ, MEMBER_READ, MEMBER_MANAGE, PHARMACY, LAB_CATALOGUE,
            HOSPITAL_SETUP, HOSPITAL_DESK, HOSPITAL_BILLING,
            FLEET, DISPATCH, CARE_MANAGE, CARE_DESK)),
    DOCTOR(Set.of(ORG_READ)),
    NURSE(Set.of(ORG_READ, HOSPITAL_DESK, WARD_CARE)),
    THERAPIST(Set.of(ORG_READ, CARE_WORK)),
    CARE_WORKER(Set.of(ORG_READ, CARE_WORK)),
    RECEPTIONIST(Set.of(ORG_READ, HOSPITAL_DESK, CARE_DESK)),
    PHARMACIST(Set.of(ORG_READ, PHARMACY, DISPENSE)),
    LAB_TECHNICIAN(Set.of(ORG_READ, LAB_WORK)),
    /** Pathologist or radiologist who signs reports out. */
    DIAGNOSTIC_SIGNATORY(Set.of(ORG_READ, LAB_CATALOGUE, LAB_WORK, LAB_VERIFY)),
    BILLING(Set.of(ORG_READ, HOSPITAL_BILLING)),
    AMBULANCE_DISPATCHER(Set.of(ORG_READ, DISPATCH)),
    AMBULANCE_CREW(Set.of(ORG_READ, AMBULANCE_CREW_WORK));

    private final Set<Permission> permissions;

    Role(Set<Permission> permissions) {
        this.permissions = permissions;
    }

    public boolean has(Permission p) {
        return permissions.contains(p);
    }

    public boolean administrative() {
        return this == ORG_ADMIN || this == BRANCH_ADMIN;
    }
}
