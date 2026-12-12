package com.jstn9.tiktokmod.browser;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** One DevTools session over inherited pipes. Chrome opens no DevTools listener. */
final class ChromeConnection implements AutoCloseable {
    record ScreencastFrame(String session, int frameId, String data, double timestamp, long receivedNs) {}

    private static final String SCREENCAST_PREFIX = "{\"method\":\"Page.screencastFrame\"";
    private static final Set<String> EVENTS = Set.of("Target.attachedToTarget", "Fetch.requestPaused",
            "Runtime.bindingCalled", "Page.frameNavigated", "Page.screencastFrame");
    private static final Gson JSON = new Gson();
    private static final int MAX_MESSAGE = 16 * 1024 * 1024;
    private static final int MAX_STDERR_LINES = 100;
    private final AtomicInteger ids = new AtomicInteger();
    private final ConcurrentMap<Integer, CompletableFuture<JsonObject>> pending = new ConcurrentHashMap<>();
    private final Semaphore eventSlots = new Semaphore(256);
    private final ArrayBlockingQueue<String> outgoing = new ArrayBlockingQueue<>(256);
    private final Consumer<JsonObject> handler;
    private final Consumer<ScreencastFrame> frameHandler;
    private final Runnable onDisconnect;
    private final int closeTimeoutSeconds;
    private final Process chrome;
    private final ExecutorService pageEvents = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(256), Thread.ofVirtual().factory());
    private volatile boolean closing;

    ChromeConnection(String binary, String profile, Consumer<JsonObject> handler,
                     Consumer<ScreencastFrame> frameHandler) throws IOException {
        this(headlessArgs(binary, profile), handler, frameHandler, null, 8);
    }

    static ChromeConnection openVisibleWindow(String binary, String profile, String url, Runnable onDisconnect)
            throws IOException {
        var args = List.of(binary, "--remote-debugging-pipe",
                "--no-first-run", "--no-default-browser-check", "--disable-extensions",
                "--disable-sync", "--disable-background-networking", "--disable-component-update",
                "--disable-session-crashed-bubble", "--disable-blink-features=AutomationControlled",
                "--profile-directory=Default", "--user-data-dir=" + profile,
                "--window-size=960,760", "--new-window", url);
        return new ChromeConnection(args, ignored -> {}, ignored -> {}, onDisconnect, 3);
    }

    private static List<String> headlessArgs(String binary, String profile) {
        var args = new ArrayList<>(List.of(binary, "--remote-debugging-pipe",
                "--no-first-run", "--no-default-browser-check", "--disable-extensions",
                "--disable-sync", "--profile-directory=Default", "--user-data-dir=" + profile));
        boolean softwareDecode = "1".equals(System.getenv("TIKTOKMOD_SOFTWARE_VIDEO"));
        if (softwareDecode) args.add("--disable-accelerated-video-decode");
        System.err.println("Phone video decode mode=" + (softwareDecode ? "software requested" : "Chrome default"));
        args.addAll(List.of("--headless=new", "--enable-gpu", "--disable-renderer-backgrounding",
                "--disable-blink-features=AutomationControlled",
                "--window-size=" + PhoneConfig.VIEW_WIDTH + "," + PhoneConfig.VIEW_HEIGHT,
                "--disable-background-networking", "--disable-component-update", "--disable-session-crashed-bubble",
                "about:blank"));
        return args;
    }

    private ChromeConnection(List<String> args, Consumer<JsonObject> handler,
                             Consumer<ScreencastFrame> frameHandler, Runnable onDisconnect,
                             int closeTimeoutSeconds) throws IOException {
        this.handler = handler;
        this.frameHandler = frameHandler;
        this.onDisconnect = onDisconnect;
        this.closeTimeoutSeconds = closeTimeoutSeconds;
        var command = new ArrayList<String>();
        if (System.getProperty("os.name").startsWith("Windows")) {
            command.addAll(List.of(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
                    "-cp", System.getProperty("java.class.path"), WindowsChromePipe.class.getName()));
        } else {
            if (ChromeLogin.isFlatpak()) {
                command.addAll(List.of("flatpak-spawn", "--host", "--watch-bus",
                        "--directory=" + System.getProperty("user.home", "/")));
            }
            // Duplicate the original stdin/stdout before disconnecting Chrome's ordinary streams.
            command.addAll(List.of("/bin/sh", "-c", "exec \"$@\" 3<&0 4>&1 </dev/null >/dev/null", "chrome-pipe"));
        }
        command.addAll(args);
        chrome = new ProcessBuilder(command).start();
        Runtime.getRuntime().addShutdownHook(new Thread(this::terminate, "Close phone Chrome"));
        Thread.startVirtualThread(this::drainDiagnostics);
        Thread.startVirtualThread(this::read);
        Thread.startVirtualThread(this::write);
    }

    static JsonObject args(Object... pairs) {
        var object = new JsonObject();
        for (int i = 0; i < pairs.length; i += 2) object.add((String) pairs[i], JSON.toJsonTree(pairs[i + 1]));
        return object;
    }

    void ackFrame(String session, int frameId) {
        enqueue("{\"id\":" + ids.incrementAndGet()
                + ",\"sessionId\":" + JSON.toJson(session)
                + ",\"method\":\"Page.screencastFrameAck\",\"params\":{\"sessionId\":" + frameId + "}}");
    }

    JsonObject call(String session, String method, JsonObject params) {
        int id = ids.incrementAndGet();
        JsonObject message = args("id", id, "method", method, "params", params);
        if (session != null) message.addProperty("sessionId", session);
        var future = new CompletableFuture<JsonObject>();
        pending.put(id, future);
        try {
            enqueue(message.toString());
            return future.get(8, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(method + " interrupted", interrupted);
        } catch (TimeoutException timeout) {
            throw new IllegalStateException(method + " timed out", timeout);
        } catch (ExecutionException error) {
            throw new IllegalStateException(method + " failed: " + error.getCause().getMessage());
        } finally {
            pending.remove(id);
        }
    }

    private void enqueue(String message) {
        if (closing || !outgoing.offer(message)) throw new IllegalStateException("Chrome command queue unavailable");
    }

    private void write() {
        try (var out = new BufferedOutputStream(chrome.getOutputStream(), 16 * 1024)) {
            while (!Thread.currentThread().isInterrupted()) {
                String first = outgoing.take();
                out.write(first.getBytes(StandardCharsets.UTF_8));
                out.write(0);
                for (String next; (next = outgoing.poll()) != null;) {
                    out.write(next.getBytes(StandardCharsets.UTF_8));
                    out.write(0);
                }
                out.flush();
            }
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        } catch (IOException closed) {
            disconnected();
        }
    }

    private void drainDiagnostics() {
        int logged = 0;
        try (var reader = new BufferedReader(new InputStreamReader(chrome.getErrorStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null;) {
                if (logged < MAX_STDERR_LINES && !line.isBlank()) {
                    System.err.println("[chrome] " + line);
                    logged++;
                }
            }
        } catch (IOException ignored) { /* Chrome closed. */ }
    }

    private void read() {
        try (var in = chrome.getInputStream()) {
            readMessages(in);
        } catch (IOException | RuntimeException closed) {
            // Protocol data can contain private page and request data.
        } finally {
            disconnected();
        }
    }

    private void readMessages(InputStream in) throws IOException {
        byte[] chunk = new byte[64 * 1024];
        var message = new ByteArrayOutputStream(128 * 1024);
        for (int count; (count = in.read(chunk)) != -1;) {
            int start = 0;
            for (int i = 0; i < count; i++) {
                if (chunk[i] != 0) continue;
                appendMessageBytes(message, chunk, start, i - start);
                if (message.size() > 0) dispatch(message.toString(StandardCharsets.UTF_8));
                message.reset();
                start = i + 1;
            }
            appendMessageBytes(message, chunk, start, count - start);
        }
    }

    private static void appendMessageBytes(ByteArrayOutputStream message, byte[] chunk, int offset, int length)
            throws IOException {
        if (length > MAX_MESSAGE - message.size()) throw new IOException("Chrome message too large");
        message.write(chunk, offset, length);
    }

    private void dispatch(String payload) throws IOException {
        if (payload.startsWith(SCREENCAST_PREFIX)) {
            if (!closing) {
                ScreencastFrame frame = parseScreencastFrame(payload, System.nanoTime());
                if (frame != null) frameHandler.accept(frame);
            }
            return;
        }
        if (!needsDispatch(payload)) return;
        JsonObject message = JsonParser.parseString(payload).getAsJsonObject();
        if (message.has("id")) {
            var reply = pending.get(message.get("id").getAsInt());
            if (reply != null) {
                if (message.has("error")) {
                    var error = message.getAsJsonObject("error");
                    String reason = error.get("message").getAsString();
                    String summary = switch (reason) {
                        case "Session closed", "No session with given id", "No target with given id" -> reason;
                        default -> "DevTools error " + error.get("code").getAsInt();
                    };
                    reply.completeExceptionally(new IOException(summary));
                } else reply.complete(message.getAsJsonObject("result"));
            }
            return;
        }
        if (closing) return;
        String method = message.get("method").getAsString();
        if ("Page.screencastFrame".equals(method)) {
            var params = message.getAsJsonObject("params");
            var meta = params.getAsJsonObject("metadata");
            double ts = meta != null && meta.has("timestamp") ? meta.get("timestamp").getAsDouble() : 0;
            String session = message.has("sessionId") ? message.get("sessionId").getAsString() : "";
            String data = params.has("data") ? params.get("data").getAsString() : "";
            frameHandler.accept(new ScreencastFrame(session, params.get("sessionId").getAsInt(), data, ts, System.nanoTime()));
            return;
        }
        if (!method.equals("Target.attachedToTarget") && !method.equals("Fetch.requestPaused")) {
            try {
                pageEvents.execute(() -> { if (!closing) handler.accept(message); });
            } catch (RejectedExecutionException dropped) { /* Shutting down or burst dropped. */ }
            return;
        }
        if (!eventSlots.tryAcquire()) throw new IOException("Chrome event queue full");
        Thread.startVirtualThread(() -> {
            try { if (!closing) handler.accept(message); }
            finally { eventSlots.release(); }
        });
    }

    private static ScreencastFrame parseScreencastFrame(String payload, long receivedNs) throws IOException {
        String session = "", data = "";
        int frameId = -1;
        double timestamp = 0;
        try (var json = new JsonReader(new StringReader(payload))) {
            json.beginObject();
            while (json.hasNext()) {
                switch (json.nextName()) {
                    case "sessionId" -> session = json.nextString();
                    case "params" -> {
                        json.beginObject();
                        while (json.hasNext()) {
                            switch (json.nextName()) {
                                case "data" -> data = json.nextString();
                                case "sessionId" -> frameId = json.nextInt();
                                case "metadata" -> {
                                    json.beginObject();
                                    while (json.hasNext()) {
                                        if ("timestamp".equals(json.nextName())) timestamp = json.nextDouble();
                                        else json.skipValue();
                                    }
                                    json.endObject();
                                }
                                default -> json.skipValue();
                            }
                        }
                        json.endObject();
                    }
                    default -> json.skipValue();
                }
            }
            json.endObject();
        }
        return frameId < 0 ? null : new ScreencastFrame(session, frameId, data, timestamp, receivedNs);
    }

    private static boolean needsDispatch(String payload) throws IOException {
        try (var json = new JsonReader(new StringReader(payload))) {
            json.beginObject();
            while (json.hasNext()) {
                switch (json.nextName()) {
                    case "id" -> { return true; }
                    case "method" -> { return EVENTS.contains(json.nextString()); }
                    default -> json.skipValue();
                }
            }
            return false;
        }
    }

    private void disconnected() {
        pending.values().forEach(future -> future.completeExceptionally(new IOException("Chrome disconnected")));
        if (!closing) {
            if (onDisconnect != null) {
                onDisconnect.run();
                return;
            }
            if (!chrome.isAlive()) System.err.println("Chrome exited unexpectedly with code " + chrome.exitValue());
            System.exit(1);
        }
    }

    private void terminate() {
        if (!chrome.isAlive()) return;
        chrome.descendants().forEach(ProcessHandle::destroyForcibly);
        chrome.destroyForcibly();
    }

    @Override public void close() {
        closing = true;
        pageEvents.shutdownNow();
        outgoing.clear();
        outgoing.offer("{\"id\":0,\"method\":\"Browser.close\"}");
        try {
            if (!chrome.waitFor(closeTimeoutSeconds, TimeUnit.SECONDS)) terminate();
        } catch (InterruptedException interrupted) {
            terminate();
            Thread.currentThread().interrupt();
        }
    }
}
