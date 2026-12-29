package mousemaster.history;

import java.util.ArrayList;
import java.util.List;

public class FieldHistory {

    private final int maxCount;
    private final List<String> texts = new ArrayList<>();
    private String cycleStartText;
    private String cycledText;

    public FieldHistory(int maxCount) {
        this.maxCount = maxCount;
    }

    public List<String> texts() {
        return texts;
    }

    public void save(String text) {
        if (text.isEmpty())
            return;
        texts.remove(text);
        texts.add(text);
        if (texts.size() > maxCount)
            texts.removeFirst();
        cycleStartText = null;
    }

    public void unsave(String text) {
        texts.remove(text);
        cycleStartText = null;
    }

    public void clear() {
        texts.clear();
        cycleStartText = null;
    }

    public String cycle(int offset, String text, boolean completions) {
        if (cycleStartText == null || !text.equals(cycledText))
            cycleStartText = text;
        List<String> cycleTexts = new ArrayList<>();
        for (String savedText : texts)
            if (!savedText.equals(cycleStartText)
                && (!completions || savedText.startsWith(cycleStartText)))
                cycleTexts.add(savedText);
        cycleTexts.add(cycleStartText);
        int cycleIndex = cycleTexts.indexOf(text);
        if (text.equals(cycleStartText) || cycleIndex == -1)
            cycleIndex = cycleTexts.size() - 1;
        cycledText = cycleTexts.get(Math.floorMod(cycleIndex + offset, cycleTexts.size()));
        return cycledText;
    }
}
