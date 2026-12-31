package mousemaster.combo;

import mousemaster.combo.ComboPrecondition.ComboAppPrecondition;
import mousemaster.combo.ComboPrecondition.ComboKeyPrecondition;
import mousemaster.combo.ComboPrecondition.ComboVariablePrecondition;
import mousemaster.combo.ComboPrecondition.ComboVariablePrecondition.VariableCondition;
import mousemaster.combo.ComboPrecondition.PressedKeyGroup;
import mousemaster.combo.ComboPrecondition.PressedKeyPrecondition;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyAlias;
import mousemaster.keyboard.KeyResolver;
import mousemaster.platform.App;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public record Combo(String label, ComboPrecondition precondition, ComboSequence sequence) {

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Combo combo)) return false;
        return precondition.equals(combo.precondition) && sequence.equals(combo.sequence);
    }

    @Override
    public int hashCode() {
        return Objects.hash(precondition, sequence);
    }

    public static List<Combo> of(String label, String string,
                                 ComboMoveDuration defaultMoveDuration,
                                 Map<String, KeyAlias> keyAliases,
                                 Map<String, AppAlias> appAliases,
                                 KeyResolver keyResolver,
                                 Set<String> allVariableNames) {
        // Match ^{...} and _{...} preconditions in any order.
        Matcher preconditionMatcher = Pattern.compile("\\G([\\^_])\\{([^{}]+)\\}\\s*").matcher(string);
        String mustNotBeActiveAppsString = null;
        Set<App> mustNotBeActiveApps = Set.of();
        String unpressedKeySetString = null;
        Set<Key> unpressedKeySet = Set.of();
        String mustBeActiveAppsString = null;
        Set<App> mustBeActiveApps = Set.of();
        String pressedKeyPreconditionString = null;
        PressedKeyPrecondition pressedKeyPrecondition = new PressedKeyPrecondition(List.of());
        List<List<VariableCondition>> variableConditionGroups = new ArrayList<>();
        String sequenceString = string;
        while (preconditionMatcher.find()) {
            String prefix = preconditionMatcher.group(1);
            String content = preconditionMatcher.group(2);
            if (prefix.equals("^")) {
                if (isAppSetString(content, appAliases)) {
                    // ^{firefox.exe chrome.exe}
                    mustNotBeActiveAppsString = content;
                    mustNotBeActiveApps =
                            parseMustNotBeActiveApps(mustNotBeActiveAppsString, appAliases);
                }
                else {
                    unpressedKeySetString = unpressedKeySetString == null ? content :
                            unpressedKeySetString + " " + content;
                    unpressedKeySet =
                            parseUnpressedKeySet(unpressedKeySetString,
                                    keyAliases, keyResolver);
                }
            }
            else {
                if (isAppSetString(content, appAliases)) {
                    // _{firefox.exe | chrome.exe}
                    mustBeActiveAppsString = content;
                    mustBeActiveApps = parseMustBeActiveApps(mustBeActiveAppsString, appAliases);
                }
                else if (isVariablePrecondition(content, allVariableNames)) {
                    List<List<VariableCondition>> groups = new ArrayList<>();
                    for (String groupString : content.split("\\|")) {
                        List<VariableCondition> group = new ArrayList<>();
                        for (String token : groupString.trim().split("\\s+")) {
                            boolean negated = token.startsWith("!");
                            String name = negated ? token.substring(1) : token;
                            group.add(new VariableCondition(name, negated));
                        }
                        groups.add(List.copyOf(group));
                    }
                    variableConditionGroups = variableConditionGroups.isEmpty() ? groups :
                            alternativesOfBoth(variableConditionGroups, groups);
                }
                else {
                    for (String token : content.split("[\\s|]+")) {
                        if (token.startsWith("!"))
                            throw new IllegalArgumentException(
                                    "! prefix is only valid for variable names in a " +
                                    "variable-only _{...} precondition: " + token);
                    }
                    pressedKeyPreconditionString = pressedKeyPreconditionString == null ?
                            content : keyAlternativesOfBoth(pressedKeyPreconditionString, content);
                    pressedKeyPrecondition =
                            parsePressedKeyPrecondition(
                                    pressedKeyPreconditionString,
                                    keyAliases, keyResolver);
                }
            }
            sequenceString = string.substring(preconditionMatcher.end());
        }
        if (mustNotBeActiveApps.stream().anyMatch(mustBeActiveApps::contains)) {
            throw new IllegalArgumentException(
                    "There cannot be an overlap between must not be active apps and must be active apps: " +
                    "^{" + mustNotBeActiveAppsString + "} _{" +
                    mustBeActiveAppsString + "}");
        }
        if (unpressedKeySet.stream()
                           .anyMatch(pressedKeyPrecondition.allKeys()::contains)) {
            throw new IllegalArgumentException(
                    "There cannot be an overlap between unpressed and pressed precondition keys: " +
                    "^{" + unpressedKeySetString + "} _{" +
                    pressedKeyPreconditionString + "}");
        }
        ComboVariablePrecondition variablePrecondition =
                new ComboVariablePrecondition(List.copyOf(variableConditionGroups));
        ComboSequence sequence;
        if (sequenceString.isEmpty()) {
            sequence = new ComboSequence(List.of(), Set.of());
        }
        else {
            ExpandableSequence expandableSequence =
                    ExpandableSequence.parseSequence(sequenceString, defaultMoveDuration,
                            keyAliases);
            sequence = expandableSequence.toComboSequence(keyAliases, keyResolver);
        }
        return List.of(buildCombo(label, string, sequence,
                unpressedKeySet, unpressedKeySetString, sequenceString,
                pressedKeyPrecondition, pressedKeyPreconditionString,
                mustNotBeActiveApps, mustBeActiveApps, variablePrecondition));
    }


    private static Set<App> parseMustNotBeActiveApps(String appSetString,
                                                     Map<String, AppAlias> appAliases) {
        String[] appStrings = appSetString.split("\\s+");
        return Arrays.stream(appStrings)
                     .map(keyString -> expandAppAlias(keyString, appAliases))
                     .flatMap(Collection::stream)
                     .collect(Collectors.toSet());
    }

    private static Set<App> parseMustBeActiveApps(String appSetString,
                                                  Map<String, AppAlias> appAliases) {
        String[] appStrings = appSetString.split("\\s*\\|\\s*");
        return Arrays.stream(appStrings)
                     .map(keyString -> expandAppAlias(keyString, appAliases))
                     .flatMap(Collection::stream)
                     .collect(Collectors.toSet());
    }

    private static Combo buildCombo(String label, String string,
                                    ComboSequence sequence,
                                    Set<Key> unpressedKeySet,
                                    String unpressedKeySetString,
                                    String sequenceString,
                                    PressedKeyPrecondition pressedKeyPrecondition,
                                    String pressedKeyPreconditionString,
                                    Set<App> mustNotBeActiveApps,
                                    Set<App> mustBeActiveApps,
                                    ComboVariablePrecondition variablePrecondition) {
        ComboPrecondition precondition = new ComboPrecondition(
                new ComboKeyPrecondition(unpressedKeySet,
                        pressedKeyPrecondition),
                new ComboAppPrecondition(mustNotBeActiveApps, mustBeActiveApps),
                variablePrecondition);
        if (precondition.isEmpty() && sequence.isEmpty())
            throw new IllegalArgumentException("Empty combo: " + string);
        return new Combo(label, precondition, sequence);
    }

    /** _{a | b} _{c} holds as _{a c | b c}: each alternative of one with each of the other. */
    private static <T> List<List<T>> alternativesOfBoth(List<? extends List<T>> alternatives,
                                                        List<? extends List<T>> otherAlternatives) {
        List<List<T>> alternativesOfBoth = new ArrayList<>();
        for (List<T> alternative : alternatives)
            for (List<T> otherAlternative : otherAlternatives) {
                List<T> alternativeOfBoth = new ArrayList<>(alternative);
                alternativeOfBoth.addAll(otherAlternative);
                alternativesOfBoth.add(alternativeOfBoth);
            }
        return alternativesOfBoth;
    }

    private static String keyAlternativesOfBoth(String keySetsString, String otherKeySetsString) {
        return alternativesOfBoth(keyAlternatives(keySetsString),
                keyAlternatives(otherKeySetsString)).stream()
                                                    .map(keys -> String.join(" ", keys))
                                                    .collect(Collectors.joining(" | "));
    }

    /** a b | c: the alternatives, each with its keys. */
    private static List<List<String>> keyAlternatives(String keySetsString) {
        return Arrays.stream(keySetsString.split("\\|"))
                     .map(alternative -> List.of(alternative.strip().split("\\s+")))
                     .toList();
    }

    private static Set<Key> parseUnpressedKeySet(String keySetString,
                                                 Map<String, KeyAlias> aliases,
                                                 KeyResolver keyResolver) {
        String[] keyStrings = keySetString.split("\\s+");
        return Arrays.stream(keyStrings)
                     .map(keyString -> expandKeyAlias(keyString, aliases, keyResolver))
                     .flatMap(Collection::stream)
                     .collect(Collectors.toSet());
    }

    private static Set<Key> expandKeyAlias(String keyString, Map<String, KeyAlias> aliases,
                                           KeyResolver keyResolver) {
        KeyAlias alias = aliases.get(keyString);
        if (alias == null)
            return Set.of(keyResolver.resolve(keyString));
        if (alias.name().equals(KeyAlias.CHARACTER_KEY))
            throw new IllegalArgumentException(KeyAlias.CHARACTER_KEY +
                                               " is a press that types a character, and not a key of a precondition");
        if (alias.name().equals(KeyAlias.UNHANDLED_KEY))
            throw new IllegalArgumentException(
                    KeyAlias.UNHANDLED_KEY + " is the press of a key that is part of no other " +
                    "combo of the mode, and not a key of a precondition");
        return Set.copyOf(alias.keys());
    }

    private static Set<App> expandAppAlias(String appString, Map<String, AppAlias> aliases) {
        AppAlias alias = aliases.get(appString);
        if (alias == null)
            return Set.of(new App(appString));
        return alias.apps();
    }

    private static boolean isVariablePrecondition(String content,
                                                  Set<String> allVariableNames) {
        for (String token : content.split("[\\s|]+")) {
            String name = token.startsWith("!") ? token.substring(1) : token;
            if (!allVariableNames.contains(name))
                return false;
        }
        return !allVariableNames.isEmpty();
    }

    private static PressedKeyPrecondition parsePressedKeyPrecondition(
            String keySetsString,
            Map<String, KeyAlias> aliases,
            KeyResolver keyResolver) {
        String[] groupStrings = keySetsString.split("\\s*\\|\\s*");
        List<PressedKeyGroup> groups = Arrays.stream(groupStrings)
                                      .map(groupString -> parsePressedKeyGroup(
                                              groupString, aliases, keyResolver))
                                      .collect(Collectors.toList());
        return new PressedKeyPrecondition(groups);
    }

    private static boolean isAppSetString(String string, Map<String, AppAlias> appAliases) {
        if (string.toLowerCase(Locale.ENGLISH).contains(".exe"))
            // firefox.exe chrome.exe
            return true;
        List<String> appStrings = List.of(string.split("\\s+|(\\s*\\|\\s*)"));
        return appStrings.stream().allMatch(appAliases::containsKey);
    }


    private static PressedKeyGroup parsePressedKeyGroup(String keySetString,
                                                        Map<String, KeyAlias> aliases,
                                                        KeyResolver keyResolver) {
        boolean containsNone = false;
        List<Set<Key>> keySets = new ArrayList<>();
        String[] split = keySetString.split("\\s+");
        for (String complexKeyString : split) {
            if (complexKeyString.equals("none"))
                containsNone = true;
            else if (!complexKeyString.contains("*")) {
                Set<Key> expandedKeys = expandKeyAlias(complexKeyString, aliases,
                        keyResolver);
                keySets.add(expandedKeys);
            }
            else {
                Set<Key> keys = new HashSet<>();
                for (String keyName : complexKeyString.split("\\*")) {
                    Set<Key> expandedKeys = expandKeyAlias(keyName, aliases, keyResolver);
                    keys.addAll(expandedKeys);
                }
                keySets.add(keys);
            }
        }
        if (containsNone && !keySets.isEmpty())
            // "none rightctrl" is invalid
            // "none up*down" is invalid
            throw new IllegalArgumentException("Invalid key set: " + keySetString);
        return new PressedKeyGroup(keySets);
    }

    public static List<Combo> multiCombo(String label, String multiComboString,
                                         ComboMoveDuration defaultMoveDuration,
                                         Map<String, KeyAlias> keyAliases,
                                         Map<String, AppAlias> appAliases,
                                         KeyResolver keyResolver,
                                         Set<String> allVariableNames) {
        // One combo is: ^{key|...} _{key|...} move1 move2 ...
        // Two combos: ^{key|...} _{key|...} move1 move2 ... | ^{key|...} _{key|...} move ...
        // Combo with mustBeActiveApps: _{firefox.exe|chrome.exe} ^{key|...} _{key|...} move1 move2 ...
        // Combo with mustNotBeActiveApps: ^{firefox.exe chrome.exe} ^{key|...} _{key|...} move1 move2 ...
        int comboBeginIndex = 0;
        int braceDepth = 0;
        List<Combo> combos = new ArrayList<>();
        for (int charIndex = 0; charIndex < multiComboString.length(); charIndex++) {
            char character = multiComboString.charAt(charIndex);
            if (character == '{') {
                braceDepth++;
            }
            else if (character == '}') {
                if (braceDepth == 0)
                    throw new IllegalArgumentException(
                            "Invalid multi-combo: " + multiComboString);
                braceDepth--;
            }
            else if (character == '|' && braceDepth == 0) {
                combos.addAll(
                        of(label, multiComboString.substring(comboBeginIndex, charIndex).strip(),
                                defaultMoveDuration, keyAliases, appAliases, keyResolver,
                                allVariableNames));
                comboBeginIndex = charIndex + 1;
            }
        }
        combos.addAll(of(label, multiComboString.substring(comboBeginIndex).strip(),
                defaultMoveDuration, keyAliases, appAliases, keyResolver,
                allVariableNames));
        return List.copyOf(combos);
    }

    @Override
    public String toString() {
        String preconditionString = precondition.isEmpty() ? "" : precondition.toString();
        String sequenceString = sequence.toString();
        if (!preconditionString.isEmpty() && !sequenceString.isEmpty())
            return label + ": " + preconditionString + " " + sequenceString;
        return label + ": " + preconditionString + sequenceString;
    }

    public Set<Key> keysPressedAfterMoves(Set<Key> preconditionPressedKeySet,
                                           List<ResolvedKeyComboMove> matchedKeyMoves) {
        Set<Key> pressedKeys = new HashSet<>(preconditionPressedKeySet);
        for (ResolvedKeyComboMove move : matchedKeyMoves) {
            if (move.isPress())
                pressedKeys.add(move.eventKey());
            else
                pressedKeys.remove(move.eventKey());
        }
        return pressedKeys;
    }
}
