package com.sanchay.los.config;

import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Loads los.yml from the classpath for the console application (the web app reads the same file
 * through Spring). Supports ${ENV_VAR:default} placeholders. Any key can also be overridden by a
 * JVM system property with the same name, e.g. -Dlos.profile=demo.
 */
public final class LosPropertiesLoader {
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([A-Za-z0-9_.]+)(?::([^}]*))?}");

    private LosPropertiesLoader() {
    }

    public static LosProperties load() {
        Map<String, String> flat = new LinkedHashMap<>();
        try (InputStream in = LosPropertiesLoader.class.getResourceAsStream("/los.yml")) {
            if (in == null) {
                throw new IllegalStateException("los.yml not found on classpath");
            }
            Map<String, Object> root = new Yaml().load(in);
            flatten("", root, flat);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        flat.replaceAll((k, v) -> resolve(v));
        return new LosProperties(key -> {
            String sys = System.getProperty(key);
            return sys != null ? sys : flat.get(key);
        });
    }

    @SuppressWarnings("unchecked")
    private static void flatten(String prefix, Map<String, Object> node, Map<String, String> out) {
        for (Map.Entry<String, Object> e : node.entrySet()) {
            String key = prefix.isEmpty() ? e.getKey() : prefix + "." + e.getKey();
            Object v = e.getValue();
            if (v instanceof Map<?, ?> m) {
                flatten(key, (Map<String, Object>) m, out);
            } else {
                out.put(key, v == null ? null : String.valueOf(v));
            }
        }
    }

    static String resolve(String value) {
        if (value == null) {
            return null;
        }
        Matcher m = PLACEHOLDER.matcher(value);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String env = System.getenv(m.group(1));
            if (env == null) {
                env = System.getProperty(m.group(1));
            }
            String replacement = env != null ? env : (m.group(2) != null ? m.group(2) : "");
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }
}
