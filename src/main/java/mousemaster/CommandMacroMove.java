package mousemaster;

public record CommandMacroMove(String commandName, Command command)
        implements MacroMove, ResolvedMacroMove {

    @Override
    public MacroMoveDestination destination() {
        return MacroMoveDestination.COMBO_WATCHER;
    }

    @Override
    public String toString() {
        return "@" + commandName;
    }

}
