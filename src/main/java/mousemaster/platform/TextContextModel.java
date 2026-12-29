package mousemaster.platform;

import java.util.List;

/**
 * Scores I, l and 1 from the characters around them, because many fonts draw them the same. The
 * hash of each string of neighbors gives a row of scores. src/ocr-training/train_context.py trains
 * the scores.
 */
class TextContextModel {

    /** Í has the score of I, and ĺ has the score of l. */
    private static final List<String> lookAlikeGroups = List.of("Il1", "Íĺ");
    private static final int rowLength = 3, rowCountBits = 19;
    private static final int maxLeftCount = 4, maxRightCount = 4, maxNeighborCount = 6;
    private static final float scoreUnit = 1 / 32f;

    private final byte[] scoreRows;

    TextContextModel(byte[] scoreRows) {
        this.scoreRows = scoreRows;
    }

    /** The characters that look like the character, with itself, or else an empty string. */
    static String lookAlikes(String character) {
        for (String lookAlikeGroup : lookAlikeGroups)
            if (lookAlikeGroup.contains(character))
                return lookAlikeGroup;
        return "";
    }

    /** The look-alike of the character at the index of the text with the largest sum of its logit
     *  and its score. logits has the logit of each of lookAlikes(character). */
    String likeliestLookAlike(List<String> text, int index, float[] logits) {
        float[] sums = logits.clone();
        for (int leftCount = 0; leftCount <= maxLeftCount; leftCount++) {
            int maxOffset = Math.min(maxRightCount, maxNeighborCount - leftCount);
            int hash = 0;
            for (int offset = -leftCount; offset <= maxOffset; offset++) {
                hash = 31 * hash + (offset == 0 ? 0 : neighbor(text, index + offset));
                if (offset < 0)
                    continue;
                int row = hash * 0x9E3779B1 >>> Integer.SIZE - rowCountBits;
                for (int column = 0; column < sums.length; column++)
                    sums[column] += scoreRows[row * rowLength + column] * scoreUnit;
            }
        }
        int largestIndex = OnnxModel.largestIndex(sums, 0, sums.length);
        return lookAlikes(text.get(index)).substring(largestIndex, largestIndex + 1);
    }

    /** I and l are one neighbor, as are the digits. */
    private static char neighbor(List<String> text, int index) {
        if (index < 0 || index >= text.size())
            return ' ';
        char neighbor = text.get(index).charAt(0);
        return "IlÍĺ".indexOf(neighbor) >= 0 ? 'l' : Character.isDigit(neighbor) ? '0' : neighbor;
    }

}
