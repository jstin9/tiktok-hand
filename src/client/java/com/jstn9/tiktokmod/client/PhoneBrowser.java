package com.jstn9.tiktokmod.client;

import com.jstn9.tiktokmod.browser.BrowserEvent;
import com.jstn9.tiktokmod.browser.ChromeLogin;
import com.jstn9.tiktokmod.browser.ChromeLoginSession;
import com.jstn9.tiktokmod.browser.FrameBuffer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import com.google.gson.Gson;
import com.sun.jna.Native;
import com.sun.jna.platform.win32.Kernel32;
import java.util.concurrent.*;

final class PhoneBrowser implements AutoCloseable {
    private static final Logger LOG = LoggerFactory.getLogger("tiktokmod");
    private final ExecutorService io = Executors.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("TikTok input").factory());
    private volatile FrameBuffer frames;
    private volatile String error;
    private volatile boolean closing, resettingSession, changingChrome;
    private boolean started;
    private DataOutputStream input;
    private volatile Process process;
    private volatile Process loginProcess;
    private volatile boolean loggingIn, wantedVisible;
    private final Semaphore inputSlots = new Semaphore(128);
    private final java.util.concurrent.atomic.AtomicBoolean visibilityQueued = new java.util.concurrent.atomic.AtomicBoolean();
    private volatile Path chrome;

    private volatile boolean softwareDecode = true;
    boolean softwareDecode() { return softwareDecode; }

    void selectChrome(Path path) { chrome = path; }

    private static Path modDir() {
        return FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize().resolve("tiktokmod");
    }

    FrameBuffer frames() { return resettingSession || changingChrome ? null : frames; }
    String status() {
        if (resettingSession) return "session_clearing";
        if (changingChrome) return "chrome_restarting";
        if (loggingIn) return "login_window";
        if (error != null) return error;
        FrameBuffer frame = frames;
        if (frame == null) return "loading";
        int status = frame.status();
        return status < 0 || status >= 400 ? "network" : status == 0 ? "loading" : "";
    }

    void show() {
        wantedVisible = true;
        if (!started) {
            started = true;
            io.execute(this::start);
        } else if (!closing && !busy() && error != null && (process == null || !process.isAlive())) {
            io.execute(() -> {
                if (closing || busy() || (process != null && process.isAlive())) return;
                error = null;
                start();
                hideIfNeeded();
            });
            return;
        }
        send(new BrowserEvent(BrowserEvent.SHOW, 0));
    }

    private void start() {
        try {
            if (chrome == null) { error = "runtime"; return; }
            Path dir = modDir();
            Path profile = ChromeLogin.prepareProfile(dir);
            removeLegacyFrames(dir);
            FrameBuffer buffer = new FrameBuffer();
            LOG.info("Phone build texture={} helper={} from={}", FrameBuffer.codeHash(PhoneTexture.class),
                    FrameBuffer.codeHash(com.jstn9.tiktokmod.browser.ChromeMain.class), classLocation(PhoneBrowser.class));
            // A helper JVM decodes Chrome JPEGs and sends pixels over stdout. Diagnostics go to a file.
            var builder = browserHelper(com.jstn9.tiktokmod.browser.ChromeMain.class, profile.toString(), chrome.toString());
            Path mode = dir.resolve("video-decoder.txt");
            softwareDecode = !Files.exists(mode) || !"auto".equals(Files.readString(mode).strip());
            builder.environment().put("TIKTOKMOD_SOFTWARE_VIDEO", softwareDecode ? "1" : "0");
            builder.redirectError(dir.resolve("browser.log").toFile());
            Process launched = builder.start();
            process = launched;
            frames = buffer;
            input = new DataOutputStream(new BufferedOutputStream(launched.getOutputStream()));
            if (PhoneSettings.volume() != 100) {
                new BrowserEvent(BrowserEvent.VOLUME, PhoneSettings.volume()).write(input);
                input.flush();
            }
            Thread.startVirtualThread(() -> {
                try (var stream = new DataInputStream(new BufferedInputStream(launched.getInputStream(), 256 * 1024))) {
                    buffer.read(stream);
                } catch (IOException invalid) {
                    if (launched.isAlive()) launched.destroy();
                }
            });
            process.onExit().thenAccept(exited -> { if (!closing && !busy() && process == exited) error = "failed"; });
        } catch (Exception e) {
            error = "failed";
            LOG.error("Could not start the phone browser", e);
        }
    }

    private static ProcessBuilder browserHelper(Class<?> entry, String firstArg, String secondArg)
            throws java.net.URISyntaxException {
        String java = Path.of(System.getProperty("java.home"), "bin", isWindows() ? "java.exe" : "java").toString();
        String classPath = classLocation(PhoneBrowser.class) + File.pathSeparator + classLocation(Gson.class);
        if (isWindows()) classPath += File.pathSeparator + classLocation(Native.class)
                + File.pathSeparator + classLocation(Kernel32.class);
        return new ProcessBuilder(java, "-cp", classPath, entry.getName(), firstArg, secondArg);
    }

    private static Path classLocation(Class<?> type) throws java.net.URISyntaxException {
        return Path.of(type.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    private static boolean isWindows() { return System.getProperty("os.name").startsWith("Windows"); }

    boolean loggingIn() { return loggingIn; }

    boolean busy() { return loggingIn || resettingSession || changingChrome; }

    void changeChrome(Path dir, Path selected) {
        restartWithSetting(dir, selected, false);
    }

    void toggleDecoder(Path dir) {
        restartWithSetting(dir, chrome, true);
    }

    private void restartWithSetting(Path dir, Path selected, boolean decoder) {
        if (busy() || closing) return;
        changingChrome = true;
        io.execute(() -> {
            try {
                stopForProfileChange();
                frames = null;
                if (decoder) Files.writeString(dir.resolve("video-decoder.txt"), softwareDecode ? "auto" : "software");
                else {
                    ChromeLogin.savePath(dir, selected);
                    chrome = selected;
                }
                error = null;
                if (!closing) {
                    start();
                    hideIfNeeded();
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                error = "chrome_change_failed";
            } catch (IOException | SecurityException failure) {
                error = "chrome_change_failed";
                LOG.warn("Could not change the phone browser path", failure);
            } finally {
                changingChrome = false;
                if (error == null && process != null && !process.isAlive()) error = "failed";
            }
        });
    }

    void clearSession(Runnable cleared) {
        if (busy() || closing) return;
        resettingSession = true;
        io.execute(() -> {
            try {
                stopForProfileChange();
                frames = null;
                Path profile = ChromeLogin.profileIn(modDir());
                removeLegacyFrames(profile.getParent());
                deleteProfile(profile);
                deleteProfileQuietly(modDir().resolve("login-profile"));
                error = null;
                if (!closing) {
                    start();
                    hideIfNeeded();
                    cleared.run();
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                error = "session_clear_failed";
            } catch (IOException | SecurityException failure) {
                error = "session_clear_failed";
                LOG.warn("Could not clear the phone browser profile", failure);
            } finally {
                resettingSession = false;
            }
        });
    }

    // Walk without FOLLOW_LINKS. A link in the profile is removed as a link.
    static void deleteProfile(Path profile) throws IOException {
        try {
            Files.walkFileTree(profile, new SimpleFileVisitor<>() {
                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override public FileVisitResult postVisitDirectory(Path directory, IOException failure) throws IOException {
                    if (failure != null) throw failure;
                    Files.deleteIfExists(directory);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (NoSuchFileException missing) {
            if (!profile.equals(Path.of(missing.getFile()))) throw missing;
        }
    }

    private void stopForProfileChange() throws IOException, InterruptedException {
        if (input != null) {
            input.close();
            input = null;
        }
        if (process != null) {
            var descendants = process.descendants().toList();
            if (!process.waitFor(20, TimeUnit.SECONDS)) throw new IOException("Phone browser still owns its profile");
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6);
            for (ProcessHandle child : descendants) {
                if (!child.isAlive()) continue;
                long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
                if (remainingMs > 0) {
                    try { child.onExit().get(remainingMs, TimeUnit.MILLISECONDS); }
                    catch (TimeoutException | ExecutionException ignored) { /* Checked below. */ }
                }
                if (child.isAlive()) throw new IOException("A phone browser subprocess is still running");
            }
            process = null;
            Path profile = ChromeLogin.profileIn(modDir());
            if (!ChromeLogin.waitForProfileRelease(profile, 8_000L)) {
                throw new IOException("Phone browser profile files are still locked");
            }
        }
    }

    static void removeLegacyFrames(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return;
        try (var files = Files.newDirectoryStream(dir, "frame-*.bin")) {
            for (Path file : files) {
                if (file.getFileName().toString().matches("frame-[0-9]+\\.bin")
                        && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) Files.deleteIfExists(file);
            }
        }
    }

    void openLogin() {
        if (busy() || closing) return;
        loggingIn = true;
        error = null;
        io.execute(() -> {
            try {
                if (chrome == null) { error = "runtime"; loggingIn = false; return; }
                Path dir = modDir();
                Path loginProfile = dir.resolve("login-profile");
                deleteProfileQuietly(loginProfile);
                Files.createDirectories(loginProfile);
                if (closing) { loggingIn = false; return; }
                // Open a CDP-managed visible Chrome on a separate temporary profile.
                // This avoids all cross-process profile/cookie file locking on Windows and macOS.
                var builder = browserHelper(ChromeLoginSession.class, loginProfile.toString(), chrome.toString());
                builder.redirectError(dir.resolve("login.log").toFile());
                Process helper = builder.start();
                loginProcess = helper;
                Thread.startVirtualThread(() -> handleLoginHelper(helper, loginProfile));
            } catch (Exception failure) {
                error = "login_failed";
                loggingIn = false;
                LOG.warn("Could not open TikTok sign-in", failure);
            }
        });
    }

    void cancelLogin() {
        if (!loggingIn || closing) return;
        Process helper = loginProcess;
        if (helper != null) {
            Thread.startVirtualThread(() -> {
                try { helper.getOutputStream().close(); }
                catch (IOException ignored) { /* Already closed. */ }
                try {
                    if (!helper.waitFor(5, TimeUnit.SECONDS)) {
                        helper.descendants().forEach(ProcessHandle::destroyForcibly);
                        helper.destroyForcibly();
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
            });
        } else {
            loggingIn = false;
        }
    }

    private void handleLoginHelper(Process helper, Path loginProfile) {
        byte[] cookiesPayload = null;
        try (var stream = new DataInputStream(new BufferedInputStream(helper.getInputStream()))) {
            int magic = stream.readInt();
            if (magic == ChromeLoginSession.COOKIE_MAGIC) {
                int len = stream.readInt();
                if (len > 0 && len <= BrowserEvent.MAX_COOKIE_PAYLOAD) {
                    byte[] data = stream.readNBytes(len);
                    if (data.length == len) cookiesPayload = data;
                }
            }
        } catch (EOFException cancelledOrClosed) {
            // User closed the login window or cancelled before completing sign-in.
        } catch (IOException readError) {
            LOG.warn("Error reading TikTok login cookies", readError);
        }

        int exitCode = -1;
        try {
            if (!helper.waitFor(8, TimeUnit.SECONDS)) {
                helper.descendants().forEach(ProcessHandle::destroyForcibly);
                helper.destroyForcibly();
            } else {
                exitCode = helper.exitValue();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }

        deleteProfileQuietly(loginProfile);

        byte[] imported = cookiesPayload;
        int finalCode = exitCode;
        try {
            io.execute(() -> finishLogin(helper, imported, finalCode));
        } catch (RejectedExecutionException stopped) {
            loggingIn = false;
        }
    }

    private void finishLogin(Process helper, byte[] cookiesPayload, int exitCode) {
        if (loginProcess == helper) loginProcess = null;
        if (closing) { loggingIn = false; return; }
        if (cookiesPayload != null) {
            LOG.info("TikTok sign-in succeeded; applying session cookies to phone browser");
            error = null;
            if (process == null || !process.isAlive() || input == null) {
                start();
            }
            if (input != null) {
                try {
                    BrowserEvent.writeCookies(input, cookiesPayload);
                    input.flush();
                } catch (IOException writeError) {
                    LOG.warn("Could not transfer TikTok cookies to phone browser", writeError);
                    error = "failed";
                }
            }
            hideIfNeeded();
        } else if (exitCode != 0 && exitCode != -1) {
            LOG.warn("Chrome sign-in exited with code {}. See tiktokmod/login.log", exitCode);
            error = "login_failed";
        } else {
            LOG.info("Chrome sign-in closed without signing in");
        }
        loggingIn = false;
    }

    private static void deleteProfileQuietly(Path profile) {
        if (!Files.exists(profile, LinkOption.NOFOLLOW_LINKS)) return;
        for (int attempt = 0; attempt < 10; attempt++) {
            try {
                deleteProfile(profile);
                return;
            } catch (IOException busy) {
                try { Thread.sleep(200); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    return;
                }
            }
        }
    }

    private void hideIfNeeded() {
        if (!wantedVisible && input != null) {
            try { new BrowserEvent(BrowserEvent.HIDE, 0).write(input); input.flush(); }
            catch (IOException stopped) { error = "failed"; }
        }
    }

    void send(BrowserEvent event) {
        if (event.kind() == BrowserEvent.HIDE) wantedVisible = false;
        if (!started || closing || busy() || error != null) return;
        boolean visibility = event.kind() == BrowserEvent.SHOW || event.kind() == BrowserEvent.HIDE;
        if (visibility ? !visibilityQueued.compareAndSet(false, true) : !inputSlots.tryAcquire()) return;
        io.execute(() -> {
            if (visibility) visibilityQueued.set(false);
            try {
                if (input == null || closing) return;
                BrowserEvent actual = visibility
                        ? new BrowserEvent(wantedVisible ? BrowserEvent.SHOW : BrowserEvent.HIDE, 0)
                        : event;
                actual.write(input);
                input.flush();
            } catch (IOException e) {
                error = "failed";
            } finally {
                if (!visibility) inputSlots.release();
            }
        });
    }

    @Override public void close() {
        closing = true;
        Process login = loginProcess;
        if (login != null) {
            try { login.getOutputStream().close(); } catch (IOException ignored) { /* Best effort. */ }
            login.descendants().forEach(ProcessHandle::destroyForcibly);
            login.destroyForcibly();
        }
        io.execute(() -> {
            try {
                if (input != null) input.close();
                if (process != null && !process.waitFor(10, TimeUnit.SECONDS)) {
                    process.destroy();
                    if (!process.waitFor(2, TimeUnit.SECONDS)) {
                        process.descendants().forEach(ProcessHandle::destroyForcibly);
                        process.destroyForcibly();
                    }
                }
            } catch (IOException e) {
                LOG.warn("Could not close phone input", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                frames = null;
            }
        });
        io.shutdown();
        // The client is stopping. Allow Chromium to flush cookies before the JVM exits.
        try {
            if (!io.awaitTermination(12, TimeUnit.SECONDS)) {
                Process helper = process;
                if (helper != null) {
                    helper.descendants().forEach(ProcessHandle::destroyForcibly);
                    helper.destroyForcibly();
                }
                io.shutdownNow();
            }
        }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
