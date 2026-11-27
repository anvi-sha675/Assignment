package com.sanchay.los.model.input;

import java.time.LocalDate;

public record CustomerInput(
        String fullName,
        LocalDate dateOfBirth,
        String mobile,
        String email,
        String addressLine1,
        String addressLine2,
        String city,
        String state,
        String pinCode,
        String pan,
        String aadhaar) {
}
