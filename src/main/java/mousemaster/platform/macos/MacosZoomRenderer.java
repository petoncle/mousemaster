package mousemaster.platform.macos;

import com.sun.jna.Callback;
import com.sun.jna.CallbackReference;
import com.sun.jna.NativeLibrary;
import com.sun.jna.Pointer;
import io.qt.core.QPoint;
import mousemaster.qt.TransparentWindow;
import mousemaster.screen.Rectangle;
import mousemaster.zoom.Zoom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.atomic.AtomicReference;

/** Below the other overlays, which the stream leaves out by excluding mousemaster itself. */
public final class MacosZoomRenderer {

    private static final Logger logger = LoggerFactory.getLogger(MacosZoomRenderer.class);

    private static final ObjectiveC objectiveC = ObjectiveC.INSTANCE;
    private static final Pointer alloc = objectiveC.sel_registerName("alloc");
    private static final Pointer init = objectiveC.sel_registerName("init");
    private static final Pointer layer = objectiveC.sel_registerName("layer");
    private static final Pointer setWantsLayer =
            objectiveC.sel_registerName("setWantsLayer:");
    private static final Pointer addSublayer =
            objectiveC.sel_registerName("addSublayer:");
    private static final Pointer setFrame = objectiveC.sel_registerName("setFrame:");
    private static final Pointer setContents = objectiveC.sel_registerName("setContents:");
    private static final Pointer setContentsRect =
            objectiveC.sel_registerName("setContentsRect:");
    private static final Pointer begin = objectiveC.sel_registerName("begin");
    private static final Pointer setDisableActions =
            objectiveC.sel_registerName("setDisableActions:");
    private static final Pointer commit = objectiveC.sel_registerName("commit");
    private static final Pointer count = objectiveC.sel_registerName("count");
    private static final Pointer objectAtIndex =
            objectiveC.sel_registerName("objectAtIndex:");
    private static final Pointer processId =
            objectiveC.sel_registerName("processID");

    private static final int ownProcessId = (int) ProcessHandle.current().pid();

    private final TransparentWindow window = new TransparentWindow(null);
    private final Pointer frameDispatchQueue =
            Libc.INSTANCE.dispatch_queue_create("mousemaster.zoom", null);

    private final AtomicReference<Pointer> captured = new AtomicReference<>();

    private Pointer contentLayer;
    private Rectangle windowRectangle;
    private boolean showing;
    private boolean holdsFrame;
    private volatile Pointer stream;
    private volatile boolean streamStopped;

    /** The stream hands its frames to an instance of a class built here, so it needs one. */
    private final ObjectiveC.FrameOutput frameOutput = (self, selector, stream, sampleBuffer,
                                                        type) -> {
        if (!stream.equals(this.stream))
            return;
        Pointer pixelBuffer = CoreMedia.INSTANCE.CMSampleBufferGetImageBuffer(sampleBuffer);
        if (pixelBuffer == null)
            return;
        int frameStatus = MacosDesktopCapture.frameStatus(sampleBuffer);
        if (frameStatus != MacosDesktopCapture.completeFrameStatus) {
            logger.debug("Zoom dropped a frame of status " + frameStatus);
            return;
        }
        Pointer dropped =
                captured.getAndSet(CoreFoundation.INSTANCE.CFRetain(pixelBuffer));
        if (dropped != null)
            CoreFoundation.INSTANCE.CFRelease(dropped);
    };

    private final ObjectiveC.StreamStopHandler stopHandler =
            (self, selector, stoppedStream, error) -> {
                logger.debug("Desktop capture stopped: " + ObjectiveC.errorMessage(error));
                streamStopped = true;
            };

    private final ObjectiveC.BlockHandler contentHandler = (block, content, error) -> {
        if (content == null)
            logger.warn("Desktop capture failed, no zoom on that screen: " +
                        ObjectiveC.errorMessage(error));
        else
            startStream(content);
    };
    private final Pointer contentBlock = ObjectiveC.block(contentHandler);

    private final ObjectiveC.BlockHandler startHandler = (block, error, unused) -> {
        if (error != null)
            logger.warn("Desktop capture failed to start, no zoom on that screen: " +
                        ObjectiveC.errorMessage(error));
    };
    private final Pointer startBlock = ObjectiveC.block(startHandler);

    public MacosZoomRenderer() {
        // Showing the window before it holds a frame would flash whatever it last held.
        window.setWindowOpacity(0);
    }

    public void render(Zoom zoom) {
        Rectangle screenRectangle = zoom.screenRectangle();
        if (!screenRectangle.equals(windowRectangle)) {
            hide();
            window.coverInPixels(MacosScreens.findActiveScreen(
                    new QPoint(screenRectangle.x(), screenRectangle.y())));
            window.show();
            createContentLayer();
            windowRectangle = screenRectangle;
            requestStream();
        }
        else if (streamStopped)
            requestStream();
        Pointer transaction = objectiveC.objc_getClass("CATransaction");
        objectiveC.objc_msgSend(transaction, begin);
        objectiveC.objc_msgSend(transaction, setDisableActions, 1);
        objectiveC.objc_msgSend(contentLayer, setContentsRect, contentsRect(zoom, screenRectangle));
        Pointer pixelBuffer = captured.getAndSet(null);
        if (pixelBuffer != null) {
            objectiveC.objc_msgSend(contentLayer, setContents,
                    CoreVideo.INSTANCE.CVPixelBufferGetIOSurface(pixelBuffer));
            CoreFoundation.INSTANCE.CFRelease(pixelBuffer);
            holdsFrame = true;
        }
        objectiveC.objc_msgSend(transaction, commit);
        if (holdsFrame && !showing) {
            showing = true;
            window.setWindowOpacity(1);
        }
    }

    /** The whole display is streamed, so magnifying shows the rectangle of it under the zoom. */
    private static CoreGraphics.CGRect.ByValue contentsRect(Zoom zoom, Rectangle screenRectangle) {
        return new CoreGraphics.CGRect.ByValue(
                (zoom.unzoomedX(screenRectangle.x()) - screenRectangle.x()) /
                screenRectangle.width(),
                (zoom.unzoomedY(screenRectangle.y()) - screenRectangle.y()) /
                screenRectangle.height(),
                1 / zoom.percent(), 1 / zoom.percent());
    }

    /**
     * One stream per screen zoomed: it is authorized once, where a capture per frame is a request
     * per frame and macOS asks about every one of them.
     */
    private void requestStream() {
        streamStopped = false;
        if (stream != null) {
            objectiveC.objc_msgSend(stream,
                    objectiveC.sel_registerName("stopCaptureWithCompletionHandler:"),
                    (Pointer) null);
            CoreFoundation.INSTANCE.CFRelease(stream);
            stream = null;
        }
        Pointer dropped = captured.getAndSet(null);
        if (dropped != null)
            CoreFoundation.INSTANCE.CFRelease(dropped);
        holdsFrame = false;
        NativeLibrary.getInstance(
                "/System/Library/Frameworks/ScreenCaptureKit.framework/ScreenCaptureKit");
        objectiveC.objc_msgSend(objectiveC.objc_getClass("SCShareableContent"),
                objectiveC.sel_registerName("getShareableContentWithCompletionHandler:"),
                contentBlock);
    }

    private void startStream(Pointer content) {
        Pointer display = MacosDesktopCapture.displayContaining(content,
                new QPoint((int) windowRectangle.center().x(),
                        (int) windowRectangle.center().y()));
        // macOS lists no display while the displays sleep.
        if (display == null) {
            streamStopped = true;
            return;
        }
        Pointer filter = objectiveC.objc_msgSend(
                objectiveC.objc_msgSend(objectiveC.objc_getClass("SCContentFilter"), alloc),
                objectiveC.sel_registerName(
                        "initWithDisplay:excludingApplications:exceptingWindows:"),
                display, ownApplication(content),
                objectiveC.objc_msgSend(objectiveC.objc_getClass("NSArray"),
                        objectiveC.sel_registerName("array")));
        Pointer configuration = objectiveC.objc_msgSend(objectiveC.objc_msgSend(
                objectiveC.objc_getClass("SCStreamConfiguration"), alloc), init);
        objectiveC.objc_msgSend(configuration, objectiveC.sel_registerName("setWidth:"),
                windowRectangle.width());
        objectiveC.objc_msgSend(configuration, objectiveC.sel_registerName("setHeight:"),
                windowRectangle.height());
        objectiveC.objc_msgSend(configuration, objectiveC.sel_registerName("setShowsCursor:"),
                0);
        Pointer output = frameOutput();
        stream = objectiveC.objc_msgSend(
                objectiveC.objc_msgSend(objectiveC.objc_getClass("SCStream"), alloc),
                objectiveC.sel_registerName("initWithFilter:configuration:delegate:"), filter,
                configuration, output);
        CoreFoundation.INSTANCE.CFRelease(filter);
        CoreFoundation.INSTANCE.CFRelease(configuration);
        if (stream == null)
            return;
        ObjectiveC.ReturningBoolean.INSTANCE.objc_msgSend(stream,
                objectiveC.sel_registerName("addStreamOutput:type:sampleHandlerQueue:error:"),
                output, 0, frameDispatchQueue, null);
        objectiveC.objc_msgSend(stream,
                objectiveC.sel_registerName("startCaptureWithCompletionHandler:"), startBlock);
    }

    /** Excluded from the stream, so the overlays drawn above the zoom stay out of it. */
    private Pointer ownApplication(Pointer content) {
        Pointer applications = objectiveC.objc_msgSend(content,
                objectiveC.sel_registerName("applications"));
        long applicationCount = Pointer.nativeValue(
                objectiveC.objc_msgSend(applications, count));
        for (long index = 0; index < applicationCount; index++) {
            Pointer application = objectiveC.objc_msgSend(applications, objectAtIndex, index);
            if (ObjectiveC.ReturningInt.INSTANCE.objc_msgSend(application,
                    processId) == ownProcessId)
                return objectiveC.objc_msgSend(objectiveC.objc_getClass("NSArray"),
                        objectiveC.sel_registerName("arrayWithObject:"), application);
        }
        return objectiveC.objc_msgSend(objectiveC.objc_getClass("NSArray"),
                objectiveC.sel_registerName("array"));
    }

    private Pointer streamOutput;

    private Pointer frameOutput() {
        if (streamOutput != null)
            return streamOutput;
        Pointer outputClass = objectiveC.objc_allocateClassPair(
                objectiveC.objc_getClass("NSObject"), "MousemasterStreamOutput", 0);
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
        return streamOutput =
                objectiveC.objc_msgSend(objectiveC.objc_msgSend(outputClass, alloc), init);
    }

    /** Kept shown but clear, the way the layered zoom window keeps its place on Windows. */
    public void hide() {
        showing = false;
        window.setWindowOpacity(0);
    }

    private void createContentLayer() {
        Pointer view = new Pointer(window.winId());
        objectiveC.objc_msgSend(view, setWantsLayer, 1);
        if (contentLayer == null) {
            contentLayer = objectiveC.objc_msgSend(objectiveC.objc_msgSend(
                    objectiveC.objc_getClass("CALayer"), alloc), init);
            objectiveC.objc_msgSend(objectiveC.objc_msgSend(view, layer), addSublayer,
                    contentLayer);
            MacosWindow.applyOverlayProperties(window, MacosWindow.zoomWindowLevel);
        }
        objectiveC.objc_msgSend(contentLayer, setFrame,
                new CoreGraphics.CGRect.ByValue(0, 0, window.width(), window.height()));
    }

}
