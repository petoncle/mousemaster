package mousemaster.macro;

import mousemaster.combo.ComboPreparationTest;
import mousemaster.command.Command;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MacroTest {

    @Test
    void outputStringWritesTheOutputThatOfReads() {
        String output =
                "#leftshift j ~leftshift #!a ~!a wait-400 +f7 -f7 wait-0 @noop 'it\\u0027s'";
        assertEquals(output, Macro.outputString(parse(output).output()));
    }

    @Test
    void outputStringWritesAPressThatItsReleaseFollowsAfterAWaitAsAHeldTap() {
        String output = "j-300 wait-50 #leftshift wait-10 k-20 ~leftshift #!a wait-5 ~!a";
        assertEquals(output, Macro.outputString(parse(output).output()));
        assertEquals("j-300 k", Macro.outputString(parse("#j wait-300 ~j k").output()));
    }

    @Test
    void outputStringWritesTheTimesOfASettle() {
        String output = "j settle-500 k settle-1800-4000 l";
        assertEquals(output, Macro.outputString(parse(output).output()));
    }

    @Test
    void outputStringEscapesAQuoteAndABackslashBeforeU() {
        MacroSequence output = new MacroSequence(List.of(new MacroParallel(
                List.of(new StringMacroMove("it's C:\\users")), null, Duration.ZERO)));
        String outputString = Macro.outputString(output);
        assertEquals("'it\\u0027s C:\\u005cusers'", outputString);
        assertEquals(output, parse(outputString).output());
    }

    private static Macro parse(String output) {
        return Macro.of("macro", output, Map.of(), ComboPreparationTest.identityKeyResolver,
                Map.of(), Map.of(), commandName -> new Command.Noop(commandName));
    }

}
