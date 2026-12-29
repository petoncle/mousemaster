package mousemaster.platform.macos;

import com.sun.jna.CallbackReference;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import io.qt.core.QPoint;
import mousemaster.platform.DesktopCapture;
import mousemaster.platform.DesktopChanges;
import mousemaster.screen.Rectangle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

/** One stream per display, covering it whole. The frame it delivered last is that display until
 *  it delivers another. Each frame tells the rectangles that it changed. */
final class MacosDesktopCapture {

    private static final Logger logger = LoggerFactory.getLogger(MacosDesktopCapture.class);

    private static final ObjectiveC objectiveC = ObjectiveC.INSTANCE;
    private static final Pointer alloc = objectiveC.sel_registerName("alloc");
    private static final Pointer init = objectiveC.sel_registerName("init");
    private static final Pointer count = objectiveC.sel_registerName("count");
    private static final Pointer objectAtIndex =
            objectiveC.sel_registerName("objectAtIndex:");
    private static final Pointer frame = objectiveC.sel_registerName("frame");
    private static final Duration maxWait = Duration.ofSeconds(5);
    private static final long bgraPixelFormat = 0x42475241;
    private static final String screenCaptureKitPath =
            "/System/Library/Frameworks/ScreenCaptureKit.framework/ScreenCaptureKit";
    /** The key of the rectangles that a frame changed, in its attachments. */
    private static final Pointer dirtyRectsKey = NativeLibrary.getInstance(screenCaptureKitPath)
            .getGlobalVariableAddress("SCStreamFrameInfoDirtyRects").getPointer(0);
    private static final Pointer frameStatusKey = NativeLibrary.getInstance(screenCaptureKitPath)
            .getGlobalVariableAddress("SCStreamFrameInfoStatus").getPointer(0);
    static final int completeFrameStatus = 0;

    private static final AtomicReference<CompletableFuture<Pointer>> completion =
            new AtomicReference<>();
    /** The stream hands a frame to its own output instance, which names the display. */
    private static final Map<Pointer, MacosDesktopCapture> capturesByOutput =
            new ConcurrentHashMap<>();
    private static Pointer outputClass;

    private final Rectangle displayRectangle;
    private final DesktopChanges desktopChanges;
    private final Pointer frameDispatchQueue =
            Libc.INSTANCE.dispatch_queue_create("mousemaster.capture", null);
    private final Lock latestLock = new ReentrantLock();
    private Pointer latest;
    private final AtomicReference<Pointer> stream = new AtomicReference<>();
    private Pointer streamOutput;
    /** A stream that starts while its display is watched watches it from its start. */
    private volatile boolean watched;

    MacosDesktopCapture(Rectangle displayRectangle, DesktopChanges desktopChanges) {
        this.displayRectangle = displayRectangle;
        this.desktopChanges = desktopChanges;
    }

    /** ScreenCaptureKit reports the display in points, the desktop is in pixels. */
    private static Rectangle rectangle(CoreGraphics.CGRect.ByValue frame) {
        return new Rectangle((int) Math.round(frame.x), (int) Math.round(frame.y),
                (int) Math.round(frame.width), (int) Math.round(frame.height));
    }

    private static final ObjectiveC.BlockHandler contentHandler = (block, content, error) -> {
        CompletableFuture<Pointer> answer = completion.get();
        if (content == null)
            answer.completeExceptionally(
                    new IllegalStateException(ObjectiveC.errorMessage(error)));
        else if (!answer.complete(CoreFoundation.INSTANCE.CFRetain(content)))
            CoreFoundation.INSTANCE.CFRelease(content);
    };
    private static final Pointer contentBlock = ObjectiveC.block(contentHandler);

    private static final ObjectiveC.BlockHandler startHandler = (block, error, unused) -> {
        if (error != null)
            logger.warn("Desktop capture failed to start: " + ObjectiveC.errorMessage(error));
    };
    private static final Pointer startBlock = ObjectiveC.block(startHandler);

    private static final ObjectiveC.StreamStopHandler stopHandler =
            (self, selector, ofStream, error) -> {
                logger.debug("Desktop capture stopped: " + ObjectiveC.errorMessage(error));
                capturesByOutput.get(self).releaseStream();
            };

    private static final ObjectiveC.FrameOutput frameOutput =
            (self, selector, ofStream, sampleBuffer, type) -> {
                Pointer pixelBuffer =
                        CoreMedia.INSTANCE.CMSampleBufferGetImageBuffer(sampleBuffer);
                if (pixelBuffer == null)
                    return;
                MacosDesktopCapture capture = capturesByOutput.get(self);
                if (capture == null || !ofStream.equals(capture.stream.get()))
                    return;
                int frameStatus = frameStatus(sampleBuffer);
                if (frameStatus != completeFrameStatus) {
                    logger.debug("Desktop capture dropped a frame of status " + frameStatus);
                    return;
                }
                capture.replaceLatest(CoreFoundation.INSTANCE.CFRetain(pixelBuffer));
                if (capture.watched)
                    capture.desktopChanges.add(capture.changedRectangles(sampleBuffer));
            };

    /** The rectangles of the desktop that the frame changed: the whole display when the frame
     *  does not tell them. */
    private List<Rectangle> changedRectangles(Pointer sampleBuffer) {
        Pointer attachments =
                CoreMedia.INSTANCE.CMSampleBufferGetSampleAttachmentsArray(sampleBuffer, false);
        Pointer dirtyRects = attachments == null ? null :
                CoreFoundation.INSTANCE.CFDictionaryGetValue(
                        CoreFoundation.INSTANCE.CFArrayGetValueAtIndex(attachments, 0),
                        dirtyRectsKey);
        if (dirtyRects == null)
            return List.of(displayRectangle);
        List<Rectangle> rectangles = new ArrayList<>();
        CoreGraphics.CGRect rect = new CoreGraphics.CGRect();
        for (long index = 0; index < CoreFoundation.INSTANCE.CFArrayGetCount(dirtyRects);
             index++) {
            if (!CoreGraphics.INSTANCE.CGRectMakeWithDictionaryRepresentation(
                    CoreFoundation.INSTANCE.CFArrayGetValueAtIndex(dirtyRects, index), rect))
                return List.of(displayRectangle);
            rectangles.add(Rectangle.covering(displayRectangle.x() + rect.x,
                    displayRectangle.y() + rect.y, rect.width, rect.height));
        }
        return rectangles;
    }

    void watch() {
        watched = true;
        if (stream.get() != null)
            desktopChanges.watch(displayRectangle);
    }

    void unwatch() {
        watched = false;
        if (stream.get() != null)
            desktopChanges.unwatch(displayRectangle);
    }

    /** The pixels where no display is are black. */
    static byte[] capture(List<MacosDesktopCapture> desktopCaptures, Rectangle captureRectangle,
                          int scaledWidth, int scaledHeight) {
        CoreVideo coreVideo = CoreVideo.INSTANCE;
        List<Pointer> pixelBuffers = new ArrayList<>();
        List<Pointer> lockedPixelBuffers = new ArrayList<>();
        try {
            List<DesktopCapture.BgraRows> displayRows = new ArrayList<>();
            long displayedPixelCount = 0;
            for (MacosDesktopCapture desktopCapture : desktopCaptures) {
                desktopCapture.startStreaming();
                Pointer pixelBuffer = desktopCapture.awaitFrame();
                if (pixelBuffer == null) {
                    desktopCapture.releaseStream();
                    throw new IllegalStateException(
                            "no frame of " + desktopCapture.displayRectangle);
                }
                pixelBuffers.add(pixelBuffer);
                int lockResult =
                        coreVideo.CVPixelBufferLockBaseAddress(pixelBuffer, CoreVideo.lockReadOnly);
                if (lockResult != 0)
                    throw new IllegalStateException("no lock of the frame of " +
                                                    desktopCapture.displayRectangle + ": " +
                                                    lockResult);
                lockedPixelBuffers.add(pixelBuffer);
                displayRows.add(desktopCapture.rows(pixelBuffer));
                displayedPixelCount +=
                        captureRectangle.intersection(desktopCapture.displayRectangle).area();
            }
            boolean allPixelsDisplayed = displayedPixelCount == captureRectangle.area();
            return DesktopCapture.boxDownscaledRgb((x, width, fromY, toY, band) -> {
                if (!allPixelsDisplayed)
                    Arrays.fill(band, (byte) 0);
                for (DesktopCapture.BgraRows rows : displayRows)
                    rows.read(x, width, fromY, toY, band);
            }, captureRectangle, scaledWidth, scaledHeight);
        }
        finally {
            for (Pointer pixelBuffer : lockedPixelBuffers)
                coreVideo.CVPixelBufferUnlockBaseAddress(pixelBuffer, CoreVideo.lockReadOnly);
            for (Pointer pixelBuffer : pixelBuffers)
                CoreFoundation.INSTANCE.CFRelease(pixelBuffer);
        }
    }

    /** The rows that this display shows, read from a locked frame. */
    private DesktopCapture.BgraRows rows(Pointer pixelBuffer) {
        CoreVideo coreVideo = CoreVideo.INSTANCE;
        long frameWidth = coreVideo.CVPixelBufferGetWidth(pixelBuffer);
        long frameHeight = coreVideo.CVPixelBufferGetHeight(pixelBuffer);
        if (frameWidth != displayRectangle.width() || frameHeight != displayRectangle.height())
            throw new IllegalStateException("a frame of " + frameWidth + "x" + frameHeight +
                                            " for the display " + displayRectangle);
        int rowPitch = (int) coreVideo.CVPixelBufferGetBytesPerRow(pixelBuffer);
        Pointer pixels = coreVideo.CVPixelBufferGetBaseAddress(pixelBuffer);
        return (x, width, fromY, toY, band) -> {
            int fromDisplayedX = Math.max(x, displayRectangle.x());
            int toDisplayedX =
                    Math.min(x + width, displayRectangle.x() + displayRectangle.width());
            int fromDisplayedY = Math.max(fromY, displayRectangle.y());
            int toDisplayedY = Math.min(toY, displayRectangle.y() + displayRectangle.height());
            for (int y = fromDisplayedY; y < toDisplayedY; y++)
                pixels.read((long) (y - displayRectangle.y()) * rowPitch +
                            (fromDisplayedX - displayRectangle.x()) * 4L, band,
                        ((y - fromY) * width + fromDisplayedX - x) * 4,
                        (toDisplayedX - fromDisplayedX) * 4);
        };
    }

    /** Only a complete frame is a picture of the display. */
    static int frameStatus(Pointer sampleBuffer) {
        Pointer attachments =
                CoreMedia.INSTANCE.CMSampleBufferGetSampleAttachmentsArray(sampleBuffer, false);
        Pointer frameStatusNumber = CoreFoundation.INSTANCE.CFDictionaryGetValue(
                CoreFoundation.INSTANCE.CFArrayGetValueAtIndex(attachments, 0), frameStatusKey);
        int[] frameStatus = new int[1];
        CoreFoundation.INSTANCE.CFNumberGetValue(frameStatusNumber, CoreFoundation.intType,
                frameStatus);
        return frameStatus[0];
    }

    private void replaceLatest(Pointer pixelBuffer) {
        Pointer dropped;
        latestLock.lock();
        try {
            dropped = latest;
            latest = pixelBuffer;
        }
        finally {
            latestLock.unlock();
        }
        if (dropped != null)
            CoreFoundation.INSTANCE.CFRelease(dropped);
    }

    private Pointer retainLatest() {
        latestLock.lock();
        try {
            return latest == null ? null : CoreFoundation.INSTANCE.CFRetain(latest);
        }
        finally {
            latestLock.unlock();
        }
    }

    private void releaseStream() {
        Pointer oldStream = stream.getAndSet(null);
        if (oldStream == null)
            return;
        desktopChanges.unwatch(displayRectangle);
        objectiveC.objc_msgSend(oldStream,
                objectiveC.sel_registerName("stopCaptureWithCompletionHandler:"),
                (Pointer) null);
        CoreFoundation.INSTANCE.CFRelease(oldStream);
        replaceLatest(null);
    }

    private void startStreaming() {
        if (stream.get() != null)
            return;
        Pointer content = shareableContent();
        try {
            Pointer display = displayContaining(content,
                    new QPoint((int) displayRectangle.center().x(),
                            (int) displayRectangle.center().y()));
            if (display == null)
                throw new IllegalStateException("no display contains " + displayRectangle);
            Pointer filter = objectiveC.objc_msgSend(
                    objectiveC.objc_msgSend(objectiveC.objc_getClass("SCContentFilter"),
                            alloc),
                    objectiveC.sel_registerName(
                            "initWithDisplay:excludingApplications:exceptingWindows:"),
                    display, ownApplication(content),
                    objectiveC.objc_msgSend(objectiveC.objc_getClass("NSArray"),
                            objectiveC.sel_registerName("array")));
            Pointer configuration = objectiveC.objc_msgSend(objectiveC.objc_msgSend(
                    objectiveC.objc_getClass("SCStreamConfiguration"), alloc), init);
            objectiveC.objc_msgSend(configuration,
                    objectiveC.sel_registerName("setWidth:"), (long) displayRectangle.width());
            objectiveC.objc_msgSend(configuration,
                    objectiveC.sel_registerName("setHeight:"), (long) displayRectangle.height());
            // Left alone the frames come planar, which only a layer can take.
            objectiveC.objc_msgSend(configuration,
                    objectiveC.sel_registerName("setPixelFormat:"), bgraPixelFormat);
            // Left alone the pointer is in the frames, and vision detects it as an element.
            objectiveC.objc_msgSend(configuration,
                    objectiveC.sel_registerName("setShowsCursor:"), 0);
            Pointer output = streamOutput();
            Pointer newStream = objectiveC.objc_msgSend(
                    objectiveC.objc_msgSend(objectiveC.objc_getClass("SCStream"), alloc),
                    objectiveC.sel_registerName("initWithFilter:configuration:delegate:"),
                    filter, configuration, output);
            CoreFoundation.INSTANCE.CFRelease(filter);
            CoreFoundation.INSTANCE.CFRelease(configuration);
            if (newStream == null)
                throw new IllegalStateException("no stream of " + displayRectangle);
            stream.set(newStream);
            ObjectiveC.ReturningBoolean.INSTANCE.objc_msgSend(newStream,
                    objectiveC.sel_registerName(
                            "addStreamOutput:type:sampleHandlerQueue:error:"),
                    output, 0, frameDispatchQueue, null);
            objectiveC.objc_msgSend(newStream,
                    objectiveC.sel_registerName("startCaptureWithCompletionHandler:"),
                    startBlock);
            logger.debug("Desktop capture started a stream of the display " + displayRectangle);
            if (watched)
                desktopChanges.watch(displayRectangle);
        }
        finally {
            CoreFoundation.INSTANCE.CFRelease(content);
        }
    }

    /** The stream hands its frames and stop events to an instance of a class registered once. */
    private Pointer streamOutput() {
        if (streamOutput != null)
            return streamOutput;
        if (outputClass == null) {
            outputClass = objectiveC.objc_allocateClassPair(
                    objectiveC.objc_getClass("NSObject"), "MousemasterCaptureOutput", 0);
            objectiveC.class_addMethod(outputClass,
                    objectiveC.sel_registerName("stream:didOutputSampleBuffer:ofType:"),
                    CallbackReference.getFunctionPointer(frameOutput), "v@:@@q");
            objectiveC.class_addMethod(outputClass,
                    objectiveC.sel_registerName("stream:didStopWithError:"),
                    CallbackReference.getFunctionPointer(stopHandler), "v@:@@");
            objectiveC.class_addProtocol(outputClass,
                    objectiveC.objc_getProtocol("SCStreamOutput"));
            objectiveC.class_addProtocol(outputClass,
                    objectiveC.objc_getProtocol("SCStreamDelegate"));
            objectiveC.objc_registerClassPair(outputClass);
            ObjectiveC.blocks.add(frameOutput);
            ObjectiveC.blocks.add(stopHandler);
        }
        streamOutput =
                objectiveC.objc_msgSend(objectiveC.objc_msgSend(outputClass, alloc), init);
        capturesByOutput.put(streamOutput, this);
        return streamOutput;
    }

    private Pointer awaitFrame() {
        long deadline = System.currentTimeMillis() + maxWait.toMillis();
        Pointer pixelBuffer;
        while ((pixelBuffer = retainLatest()) == null) {
            if (stream.get() == null || System.currentTimeMillis() > deadline)
                return null;
            try {
                Thread.sleep(5);
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        return pixelBuffer;
    }

    private static Pointer shareableContent() {
        CompletableFuture<Pointer> answer = new CompletableFuture<>();
        completion.set(answer);
        objectiveC.objc_msgSend(objectiveC.objc_getClass("SCShareableContent"),
                objectiveC.sel_registerName("getShareableContentWithCompletionHandler:"),
                contentBlock);
        try {
            return answer.get(maxWait.toMillis(), TimeUnit.MILLISECONDS);
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("no shareable content", e);
        }
        catch (ExecutionException e) {
            throw new IllegalStateException(
                    "no shareable content: " + e.getCause().getMessage());
        }
        catch (TimeoutException e) {
            throw new IllegalStateException(
                    "no shareable content after " + maxWait.toMillis() + " ms");
        }
    }

    /** Excluded from the stream, so the hints already on screen are not detected again. */
    private static Pointer ownApplication(Pointer content) {
        Pointer applications = objectiveC.objc_msgSend(content,
                objectiveC.sel_registerName("applications"));
        long applicationCount =
                Pointer.nativeValue(objectiveC.objc_msgSend(applications, count));
        Pointer processId = objectiveC.sel_registerName("processID");
        int ownProcessId = (int) ProcessHandle.current().pid();
        for (long index = 0; index < applicationCount; index++) {
            Pointer application =
                    objectiveC.objc_msgSend(applications, objectAtIndex, index);
            if (ObjectiveC.ReturningInt.INSTANCE.objc_msgSend(application, processId) ==
                ownProcessId)
                return objectiveC.objc_msgSend(objectiveC.objc_getClass("NSArray"),
                        objectiveC.sel_registerName("arrayWithObject:"), application);
        }
        return objectiveC.objc_msgSend(objectiveC.objc_getClass("NSArray"),
                objectiveC.sel_registerName("array"));
    }

    static Pointer displayContaining(Pointer content, QPoint pixelPoint) {
        Pointer all = objectiveC.objc_msgSend(content,
                objectiveC.sel_registerName("displays"));
        long displayCount = Pointer.nativeValue(objectiveC.objc_msgSend(all, count));
        Pointer first = null;
        QPoint logicalPoint = MacosScreens.logicalPoint(pixelPoint);
        for (long index = 0; index < displayCount; index++) {
            Pointer display = objectiveC.objc_msgSend(all, objectAtIndex, index);
            if (first == null)
                first = display;
            if (rectangle(ObjectiveC.ReturningRect.INSTANCE.objc_msgSend(display, frame))
                    .contains(logicalPoint.x(), logicalPoint.y()))
                return display;
        }
        return first;
    }

}
