package mousemaster.macro;

public record StringMacroMove(String string) implements MacroMove, ResolvedMacroMove {

    @Override
    public MacroMoveDestination destination() {
        return MacroMoveDestination.OS;
    }

    @Override
    public String toString() {
        return "'" + string + "'";
    }

}
