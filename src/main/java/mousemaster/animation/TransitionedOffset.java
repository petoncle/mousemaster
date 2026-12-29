package mousemaster.animation;

import mousemaster.screen.Offset;

public record TransitionedOffset(TransitionedValue x, TransitionedValue y) {

    public TransitionedOffset() {
        this(new TransitionedValue(0), new TransitionedValue(0));
    }

    public void transitionFrom(Transition transition, Offset offset) {
        x.follow(offset.x());
        x.transitionTo(transition, 0);
        y.follow(offset.y());
        y.transitionTo(transition, 0);
    }

    public void update(double delta) {
        x.update(delta);
        y.update(delta);
    }

    public Offset offset() {
        return new Offset((int) Math.round(x.value()), (int) Math.round(y.value()));
    }

    public boolean transitioning() {
        return x.transitioning() || y.transitioning();
    }

}
