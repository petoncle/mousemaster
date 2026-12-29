package mousemaster.macro;

public sealed interface MacroMove permits KeyMacroMove, StringMacroMove, CommandMacroMove {

    MacroMoveDestination destination();

}
