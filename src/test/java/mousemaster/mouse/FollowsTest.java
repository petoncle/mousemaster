package mousemaster.mouse;

import mousemaster.configuration.Configuration;
import mousemaster.configuration.ConfigurationParser;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The thing that follows holds its follows property. */
class FollowsTest {

    private static Configuration parse(String... lines) {
        return ConfigurationParser.parse(List.of(lines),
                KeyboardLayout.keyboardLayout("00000409", null));
    }

    @Test
    void aReferenceToTheMouseAndTheTargetCopiesWhatTheyFollow() {
        Mode mode = parse("idle-mode.to.a-mode=+a", "idle-mode.to.b-mode=+b",
                "a-mode.mouse.follows=none", "a-mode.target.follows=overlay-center",
                "b-mode.mouse=a-mode.mouse", "b-mode.target=a-mode.target")
                .modeMap().get("b-mode");
        assertEquals(Follows.NONE, mode.mouse().follows());
        assertEquals(Follows.OVERLAY_CENTER, mode.target().follows());
    }

    @Test
    void aReferenceToTheOverlayCopiesNoFollows() {
        Mode mode = parse("idle-mode.to.a-mode=+a", "idle-mode.to.b-mode=+b",
                "a-mode.mouse.follows=none", "a-mode.target.follows=overlay-center",
                "b-mode.overlay=a-mode.overlay")
                .modeMap().get("b-mode");
        assertEquals(Follows.TARGET, mode.mouse().follows());
        assertEquals(Follows.NONE, mode.target().follows());
    }

    @Test
    void eachFollowerFollowsOnlyItsOwnThings() {
        for (String line : List.of("idle-mode.mouse.follows=text",
                "idle-mode.target.follows=target", "idle-mode.hotspots.follows=none"))
            assertThrows(IllegalArgumentException.class, () -> parse(line), line);
        assertThrows(IllegalArgumentException.class,
                () -> parse("idle-mode.save.a-position-history=+x",
                        "a-position-history.follows=position"));
    }

    @Test
    void aPositionHistoryFollowsTheTextOrNothing() {
        for (String followed : List.of("text", "none"))
            assertEquals(followed.equals("text"),
                    parse("idle-mode.save.a-position-history=+x",
                            "a-position-history.follows=" + followed)
                            .positionHistoryConfigurationByName()
                            .get("a-position-history").followsText());
    }

}
