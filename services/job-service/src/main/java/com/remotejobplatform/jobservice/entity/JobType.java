package com.remotejobplatform.jobservice.entity;

public enum JobType {
    FULLTIME("fulltime"),
    PARTTIME("parttime"),
    FREELANCE("freelance"),
    CONTRACT("contract");

    private final String value;

    JobType(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    public static JobType fromValue(String value) {
        for (JobType type : values()) {
            if (type.value.equals(value)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown JobType: " + value);
    }
}