package com.sanchay.los.service;

import com.sanchay.los.dao.AlertDao;
import com.sanchay.los.dao.CoreBankingDao;
import com.sanchay.los.dao.TransactionManager;
import com.sanchay.los.model.CoreBankingRecord;
import com.sanchay.los.model.PageResult;
import com.sanchay.los.model.ReconciliationReport;
import com.sanchay.los.model.RequestContext;
import com.sanchay.los.model.Role;
import com.sanchay.los.model.SystemAlert;
import com.sanchay.los.model.exception.NotFoundException;

import java.util.List;
import java.util.Optional;

/**
 * Proves the CoreDataPush is complete and exact: disbursed vs pushed vs missing vs duplicates vs
 * amount mismatches vs stuck. Also exposes NG_CORE_BANKING rows and the alerts list.
 */
public class ReconciliationService {
    private final TransactionManager tx;
    private final CoreBankingDao core;
    private final AlertDao alerts;
    private final BusinessClock clock;

    public ReconciliationService(TransactionManager tx, CoreBankingDao core, AlertDao alerts, BusinessClock clock) {
        this.tx = tx;
        this.core = core;
        this.alerts = alerts;
        this.clock = clock;
    }

    public ReconciliationReport reconcile() {
        return tx.read(c -> {
            var notInCore = core.findNotInCore(c);
            var missing = notInCore.stream().filter(m -> "EXIT".equals(m.status())).toList();
            long pending = notInCore.size() - missing.size();
            var mismatches = core.findAmountMismatches(c);
            return new ReconciliationReport(core.countDisbursedOrLater(c), core.count(c), core.countExitedWithCore(c),
                    pending, missing.size(), core.countDuplicates(c), mismatches.size(), core.sumDisbursed(c),
                    core.sumCore(c), core.findStuck(c), missing, mismatches);
        });
    }

    public PageResult<CoreBankingRecord> coreRecords(int page, int size) {
        return tx.read(c -> core.list(c, Math.max(0, page), CustomerService.clampSize(size)));
    }

    public Optional<CoreBankingRecord> coreRecord(long applicationId) {
        return tx.read(c -> core.findByApplication(c, applicationId));
    }

    public List<SystemAlert> alerts(int limit) {
        return tx.read(c -> alerts.findAll(c, Math.min(Math.max(limit, 1), 500)));
    }

    public List<SystemAlert> alertsFor(long applicationId) {
        return tx.read(c -> alerts.findByApplication(c, applicationId));
    }

    public void acknowledgeAlert(long alertId, RequestContext ctx) {
        Access.requireAny(ctx, Role.REVIEWER, Role.ADMIN);
        int rows = tx.inTransaction(t -> alerts.acknowledge(t.connection(), alertId, ctx.userCode(), clock.now()));
        if (rows == 0) {
            throw new NotFoundException("Alert " + alertId + " not found or already acknowledged");
        }
    }
}
