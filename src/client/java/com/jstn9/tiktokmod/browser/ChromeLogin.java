package com.jstn9.tiktokmod.browser;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.concurrent.TimeUnit;

public final class ChromeLogin {
    private static final String LOGIN_URL = "https://www.tiktok.com/login";
    private static final int WINDOWS_PROCESS_NOTIFIED_EXIT_CODE = 21;

    private ChromeLogin() {}

    public static Path profileIn(Path modDir) {
        return modDir.toAbsolutePath().normalize().resolve("chrome-profile");
    }

    public static Path prepareProfile(Path dir) throws IOException {
        // The login window and phone take turns using this profile to share the login session.
        Path profile = profileIn(dir);
        if (Files.isSymbolicLink(profile)) throw new IOException("The phone profile must be a dedicated directory");
        Files.createDirectories(profile);
        var permissions = Files.getFileAttributeView(profile, PosixFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (permissions != null) permissions.setPermissions(PosixFilePermissions.fromString("rwx------"));
        return profile;
    }

    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args[0]);
        Path chrome = configured(dir);
        if (chrome == null) throw new IllegalStateException("Select Google Chrome in the phone setup first (F8)");
        Path profile = prepareProfile(dir);
        Process window = open(chrome, profile);
        int status = window.waitFor();
        if (isWindows() && (status == 0 || status == WINDOWS_PROCESS_NOTIFIED_EXIT_CODE)) {
            waitForProfileRelease(profile, 15_000L);
            return;
        }
        if (status != 0) throw new IOException("Chrome sign-in exited with code " + status + ". See tiktokmod/login.log");
    }

    public static Process open(Path chrome, Path profile) throws IOException {
        return new ProcessBuilder(chrome.toString(),
                "--user-data-dir=" + profile,
                "--profile-directory=Default",
                "--no-first-run",
                "--no-default-browser-check",
                "--disable-background-mode",
                "--disable-background-networking",
                "--disable-component-update",
                "--disable-extensions",
                "--disable-sync",
                "--new-window",
                LOGIN_URL)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.to(profile.resolveSibling("login.log").toFile()))
                .start();
    }

    private static boolean isProfileLocked(Path profile) {
        if (!isWindows()) return false;
        Path lockfile = profile.resolve("lockfile");
        if (!Files.exists(lockfile, LinkOption.NOFOLLOW_LINKS)) return false;
        try {
            Files.deleteIfExists(lockfile);
            return false;
        } catch (IOException locked) {
            return true;
        }
    }

    /**
     * Waits until Windows Chrome and its NetworkService/StorageService subprocesses have released exclusive
     * locks on {@code lockfile}, {@code Default\Network\Cookies}, and profile storage files.
     */
    public static boolean waitForProfileRelease(Path profile, long timeoutMs) throws InterruptedException {
        if (!isWindows() || !Files.isDirectory(profile)) return true;
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (true) {
            if (!isProfileBusyOnWindows(profile)) return true;
            if (System.nanoTime() >= deadline) return false;
            Thread.sleep(100);
        }
    }

    private static boolean isProfileBusyOnWindows(Path profile) {
        if (isProfileLocked(profile)) return true;
        Path defaultProfile = profile.resolve("Default");
        Path networkDir = defaultProfile.resolve("Network");
        Path[] exclusiveFiles = {
                networkDir.resolve("Cookies"),
                networkDir.resolve("Cookies-journal"),
                networkDir.resolve("Cookies-wal"),
                defaultProfile.resolve("Cookies"),
                defaultProfile.resolve("Cookies-journal"),
                defaultProfile.resolve("Local Storage").resolve("leveldb").resolve("LOCK"),
                profile.resolve("Local State")
        };
        for (Path file : exclusiveFiles) {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) continue;
            try (var ignored = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
                // File can be opened for read/write -> no exclusive NetworkService/StorageService lock.
            } catch (IOException locked) {
                return true;
            }
        }
        return false;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name").startsWith("Windows");
    }

    public static Path configured(Path dir) throws IOException {
        return executable(savedPath(dir));
    }

    public static String savedPath(Path dir) throws IOException {
        Path setting = dir.resolve("chrome-path.txt");
        return Files.isRegularFile(setting) ? Files.readString(setting).strip() : "";
    }

    public static void savePath(Path dir, Path chrome) throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("chrome-path.txt"), chrome.toString());
    }

    public static boolean isFlatpak() {
        return !isWindows() && Files.exists(Path.of("/.flatpak-info"));
    }

    public static boolean canSpawnOnHost() {
        if (!isFlatpak()) return true;
        return runFlatpakCheck("true");
    }

    private static boolean isHostExecutable(Path path) {
        return runFlatpakCheck("test", "-f", path.toString(), "-a", "-x", path.toString());
    }

    private static boolean runFlatpakCheck(String... command) {
        try {
            var full = new java.util.ArrayList<String>(command.length + 3);
            full.add("flatpak-spawn");
            full.add("--host");
            full.add("--directory=/");
            java.util.Collections.addAll(full, command);
            Process check = new ProcessBuilder(full)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
            if (!check.waitFor(3, TimeUnit.SECONDS)) {
                check.destroyForcibly();
                return false;
            }
            return check.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public static Path executable(String value) {
        try {
            value = value.strip();
            if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1);
            }
            Path path = Path.of(value);
            if (System.getProperty("os.name").startsWith("Mac") && path.isAbsolute()
                    && path.toString().endsWith(".app")) {
                path = path.resolve("Contents/MacOS/Google Chrome");
            }
            if (!path.isAbsolute()) return null;
            if (Files.isRegularFile(path) && Files.isExecutable(path)) return path;
            if (isFlatpak() && isHostExecutable(path)) return path;
            return null;
        } catch (InvalidPathException invalid) {
            return null;
        }
    }

    public static String suggestedPath() {
        String override = System.getenv("TIKTOK_CHROME");
        if (override != null && !override.isBlank()) return override;
        if (isWindows()) {
            return Path.of(System.getenv().getOrDefault("ProgramFiles", "C:\\Program Files"),
                    "Google", "Chrome", "Application", "chrome.exe").toString();
        }
        if (System.getProperty("os.name").startsWith("Mac")) return "/Applications/Google Chrome.app";
        return "/opt/google/chrome/chrome";
    }
}
