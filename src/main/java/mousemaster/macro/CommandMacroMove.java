package mousemaster.macro;

import mousemaster.command.Command;

public record CommandMacroMove(String commandName, Command command)
        implements MacroMove, ResolvedMacroMove {

    @Override
    public MacroMoveDestination destination() {
        return MacroMoveDestination.MOUSEMASTER;
    }

    @Override
    public String toString() {
        return "@" + commandName;
    }

}
