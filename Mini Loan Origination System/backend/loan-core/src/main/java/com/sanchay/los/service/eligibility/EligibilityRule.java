package com.sanchay.los.service.eligibility;

import com.sanchay.los.model.RuleCheck;

import java.util.Optional;

/** One lending rule. Returns empty when the rule does not apply to this context. */
public interface EligibilityRule {
    String code();

    Optional<RuleCheck> evaluate(EligibilityContext ctx);
}
