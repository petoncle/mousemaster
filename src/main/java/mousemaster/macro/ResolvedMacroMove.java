package mousemaster.macro;

public sealed interface ResolvedMacroMove permits ResolvedKeyMacroMove, StringMacroMove,
        CommandMacroMove {

    MacroMoveDestination destination();

}
