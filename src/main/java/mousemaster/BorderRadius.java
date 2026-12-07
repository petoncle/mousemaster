package mousemaster;

import java.util.List;
import java.util.stream.IntStream;

/** The radius of each corner, in the order of CSS: top-left, top-right, bottom-right,
 *  bottom-left. */
public record BorderRadius(List<Double> radii) {

    public static BorderRadius of(double radius) {
        return of(List.of(radius));
    }

    /** One to four radii, as in CSS. */
    public static BorderRadius of(List<Double> radii) {
        return new BorderRadius(switch (radii.size()) {
            case 1 -> List.of(radii.get(0), radii.get(0), radii.get(0), radii.get(0));
            case 2 -> List.of(radii.get(0), radii.get(1), radii.get(0), radii.get(1));
            case 3 -> List.of(radii.get(0), radii.get(1), radii.get(2), radii.get(1));
            default -> List.copyOf(radii);
        });
    }

    public BorderRadius mix(BorderRadius other, double t) {
        return new BorderRadius(IntStream.range(0, 4)
                                         .mapToObj(index -> radii.get(index) +
                                                 (other.radii.get(index) - radii.get(index)) * t)
                                         .toList());
    }

}
