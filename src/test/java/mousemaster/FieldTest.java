package mousemaster;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The mode of these tests writes into the register that its overlay matches, and Enter goes
 * to the next match: the target tells what the field has. Each character of the text has a
 * cell of 10 by 20 pixels.
 */
class FieldTest {

    /** A line replaces the line of the same property. */
    private static MousemasterHarness open(String... lines) throws IOException {
        Map<String, String> lineByKey = new LinkedHashMap<>();
        for (String line : Stream.concat(Stream.of(
                "key-alias.shift=leftshift rightshift",
                "idle-mode.to.search-mode=+f1",
                "search-mode.overlay.type=ui-ocr",
                "search-mode.overlay.match-register=search-register",
                "search-mode.overlay.match-case=exact",
                "search-mode.overlay.filter=matches",
                "search-mode.field-register=search-register",
                "search-mode.write.field=+characterkey",
                "search-mode.cycle-next.hint=^{shift} +enter",
                "search-mode.cycle-previous.hint=_{shift} +enter",
                "search-mode.mouse.smooth-jump-enabled=false"), Stream.of(lines)).toList())
            lineByKey.put(line.substring(0, line.indexOf('=')), line);
        Path configurationPath = Files.createTempFile("field", ".properties");
        Files.write(configurationPath, lineByKey.values());
        MousemasterHarness harness = new MousemasterHarness(configurationPath,
                List.of(MousemasterHarness.container(0, 0, "foo(bar) Bar baz fête ê^xÊ Ő")));
        harness.moveMouse(5, 10);
        harness.keys("f1 wait-100");
        return harness;
    }

    @Test
    void eachKeyThatTypesWritesItsCharacterAtTheEnd() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("b a z enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    @Test
    void aKeyWithShiftWritesTheCharacterThatItTypesWithShift() throws IOException {
        MousemasterHarness harness = open();
        harness.keys("+leftshift 9 -leftshift enter");
        assertEquals(new Point(35, 10), harness.target());
    }

    /** On the Windows us-qwerty, 00000409, Caps Lock with Shift types a lowercase letter. */
    @Test
    void capslockChangesTheCharacterThatAKeyWrites() throws IOException {
        MousemasterHarness harness = open("forced-active-keyboard-layout=00000409");
        harness.setCapslockOn(true);
        harness.keys("b +leftshift a -leftshift enter");
        assertEquals(new Point(100, 10), harness.target());
    }

    /** On fr-azerty, ^ is a dead key, and the app gets no half character. */
    @Test
    void aDeadKeyWritesWithTheNextKey() throws IOException {
        MousemasterHarness harness = open("forced-active-keyboard-layout=fr-azerty");
        harness.keys("^ e ^ x ^ +leftshift e -leftshift enter");
        assertEquals(new Point(240, 10), harness.target());
        assertTrue(harness.passedKeyEvents()
                          .stream()
                          .noneMatch(keyEvent -> keyEvent.key().equals(Key.ofName("^"))));
    }

    /** On BÉPO (0002040C), AltGr+é is the dead key ´, and ´ then ´ waits for one more key. */
    @Test
    void aChainedDeadKeyWritesWithTheKeysAfterIt() throws IOException {
        MousemasterHarness harness = open("forced-active-keyboard-layout=0002040C");
        harness.keys("+rightalt é é -rightalt +leftshift o -leftshift enter");
        assertEquals(new Point(275, 10), harness.target());
    }

    /** After f, labels start with e. e after ^ writes ê, and then e selects the label of fê. */
    @Test
    void aKeyAfterADeadKeyWritesEvenWhenALabelContinuesWithIt() throws IOException {
        MousemasterHarness harness = open("forced-active-keyboard-layout=fr-azerty",
                "search-mode.overlay.selection-keys=e z r s d");
        harness.keys("f ^ e e");
        assertEquals(new Point(180, 10), harness.target());
    }

    @Test
    void clearFieldRemovesTheText() throws IOException {
        MousemasterHarness harness = open("search-mode.clear.field=+backspace");
        harness.keys("b a backspace z enter");
        assertEquals(new Point(155, 10), harness.target());
    }

    /**
     * The jump of vim: the letters write and select. An empty text gives no labels, so b writes.
     * After "ba", r and z continue matches, so no label starts with them, and z writes. "baz"
     * has one match, its label is b, and b selects it.
     */
    @Test
    void aKeyThatWritesSelectsOnlyWhenALabelContinuesWithIt() throws IOException {
        MousemasterHarness harness = open("search-mode.overlay.selection-keys=b z r s d");
        harness.keys("b a z b");
        assertEquals(new Point(145, 10), harness.target());
    }

    @Test
    void aMacroWritesTheCharacterOfTheKeyThatStartedItAfterATap() throws IOException {
        MousemasterHarness harness = open("virtual-key.tapped=released",
                "search-mode.write.field=none",
                "search-mode.macro.write=+characterkey -> tapped @write.field",
                "search-mode.noop.tapped=+tapped");
        harness.keys("b a z enter");
        assertEquals(new Point(145, 10), harness.target());
    }

    /** f of vim writes the character and goes to its match on one key. */
    @Test
    void aKeyThatWritesAndCyclesCyclesThroughTheMatchesOfTheNewText() throws IOException {
        MousemasterHarness harness = open(
                "search-mode.cycle-next.hint=^{shift} +enter | +characterkey");
        harness.keys("b");
        assertEquals(new Point(45, 10), harness.target());
    }

}
