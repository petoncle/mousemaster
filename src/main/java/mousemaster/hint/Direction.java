package mousemaster.hint;

public enum Direction {

    UP, DOWN, LEFT, RIGHT;

    static Direction of(boolean horizontal, boolean forward) {
        if (horizontal)
            return forward ? RIGHT : LEFT;
        return forward ? DOWN : UP;
    }

}
