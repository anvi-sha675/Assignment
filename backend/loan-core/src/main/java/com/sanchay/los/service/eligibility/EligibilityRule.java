package com.sanchay.los.service.eligibility;

import com.sanchay.los.model.RuleCheck;

import java.util.Optional;

public interface EligibilityRule {
    String code();

    Optional<RuleCheck> evaluate(EligibilityContext ctx);
}
