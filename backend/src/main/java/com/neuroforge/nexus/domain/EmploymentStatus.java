package com.neuroforge.nexus.domain;

public enum EmploymentStatus {
    ACTIVE,
    IN_NOTICE_PERIOD,
    NOT_EMPLOYED;

    public boolean canTransitionTo(EmploymentStatus next) {
        return (this == ACTIVE && next == IN_NOTICE_PERIOD)
                || (this == IN_NOTICE_PERIOD && next == NOT_EMPLOYED);
    }
}
