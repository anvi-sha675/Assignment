package com.sanchay.los.service;

import com.sanchay.los.dao.DashboardDao;
import com.sanchay.los.dao.HistoryDao;
import com.sanchay.los.dao.TransactionManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Dashboard data. Every figure is a live query; nothing is hard-coded. */
public class DashboardService {
    private final TransactionManager tx;
    private final DashboardDao dao;
    private final HistoryDao history;
    private final BusinessClock clock;
    private final SystemSettingsService settings;

    public record Dashboard(LocalDate businessDate, List<DashboardDao.StageCount> pipeline,
                            Map<String, List<DashboardDao.AttentionItem>> attention,
                            List<DashboardDao.DailyPoint> trend, List<DashboardDao.NamedCount> funnel,
                            List<DashboardDao.NamedCount> rejectionReasons, List<HistoryDao.ActivityRow> activity) {
    }

    public DashboardService(TransactionManager tx, DashboardDao dao, HistoryDao history, BusinessClock clock,
                            SystemSettingsService settings) {
        this.tx = tx;
        this.dao = dao;
        this.history = history;
        this.clock = clock;
        this.settings = settings;
    }

    public Dashboard load() {
        LocalDate today = clock.today();
        int threshold = settings.overdueThresholdDays();
        return tx.read(c -> {
            Map<String, List<DashboardDao.AttentionItem>> attention = new LinkedHashMap<>();
            attention.put("overdueReviews", dao.overdueReviews(c, today, threshold, 8));
            attention.put("creditApprovalsPending", dao.creditApprovalsPending(c, today, 8));
            attention.put("approvedNotDisbursed", dao.approvedNotDisbursed(c, today, 8));
            attention.put("corePushFailures", dao.corePushFailures(c, 8));
            LocalDate from = today.minusDays(29);
            List<DashboardDao.DailyPoint> raw = dao.disbursementTrend(c, from, today);
            Map<LocalDate, DashboardDao.DailyPoint> byDay = new LinkedHashMap<>();
            raw.forEach(p -> byDay.put(p.day(), p));
            List<DashboardDao.DailyPoint> trend = new ArrayList<>();
            for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
                trend.add(byDay.getOrDefault(d, new DashboardDao.DailyPoint(d, 0, BigDecimal.ZERO.setScale(2))));
            }
            return new Dashboard(today, dao.pipeline(c), attention, trend, dao.funnel(c), dao.topRejectionReasons(c, 6),
                    history.recent(c, 12));
        });
    }
}
