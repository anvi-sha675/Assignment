package com.sanchay.los.utility;

import com.sanchay.los.utility.scheduler.OverdueReviewUtility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UtilityHelpersTest {

    @Test
    void csvIsRfc4180WithBom(@TempDir Path dir) throws Exception {
        Path out = CsvWriter.writeAtomically(dir.resolve("x.csv"), List.of("A", "B"),
                List.of(List.of("plain", "has,comma"), List.of("has \"quote\"", "line\nbreak"), List.of("=SUM(A1)", "-1,000.00")));
        byte[] bytes = Files.readAllBytes(out);
        assertThat(Arrays.copyOf(bytes, 3)).containsExactly(0xEF, 0xBB, 0xBF);
        String text = new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        assertThat(text).isEqualTo("A,B\r\nplain,\"has,comma\"\r\n\"has \"\"quote\"\"\",\"line\nbreak\"\r\n'=SUM(A1),\"-1,000.00\"\r\n");
        try (var files = Files.list(dir)) {
            assertThat(files).hasSize(1);
        }
    }

    @Test
    void csvStreams() throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        CsvWriter.write(bos, List.of("H"), List.of());
        assertThat(bos.toByteArray()).hasSize(3 + 3);
    }

    @Test
    void masking() {
        assertThat(PiiMasker.mobile("9876543210")).isEqualTo("98XXXXXX10");
        assertThat(PiiMasker.pan("ABCDE1234F")).isEqualTo("XXXXXX234F");
        assertThat(PiiMasker.aadhaarFromLast4("1234")).isEqualTo("XXXX XXXX 1234");
        assertThat(PiiMasker.email("aarav@example.in")).isEqualTo("a****@example.in");
        assertThat(PiiMasker.kycSummary("ABCDE1234F", "1234")).isEqualTo("PAN XXXXXX234F | AADHAAR XXXX XXXX 1234");
        assertThat(PiiMasker.kycSummary(null, null)).isEqualTo("KYC PENDING");
    }

    @Test
    void aesGcmRoundTripAndTamperDetection() {
        KycCrypto crypto = KycCrypto.developmentKey();
        byte[] a = crypto.encrypt("234567890124");
        byte[] b = crypto.encrypt("234567890124");
        assertThat(a).isNotEqualTo(b);
        assertThat(crypto.decrypt(a)).isEqualTo("234567890124");
        assertThat(crypto.fingerprint("234567890124")).hasSize(64).isEqualTo(crypto.fingerprint("234567890124"));
        a[a.length - 1] ^= 1;
        assertThatThrownBy(() -> crypto.decrypt(a)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> KycCrypto.fromBase64("short")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void verhoeff() {
        String base = "23456789012";
        String full = base + Verhoeff.checkDigit(base);
        assertThat(Verhoeff.isValidAadhaar(full)).isTrue();
        assertThat(Verhoeff.isValidAadhaar(base + ((Verhoeff.checkDigit(base) + 1) % 10))).isFalse();
        assertThat(Verhoeff.isValidAadhaar("123456789012")).isFalse();
    }

    @Test
    void references() {
        String ref = ReferenceGenerator.disbursementReference(LocalDate.of(2026, 11, 26), "BR001");
        assertThat(ref).matches("^DSB-20261126-BR001-[A-Z2-7]{6}$");
        assertThat(ReferenceGenerator.isValidFormat(ref)).isTrue();
        assertThat(ReferenceGenerator.isValidFormat("../etc")).isFalse();
    }

    @Test
    void overdueDayCalculation() {
        LocalDate bd = LocalDate.of(2026, 10, 26);
        long three = OverdueReviewUtility.daysWaiting(LocalDateTime.of(2026, 10, 23, 23, 59), bd);
        long two = OverdueReviewUtility.daysWaiting(LocalDateTime.of(2026, 10, 24, 0, 1), bd);
        assertThat(three).isEqualTo(3);
        assertThat(two).isEqualTo(2);
        assertThat(OverdueReviewUtility.isOverdue(three, 2)).isTrue();
        assertThat(OverdueReviewUtility.isOverdue(two, 2)).isFalse();
    }
}
