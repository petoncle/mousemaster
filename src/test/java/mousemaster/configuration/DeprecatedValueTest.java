package mousemaster.configuration;

import mousemaster.animation.AnimationConfiguration;
import mousemaster.animation.AnimationOverlap;
import mousemaster.indicator.IndicatorPosition.PointIndicatorPosition;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.mode.Mode;
import mousemaster.screen.AreaCenter;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The deprecated values are rewritten as their new names. */
class DeprecatedValueTest {

    private static Mode mode(String... lines) {
        return ConfigurationParser.parse(List.of(lines),
                                          KeyboardLayout.keyboardLayoutFromName("00000409"))
                                  .modeMap().get("hint-mode");
    }

    @Test
    void screenCenterIsTheActiveScreenCenterInEveryKeyThatTakesIt() {
        Mode mode = mode("idle-mode.to.hint-mode=+h",
                "hint-mode.overlay.area-center=screen-center",
                "hint-mode.zoom.center=mouse | _{leftshift} -> screen-center",
                "hint-mode.indicator.position=screen-center",
                "hint-mode.text-indicator.area-center=screen-center");
        assertEquals(AreaCenter.ACTIVE_SCREEN_CENTER, mode.hintMesh().type().area().center());
        assertEquals(AreaCenter.MOUSE, mode.zoom().center());
        assertEquals(PointIndicatorPosition.ACTIVE_SCREEN_CENTER,
                mode.indicator().layerByName().get("indicator").position());
        assertEquals(AreaCenter.ACTIVE_SCREEN_CENTER,
                mode.indicator().layerByName().get("text-indicator").area().center());
    }

    @Test
    void trueAndFalseOverlapAreAnywhereAndNowhere() {
        Map<String, AnimationConfiguration> animationConfigurationByName =
                ConfigurationParser.parse(List.of("ripple-animation.duration-millis=100",
                                "ripple-animation.overlap=true",
                                "pulse-animation.duration-millis=100",
                                "pulse-animation.overlap=false",
                                "idle-mode.start.ripple-animation=+a"),
                        KeyboardLayout.keyboardLayoutFromName("00000409"))
                                   .animationConfigurationByName();
        assertEquals(AnimationOverlap.ANYWHERE,
                animationConfigurationByName.get("rippleanimation").overlap());
        assertEquals(AnimationOverlap.NOWHERE,
                animationConfigurationByName.get("pulseanimation").overlap());
    }

}
