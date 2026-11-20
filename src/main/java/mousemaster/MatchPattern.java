package mousemaster;

import java.text.BreakIterator;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public record MatchPattern(String pattern, MatchCase matchCase) {

    public record Match(int startIndex, int endIndex) {
    }

    public List<Match> matches(String text) {
        List<String> patternCharacters = characters(pattern);
        List<String> textCharacters = characters(text);
        List<Match> matches = new ArrayList<>();
        if (patternCharacters.isEmpty())
            return matches;
        int startIndex = 0;
        for (int firstCharacterIndex = 0;
             firstCharacterIndex + patternCharacters.size() <= textCharacters.size();
             firstCharacterIndex++) {
            int endIndex = startIndex;
            boolean matched = true;
            for (int characterIndex = 0;
                 matched && characterIndex < patternCharacters.size(); characterIndex++) {
                String textCharacter =
                        textCharacters.get(firstCharacterIndex + characterIndex);
                matched = characterMatches(patternCharacters.get(characterIndex),
                        textCharacter);
                endIndex += textCharacter.length();
            }
            if (matched) {
                matches.add(new Match(startIndex, endIndex));
                firstCharacterIndex += patternCharacters.size() - 1;
                startIndex = endIndex;
            }
            else
                startIndex += textCharacters.get(firstCharacterIndex).length();
        }
        return matches;
    }

    private static List<String> characters(String text) {
        BreakIterator characterBreaks = BreakIterator.getCharacterInstance();
        characterBreaks.setText(text);
        List<String> characters = new ArrayList<>();
        for (int characterStart = characterBreaks.first(), characterEnd = characterBreaks.next();
             characterEnd != BreakIterator.DONE;
             characterStart = characterEnd, characterEnd = characterBreaks.next())
            characters.add(text.substring(characterStart, characterEnd));
        return characters;
    }

    /** With LETTER, a lowercase letter without a diacritic matches each form of the letter. */
    private boolean characterMatches(String patternCharacter, String textCharacter) {
        String patternForm = Normalizer.normalize(patternCharacter, Normalizer.Form.NFC);
        String textForm = Normalizer.normalize(textCharacter, Normalizer.Form.NFC);
        return switch (matchCase) {
            case EXACT -> patternForm.equals(textForm);
            case IGNORE -> patternForm.toLowerCase(Locale.ROOT)
                                        .equals(textForm.toLowerCase(Locale.ROOT));
            case LETTER -> {
                int codePoint = patternForm.codePointAt(0);
                if (patternForm.length() != Character.charCount(codePoint) ||
                    !Character.isLowerCase(codePoint) ||
                    Normalizer.normalize(patternForm, Normalizer.Form.NFD).length() !=
                    patternForm.length())
                    yield patternForm.equals(textForm);
                yield Character.toLowerCase(
                        Normalizer.normalize(textForm, Normalizer.Form.NFD).codePointAt(0)) ==
                      codePoint;
            }
        };
    }

}
