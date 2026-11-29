package com.sanchay.los.web.controller;

import com.sanchay.los.config.LosProperties;
import com.sanchay.los.model.exception.BusinessRuleException;
import com.sanchay.los.service.AuditService;
import com.sanchay.los.service.BusinessClock;
import com.sanchay.los.verification.VerificationRunner;
import com.sanchay.los.web.security.CurrentUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Verification Center (demo profile, ADMIN): runs the scenarios against the isolated los_verify schema. */
@RestController
@RequestMapping("/api/v1/verification")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Verification Center (demo)")
public class VerificationController {
    private final LosProperties props;
    private final BusinessClock clock;
    private final AuditService audit;
    private final CurrentUser currentUser;
    private final Path evidenceDir;

    public VerificationController(LosProperties props, BusinessClock clock, AuditService audit, CurrentUser currentUser,
                                  @Value("${los.verification.evidence-dir:./docs/evidence}") String evidenceDir) {
        this.props = props;
        this.clock = clock;
        this.audit = audit;
        this.currentUser = currentUser;
        this.evidenceDir = Path.of(evidenceDir);
    }

    private void requireDemo() {
        if (!props.isDemo()) {
            throw new BusinessRuleException("VERIFICATION_DISABLED", "The Verification Center is only available in the demo profile");
        }
    }

    @GetMapping("/scenarios")
    public List<VerificationRunner.Scenario> scenarios() {
        requireDemo();
        return VerificationRunner.catalogue();
    }

    @PostMapping("/run")
    public Map<String, Object> run(@RequestParam(required = false) String scenario, HttpServletRequest request) {
        requireDemo();
        VerificationRunner runner = new VerificationRunner(props, props.exportsDir().resolve("verification"));
        var results = runner.run(scenario);
        Path evidence = VerificationRunner.writeEvidence(results, evidenceDir, clock.systemNow(), props.brandName());
        long passed = results.stream().filter(VerificationRunner.ScenarioResult::passed).count();
        audit.record(AuditService.VERIFICATION_RUN, currentUser.context(request), "verification/" + (scenario == null ? "ALL" : scenario),
                passed + "/" + results.size() + " passed; evidence " + evidence.getFileName(), passed == results.size());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("results", results);
        m.put("passed", passed);
        m.put("total", results.size());
        m.put("evidenceFile", evidence.getFileName().toString());
        m.put("schema", runner.verificationUrl().replaceAll("\\?.*$", "").replaceAll("^.*/", ""));
        return m;
    }
}
