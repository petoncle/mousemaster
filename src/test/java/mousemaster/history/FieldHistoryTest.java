package mousemaster.history;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FieldHistoryTest {

    private static FieldHistory history(String... texts) {
        FieldHistory history = new FieldHistory(16);
        for (String text : texts)
            history.save(text);
        return history;
    }

    @Test
    void aSaveOfASavedTextMakesItTheNewest() {
        assertEquals(List.of("bar", "foo"), history("foo", "bar", "foo").texts());
    }

    @Test
    void anEmptyTextIsNotSaved() {
        assertEquals(List.of("foo"), history("foo", "").texts());
    }

    @Test
    void theOldestTextGoesWhenTheHistoryIsFull() {
        FieldHistory history = new FieldHistory(2);
        history.save("foo");
        history.save("bar");
        history.save("baz");
        assertEquals(List.of("bar", "baz"), history.texts());
    }

    @Test
    void theCycleGoesFromItsStartTextThroughTheSavedTextsAndWrapsBackToIt() {
        FieldHistory history = history("foo", "bar");
        assertEquals("bar", history.cycle(-1, "x", false));
        assertEquals("foo", history.cycle(-1, "bar", false));
        assertEquals("x", history.cycle(-1, "foo", false));
        assertEquals("foo", history.cycle(1, "x", false));
    }

    @Test
    void anEditOfATextFromTheHistoryStartsANewCycleFromIt() {
        FieldHistory history = history("foo", "bar");
        history.cycle(-1, "x", false);
        assertEquals("bar", history.cycle(-1, "y", false));
        assertEquals("y", history.cycle(1, "bar", false));
    }

    @Test
    void theCompletionsAreTheSavedTextsThatStartWithTheCycleStartText() {
        FieldHistory history = history("bar", "foo", "baz");
        assertEquals("baz", history.cycle(-1, "ba", true));
        assertEquals("bar", history.cycle(-1, "baz", true));
        assertEquals("ba", history.cycle(-1, "bar", true));
    }

    /** The first cycle would put the same text into the field. */
    @Test
    void theCycleSkipsASavedTextThatIsTheCycleStartText() {
        assertEquals("bar", history("bar", "foo").cycle(-1, "foo", false));
    }
}
