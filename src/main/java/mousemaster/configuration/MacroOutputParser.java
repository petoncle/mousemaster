package mousemaster.configuration;

import mousemaster.animation.AnimationConfiguration;
import mousemaster.keyboard.KeyResolver;
import mousemaster.macro.Macro;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public record MacroOutputParser(KeyResolver keyResolver, Set<String> modeNames,
                                Map<String, AnimationConfiguration> animationConfigurationByName,
                                Set<String> patternNames) {

    public Macro parse(String macroName, String output) {
        Set<String> commandModeNames = new HashSet<>();
        Macro macro = Macro.of(macroName, output, Map.of(), keyResolver, Map.of(), Map.of(),
                commandName -> ConfigurationParser.command(commandName, commandModeNames,
                        animationConfigurationByName, patternNames));
        ConfigurationParser.checkModesDefined(commandModeNames, modeNames);
        return macro;
    }

}
