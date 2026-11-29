package com.sanchay.los.model;

/** Where in the pipeline an application was rejected (drives the red branch of the stage tracker). */
public enum RejectionStage {
    SUBMISSION, UNDER_REVIEW, CREDIT_APPROVAL
}
