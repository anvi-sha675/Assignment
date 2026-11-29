package com.sanchay.los.web.dto;

import com.sanchay.los.model.Product;
import com.sanchay.los.model.Role;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

/** Request bodies. Bean Validation is the second of three validation layers (UI, DTO, service). */
public final class Requests {

    private Requests() {
    }

    public record Login(@NotBlank @Size(max = 30) String userCode, @NotBlank @Size(max = 72) String password) {
    }

    public record ChangePassword(@NotBlank String currentPassword, @NotBlank @Size(min = 10, max = 72) String newPassword) {
    }

    public record CustomerRequest(
            @NotBlank @Size(min = 2, max = 120) String fullName,
            @NotNull @Past LocalDate dateOfBirth,
            @NotBlank @Pattern(regexp = "^[6-9][0-9]{9}$", message = "Mobile must be exactly 10 digits and start with 6-9") String mobile,
            @Size(max = 160) String email,
            @NotBlank @Size(max = 150) String addressLine1,
            @Size(max = 150) String addressLine2,
            @NotBlank @Size(max = 60) String city,
            @NotBlank @Size(max = 60) String state,
            @NotBlank @Pattern(regexp = "^[1-9][0-9]{5}$", message = "PIN code must be 6 digits") String pinCode,
            @Size(max = 10) String pan,
            @Size(max = 14) String aadhaar,
            Integer version) {
    }

    public record ApplicationRequest(
            @NotNull Long customerId,
            @NotNull Product product,
            @NotBlank String branchCode,
            @NotNull @Digits(integer = 13, fraction = 2, message = "At most 2 decimal places") BigDecimal requestedAmount,
            @NotNull Integer tenureMonths,
            @NotNull @Digits(integer = 13, fraction = 2, message = "At most 2 decimal places") BigDecimal monthlyIncome,
            @PositiveOrZero @Digits(integer = 13, fraction = 2, message = "At most 2 decimal places") BigDecimal existingMonthlyObligations,
            @Size(max = 120) String coBorrowerName,
            @Size(max = 40) String coBorrowerRelation,
            Integer version) {
    }

    public record CalculatorRequest(Product product, BigDecimal requestedAmount, Integer tenureMonths, BigDecimal monthlyIncome,
                                    BigDecimal existingMonthlyObligations, Boolean hasCoBorrower, Long customerId,
                                    LocalDate dateOfBirth) {
    }

    /** decision = APPROVE or REJECT; reason required (10+ chars) for REJECT. */
    public record Decision(@NotBlank @Pattern(regexp = "APPROVE|REJECT", message = "decision must be APPROVE or REJECT") String decision,
                           @Size(max = 500) String reason) {
    }

    public record Disburse(BigDecimal amount, @Size(max = 40) String reference, @Size(max = 4) String confirmLast4) {
    }

    public record ProductRules(@NotNull BigDecimal minAmount, @NotNull BigDecimal maxAmount, @NotNull Integer minTenureMonths,
                               @NotNull Integer maxTenureMonths, @NotNull BigDecimal minMonthlyIncome,
                               @NotNull BigDecimal annualInterestRate, @NotNull BigDecimal maxFoirPercent,
                               @NotNull Boolean coBorrowerAllowed, @NotNull Integer minAgeYears, @NotNull Integer maxAgeYears,
                               @NotBlank @Size(min = 10, max = 300) String changeReason) {
    }

    public record BusinessDate(@NotNull LocalDate businessDate) {
    }

    public record Schedule(@NotBlank String overdueRunTime, @NotNull Integer corePushIntervalSeconds) {
    }

    public record UserRequest(@Size(max = 30) String userCode, @NotBlank @Size(max = 120) String fullName, String branchCode,
                              @NotEmpty Set<Role> roles, Boolean active, @Size(max = 72) String temporaryPassword,
                              Integer version) {
    }

    public record ResetPassword(@NotBlank @Size(min = 10, max = 72) String temporaryPassword) {
    }

    public record FaultInjection(@NotBlank @Pattern(regexp = "DISBURSEMENT|SUBMISSION|CORE_PUSH|NONE") String point) {
    }
}
