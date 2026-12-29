package mousemaster.ocr;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mousemaster.ocr.TextRecognizer.Word;
import mousemaster.screen.Point;
import mousemaster.screen.Rectangle;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Rewrites the screens under src/test/resources/vision by driving Chrome. Each page
 * reports the elements it considers clickable and its text, so the targets and the text
 * need no labeling by hand.
 */
public class CaptureCorpus {

    /**
     * A screen in points from the top left corner of the main screen of macOS, or in the
     * coordinates of Chrome on Windows. The visible rectangle leaves out the menu bar and the Dock.
     */
    public record LogicalScreen(Rectangle rectangle, Rectangle visibleRectangle, int scale) {
    }

    private static final int viewportWidth = 1280, viewportHeight = 720;
    private static final int port = 9333;
    private static final Duration settleDuration = Duration.ofMillis(3500);
    private static final int inkBrightnessDifference = 40;
    private static final double minimumInkPercent = 0.03;
    /** The distance of the pointer from the bottom left corner of the main screen. */
    private static final int pointerMargin = 2;

    private record Typeface(String name, List<String> families) {
    }

    /** Typefaces of Google Fonts, unlike the typefaces of macOS and Windows. */
    private static final List<Typeface> typefaces = List.of(
            new Typeface("noto", List.of("Noto Sans", "Noto Sans Arabic", "Noto Sans Hebrew",
                    "Noto Sans Thai", "Noto Sans SC", "Noto Sans TC", "Noto Sans JP",
                    "Noto Sans KR")),
            new Typeface("roboto", List.of("Roboto")),
            new Typeface("open-sans", List.of("Open Sans")));

    /** A null imposed typeface leaves the page in its own typefaces. */
    private record Page(String name, String url, double scale, boolean dark,
                        Typeface imposedTypeface) {
    }

    private static final List<Page> pages = new ArrayList<>(List.of(
            new Page("excalidraw", "https://excalidraw.com/", 3, false, null),
            new Page("github", "https://github.com/microsoft/vscode/issues", 3, false, null),
            new Page("hn", "https://news.ycombinator.com/", 3, false, null),
            new Page("vscode", "https://vscode.dev/", 3, false, null),
            new Page("wikipedia", "https://en.wikipedia.org/wiki/Computer_vision", 3, false,
                    null),
            new Page("blocks", "blocks.html", 3, false, null),
            new Page("characters", "characters.html", 3, false, null)));

    static {
        List<String> htmlNames = new ArrayList<>(List.of("ui", "code", "article", "scripts"));
        List<String> languageHtmlNames = new ArrayList<>();
        for (String language : List.of("en", "fr", "it", "de", "es", "pt-BR", "vi", "tr", "id",
                "cs", "da", "nl", "nb", "nn", "ms", "pl", "ro", "sv", "ru", "uk", "zh-Hans",
                "zh-Hant", "yue-Hans", "yue-Hant", "ja", "ko", "ar", "ars", "th", "hu", "fi", "et",
                "lv", "lt", "sk", "sl", "hr", "bs", "sr", "ca", "gl", "eu", "is", "ga", "cy", "mt",
                "sq", "af", "bg", "mk", "be", "el", "he", "fa", "ur"))
            languageHtmlNames.add("language-" + language);
        htmlNames.addAll(languageHtmlNames);
        for (String htmlName : htmlNames)
            for (boolean dark : List.of(false, true))
                for (double scale : List.of(1.0, 1.5, 2.0)) {
                    String name = htmlName + (dark ? "-dark-" : "-light-") +
                                  Math.round(scale * 100);
                    pages.add(new Page(name, htmlName + ".html", scale, dark, null));
                    if (languageHtmlNames.contains(htmlName))
                        for (Typeface typeface : typefaces)
                            pages.add(new Page(name + "-" + typeface.name(), htmlName + ".html",
                                    scale, dark, typeface));
                }
    }

    private static final String targetsScript = """
            (() => {
              const selector = 'a[href], button, input, select, textarea, summary,'
                + '[role="button"], [role="link"], [role="tab"], [role="menuitem"],'
                + '[role="checkbox"]';
              const rows = [];
              for (const element of document.querySelectorAll(selector)) {
                const box = element.getBoundingClientRect();
                if (box.width < 8 || box.height < 8) continue;
                if (box.bottom <= 0 || box.right <= 0) continue;
                if (box.top >= innerHeight || box.left >= innerWidth) continue;
                const style = getComputedStyle(element);
                if (style.visibility === 'hidden' || style.display === 'none') continue;
                if (parseFloat(style.opacity) < 0.1) continue;
                const x = box.left + box.width / 2, y = box.top + box.height / 2;
                if (x < 0 || y < 0 || x >= innerWidth || y >= innerHeight) continue;
                const topmost = document.elementFromPoint(x, y);
                if (!topmost) continue;
                if (element !== topmost && !element.contains(topmost)
                    && !topmost.contains(element)) continue;
                const label = (element.innerText || element.value
                  || element.getAttribute('aria-label') || '').trim();
                rows.push([box.left, box.top, box.width, box.height,
                  element.tagName.toLowerCase(),
                  label.slice(0, 40).replace(/\\s+/g, ' ')].join('\\t'));
              }
              return rows.join('\\n');
            })()
            """;

    private static final String blocksScript = """
            [...document.querySelectorAll('[data-block]')].map(element => {
              const box = element.getBoundingClientRect();
              return [box.left, box.top, box.width, box.height].join('\\t');
            }).join('\\n')
            """;

    private static final String charactersScript = """
            (() => {
              const rows = [];
              const segmenter = new Intl.Segmenter('en', {granularity: 'grapheme'});
              for (const element of document.querySelectorAll('[data-characters]')) {
                const walker = document.createTreeWalker(element, NodeFilter.SHOW_TEXT);
                for (let node = walker.nextNode(); node; node = walker.nextNode()) {
                  for (const {segment, index} of segmenter.segment(node.data)) {
                    if (!segment.trim()) continue;
                    const range = document.createRange();
                    range.setStart(node, index);
                    range.setEnd(node, index + segment.length);
                    const box = range.getBoundingClientRect();
                    rows.push([box.left, box.top, box.width, box.height, segment].join('\\t'));
                  }
                }
              }
              return rows.join('\\n');
            })()
            """;

    private static final Gson gson = new Gson();

    private final BlockingQueue<String> messages = new LinkedBlockingQueue<>();
    private WebSocket socket;
    private int lastId;

    public static void main(String[] args) throws Exception {
        Path directory = Path.of("src/test/resources/vision");
        if (!Files.isDirectory(directory))
            throw new IllegalStateException("run from the project root: " + directory);
        for (String argument : args)
            if (pages.stream().noneMatch(page -> page.name().equals(argument) ||
                                                 page.url().equals(argument)))
                throw new IllegalArgumentException("no page named " + argument);
        Process chrome = launchChrome(List.of("--headless=new", "--hide-scrollbars"));
        try {
            for (Page page : pages) {
                if (args.length > 0 && !List.of(args).contains(page.name()) &&
                    !List.of(args).contains(page.url()))
                    continue;
                CaptureCorpus connection = new CaptureCorpus();
                try {
                    connection.open(newTabSocketUrl());
                    connection.capture(directory, page);
                }
                catch (Exception e) {
                    System.out.printf("%-12s failed: %s%n", page.name(), e);
                }
                finally {
                    connection.close();
                }
            }
        }
        finally {
            quit(chrome);
        }
    }

    static Process launchChrome(List<String> arguments) throws Exception {
        Path profile = Files.createTempDirectory("mousemaster-capture");
        Files.createDirectories(profile.resolve("Default"));
        Files.writeString(profile.resolve("Default/Preferences"),
                "{\"translate\": {\"enabled\": false}}");
        List<String> command = new ArrayList<>(List.of(chromeBinary(),
                "--remote-debugging-port=" + port, "--user-data-dir=" + profile,
                "--no-first-run", "--no-default-browser-check", "--disable-extensions"));
        command.addAll(arguments);
        command.add("about:blank");
        Process chrome = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
        for (int attempt = 0; attempt < 100; attempt++) {
            try {
                get("/json/version");
                return chrome;
            }
            catch (Exception e) {
                Thread.sleep(100);
            }
        }
        quit(chrome);
        throw new IllegalStateException("Chrome did not open a debugging port");
    }

    /** Chrome's own processes outlive it on Windows. */
    static void quit(Process chrome) throws InterruptedException {
        chrome.descendants().forEach(ProcessHandle::destroyForcibly);
        chrome.destroy();
        chrome.waitFor(10, TimeUnit.SECONDS);
    }

    private static String chromeBinary() {
        List<String> candidates = List.of(
                "C:/Program Files/Google/Chrome/Application/chrome.exe",
                "C:/Program Files (x86)/Google/Chrome/Application/chrome.exe",
                "C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe",
                "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome",
                "/usr/bin/google-chrome");
        for (String candidate : candidates)
            if (Files.isExecutable(Path.of(candidate)))
                return candidate;
        throw new IllegalStateException("no Chrome found in " + candidates);
    }

    private static String get(String path) throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + path)).build(),
                        HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200)
            throw new IllegalStateException(path + " returned " + response.statusCode());
        return response.body();
    }

    private static String newTabSocketUrl() throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient()
                .send(HttpRequest.newBuilder(URI.create(
                                "http://127.0.0.1:" + port + "/json/new?about:blank"))
                        .method("PUT", HttpRequest.BodyPublishers.noBody()).build(),
                        HttpResponse.BodyHandlers.ofString());
        return JsonParser.parseString(response.body()).getAsJsonObject()
                         .get("webSocketDebuggerUrl").getAsString();
    }

    /** The socket URL of a new window that Chrome opens without activating it. */
    static String newBackgroundWindowSocketUrl() throws Exception {
        CaptureCorpus connection = new CaptureCorpus();
        connection.open(JsonParser.parseString(get("/json/version")).getAsJsonObject()
                                  .get("webSocketDebuggerUrl").getAsString());
        try {
            String targetId = connection.send("Target.createTarget", params("url", "about:blank",
                    "newWindow", true, "background", true)).get("targetId").getAsString();
            return "ws://127.0.0.1:" + port + "/devtools/page/" + targetId;
        }
        finally {
            connection.close();
        }
    }

    void open(String socketUrl) throws Exception {
        StringBuilder partial = new StringBuilder();
        socket = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create(socketUrl), new WebSocket.Listener() {
                    @Override
                    public void onOpen(WebSocket webSocket) {
                        webSocket.request(Long.MAX_VALUE);
                    }

                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data,
                                                     boolean last) {
                        partial.append(data);
                        if (last) {
                            messages.add(partial.toString());
                            partial.setLength(0);
                        }
                        return null;
                    }
                }).get(30, TimeUnit.SECONDS);
    }

    void close() {
        if (socket != null)
            socket.sendClose(WebSocket.NORMAL_CLOSURE, "done");
    }

    JsonObject send(String method, JsonObject params) throws Exception {
        int id = ++lastId;
        JsonObject command = new JsonObject();
        command.addProperty("id", id);
        command.addProperty("method", method);
        command.add("params", params);
        socket.sendText(gson.toJson(command), true).get(30, TimeUnit.SECONDS);
        for (long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
             System.nanoTime() < deadline; ) {
            String message = messages.poll(1, TimeUnit.SECONDS);
            if (message == null)
                continue;
            JsonObject object = JsonParser.parseString(message).getAsJsonObject();
            if (object.has("id") && object.get("id").getAsInt() == id) {
                if (object.has("error"))
                    throw new IllegalStateException(method + ": " + object.get("error"));
                return object.getAsJsonObject("result");
            }
        }
        throw new IllegalStateException(method + " timed out");
    }

    static JsonObject params(Object... keysAndValues) {
        JsonObject params = new JsonObject();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            String key = (String) keysAndValues[i];
            Object value = keysAndValues[i + 1];
            if (value instanceof Number number)
                params.addProperty(key, number);
            else if (value instanceof Boolean flag)
                params.addProperty(key, flag);
            else if (value instanceof JsonElement element)
                params.add(key, element);
            else
                params.addProperty(key, (String) value);
        }
        return params;
    }

    private void capture(Path directory, Page page) throws Exception {
        String name = page.name(), url = page.url();
        double scale = page.scale();
        send("Emulation.setDeviceMetricsOverride",
                params("width", viewportWidth, "height", viewportHeight,
                        "deviceScaleFactor", scale, "mobile", false));
        JsonArray features = new JsonArray();
        features.add(params("name", "prefers-color-scheme", "value",
                page.dark() ? "dark" : "light"));
        send("Emulation.setEmulatedMedia", params("features", features));
        send("Page.enable", params());
        send("Page.navigate", params("url",
                url.startsWith("https:") ? url : directory.resolve(url).toUri().toString()));
        Thread.sleep(settleDuration);
        if (page.imposedTypeface() != null) {
            List<String> families = page.imposedTypeface().families();
            String styleSheetUrl = "https://fonts.googleapis.com/css2?" + String.join("&",
                    families.stream().map(family -> "family=" + family.replace(' ', '+') +
                                                    ":wght@400;600;700").toList()) +
                                   "&display=block";
            String familyRule = "* { font-family: \"" + String.join("\", \"", families) +
                                "\", sans-serif !important; }";
            evaluate("(() => { const link = document.createElement('link'); " +
                     "link.rel = 'stylesheet'; link.href = " + gson.toJson(styleSheetUrl) +
                     "; document.head.appendChild(link); " +
                     "const style = document.createElement('style'); " +
                     "style.textContent = " + gson.toJson(familyRule) + "; " +
                     "document.head.appendChild(style); return ''; })()");
            Thread.sleep(settleDuration);
        }
        String targetRows = evaluate(targetsScript);
        String blockRows = evaluate(blocksScript);
        String characterRows = evaluate(charactersScript);
        byte[] png = Base64.getDecoder().decode(
                send("Page.captureScreenshot", params("format", "png")).get("data")
                        .getAsString());
        Files.write(directory.resolve(name + ".png"), png);
        Map<Rectangle, String> targetRowByRectangle = new LinkedHashMap<>();
        for (String row : targetRows.isEmpty() ? new String[0] : targetRows.split("\n")) {
            String[] parts = row.split("\t", -1);
            Rectangle rectangle = pixelRectangle(Double.parseDouble(parts[0]),
                    Double.parseDouble(parts[1]), Double.parseDouble(parts[2]),
                    Double.parseDouble(parts[3]), scale);
            if (targetRowByRectangle.keySet().stream()
                                    .noneMatch(kept -> nearlySame(kept, rectangle)))
                targetRowByRectangle.put(rectangle,
                        rectangleRow(rectangle) + "\t" + parts[4] + "\t" + parts[5]);
        }
        if (!targetRowByRectangle.isEmpty())
            Files.write(directory.resolve(name + ".tsv"), targetRowByRectangle.values());
        if (!blockRows.isEmpty()) {
            List<String> blocks = new ArrayList<>();
            for (String row : blockRows.split("\n")) {
                String[] parts = row.split("\t");
                blocks.add(rectangleRow(pixelRectangle(Double.parseDouble(parts[0]),
                        Double.parseDouble(parts[1]), Double.parseDouble(parts[2]),
                        Double.parseDouble(parts[3]), scale)));
            }
            Files.write(directory.resolve(name + "-blocks.tsv"), blocks);
        }
        if (!characterRows.isEmpty()) {
            List<String> characters = new ArrayList<>();
            for (String row : characterRows.split("\n")) {
                String[] parts = row.split("\t", -1);
                characters.add(rectangleRow(pixelRectangle(Double.parseDouble(parts[0]),
                        Double.parseDouble(parts[1]), Double.parseDouble(parts[2]),
                        Double.parseDouble(parts[3]), scale)) + "\t" + parts[4]);
            }
            Files.write(directory.resolve(name + "-characters.tsv"), characters);
            writeWords(directory.resolve(name + "-words.tsv"),
                    words(characterRows, new Point(0, 0), scale));
        }
        System.out.printf("%-12s %d targets, %d KB%n", name, targetRowByRectangle.size(),
                png.length / 1024);
    }

    /** An element can have a rectangle where it draws nothing. */
    public static boolean inked(Rectangle rectangle, BufferedImage image) {
        int left = Math.max(0, rectangle.x());
        int top = Math.max(0, rectangle.y());
        int right = Math.min(image.getWidth(), rectangle.x() + rectangle.width());
        int bottom = Math.min(image.getHeight(), rectangle.y() + rectangle.height());
        if (right <= left || bottom <= top)
            return false;
        int[] brightness = new int[(right - left) * (bottom - top)];
        for (int y = top, index = 0; y < bottom; y++)
            for (int x = left; x < right; x++, index++)
                brightness[index] = brightness(image.getRGB(x, y));
        int median = Arrays.stream(brightness).sorted().toArray()[brightness.length / 2];
        long farPixelCount = Arrays.stream(brightness)
                                   .filter(value -> Math.abs(value - median) >
                                                    inkBrightnessDifference)
                                   .count();
        return farPixelCount >= minimumInkPercent * brightness.length;
    }

    static int brightness(int rgb) {
        return ((rgb >> 16 & 0xff) + (rgb >> 8 & 0xff) + (rgb & 0xff)) / 3;
    }

    /**
     * A word is a run of characters that touch each other on one line. The words are in pixels
     * of an image that shows the viewport at viewportTopLeft.
     */
    static List<Word> words(String characterRows, Point viewportTopLeft, double scale) {
        if (characterRows.isEmpty())
            return List.of();
        List<Word> words = new ArrayList<>();
        StringBuilder text = new StringBuilder();
        double left = 0, top = 0, right = 0, bottom = 0;
        for (String row : characterRows.split("\n")) {
            String[] parts = row.split("\t", -1);
            double x = Double.parseDouble(parts[0]) + viewportTopLeft.x() / scale;
            double y = Double.parseDouble(parts[1]) + viewportTopLeft.y() / scale;
            double width = Double.parseDouble(parts[2]), height = Double.parseDouble(parts[3]);
            boolean touches = Math.max(left, x) - Math.min(right, x + width) < height / 10 &&
                              Math.abs(y - top) < height / 2;
            if (!text.isEmpty() && !touches) {
                words.add(new Word(text.toString(),
                        pixelRectangle(left, top, right - left, bottom - top, scale), List.of()));
                text.setLength(0);
            }
            if (text.isEmpty()) {
                left = x;
                top = y;
                right = x + width;
                bottom = y + height;
            }
            else {
                left = Math.min(left, x);
                top = Math.min(top, y);
                right = Math.max(right, x + width);
                bottom = Math.max(bottom, y + height);
            }
            text.append(parts[4]);
        }
        words.add(new Word(text.toString(),
                pixelRectangle(left, top, right - left, bottom - top, scale), List.of()));
        return words;
    }

    String evaluate(String script) throws Exception {
        return send("Runtime.evaluate", params("expression", script, "returnByValue", true))
                .getAsJsonObject("result").get("value").getAsString();
    }

    public static Rectangle pixelRectangle(double x, double y, double width, double height,
                                           double scale) {
        return new Rectangle((int) Math.round(x * scale), (int) Math.round(y * scale),
                (int) Math.round(width * scale), (int) Math.round(height * scale));
    }

    private static String rectangleRow(Rectangle rectangle) {
        return rectangle.x() + "\t" + rectangle.y() + "\t" + (rectangle.x() + rectangle.width()) +
               "\t" + (rectangle.y() + rectangle.height());
    }

    public static void writeWords(Path file, List<Word> words) throws Exception {
        Files.write(file,
                words.stream().map(word -> rectangleRow(word.rectangle()) + "\t" + word.text())
                     .toList());
    }

    /** The screens of macOS, the main screen first. */
    public static List<LogicalScreen> macosScreens() throws Exception {
        String output = run("osascript", "-l", "JavaScript", "-e", """
                ObjC.import('AppKit');
                const screens = $.NSScreen.screens, rows = [];
                const height = screens.objectAtIndex(0).frame.size.height;
                for (let i = 0; i < screens.count; i++) {
                  const screen = screens.objectAtIndex(i), frame = screen.frame,
                    visible = screen.visibleFrame;
                  rows.push([frame.origin.x, height - frame.origin.y - frame.size.height,
                    frame.size.width, frame.size.height, visible.origin.x,
                    height - visible.origin.y - visible.size.height, visible.size.width,
                    visible.size.height, screen.backingScaleFactor].join(' '));
                }
                rows.join('\\n')
                """);
        List<LogicalScreen> screens = new ArrayList<>();
        for (String row : output.strip().split("\n")) {
            int[] values = Arrays.stream(row.split(" "))
                                 .mapToInt(value -> (int) Math.round(Double.parseDouble(value)))
                                 .toArray();
            screens.add(new LogicalScreen(
                    new Rectangle(values[0], values[1], values[2], values[3]),
                    new Rectangle(values[4], values[5], values[6], values[7]), values[8]));
        }
        return screens;
    }

    /** Closes the alerts of macOS and moves the pointer to the bottom left corner of the main
     *  screen, out of the captures. */
    public static void clearMacosScreens(List<LogicalScreen> screens) throws Exception {
        run("killall", "UserNotificationCenter");
        run("osascript", "-l", "JavaScript", "-e", "ObjC.import('CoreGraphics'); " +
                "$.CGWarpMouseCursorPosition($.CGPointMake(" + pointerMargin + ", " +
                (screens.getFirst().rectangle().height() - pointerMargin) + "))");
    }

    /** Brings the process to the front and hides the windows of the other apps. */
    public static void showOnly(long processId) throws Exception {
        run("osascript", "-e", "tell application \"System Events\" to set frontmost of " +
                               "(first process whose unix id is " + processId + ") to true",
                "-e", "tell application \"System Events\" to set visible of " +
                      "(every process whose background only is false and unix id is not " +
                      processId + ") to false");
    }

    /** The capture of a screen of macOS, written to the file. */
    public static BufferedImage captureMacosScreen(Path file, int screenCount, int screenIndex)
            throws Exception {
        List<Path> files = new ArrayList<>();
        for (int index = 0; index < screenCount; index++)
            files.add(index == screenIndex ? file : Files.createTempFile("screen", ".png"));
        List<String> command = new ArrayList<>(List.of("screencapture", "-x"));
        files.forEach(each -> command.add(each.toString()));
        run(command.toArray(String[]::new));
        for (Path each : files)
            if (!each.equals(file))
                Files.delete(each);
        return ImageIO.read(file.toFile());
    }

    public static String run(String... command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        process.waitFor();
        return output;
    }

    private static boolean nearlySame(Rectangle kept, Rectangle target) {
        return Math.abs(kept.x() - target.x()) < 6 && Math.abs(kept.y() - target.y()) < 6;
    }
}
