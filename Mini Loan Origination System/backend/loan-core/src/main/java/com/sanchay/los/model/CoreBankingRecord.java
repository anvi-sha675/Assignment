package com.sanchay.los.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** Row of NG_CORE_BANKING. KYC details are stored masked. */
public record CoreBankingRecord(
        long coreId,
        long customerId,
        String customerCode,
        long applicationId,
        String applicationNumber,
        String customerName,
        String address,
        LocalDate dateOfBirth,
        String kycDetails,
        BigDecimal approvedAmount,
        BigDecimal disbursedAmount,
        LocalDate disbursedDate,
        String disbursementReference,
        LocalDateTime pushedAt) {
}
