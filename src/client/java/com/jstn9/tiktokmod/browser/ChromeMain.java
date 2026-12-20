package com.jstn9.tiktokmod.browser;

import com.google.gson.*;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.stream.ImageInputStreamImpl;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

import static com.jstn9.tiktokmod.browser.ChromeConnection.args;
import static com.jstn9.tiktokmod.browser.PhoneConfig.*;

/** Runs outside Minecraft. Images, input, and the renderer all refer to the same CSS viewport. */
public final class ChromeMain {
    private static final Pattern VIDEO_TIMING_PATTERN = Pattern.compile("[0-9]{1,6},[0-9]{1,6},[0-9]{1,6}");
    private final FrameBuffer frames;
    private final CompletableFuture<Void> ready = new CompletableFuture<>();
    private final int[] rgba = new int[WIDTH * HEIGHT];
    private final BufferedImage decoded = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_3BYTE_BGR);
    private final byte[] decodedBgr = ((DataBufferByte) decoded.getRaster().getDataBuffer()).getData();
    private BufferedImage captureImage;
    private final javax.imageio.ImageReader reader = ImageIO.getImageReadersByFormatName("jpeg").next();
    private final ImageReadParam readParam = reader.getDefaultReadParam();
    private ChromeConnection chrome;
    private volatile long lastSourceMs;
    private volatile String targetId;
    private volatile String page, mainFrame, captureSession;
    private volatile long lastStreamFrame;
    private volatile boolean visible = true;
    private volatile boolean pendingHomeReload;
    private volatile int volumePercent = 100;
    private final java.util.concurrent.atomic.AtomicInteger autoRetries = new java.util.concurrent.atomic.AtomicInteger();
    private final BlockingQueue<ChromeConnection.ScreencastFrame> latestFrame = new ArrayBlockingQueue<>(1);


    private ChromeMain(FrameBuffer frames) { this.frames = frames; }

    public static void main(String[] a) throws Exception {
        System.err.println("Phone build helper=" + FrameBuffer.codeHash(ChromeMain.class));
        ImageIO.setUseCache(false);
        var frames = new FrameBuffer(new DataOutputStream(
                new BufferedOutputStream(new FileOutputStream(FileDescriptor.out), 256 * 1024)));
        ChromeMain phone = new ChromeMain(frames);
        try (var connection = new ChromeConnection(a[1], a[0], phone::event, phone::streamFrame)) {
            phone.chrome = connection;
            phone.start();
            Thread capture = Thread.ofPlatform().daemon().name("Phone capture").start(phone::captureLoop);
            try (var in = new DataInputStream(new BufferedInputStream(System.in))) {
                while (true) {
                    BrowserEvent ev = BrowserEvent.read(in);
                    if (ev.kind() == BrowserEvent.IMPORT_COOKIES) {
                        int len = ev.a();
                        if (len < 0 || len > BrowserEvent.MAX_COOKIE_PAYLOAD) {
                            throw new IOException("Invalid cookie payload length");
                        }
                        byte[] payload = in.readNBytes(len);
                        if (payload.length != len) throw new EOFException();
                        phone.importCookies(payload);
                    } else {
                        phone.input(ev);
                    }
                }
            } catch (EOFException gameClosed) { /* Game closed. */ }
            finally { capture.interrupt(); }
        }
    }

    private JsonObject call(String session, String method, Object... fields) {
        return chrome.call(session, method, args(fields));
    }

    private static final List<JsonObject> TARGETS = List.of(args("type","page"), args("type","iframe"),
            args("type","worker"), args("type","service_worker"), args("type","shared_worker"), args("exclude",true));

    private void attachChildren(String session) {
        call(session, "Target.setAutoAttach", "autoAttach",true,"flatten",true,
                "waitForDebuggerOnStart",true,"filter",TARGETS);
    }

    private void start() throws Exception {
        try {
            var gpu = call(null,"SystemInfo.getInfo").getAsJsonObject("gpu");
            var aux = gpu.getAsJsonObject("auxAttributes");
            System.err.println("Phone GPU renderer=" + (aux == null ? "unknown" : aux.get("glRenderer"))
                    + " features=" + gpu.get("featureStatus"));
        } catch (RuntimeException unavailable) { System.err.println("GPU information unavailable"); }
        call(null, "Browser.setDownloadBehavior", "behavior", "deny");
        for (var entry : call(null,"Target.getTargets").getAsJsonArray("targetInfos")) {
            var info = entry.getAsJsonObject();
            if ("page".equals(str(info,"type")) && "about:blank".equals(str(info,"url"))) {
                targetId = str(info,"targetId");
                break;
            }
        }
        if (targetId == null) targetId = str(call(null,"Target.createTarget","url","about:blank"),"targetId");
        attachChildren(null);
        ready.get(20, TimeUnit.SECONDS);
        navigateHome();
    }

    private void navigateHome() {
        frames.status(0);
        try {
            var result = call(page,"Page.navigate","url",HOME);
            if (result.has("errorText")) frames.status(-1);
        } catch (IllegalStateException error) {
            frames.status(-1);
            System.err.println(error.getMessage());
        }
    }

    private static String str(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsString() : "";
    }

    private void attach(JsonObject p) {
        var info = p.getAsJsonObject("targetInfo");
        String session = str(p,"sessionId"), id = str(info,"targetId"), type = str(info,"type");
        boolean primary = id.equals(targetId);
        // A manual capture attachment also emits Target.attachedToTarget.
        // The initial attachment alone installs navigation and network handlers.
        if (primary && page != null) return;
        if ("page".equals(type) && !primary) {
            call(null,"Target.closeTarget","targetId",id);
            return;
        }
        // Install the allowlist before any document or worker is released.
        call(session,"Network.enable","maxPostDataSize",0,"maxTotalBufferSize",0,"maxResourceBufferSize",0);
        call(session,"Network.setBlockedURLs","urlPatterns",TikTokSites.chromeNetworkRules());
        if (primary || "iframe".equals(type)) {
            // QR confirmation requests can go directly to TikTok even when worker setup times out.
            call(session,"Network.setBypassServiceWorker","bypass",true);
            if (primary) page = session;
            call(session,"Page.enable");
            call(session,"Runtime.enable");
            call(session,"Runtime.addBinding","name","phoneFocusChanged");
            call(session,"Page.addScriptToEvaluateOnNewDocument","source",FOCUS_SCRIPT);
            call(session,"Fetch.enable","patterns",List.of(args("resourceType","Document","requestStage","Request")));
            attachChildren(session);
            if (primary) {
                call(page,"Runtime.addBinding","name","phoneVideoTiming");
                call(page,"Page.addScriptToEvaluateOnNewDocument","source",VIDEO_TIMING_SCRIPT);
                call(page,"Page.addScriptToEvaluateOnNewDocument","source",VOLUME_SCRIPT);
                mainFrame = str(call(page,"Page.getFrameTree").getAsJsonObject("frameTree").getAsJsonObject("frame"),"id");
                call(page,"Emulation.setDeviceMetricsOverride","width",VIEW_WIDTH,"height",VIEW_HEIGHT,
                        "deviceScaleFactor",DEVICE_SCALE,"mobile",false);
                call(page,"Emulation.setScrollbarsHidden","hidden",true);
                call(page,"Emulation.setFocusEmulationEnabled","enabled",true);
                matchLoginUserAgent();
            }
        }
        if (p.get("waitingForDebugger").getAsBoolean()) call(session,"Runtime.runIfWaitingForDebugger");
        if (primary) {
            logCodecSupport();
            captureSession = str(call(null,"Target.attachToTarget","targetId",targetId,"flatten",true),"sessionId");
            if (captureSession.isEmpty()) throw new IllegalStateException("Chrome capture session unavailable");
            call(captureSession,"Page.enable");
            startFrames();
            ready.complete(null);
        }
    }

    private void matchLoginUserAgent() {
        try {
            var version = call(null, "Browser.getVersion");
            String ua = str(version, "userAgent");
            if (!ua.contains("HeadlessChrome/")) return;
            String cleanUa = ua.replace("HeadlessChrome/", "Chrome/");
            String product = str(version, "product");
            String fullVersion = product.contains("/") ? product.substring(product.indexOf('/') + 1) : "";
            if (fullVersion.isEmpty()) {
                int idx = cleanUa.indexOf("Chrome/");
                if (idx >= 0) {
                    int end = cleanUa.indexOf(' ', idx);
                    fullVersion = end > idx ? cleanUa.substring(idx + 7, end) : cleanUa.substring(idx + 7);
                }
            }
            String major = fullVersion.contains(".") ? fullVersion.substring(0, fullVersion.indexOf('.')) : fullVersion;
            if (major.isEmpty()) {
                call(page, "Emulation.setUserAgentOverride", "userAgent", cleanUa);
                return;
            }
            String osName = System.getProperty("os.name", "");
            String platform = osName.startsWith("Windows") ? "Windows" : osName.startsWith("Mac") ? "macOS" : "Linux";
            String platformVersion = osName.startsWith("Windows") ? "10.0.0" : "";
            String arch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
            String architecture = arch.contains("arm") || arch.contains("aarch") ? "arm" : "x86";
            var brands = List.of(
                    args("brand", "Google Chrome", "version", major),
                    args("brand", "Chromium", "version", major),
                    args("brand", "Not_A Brand", "version", "24"));
            var fullVersionList = List.of(
                    args("brand", "Google Chrome", "version", fullVersion),
                    args("brand", "Chromium", "version", fullVersion),
                    args("brand", "Not_A Brand", "version", "24.0.0.0"));
            var metadata = args("brands", brands, "fullVersionList", fullVersionList,
                    "fullVersion", fullVersion, "platform", platform, "platformVersion", platformVersion,
                    "architecture", architecture, "model", "", "mobile", false, "bitness", "64", "wow64", false);
            call(page, "Emulation.setUserAgentOverride", "userAgent", cleanUa, "userAgentMetadata", metadata);
        } catch (RuntimeException ignored) { /* Non-fatal. */ }
    }

    private void retryNavigation(String targetUrl) {
        try {
            Thread.sleep(350);
            String url = TikTokSites.allowed(targetUrl, true) ? targetUrl : HOME;
            var result = call(page, "Page.navigate", "url", url);
            if (result.has("errorText")) frames.status(-1);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IllegalStateException error) {
            frames.status(-1);
            System.err.println(error.getMessage());
        }
    }

    private void event(JsonObject e) {
        String method = str(e,"method"), session = str(e,"sessionId");
        var p = e.getAsJsonObject("params");
        try {
            switch (method) {
                case "Target.attachedToTarget" -> attach(p);
                case "Fetch.requestPaused" -> {
                    boolean top = session.equals(page) && str(p,"frameId").equals(mainFrame);
                    String id = str(p,"requestId"), url = str(p.getAsJsonObject("request"),"url");
                    if (TikTokSites.allowed(url, top)) call(session,"Fetch.continueRequest","requestId",id);
                    else call(session,"Fetch.failRequest","requestId",id,"errorReason","BlockedByClient");
                }
                case "Page.frameNavigated" -> {
                    var f = p.getAsJsonObject("frame");
                    if (session.equals(page) && !f.has("parentId")) {
                        mainFrame = str(f,"id");
                        String url = str(f,"url");
                        if (f.has("unreachableUrl") || url.startsWith("chrome-error:")) {
                            String unreachable = str(f, "unreachableUrl");
                            if (autoRetries.getAndIncrement() < 2) {
                                frames.status(0);
                                System.err.println("Phone navigation blocked/failed, retrying automatically");
                                Thread.startVirtualThread(() -> retryNavigation(unreachable));
                            } else {
                                frames.status(-1);
                            }
                        } else if (TikTokSites.allowed(url,true)) {
                            autoRetries.set(0);
                            frames.status(1);
                            applyVolumeAsync();
                        } else if (!url.equals("about:blank")) Thread.startVirtualThread(this::navigateHome);
                    }
                }
                case "Runtime.bindingCalled" -> {
                    if (visible && session.equals(page) && str(p,"name").equals("phoneVideoTiming")) {
                        String payload = str(p,"payload");
                        if (VIDEO_TIMING_PATTERN.matcher(payload).matches()) {
                            String[] values = payload.split(",");
                            System.err.println(java.time.LocalTime.now() + " Phone video fps=" + values[0]
                                    + " maxGapMs=" + values[1] + " waitingEvents=" + values[2]);
                        }
                    }
                    if (str(p,"name").equals("phoneFocusChanged")) frames.editing(str(p,"payload").equals("1"));
                }

            }
        } catch (Exception ex) {
            if (method.equals("Target.attachedToTarget")) {
                String message = String.valueOf(ex.getMessage());
                var info = p.getAsJsonObject("targetInfo");
                if (!targetId.equals(str(info,"targetId"))) {
                    if (message.contains("Session closed") || message.contains("No session with given id")
                            || message.contains("No target with given id")) return;
                    System.err.println("Phone " + str(info,"type") + " setup failed: " + message);
                    // Never resume a secondary target whose network rules were not installed.
                    try { call(null,"Target.closeTarget","targetId",str(info,"targetId")); }
                    catch (IllegalStateException closeError) { System.err.println(closeError.getMessage()); }
                    return;
                }
                ready.completeExceptionally(ex);
                System.err.println("Chrome target setup failed: " + ex.getMessage());
                System.exit(1);
            }
            // Detached subframes can still have queued events.
            if (session.equals(page)) System.err.println("Phone event failed: " + method);
        }
    }

    private void logCodecSupport() {
        for (String mime : List.of("video/mp4; codecs=\"avc1.64001f\"", "audio/mp4; codecs=\"mp4a.40.29\"")) {
            var result = call(page,"Runtime.evaluate","expression","MediaSource.isTypeSupported('" + mime + "')",
                    "returnByValue",true).getAsJsonObject("result");
            System.err.println(mime + " supported=" + result.get("value"));
        }
    }

    private void streamFrame(ChromeConnection.ScreencastFrame frame) {
        String session = frame.session();
        if (!session.equals(captureSession)) return;
        chrome.ackFrame(session, frame.frameId());
        if (!visible) return;
        long received = frame.receivedNs();
        long sourceMs = frame.timestamp() > 0 ? Math.round(frame.timestamp() * 1000) : 0;
        long gap = received - lastStreamFrame;
        long sourceGap = lastSourceMs > 0 && sourceMs > 0 ? sourceMs - lastSourceMs : -1;
        lastSourceMs = sourceMs;
        lastStreamFrame = received;
        frames.observeStreamGap(Math.max(0,gap));
        frames.receivedFrame();
        // Each frame contains the whole page, so only the newest waiting frame is needed.
        latestFrame.poll();
        latestFrame.offer(frame);
        if (gap > 150_000_000L || sourceGap > 150) {
            System.err.printf("%tT Phone capture sourceGapMs=%d receiveGapMs=%d receiveToAckMs=%d%n",
                    System.currentTimeMillis(),sourceGap,gap/1_000_000,
                    (System.nanoTime()-received)/1_000_000);
        }
    }

    private void startFrames() {
        lastSourceMs = 0;
        lastStreamFrame = System.nanoTime();
        call(page,"Page.bringToFront");
        call(captureSession,"Page.startScreencast","format","jpeg","quality",75,"maxWidth",WIDTH,"maxHeight",HEIGHT,
                "everyNthFrame",1);
    }

    private void captureLoop() {
        long next = 0;
        try {
            while (!Thread.currentThread().isInterrupted()) {
                var frame = latestFrame.take();
                TimeUnit.NANOSECONDS.sleep(next - System.nanoTime());
                var newer = latestFrame.poll();
                if (!visible) continue;
                next = System.nanoTime() + 1_000_000_000L / FPS;
                try { paint(newer == null ? frame : newer); }
                catch (IOException malformed) { System.err.println("Invalid JPEG from phone screencast"); }
            }
        } catch (InterruptedException stopped) { Thread.currentThread().interrupt(); }
        finally { reader.dispose(); }
    }

    private void paint(ChromeConnection.ScreencastFrame frame) throws IOException {
        byte[] jpeg = Base64.getDecoder().decode(frame.data());
        try (var stream = new ByteArrayImageInputStream(jpeg)) {
            reader.setInput(stream, true, true);
            int width = reader.getWidth(0), height = reader.getHeight(0);
            if (captureImage == null || width != captureImage.getWidth() || height != captureImage.getHeight()) {
                System.err.printf("Phone capture size %dx%d -> texture %dx%d%n", width, height, WIDTH, HEIGHT);
                captureImage = width == WIDTH && height == HEIGHT ? decoded
                        : new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
                readParam.setDestination(captureImage);
            }
            reader.read(0, readParam);
        } finally { reader.setInput(null); }
        if (captureImage != decoded) {
            var graphics = decoded.createGraphics();
            try {
                graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                        java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                graphics.drawImage(captureImage, 0, 0, WIDTH, HEIGHT, null);
            } finally { graphics.dispose(); }
        }
        // Compare decoded pixels with the previous frame to find the region to send.
        byte[] bgr = decodedBgr;
        int[] pixels = rgba;
        int left = WIDTH, top = HEIGHT, right = -1, bottom = -1;
        int i = 0, j = 0;
        for (int y = 0; y < HEIGHT; y++) {
            boolean rowDirty = false;
            for (int x = 0; x < WIDTH; x++, i++, j += 3) {
                int color = 0xff000000 | (bgr[j] & 255) << 16 | (bgr[j+1] & 255) << 8 | (bgr[j+2] & 255);
                if (pixels[i] == color) continue;
                pixels[i] = color;
                rowDirty = true;
                if (x < left) left = x;
                if (x > right) right = x;
            }
            if (rowDirty) {
                if (top == HEIGHT) top = y;
                bottom = y;
            }
        }
        if (right >= left) frames.writeRgba(pixels, left, top, right - left + 1, bottom - top + 1);
    }

    private static final class ByteArrayImageInputStream extends ImageInputStreamImpl {
        private final byte[] data;

        ByteArrayImageInputStream(byte[] data) {
            this.data = data;
        }

        @Override public int read() {
            bitOffset = 0;
            return streamPos >= data.length ? -1 : data[(int) streamPos++] & 0xff;
        }

        @Override public int read(byte[] b, int off, int len) {
            bitOffset = 0;
            if (streamPos >= data.length) return -1;
            int count = (int) Math.min(len, data.length - streamPos);
            System.arraycopy(data, (int) streamPos, b, off, count);
            streamPos += count;
            return count;
        }

        @Override public long length() { return data.length; }
        @Override public boolean isCached() { return true; }
        @Override public boolean isCachedMemory() { return true; }
    }

    private static final String VIDEO_TIMING_SCRIPT = """
        (() => {
          if (window !== top) return;
          let current, callback, start, last, count, gap, waits;
          function reset(now) {
            start = now; last = now; count = 0; gap = 0; waits = 0;
          }
          function frame(now) {
            gap = Math.max(gap, now - last); last = now; count++;
            callback = current.requestVideoFrameCallback(frame);
          }
          function detach() {
            if (current) current.cancelVideoFrameCallback(callback);
            current = null;
          }
          addEventListener('playing', e => {
            const v = e.target;
            if (!(v instanceof HTMLVideoElement) || v === current) return;
            detach(); current = v; reset(performance.now()); callback = v.requestVideoFrameCallback(frame);
          }, true);
          addEventListener('waiting', e => { if (e.target === current) waits++; }, true);
          addEventListener('pause', e => { if (e.target === current) detach(); }, true);
          setInterval(() => {
            if (!current) return;
            if (!current.isConnected || current.ended || current.paused) { detach(); return; }
            const now = performance.now(), elapsed = now - start;
            if (elapsed < 5000) return;
            phoneVideoTiming([Math.round(1000 * count / elapsed), Math.round(Math.max(gap, now-last)), waits].join(','));
            reset(now);
          }, 5000);
        })()
        """;

    private static final String VOLUME_SCRIPT = """
        (() => {
          if (window !== top) return;
          if (typeof window.__phoneVolume !== 'number') window.__phoneVolume = 1;
          const sync = el => {
            if (!(el instanceof HTMLMediaElement)) return;
            const target = window.__phoneVolume;
            if (Math.abs(el.volume - target) > 0.005) el.volume = target;
          };
          window.__phoneApplyVolume = v => {
            window.__phoneVolume = Math.max(0, Math.min(1, v));
            document.querySelectorAll('video,audio').forEach(sync);
          };
          for (const evt of ['loadedmetadata', 'play', 'playing', 'volumechange']) {
            addEventListener(evt, e => sync(e.target), true);
          }
        })()
        """;

    private static final String FOCUS_SCRIPT = """
        (() => {
          const report = () => {
            const e = document.activeElement;
            phoneFocusChanged(e && (e.isContentEditable || e.matches('input,textarea,select')) ? '1' : '0');
          };
          addEventListener('focusin',report,true);
          addEventListener('focusout',() => queueMicrotask(report),true);
          if (window === top) {
            window.navigation?.addEventListener('navigate', e => {
              const u = new URL(e.destination.url);
              if (e.cancelable && !(u.protocol === 'https:' && (!u.port || u.port === '443') &&
                (u.hostname === 'tiktok.com' || u.hostname.endsWith('.tiktok.com')))) e.preventDefault();
            });
          }
        })()
        """;

    private void input(BrowserEvent e) {
        switch (e.kind()) {
            case BrowserEvent.HIDE -> {
                visible = false;
                call(captureSession,"Page.stopScreencast");
                latestFrame.clear();
                call(page,"Runtime.evaluate","expression","""
                    window.__phonePlaying = [...document.querySelectorAll('video,audio')].filter(m => !m.paused);
                    window.__phonePlaying.forEach(m => m.pause());
                    """);
                call(page,"Page.setWebLifecycleState","state","frozen");
            }
            case BrowserEvent.SHOW -> {
                if (!visible) {
                    call(page,"Page.setWebLifecycleState","state","active");
                    call(page,"Runtime.evaluate","expression","window.__phonePlaying?.filter(m=>m.isConnected).forEach(m=>m.play().catch(()=>{})); delete window.__phonePlaying");
                    visible = true;
                    startFrames();
                }
                if (pendingHomeReload || frames.status() < 0) {
                    pendingHomeReload = false;
                    autoRetries.set(0);
                    navigateHome();
                }
            }
            case BrowserEvent.RELOAD -> {
                if (visible) reloadPage();
            }
            case BrowserEvent.VOLUME -> {
                volumePercent = Math.clamp(e.a(), 0, 100);
                applyVolume();
            }
            case BrowserEvent.FOCUS -> call(page,"Page.bringToFront");
            case BrowserEvent.BLUR -> call(page,"Runtime.evaluate","expression","document.activeElement?.blur()");
            case BrowserEvent.TAP_KEY -> {
                key(true,e.a(),0);
                key(false,e.a(),0);
            }
            case BrowserEvent.KEY -> key(e.a() == KeyEvent.KEY_PRESSED, e.b(), e.c());
            case BrowserEvent.TEXT -> call(page,"Input.insertText","text",Character.toString(e.a()));
            case BrowserEvent.MOUSE -> {
                String type = switch (e.a()) {
                    case MouseEvent.MOUSE_PRESSED -> "mousePressed";
                    case MouseEvent.MOUSE_RELEASED -> "mouseReleased";
                    default -> "mouseMoved";
                };
                String button = switch (e.d()) { case 1 -> "left"; case 2 -> "middle"; case 3 -> "right"; default -> "none"; };
                int buttons = bit(e.e(),InputEvent.BUTTON1_DOWN_MASK,1) | bit(e.e(),InputEvent.BUTTON2_DOWN_MASK,4)
                        | bit(e.e(),InputEvent.BUTTON3_DOWN_MASK,2);
                call(page,"Input.dispatchMouseEvent","type",type,"x",e.b(),"y",e.c(),"button",button,
                        "buttons",buttons,"clickCount",e.f(),"modifiers",modifiers(e.e()));
            }
            case BrowserEvent.WHEEL -> call(page,"Input.dispatchMouseEvent","type","mouseWheel","x",e.a(),"y",e.b(),
                    "deltaX",0,"deltaY",e.c()*80,"modifiers",modifiers(e.d()));
        }
    }

    private void importCookies(byte[] payload) {
        try {
            var cookies = JsonParser.parseString(
                    new String(payload, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonArray();
            call(null, "Storage.clearCookies");
            int applied = 0;
            try {
                call(null, "Storage.setCookies", "cookies", cookies);
                applied = cookies.size();
            } catch (IllegalStateException batchFailure) {
                for (var elem : cookies) {
                    try {
                        call(null, "Storage.setCookies", "cookies", List.of(elem));
                        applied++;
                    } catch (IllegalStateException ignored) { /* Skip individual incompatible cookie. */ }
                }
            }
            System.err.println("Imported " + applied + "/" + cookies.size() + " TikTok session cookies");
            autoRetries.set(0);
            if (visible) {
                pendingHomeReload = false;
                navigateHome();
            } else {
                pendingHomeReload = true;
            }
        } catch (RuntimeException failure) {
            System.err.println("Failed to import TikTok cookies: " + failure.getMessage());
        }
    }

    private void applyVolume() {
        if (page == null) return;
        double level = volumePercent / 100.0;
        String expr = String.format(java.util.Locale.ROOT,
                "window.__phoneApplyVolume ? window.__phoneApplyVolume(%.4f) : (window.__phoneVolume = %.4f)",
                level, level);
        try {
            call(page, "Runtime.evaluate", "expression", expr);
        } catch (IllegalStateException ignored) { /* Page navigating or closing. */ }
    }

    private void applyVolumeAsync() {
        if (volumePercent == 100) return;
        Thread.startVirtualThread(this::applyVolume);
    }

    private void reloadPage() {
        autoRetries.set(0);
        frames.status(0);
        try {
            call(captureSession,"Page.stopScreencast");
            latestFrame.clear();
            call(page,"Page.reload");
        } catch (IllegalStateException failure) {
            frames.status(-1);
            System.err.println("Phone page reload failed");
        } finally {
            try { startFrames(); }
            catch (IllegalStateException failure) {
                frames.status(-1);
                System.err.println("Phone capture restart failed");
            }
        }
    }

    private static int bit(int value, int mask, int flag) { return (value & mask) == 0 ? 0 : flag; }
    private static int modifiers(int m) {
        return bit(m,InputEvent.ALT_DOWN_MASK,1) | bit(m,InputEvent.CTRL_DOWN_MASK,2)
                | bit(m,InputEvent.META_DOWN_MASK,4) | bit(m,InputEvent.SHIFT_DOWN_MASK,8);
    }
    private void key(boolean down, int vk, int mods) {
        String name = switch (vk) {
            case KeyEvent.VK_SPACE -> " ";
            case KeyEvent.VK_ENTER -> "Enter";
            case KeyEvent.VK_LEFT -> "ArrowLeft";
            case KeyEvent.VK_RIGHT -> "ArrowRight";
            case KeyEvent.VK_UP -> "ArrowUp";
            case KeyEvent.VK_DOWN -> "ArrowDown";
            case KeyEvent.VK_CONTROL -> "Control";
            case KeyEvent.VK_PAGE_UP -> "PageUp";
            case KeyEvent.VK_PAGE_DOWN -> "PageDown";
            case KeyEvent.VK_BACK_SPACE -> "Backspace";
            default -> (vk >= 'A' && vk <= 'Z' && (mods & InputEvent.SHIFT_DOWN_MASK) == 0)
                    ? Character.toString(vk + 32) : KeyEvent.getKeyText(vk);
        };
        String code = vk >= 'A' && vk <= 'Z' ? "Key"+(char)vk : vk == KeyEvent.VK_SPACE ? "Space" : name;
        int windowsCode = switch (vk) { case KeyEvent.VK_ENTER -> 13; case KeyEvent.VK_DELETE -> 46;
            case KeyEvent.VK_INSERT -> 45; default -> vk; };
        call(page,"Input.dispatchKeyEvent","type",down ? "rawKeyDown" : "keyUp","key",name,"code",code,
                "windowsVirtualKeyCode",windowsCode,"modifiers",modifiers(mods));
    }
}
