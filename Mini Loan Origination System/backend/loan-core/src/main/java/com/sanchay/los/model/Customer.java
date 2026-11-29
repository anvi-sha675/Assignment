package com.sanchay.los.model;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Period;
import java.util.StringJoiner;

/**
 * Customer master record. Aadhaar is never held in clear text: only the last 4 digits,
 * the AES-GCM ciphertext and a keyed hash (for uniqueness) are stored.
 */
public final class Customer {
    private long customerId;
    private String customerCode;
    private String fullName;
    private LocalDate dateOfBirth;
    private String mobile;
    private String email;
    private String addressLine1;
    private String addressLine2;
    private String city;
    private String state;
    private String pinCode;
    private String pan;
    private String aadhaarLast4;
    private byte[] aadhaarEnc;
    private String aadhaarHash;
    private KycStatus kycStatus = KycStatus.PENDING;
    private LocalDateTime createdAt;
    private String createdBy;
    private LocalDateTime updatedAt;
    private String updatedBy;
    private int version;

    public int ageOn(LocalDate businessDate) {
        return Period.between(dateOfBirth, businessDate).getYears();
    }

    /** Single-line postal address used in documents and NG_CORE_BANKING. */
    public String formattedAddress() {
        StringJoiner j = new StringJoiner(", ");
        j.add(addressLine1);
        if (addressLine2 != null && !addressLine2.isBlank()) {
            j.add(addressLine2);
        }
        j.add(city);
        j.add(state + " - " + pinCode);
        return j.toString();
    }

    public long getCustomerId() { return customerId; }
    public void setCustomerId(long customerId) { this.customerId = customerId; }
    public String getCustomerCode() { return customerCode; }
    public void setCustomerCode(String customerCode) { this.customerCode = customerCode; }
    public String getFullName() { return fullName; }
    public void setFullName(String fullName) { this.fullName = fullName; }
    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }
    public String getMobile() { return mobile; }
    public void setMobile(String mobile) { this.mobile = mobile; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getAddressLine1() { return addressLine1; }
    public void setAddressLine1(String addressLine1) { this.addressLine1 = addressLine1; }
    public String getAddressLine2() { return addressLine2; }
    public void setAddressLine2(String addressLine2) { this.addressLine2 = addressLine2; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getPinCode() { return pinCode; }
    public void setPinCode(String pinCode) { this.pinCode = pinCode; }
    public String getPan() { return pan; }
    public void setPan(String pan) { this.pan = pan; }
    public String getAadhaarLast4() { return aadhaarLast4; }
    public void setAadhaarLast4(String aadhaarLast4) { this.aadhaarLast4 = aadhaarLast4; }
    public byte[] getAadhaarEnc() { return aadhaarEnc == null ? null : aadhaarEnc.clone(); }
    public void setAadhaarEnc(byte[] aadhaarEnc) { this.aadhaarEnc = aadhaarEnc == null ? null : aadhaarEnc.clone(); }
    public String getAadhaarHash() { return aadhaarHash; }
    public void setAadhaarHash(String aadhaarHash) { this.aadhaarHash = aadhaarHash; }
    public KycStatus getKycStatus() { return kycStatus; }
    public void setKycStatus(KycStatus kycStatus) { this.kycStatus = kycStatus; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public String getUpdatedBy() { return updatedBy; }
    public void setUpdatedBy(String updatedBy) { this.updatedBy = updatedBy; }
    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }
}
