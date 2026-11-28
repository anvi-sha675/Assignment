package com.sanchay.los.dao;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ReportDefinitionsTest {

    @Test
    void reportsSqlDefinesTheSixReports() {
        ReportDao dao = new ReportDao();
        assertThat(dao.definitions().keySet()).containsExactly("R1_APPLICATION_REGISTER", "R2A_PRODUCT_PIPELINE",
                "R2B_BRANCH_PIPELINE", "R3A_DISBURSEMENT_SUMMARY", "R3B_BRANCH_DISBURSEMENT", "R4_OVERDUE_REVIEWS",
                "R5_CUSTOMERS_WITHOUT_DISBURSEMENT", "R6_REPEAT_APPLICANTS");
        dao.definitions().values().forEach(d -> {
            long placeholders = d.sql().chars().filter(ch -> ch == '?').count();
            assertThat(placeholders).as(d.code() + " placeholders vs @PARAMS").isEqualTo(d.params().size());
            assertThat(d.sql()).doesNotContain(";");
        });
        assertThat(dao.definition("R5_CUSTOMERS_WITHOUT_DISBURSEMENT").sql()).contains("NOT EXISTS");
        assertThat(dao.definition("R6_REPEAT_APPLICANTS").sql()).contains("HAVING COUNT(*) > 1");
    }

    @Test
    void sortIsWhitelisted() {
        ReportDao dao = new ReportDao();
        var r1 = dao.definition("R1_APPLICATION_REGISTER");
        assertThat(dao.resolveSql(r1, "customerName", false)).contains("ORDER BY cu.full_name ASC");
        assertThat(dao.resolveSql(r1, "1; DROP TABLE customer", true)).contains("ORDER BY la.submitted_at DESC")
                .doesNotContain("DROP");
    }

    @Test
    void schemaFilesInSync() throws Exception {
        Path root = Path.of("..").toAbsolutePath().normalize();
        String flyway = Files.readString(root.resolve("loan-core/src/main/resources/db/migration/V1__schema.sql"));
        String standalone = Files.readString(root.resolve("sql/schema.sql"));
        assertThat(standalone).as("sql/schema.sql must equal Flyway V1").isEqualTo(flyway);
        String v3 = Files.readString(root.resolve("loan-core/src/main/resources/db/demo/V3__demo_data.sql"));
        String seed = Files.readString(root.resolve("scripts/demo-seed.sql"));
        assertThat(seed).as("scripts/demo-seed.sql must equal Flyway V3").isEqualTo(v3);
    }
}
