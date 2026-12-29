package mousemaster.combo;

import mousemaster.hint.LabelCase;
import mousemaster.keyboard.AliasRemap;
import mousemaster.keyboard.AliasResolution;
import mousemaster.keyboard.Key;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public record UnresolvedAliasComboPropertyValue(String text, Set<String> unresolvedPlaceholders,
                                                Map<String, AliasRemap<String>> remapByName) {

    public static final Pattern placeholderPattern = Pattern.compile("\\{(!?)([^}]*)}");

    String resolve(AliasResolution resolution) {
        return placeholderPattern.matcher(text).replaceAll(match -> {
            if (!unresolvedPlaceholders.contains(match.group()))
                return match.group();
            String name = match.group(2);
            List<Key> keys = match.group(1).isEmpty() ?
                    resolution.keysByAlias().getOrDefault(name, List.of()) :
                    Stream.ofNullable(resolution.negatedKeyByName().get(name)).toList();
            AliasRemap<String> remap = remapByName.get(name);
            return Matcher.quoteReplacement(keys.stream()
                                                .map(key -> remap == null ?
                                                        key.hintLabel(LabelCase.UPPERCASE) :
                                                        remap.remap().getOrDefault(key,
                                                                key.hintLabel(LabelCase.UPPERCASE)))
                                                .collect(Collectors.joining()));
        });
    }

}
