package mousemaster.hint;

import mousemaster.keyboard.Key;
import mousemaster.screen.Rectangle;

import java.util.List;

public record Hint(double centerX, double centerY, double cellWidth, double cellHeight,
                   List<Key> keySequence, Rectangle elementRectangle) {

    public boolean startsWith(List<Key> selectedHintKeySequence) {
        if (selectedHintKeySequence.isEmpty())
            return true;
        if (keySequence.size() < selectedHintKeySequence.size())
            return false;
        return keySequence.subList(0, selectedHintKeySequence.size())
                          .equals(selectedHintKeySequence);
    }

}
