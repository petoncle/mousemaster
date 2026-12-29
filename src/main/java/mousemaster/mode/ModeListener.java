package mousemaster.mode;

public interface ModeListener {

    void modeChanged(Mode newMode);

    void modeTimedOut();

}
