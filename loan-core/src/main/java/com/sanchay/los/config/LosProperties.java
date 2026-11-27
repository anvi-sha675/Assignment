package com.sanchay.los.config;

import com.sanchay.los.model.Product;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

// los.* settings
public final class LosProperties {
    private final Function<String, String> resolver;

    public LosProperties(Function<String, String> resolver) {
        this.resolver = Objects.requireNonNull(resolver);
    }

    public static LosProperties withOverrides(LosProperties base, Map<String, String> overrides) {
        return new LosProperties(key -> overrides.containsKey(key) ? overrides.get(key) : base.raw(key));
    }

    public String raw(String key) {
        return resolver.apply(key);
    }

    public String get(String key, String defaultValue) {
        String v = resolver.apply(key);
        return v == null || v.isBlank() ? defaultValue : v.trim();
    }

    public String require(String key) {
        String v = get(key, null);
        if (v == null) {
            throw new IllegalStateException("Missing required setting " + key);
        }
        return v;
    }

    public int getInt(String key, int defaultValue) {
        String v = get(key, null);
        return v == null ? defaultValue : Integer.parseInt(v);
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        String v = get(key, null);
        return v == null ? defaultValue : Boolean.parseBoolean(v);
    }

    public BigDecimal getDecimal(String key) {
        return new BigDecimal(require(key));
    }

    public String profile() {
        return get("los.profile", "dev").toLowerCase();
    }

    public boolean isDemo() {
        return "demo".equals(profile());
    }

    public boolean isProd() {
        return "prod".equals(profile());
    }

    public String brandName() {
        return get("los.brand.name", "Sanchay LOS");
    }

    public ZoneId zone() {
        return ZoneId.of(get("los.zone", "Asia/Kolkata"));
    }

    public String dbUrl() {
        return require("los.db.url");
    }

    public String dbUser() {
        return require("los.db.user");
    }

    public String dbPassword() {
        return get("los.db.password", "");
    }

    public int dbPoolSize() {
        return getInt("los.db.pool-size", 12);
    }

    public String verificationDbUrl() {
        return get("los.verification.db-url", null);
    }

    public Path documentsDir() {
        return Path.of(get("los.storage.documents-dir", "./data/documents"));
    }

    public Path exportsDir() {
        return Path.of(get("los.storage.exports-dir", "./data/exports"));
    }

    public boolean utilitiesEnabled() {
        return getBoolean("los.utilities.enabled", true);
    }

    public int corePushBatchSize() {
        return getInt("los.utilities.core-push-batch-size", 100);
    }

    public int corePushMaxBackoffSeconds() {
        return getInt("los.utilities.core-push-max-backoff-seconds", 300);
    }

    public String kycEncKey() {
        return get("los.security.kyc-enc-key", null);
    }

    public String adminBootstrapPassword() {
        return get("los.security.admin-bootstrap-password", null);
    }

    public String demoUserPassword() {
        return get("los.security.demo-user-password", null);
    }

    public int maxFailedLogins() {
        return getInt("los.security.max-failed-logins", 5);
    }

    public int lockoutMinutes() {
        return getInt("los.security.lockout-minutes", 15);
    }

    public int sessionIdleMinutes() {
        return Math.max(1, getInt("los.security.session-idle-minutes", 15));
    }

    public int sessionMaxHours() {
        return Math.max(1, getInt("los.security.session-max-hours", 8));
    }

    // demo profile only
    public boolean showDemoCredentials() {
        return isDemo() && getBoolean("los.security.show-demo-credentials", false);
    }

    public String productDefault(Product product, String key) {
        return require("los.products." + product.name() + "." + key);
    }
}
