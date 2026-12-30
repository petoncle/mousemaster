package mousemaster.platform.linux;

import mousemaster.platform.linux.DbusConnection.DbusException;
import mousemaster.platform.linux.DbusConnection.Variant;
import mousemaster.screen.Rectangle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class LinuxAccessibility {

    private static final Logger logger = LoggerFactory.getLogger(LinuxAccessibility.class);

    private static final String accessibilityBusService = "org.a11y.Bus";
    private static final String accessibilityBusPath = "/org/a11y/bus";
    private static final String statusInterface = "org.a11y.Status";
    private static final String accessibleInterface = "org.a11y.atspi.Accessible";
    private static final String componentInterface = "org.a11y.atspi.Component";
    private static final int enabledState = 1 << 8;
    private static final int sensitiveState = 1 << 24;
    /** GTK 4 gives only the sensitive state, and a tab of GTK 3 gives only the enabled state. */
    private static final int usableStates = enabledState | sensitiveState;
    private static final int showingState = 1 << 25;
    /** An app hangs when it lists the billions of cells of a spreadsheet. */
    private static final int maxChildCount = 65_536;
    private static final int windowCoordinates = 1;
    /** An app still answers the calls that are already started at the end time. */
    private static final int maxStartedCallCount = 256;
    private static final int checkBoxRole = 7;
    private static final int checkMenuItemRole = 8;
    private static final int comboBoxRole = 11;
    private static final int iconRole = 26;
    private static final int listRole = 31;
    private static final int listItemRole = 32;
    private static final int menuRole = 33;
    private static final int menuItemRole = 35;
    private static final int tabRole = 37;
    private static final int passwordRole = 40;
    private static final int buttonRole = 43;
    private static final int radioButtonRole = 44;
    private static final int radioMenuItemRole = 45;
    private static final int sliderRole = 51;
    private static final int spinButtonRole = 52;
    private static final int tableRole = 55;
    private static final int tableCellRole = 56;
    private static final int columnHeaderRole = 57;
    private static final int textRole = 61;
    private static final int toggleButtonRole = 62;
    private static final int treeRole = 65;
    private static final int treeTableRole = 66;
    private static final int entryRole = 79;
    private static final int linkRole = 88;
    private static final int treeItemRole = 91;
    private static final int documentWebRole = 95;
    private static final int menuButtonRole = 129;
    private static final int switchRole = 130;
    private static final Set<Integer> actionableRoles =
            Set.of(checkBoxRole, checkMenuItemRole, comboBoxRole, iconRole, listItemRole,
                    menuRole, menuItemRole, tabRole, passwordRole, buttonRole, radioButtonRole,
                    radioMenuItemRole, sliderRole, spinButtonRole, tableCellRole,
                    columnHeaderRole, textRole, toggleButtonRole, entryRole, linkRole,
                    treeItemRole, menuButtonRole, switchRole);
    private static final Set<Integer> containerRoles =
            Set.of(listRole, tableRole, treeRole, treeTableRole);
    /** A smaller difference from 1 is rounding. */
    private static final double minPageScaleDifference = 0.02;
    /** The rounding of each edge of a page. */
    private static final int maxPageRoundingPixelCount = 3;

    private record Element(String busName, String path) {
    }

    /** The rectangle has the origin and the unit of the app. */
    record AccessibleWindow(Element element, String title, Rectangle rectangle) {
    }

    private final DbusConnection sessionConnection = DbusConnection.openSessionBus();
    private final DbusConnection accessibilityConnection = new DbusConnection(
            (String) sessionConnection.call(accessibilityBusService, accessibilityBusPath,
                    accessibilityBusService, "GetAddress", "").getFirst());
    private final boolean enabledBefore = (Boolean) sessionConnection.call(
            accessibilityBusService, accessibilityBusPath, DbusConnection.propertiesInterface,
            "Get", "ss", statusInterface, "IsEnabled").getFirst();

    LinuxAccessibility() {
        setEnabled(true);
    }

    /** Some apps describe their elements only while the accessibility is enabled. */
    private void setEnabled(boolean enabled) {
        sessionConnection.call(accessibilityBusService, accessibilityBusPath,
                DbusConnection.propertiesInterface, "Set", "ssv", statusInterface, "IsEnabled",
                new Variant("b", enabled));
    }

    void close() {
        setEnabled(enabledBefore);
    }

    /** The windows of all apps when the process id is null. */
    List<AccessibleWindow> windows(Integer processId, Instant endTime) {
        Element registry =
                new Element("org.a11y.atspi.Registry", "/org/a11y/atspi/accessible/root");
        List<Element> appElements = new ArrayList<>();
        for (Element appElement : childrenByElement(List.of(registry), endTime).get(registry)) {
            if (processId == null) {
                appElements.add(appElement);
                continue;
            }
            try {
                int connectedProcessId = (Integer) accessibilityConnection.call(
                        DbusConnection.busService, DbusConnection.busPath,
                        DbusConnection.busService, "GetConnectionUnixProcessID", "s",
                        appElement.busName).getFirst();
                // A Flatpak app connects through a proxy, which is in the control group of the app.
                if (connectedProcessId == processId ||
                    processFileText(connectedProcessId, "comm").equals("xdg-dbus-proxy\n") &&
                    processFileText(connectedProcessId, "cgroup").equals(
                            processFileText(processId, "cgroup")))
                    appElements.add(appElement);
            }
            catch (DbusException e) {
                logger.debug("The app " + appElement.busName + " is gone", e);
            }
        }
        List<Element> windowElements = childrenByElement(appElements, endTime).values().stream()
                                                                             .flatMap(List::stream)
                                                                             .toList();
        windowElements = elementsWithState(showingState, replyByElement(windowElements,
                accessibleInterface, "GetState", "", endTime));
        Map<Element, String> titleByElement = replyByElement(windowElements,
                DbusConnection.propertiesInterface, "Get", "ss", endTime, accessibleInterface,
                "Name");
        List<AccessibleWindow> windows = new ArrayList<>();
        rectangleByElement(windowElements, endTime).forEach((element, rectangle) -> windows.add(
                new AccessibleWindow(element, titleByElement.get(element), rectangle)));
        return windows;
    }

    private static String processFileText(int processId, String name) {
        try {
            return Files.readString(Path.of("/proc", String.valueOf(processId), name));
        }
        catch (IOException e) {
            return "";
        }
    }

    List<Rectangle> elementRectangles(AccessibleWindow window, Instant endTime) {
        List<Rectangle> elementRectangles = new ArrayList<>();
        List<Element> levelElements = List.of(window.element);
        // GTK 3 describes the icon and the text of a cell as cells too.
        Set<Element> elementsInCells = new HashSet<>();
        Map<Element, Rectangle> parentRectangleByElement = Map.of();
        Map<Element, Double> pageScaleByElement = Map.of();
        while (!levelElements.isEmpty()) {
            Map<Element, List<Integer>> statesByElement = replyByElement(levelElements,
                    accessibleInterface, "GetState", "", endTime);
            List<Element> showingElements = elementsWithState(showingState, statesByElement);
            Set<Element> usableElements =
                    Set.copyOf(elementsWithState(usableStates, statesByElement));
            Map<Element, Integer> roleByElement = replyByElement(showingElements,
                    accessibleInterface, "GetRole", "", endTime);
            Map<Element, Rectangle> rectangleByElement =
                    rectangleByElement(showingElements, endTime);
            List<Element> containers = roleByElement.keySet().stream().filter(
                    element -> containerRoles.contains(roleByElement.get(element))).toList();
            Map<Element, Integer> childCountByContainer = replyByElement(containers,
                    DbusConnection.propertiesInterface, "Get", "ss", endTime,
                    accessibleInterface, "ChildCount");
            List<Element> listableElements = showingElements.stream().filter(
                    element -> !containers.contains(element) ||
                               childCountByContainer.getOrDefault(element, Integer.MAX_VALUE) <=
                               maxChildCount).toList();
            levelElements = new ArrayList<>();
            Map<Element, Rectangle> childParentRectangleByElement = new HashMap<>();
            Map<Element, Double> childPageScaleByElement = new HashMap<>();
            for (Map.Entry<Element, List<Element>> entry :
                    childrenByElement(listableElements, endTime).entrySet()) {
                Element element = entry.getKey();
                Integer role = roleByElement.get(element);
                Rectangle rectangle = rectangleByElement.get(element);
                double pageScale = pageScaleByElement.getOrDefault(element, 1d);
                if (pageScale == 1 && role != null && role == documentWebRole &&
                    rectangle != null && parentRectangleByElement.containsKey(element))
                    pageScale = pageScale(parentRectangleByElement.get(element), rectangle);
                boolean tableCell = role != null && role == tableCellRole;
                if (role != null && actionableRoles.contains(role) &&
                    usableElements.contains(element) && rectangle != null &&
                    !(tableCell && elementsInCells.contains(element)))
                    elementRectangles.add(pageScale == 1 ? rectangle :
                            Rectangle.rounded(rectangle.x() / pageScale,
                                    rectangle.y() / pageScale,
                                    (rectangle.x() + rectangle.width()) / pageScale,
                                    (rectangle.y() + rectangle.height()) / pageScale));
                if (tableCell)
                    elementsInCells.addAll(entry.getValue());
                for (Element child : entry.getValue()) {
                    if (rectangle != null)
                        childParentRectangleByElement.put(child, rectangle);
                    childPageScaleByElement.put(child, pageScale);
                }
                levelElements.addAll(entry.getValue());
            }
            parentRectangleByElement = childParentRectangleByElement;
            pageScaleByElement = childPageScaleByElement;
        }
        return elementRectangles;
    }

    /**
     * Chromium on Wayland gives the elements of a page in pixels, and the rest of its window in
     * points. A page fills its parent, so the two sizes give the scale. 1 when the position and
     * the size do not agree on one scale.
     */
    private static double pageScale(Rectangle parentRectangle, Rectangle pageRectangle) {
        double scale = parentRectangle.height() > parentRectangle.width() ?
                (double) pageRectangle.height() / parentRectangle.height() :
                (double) pageRectangle.width() / parentRectangle.width();
        boolean scaled = Math.abs(scale - 1) >= minPageScaleDifference &&
                         scalesTo(parentRectangle.x(), pageRectangle.x(), scale) &&
                         scalesTo(parentRectangle.y(), pageRectangle.y(), scale) &&
                         scalesTo(parentRectangle.width(), pageRectangle.width(), scale) &&
                         scalesTo(parentRectangle.height(), pageRectangle.height(), scale);
        return scaled ? scale : 1;
    }

    private static boolean scalesTo(int value, int pageValue, double scale) {
        return Math.abs(value * scale - pageValue) <= maxPageRoundingPixelCount;
    }

    /** Without the elements whose app gives an error, or no answer before the end time. */
    @SuppressWarnings("unchecked")
    private <T> Map<Element, T> replyByElement(List<Element> elements, String interfaceName,
                                               String member, String signature, Instant endTime,
                                               Object... arguments) {
        Map<Element, T> replyByElement = new LinkedHashMap<>();
        for (int start = 0; start < elements.size() && Instant.now().isBefore(endTime);
             start += maxStartedCallCount) {
            Map<Element, Integer> serialByElement = new LinkedHashMap<>();
            for (Element element : elements.subList(start,
                    Math.min(start + maxStartedCallCount, elements.size())))
                serialByElement.put(element, accessibilityConnection.startCall(element.busName,
                        element.path, interfaceName, member, signature, arguments));
            serialByElement.forEach((element, serial) -> {
                try {
                    replyByElement.put(element,
                            (T) accessibilityConnection.waitForReply(serial, endTime).getFirst());
                }
                catch (DbusException e) {
                    logger.trace("No reply for " + element, e);
                }
            });
        }
        return replyByElement;
    }

    private static List<Element> elementsWithState(int stateMask,
                                                   Map<Element, List<Integer>> statesByElement) {
        return statesByElement.keySet().stream()
                              .filter(element -> (statesByElement.get(element).getFirst() &
                                                  stateMask) != 0)
                              .toList();
    }

    private Map<Element, List<Element>> childrenByElement(List<Element> elements,
                                                          Instant endTime) {
        Map<Element, List<List<String>>> replyByElement =
                replyByElement(elements, accessibleInterface, "GetChildren", "", endTime);
        Map<Element, List<Element>> childrenByElement = new LinkedHashMap<>();
        for (Element element : elements)
            // A child that the app does not describe has no bus name.
            childrenByElement.put(element,
                    replyByElement.getOrDefault(element, List.of()).stream()
                                  .map(child -> new Element(child.getFirst(), child.getLast()))
                                  .filter(child -> !child.busName.isEmpty()).toList());
        return childrenByElement;
    }

    private Map<Element, Rectangle> rectangleByElement(List<Element> elements, Instant endTime) {
        Map<Element, List<Integer>> extentsByElement = replyByElement(elements,
                componentInterface, "GetExtents", "u", endTime, windowCoordinates);
        Map<Element, Rectangle> rectangleByElement = new LinkedHashMap<>();
        extentsByElement.forEach((element, extents) -> {
            Rectangle rectangle = new Rectangle(extents.get(0), extents.get(1), extents.get(2),
                    extents.get(3));
            if (rectangle.width() > 0 && rectangle.height() > 0)
                rectangleByElement.put(element, rectangle);
        });
        return rectangleByElement;
    }

}
