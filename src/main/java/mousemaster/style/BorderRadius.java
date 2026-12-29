package mousemaster.style;

import java.util.List;
import java.util.stream.IntStream;

/** The radius of each corner, in the order of CSS: top-left, top-right, bottom-right,
 *  bottom-left. */
public record BorderRadius(List<CornerRadius> cornerRadii) {

    public static final String activeWindow = "active-window";

    /** The length of an active-window corner is the radius of the active window's corners. */
    public record CornerRadius(double length, boolean activeWindow) {
    }

    public static BorderRadius of(double length) {
        return of(List.of(new CornerRadius(length, false)));
    }

    /** One to four radii, as in CSS. */
    public static BorderRadius of(List<CornerRadius> radii) {
        return new BorderRadius(switch (radii.size()) {
            case 1 -> List.of(radii.get(0), radii.get(0), radii.get(0), radii.get(0));
            case 2 -> List.of(radii.get(0), radii.get(1), radii.get(0), radii.get(1));
            case 3 -> List.of(radii.get(0), radii.get(1), radii.get(2), radii.get(1));
            default -> List.copyOf(radii);
        });
    }

    public boolean hasActiveWindowCorner() {
        return cornerRadii.stream().anyMatch(CornerRadius::activeWindow);
    }

    public BorderRadius withActiveWindowLength(double length) {
        return new BorderRadius(cornerRadii.stream()
                                           .map(cornerRadius -> cornerRadius.activeWindow() ?
                                                   new CornerRadius(length, true) :
                                                   cornerRadius)
                                           .toList());
    }

    public BorderRadius mix(BorderRadius other, double t) {
        return new BorderRadius(IntStream.range(0, 4).mapToObj(index -> {
            CornerRadius from = cornerRadii.get(index);
            CornerRadius to = other.cornerRadii.get(index);
            return new CornerRadius(from.length() + (to.length() - from.length()) * t,
                    t < 1 ? from.activeWindow() : to.activeWindow());
        }).toList());
    }

}
