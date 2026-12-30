package mousemaster.platform.linux;

import mousemaster.platform.linux.DbusConnection.DbusException;
import mousemaster.platform.linux.DbusConnection.Variant;
import mousemaster.screen.Screen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** GNOME gives the images of a screen only as a video. */
final class MutterDesktopCapture {

    private static final Logger logger = LoggerFactory.getLogger(MutterDesktopCapture.class);

    private static final String mutterService = "org.gnome.Mutter.ScreenCast";
    private static final String mutterPath = "/org/gnome/Mutter/ScreenCast";
    private static final String sessionInterface = mutterService + ".Session";
    private static final String streamInterface = mutterService + ".Stream";
    private static final int hiddenCursor = 0;
    private static final Duration imageTimeout = Duration.ofSeconds(1);
    private static final Duration imagePollInterval = Duration.ofMillis(1);
    private static final Duration maxImageInterval = Duration.ofMillis(100);
    /** A new video takes a moment to start, but GNOME shows an orange sign while one runs. */
    private static final Duration idleDuration = Duration.ofSeconds(5);

    private record Screencast(String sessionPath, PipewireStream stream) {
    }

    private final DbusConnection connection;
    private final LinuxWindowSystem windowSystem;
    private final Map<String, Integer> nodeIdByStreamPath = new HashMap<>();
    private final Map<Screen, Screencast> screencastByScreen = new HashMap<>();
    private Instant lastCaptureTime;

    MutterDesktopCapture(DbusConnection connection, LinuxWindowSystem windowSystem) {
        this.connection = connection;
        this.windowSystem = windowSystem;
        connection.addSignalListener(streamInterface, "PipeWireStreamAdded",
                message -> nodeIdByStreamPath.put(message.path(),
                        (Integer) message.body().getFirst()));
        connection.addSignalListener(sessionInterface, "Closed",
                message -> sessionClosed(message.path()));
    }

    private void sessionClosed(String sessionPath) {
        for (Screen screen : List.copyOf(screencastByScreen.keySet()))
            if (screencastByScreen.get(screen).sessionPath.equals(sessionPath))
                screencastByScreen.remove(screen).stream.close();
    }

    private Screencast start(Screen screen) {
        String sessionPath = (String) connection.call(mutterService, mutterPath, mutterService,
                "CreateSession", "a{sv}", Map.of()).getFirst();
        try {
            String streamPath = (String) connection.call(mutterService, sessionPath,
                    sessionInterface, "RecordMonitor", "sa{sv}", windowSystem.name(screen),
                    Map.of("cursor-mode", new Variant("u", hiddenCursor))).getFirst();
            connection.call(mutterService, sessionPath, sessionInterface, "Start", "");
            Instant endTime = Instant.now().plus(imageTimeout);
            while (!nodeIdByStreamPath.containsKey(streamPath))
                connection.waitForMessages(endTime);
            return new Screencast(sessionPath,
                    new PipewireStream(nodeIdByStreamPath.remove(streamPath)));
        }
        catch (RuntimeException e) {
            stopSession(sessionPath);
            throw e;
        }
    }

    private void stop(Screencast screencast) {
        screencast.stream.close();
        stopSession(screencast.sessionPath);
    }

    private void stopSession(String sessionPath) {
        try {
            connection.call(mutterService, sessionPath, sessionInterface, "Stop", "");
        }
        catch (DbusException e) {
            logger.debug("Unable to stop the video of the screen", e);
        }
    }

    LinuxCapturedImage capture(Screen screen) {
        lastCaptureTime = Instant.now();
        if (!screencastByScreen.containsKey(screen))
            screencastByScreen.put(screen, start(screen));
        PipewireStream stream = screencastByScreen.get(screen).stream;
        stream.receiveImages();
        boolean imageReceived = windowSystem.showingWindows(screen) ?
                receiveImageWithoutWindows(screen, stream) :
                receiveImageSince(0, stream, imageTimeout);
        if (!imageReceived) {
            Screencast screencast = screencastByScreen.remove(screen);
            // The user can have stopped the video, and we then closed the stream.
            if (screencast != null)
                stop(screencast);
            throw new IllegalStateException("GNOME sends no image of the screen");
        }
        return stream.lastImage().scaled(screen.rectangle().width(),
                screen.rectangle().height());
    }

    /** Images from before the windows were hidden can still come. */
    private boolean receiveImageWithoutWindows(Screen screen, PipewireStream stream) {
        windowSystem.hideWindows(screen);
        long hideTime = System.nanoTime();
        try {
            // GNOME replies after it has hidden the windows.
            connection.call(mutterService, mutterPath, DbusConnection.propertiesInterface, "Get",
                    "ss", mutterService, "Version");
            long replyTime = System.nanoTime();
            // The user can stop the video at any time, and we then close the stream.
            if (!screencastByScreen.containsKey(screen))
                return false;
            // The only new image of a screen that does not change can be older than the reply.
            return receiveImageSince(replyTime, stream, maxImageInterval) ||
                   stream.lastImageTime() >= hideTime ||
                   receiveImageSince(replyTime, stream, imageTimeout);
        }
        finally {
            windowSystem.showWindows(screen);
        }
    }

    private static boolean receiveImageSince(long time, PipewireStream stream,
                                             Duration timeout) {
        Instant endTime = Instant.now().plus(timeout);
        while (!stream.hasImage() || stream.lastImageTime() < time) {
            if (Instant.now().isAfter(endTime))
                return false;
            try {
                Thread.sleep(imagePollInterval);
            }
            catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            stream.receiveImages();
        }
        return true;
    }

    void update() {
        for (Screencast screencast : screencastByScreen.values())
            screencast.stream.receiveImages();
        if (screencastByScreen.isEmpty() ||
            Instant.now().isBefore(lastCaptureTime.plus(idleDuration)))
            return;
        List<Screencast> screencasts = List.copyOf(screencastByScreen.values());
        screencastByScreen.clear();
        screencasts.forEach(this::stop);
    }

}
