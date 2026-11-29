package com.sanchay.los.verification;

import com.sanchay.los.config.LosProperties;
import com.sanchay.los.config.LosPropertiesLoader;
import com.sanchay.los.support.IntegrationTestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The Verification Center scenarios all pass on an isolated, freshly reset schema. */
class VerificationRunnerTest extends IntegrationTestBase {

    @Test
    void allScenariosPassAndEvidenceIsWritten(@TempDir Path tmp) throws Exception {
        String[] db = database();
        LosProperties props = LosProperties.withOverrides(LosPropertiesLoader.load(), Map.of(
                "los.db.url", db[0], "los.db.user", db[1], "los.db.password", db[2],
                // in CI the test user only owns one schema; the runner resets it, which is fine between test classes
                "los.verification.db-url", db[0]));
        VerificationRunner runner = new VerificationRunner(props, tmp);
        List<VerificationRunner.ScenarioResult> results = runner.run(null);
        assertThat(results).hasSize(VerificationRunner.catalogue().size()).hasSizeGreaterThanOrEqualTo(14);
        assertThat(results).allSatisfy(r -> assertThat(r.passed()).as(r.id() + " " + r.title() + " " + r.actual() + " " + r.error()).isTrue());
        Path html = VerificationRunner.writeEvidence(results, tmp.resolve("evidence"), LocalDateTime.of(2026, 11, 26, 10, 0), "Sanchay LOS");
        assertThat(Files.readString(html)).contains("14 / 14 scenarios passed");
        assertThat(runner.run("S04")).singleElement().satisfies(r -> assertThat(r.passed()).isTrue());
        // re-create this class's schema for any later use
        resetCoreAfterVerification();
    }

    private void resetCoreAfterVerification() {
        core.close();
        String[] db = database();
        core = new com.sanchay.los.config.CoreContext(core.props(), clock(), db[0], true);
    }

    @Test
    void derivesIsolatedSchemaUrl() {
        LosProperties props = LosProperties.withOverrides(LosPropertiesLoader.load(), Map.of(
                "los.db.url", "jdbc:mysql://db:3306/los?useSSL=false", "los.verification.db-url", ""));
        assertThat(new VerificationRunner(props, Path.of(".")).verificationUrl()).isEqualTo("jdbc:mysql://db:3306/los_verify?useSSL=false");
    }
}
