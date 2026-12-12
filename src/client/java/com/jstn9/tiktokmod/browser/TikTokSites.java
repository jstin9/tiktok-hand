package com.jstn9.tiktokmod.browser;

import com.google.gson.JsonObject;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

final class TikTokSites {
    private static final Set<String> CONTENT = Set.of("tiktokcdn.com", "tiktokcdn-us.com",
            "tiktokcdn-eu.com", "tiktokv.com", "tiktokv.us", "tiktokv.eu", "tiktokstatic.com",
            "ttwstatic.com", "ttlivecdn.com", "byteoversea.com", "ibyteimg.com",
            "ibytedtos.com", "byteimg.com", "bytefcdn-oversea.com", "bytedapm.com",
            "ttwid.com", "muscdn.com", "tiktokw.us", "tiktokw.eu");

    static List<JsonObject> chromeNetworkRules() {
        var rules = new ArrayList<JsonObject>();
        var domains = new ArrayList<>(CONTENT);
        domains.add("tiktok.com");
        for (String domain : domains) {
            for (String host : List.of(domain, "*." + domain)) {
                rules.add(ChromeConnection.args("urlPattern", "https://" + host + ":443/*", "block", false));
            }
        }
        // Only the site's own hosts may open secure sockets, including during sign-in.
        for (String host : List.of("tiktok.com", "*.tiktok.com")) {
            rules.add(ChromeConnection.args("urlPattern", "wss://" + host + ":443/*", "block", false));
        }
        for (String scheme : List.of("https", "http", "wss", "ws", "ftp")) {
            rules.add(ChromeConnection.args("urlPattern", scheme + "://*:*/*", "block", true));
        }
        rules.add(ChromeConnection.args("urlPattern", "file://*/*", "block", true));
        return rules;
    }

    static boolean allowed(String url, boolean main) {
        if (url == null) return false;
        if (!main && (url.equals("about:blank") || url.startsWith("data:"))) return true;
        if (!main && url.startsWith("blob:")) return allowed(url.substring(5), true);
        try {
            URI uri = URI.create(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 443)) return false;
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            if (domain(host, "tiktok.com")) return true;
            if (!main) {
                for (String d : CONTENT) {
                    if (domain(host, d)) return true;
                }
            }
            return false;
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    static boolean isCookieDomainAllowed(String domain) {
        if (domain == null || domain.isEmpty()) return false;
        String host = domain.startsWith(".") ? domain.substring(1) : domain;
        host = host.toLowerCase(Locale.ROOT);
        if (domain(host, "tiktok.com")) return true;
        for (String d : CONTENT) {
            if (domain(host, d)) return true;
        }
        return false;
    }

    private static boolean domain(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }
    private TikTokSites() {}
}
