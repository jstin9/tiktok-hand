package com.jstn9.tiktokmod.browser;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Runs outside Minecraft. Opens a visible Chrome window connected over CDP pipes using an isolated temporary
 * login profile, watches for TikTok authentication cookies, transfers them over stdout in memory, and closes
 * Chrome cleanly on every platform (Windows, Linux, macOS).
 */
public final class ChromeLoginSession {
    public static final int COOKIE_MAGIC = 0x5454434B; // "TTCK"
    private static final String LOGIN_URL = "https://www.tiktok.com/login";
    private static final long POLL_MS = 600L;
    private static final long SETTLE_AFTER_AUTH_NS = 2_000_000_000L;
    private static final Set<String> VALID_SAME_SITE = Set.of("Strict", "Lax", "None");

    private ChromeLoginSession() {}

    public static void main(String[] args) {
        if (args.length < 2) {
            System.err.println("Usage: ChromeLoginSession <login-profile> <chrome-binary>");
            System.exit(1);
        }
        String profile = args[0];
        String binary = args[1];
        CountDownLatch stopped = new CountDownLatch(1);
        Thread.startVirtualThread(() -> {
            try {
                while (System.in.read() != -1) { /* Wait for parent cancel/EOF. */ }
            } catch (IOException ignored) { /* Parent closed stdin. */ }
            stopped.countDown();
        });

        JsonArray captured = null;
        try (var connection = ChromeConnection.openVisibleWindow(binary, profile, LOGIN_URL, stopped::countDown)) {
            boolean sawPage = false;
            long authDetectedNs = 0;
            long startupDeadline = System.nanoTime() + 20_000_000_000L;

            while (stopped.getCount() > 0) {
                JsonObject targets;
                try {
                    targets = connection.call(null, "Target.getTargets", new JsonObject());
                } catch (IllegalStateException error) {
                    if (stopped.getCount() == 0 || sawPage) break;
                    if (System.nanoTime() >= startupDeadline) {
                        System.err.println("Login Chrome did not become ready: " + error.getMessage());
                        System.exit(1);
                    }
                    stopped.await(250, TimeUnit.MILLISECONDS);
                    continue;
                }

                int pageCount = countPages(targets);
                if (pageCount > 0) sawPage = true;

                JsonArray rawCookies = fetchCookies(connection);
                if (rawCookies != null && hasTikTokAuth(rawCookies)) {
                    JsonArray sanitized = extractTikTokCookies(rawCookies);
                    if (!sanitized.isEmpty()) {
                        captured = sanitized;
                        if (authDetectedNs == 0) {
                            authDetectedNs = System.nanoTime();
                            System.err.println("Detected TikTok auth cookies (" + sanitized.size() + "); waiting briefly to settle");
                        }
                    }
                }

                if (authDetectedNs != 0 && (System.nanoTime() - authDetectedNs >= SETTLE_AFTER_AUTH_NS || pageCount == 0)) {
                    break;
                }
                if (sawPage && pageCount == 0) {
                    System.err.println("Login Chrome window closed by user");
                    break;
                }
                stopped.await(POLL_MS, TimeUnit.MILLISECONDS);
            }

            if (captured != null && !captured.isEmpty()) {
                writeCookies(captured);
                System.err.println("Exported " + captured.size() + " TikTok cookies to phone browser");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (Exception failure) {
            System.err.println("Chrome login session failed: " + failure.getMessage());
            System.exit(1);
        }
        System.exit(0);
    }

    private static int countPages(JsonObject targets) {
        if (targets == null || !targets.has("targetInfos")) return 0;
        int count = 0;
        for (JsonElement entry : targets.getAsJsonArray("targetInfos")) {
            JsonObject info = entry.getAsJsonObject();
            if ("page".equals(str(info, "type"))) count++;
        }
        return count;
    }

    private static JsonArray fetchCookies(ChromeConnection connection) {
        try {
            JsonObject result = connection.call(null, "Storage.getCookies", new JsonObject());
            return result != null && result.has("cookies") ? result.getAsJsonArray("cookies") : null;
        } catch (IllegalStateException error) {
            return null;
        }
    }

    static boolean hasTikTokAuth(JsonArray cookies) {
        boolean hasSidTt = false;
        boolean hasUidTt = false;
        for (JsonElement entry : cookies) {
            if (!entry.isJsonObject()) continue;
            JsonObject cookie = entry.getAsJsonObject();
            if (!isTikTokRootDomain(str(cookie, "domain"))) continue;
            String name = str(cookie, "name");
            String value = str(cookie, "value");
            if (value.isBlank() || value.length() < 8) continue;
            if ("sessionid".equals(name) || "sessionid_ss".equals(name)) return true;
            if ("sid_tt".equals(name)) hasSidTt = true;
            if ("uid_tt".equals(name)) hasUidTt = true;
        }
        return hasSidTt && hasUidTt;
    }

    static JsonArray extractTikTokCookies(JsonArray rawCookies) {
        var out = new JsonArray();
        for (JsonElement entry : rawCookies) {
            if (!entry.isJsonObject()) continue;
            JsonObject c = entry.getAsJsonObject();
            String name = str(c, "name");
            String domain = str(c, "domain");
            if (name.isEmpty() || !TikTokSites.isCookieDomainAllowed(domain)) continue;
            var param = new JsonObject();
            param.addProperty("name", name);
            param.addProperty("value", str(c, "value"));
            param.addProperty("domain", domain);
            String path = str(c, "path");
            if (!path.isEmpty()) param.addProperty("path", path);
            if (c.has("secure") && c.get("secure").isJsonPrimitive()) param.addProperty("secure", c.get("secure").getAsBoolean());
            if (c.has("httpOnly") && c.get("httpOnly").isJsonPrimitive()) param.addProperty("httpOnly", c.get("httpOnly").getAsBoolean());
            String sameSite = str(c, "sameSite");
            if (VALID_SAME_SITE.contains(sameSite)) param.addProperty("sameSite", sameSite);
            boolean session = c.has("session") && c.get("session").isJsonPrimitive() && c.get("session").getAsBoolean();
            if (!session && c.has("expires") && c.get("expires").isJsonPrimitive()) {
                double expires = c.get("expires").getAsDouble();
                if (expires > 0) param.addProperty("expires", expires);
            }
            out.add(param);
        }
        return out;
    }

    private static boolean isTikTokRootDomain(String domain) {
        if (domain == null || domain.isEmpty()) return false;
        String host = domain.startsWith(".") ? domain.substring(1) : domain;
        host = host.toLowerCase(Locale.ROOT);
        return host.equals("tiktok.com") || host.endsWith(".tiktok.com");
    }

    private static void writeCookies(JsonArray cookies) throws IOException {
        byte[] payload = cookies.toString().getBytes(StandardCharsets.UTF_8);
        try (var out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(FileDescriptor.out)))) {
            out.writeInt(COOKIE_MAGIC);
            out.writeInt(payload.length);
            out.write(payload);
            out.flush();
        }
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
    }
}
