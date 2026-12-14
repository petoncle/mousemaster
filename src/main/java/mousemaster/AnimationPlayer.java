package mousemaster;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class AnimationPlayer {

    private final Map<String, AnimationConfiguration> animationConfigurationByName;
    private final Map<String, Long> startTimeByAnimationName = new HashMap<>();
    private final Set<String> runningAnimationNames = new HashSet<>();
    private final Set<String> startedAnimationNames = new HashSet<>();
    private Map<ModePropertyPath, RunningTimeline> runningTimelineByPropertyPath = Map.of();
    private Mode animatedMode;
    private long updateTime;
    private long previousUpdateTime;

    /** The start time is null until the update after the start of the animation. */
    public record RunningTimeline(Timeline timeline, Long startTime, Object current) {

        public double elapsedTime(long time) {
            return startTime == null ? 0 : (time - startTime) / 1e9;
        }

    }

    public AnimationPlayer(Map<String, AnimationConfiguration> animationConfigurationByName) {
        this.animationConfigurationByName = animationConfigurationByName;
    }

    public void start(String animationName) {
        startTimeByAnimationName.remove(animationName);
        runningAnimationNames.add(animationName);
        startedAnimationNames.add(animationName);
    }

    public void stop(String animationName) {
        runningAnimationNames.remove(animationName);
    }

    /** An animation started since the last update starts its clock at this one, so the work
     *  of the frame that started it takes none of its time. The time is a System.nanoTime()
     *  reading. */
    public void update(long time) {
        for (String animationName : List.copyOf(runningAnimationNames))
            if (animationConfigurationByName.get(animationName).ended(elapsedTime(animationName)))
                runningAnimationNames.remove(animationName);
        previousUpdateTime = updateTime;
        updateTime = time;
        for (String animationName : startedAnimationNames)
            startTimeByAnimationName.put(animationName, updateTime);
        startedAnimationNames.clear();
    }

    public Set<String> animationNames() {
        return animationConfigurationByName.keySet();
    }

    public boolean running(String animationName) {
        return runningAnimationNames.contains(animationName);
    }

    public boolean finiteAnimationRunning() {
        return runningAnimationNames.stream().anyMatch(animationName ->
                animationConfigurationByName.get(animationName).repeatCount() != null);
    }

    public long updateTime() {
        return updateTime;
    }

    public Long startTime(String animationName) {
        return startTimeByAnimationName.get(animationName);
    }

    /** Whether the timeline reached its end by the previous update. */
    public boolean ended(RunningTimeline runningTimeline) {
        return animationConfigurationByName.get(runningTimeline.timeline().animationName())
                                           .ended(runningTimeline.elapsedTime(previousUpdateTime));
    }

    private double elapsedTime(String animationName) {
        Long startTime = startTimeByAnimationName.get(animationName);
        return startTime == null ? 0 : (updateTime - startTime) / 1e9;
    }

    /** The running timeline with its new start time, or null when the timeline starts: it is
     *  new, another one, or its animation started again. */
    public RunningTimeline runOn(RunningTimeline runningTimeline, Timeline timeline) {
        Long startTime = startTime(timeline.animationName());
        return runningTimeline != null && timeline.equals(runningTimeline.timeline()) &&
               (runningTimeline.startTime() == null ||
                runningTimeline.startTime().equals(startTime)) ?
                new RunningTimeline(timeline, startTime, runningTimeline.current()) : null;
    }

    public Mode animate(Mode mode, String fieldName) {
        Map<ModePropertyPath, RunningTimeline> newRunningTimelineByPropertyPath = new HashMap<>();
        Mode newAnimatedMode = mode;
        for (Map.Entry<ModePropertyPath, Timeline> entry : mode.timelineByPropertyPath()
                                                               .entrySet()) {
            ModePropertyPath propertyPath = entry.getKey();
            if (!propertyPath.fieldNames().getFirst().equals(fieldName))
                continue;
            Timeline timeline = entry.getValue();
            String animationName = timeline.animationName();
            RunningTimeline runningTimeline =
                    runOn(runningTimelineByPropertyPath.get(propertyPath), timeline);
            if (runningTimeline == null)
                runningTimeline = new RunningTimeline(timeline, startTime(animationName),
                        ModePropertyMutator.getModeProperty(animatedMode == null ? mode :
                                animatedMode, propertyPath.fieldNames()));
            newRunningTimelineByPropertyPath.put(propertyPath, runningTimeline);
            AnimationConfiguration animationConfiguration =
                    animationConfigurationByName.get(animationName);
            newAnimatedMode = newAnimatedMode.mutate(propertyPath, timeline.valueAt(
                    animationConfiguration.progress(runningTimeline.elapsedTime(updateTime)),
                    animationConfiguration.duration(), runningTimeline.current()));
        }
        runningTimelineByPropertyPath = newRunningTimelineByPropertyPath;
        animatedMode = newAnimatedMode;
        return newAnimatedMode;
    }

    public Map<String, AnimationConfiguration> animationConfigurationByName() {
        return animationConfigurationByName;
    }

}
