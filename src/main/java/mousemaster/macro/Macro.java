package mousemaster.macro;

import mousemaster.command.Command;
import mousemaster.keyboard.AliasRemap;
import mousemaster.keyboard.AliasResolution;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyAlias;
import mousemaster.keyboard.KeyOrAlias;
import mousemaster.keyboard.KeyResolver;

import java.time.Duration;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public record Macro(String name, MacroSequence output,
                    Map<String, AliasRemap<Key>> aliasRemapByAliasName,
                    Map<String, List<Key>> outputAliasAllKeys) {

    public boolean sendsToOs() {
        return moves().anyMatch(move -> move.destination() == MacroMoveDestination.OS);
    }

    public Stream<MacroMove> moves() {
        return output.parallels().stream().flatMap(parallel -> parallel.moves().stream());
    }

    /**
     * - +key = press key, send to OS
     * - -key = release key, send to OS
     * - #key = press key, send to ComboWatcher
     * - ~key = release key, send to ComboWatcher
     * - key (no prefix) = shorthand for #key ~key (press+release to ComboWatcher)
     * - key-N = shorthand for #key wait-N ~key
     * - wait-N = wait N milliseconds
     * - settle-M = wait until the screen area changes and is still again, at most M milliseconds
     * - settle-N-M = settle-M, but wait at least N milliseconds
     * - 'text' = send string to OS
     * - @command = run the command, written as in a property after the mode name
     */
    public static Macro of(String name, String string,
                           Map<String, KeyAlias> keyAliases, KeyResolver keyResolver,
                           Map<String, AliasRemap<Key>> aliasRemapByAliasName,
                           Map<String, List<Key>> outputAliasAllKeys,
                           Function<String, Command> parseCommand) {
        List<MacroParallel> parallels = new ArrayList<>();
        Duration parallelDuration;
        List<MacroMove> moves = new ArrayList<>();
        for (String token : tokenize(string)) {
            if (token.startsWith("'") && token.endsWith("'")) {
                String content = token.substring(1, token.length() - 1);
                moves.add(new StringMacroMove(parseUnicodeEscapes(content)));
                continue;
            }
            if (token.startsWith("@") && token.length() > 1) {
                String commandName = token.substring(1);
                moves.add(new CommandMacroMove(commandName, parseCommand.apply(commandName)));
                continue;
            }
            Matcher waitMatcher = Pattern.compile("wait-(\\d+)").matcher(token);
            if (waitMatcher.matches()) {
                parallelDuration =
                        Duration.ofMillis(Integer.parseUnsignedInt(waitMatcher.group(1)));
                parallels.add(new MacroParallel(moves, null, parallelDuration));
                moves = new ArrayList<>();
                continue;
            }
            Matcher settleMatcher = Pattern.compile("settle-(\\d+)(?:-(\\d+))?").matcher(token);
            if (settleMatcher.matches()) {
                Duration firstDuration =
                        Duration.ofMillis(Integer.parseUnsignedInt(settleMatcher.group(1)));
                parallels.add(settleMatcher.group(2) == null ?
                        new MacroParallel(moves, Duration.ZERO, firstDuration) :
                        new MacroParallel(moves, firstDuration, Duration.ofMillis(
                                Integer.parseUnsignedInt(settleMatcher.group(2)))));
                moves = new ArrayList<>();
                continue;
            }
            Matcher heldTapMatcher = Pattern.compile("([^+\\-#~].*)-(\\d+)").matcher(token);
            if (heldTapMatcher.matches()) {
                String keyOrAliasName = heldTapMatcher.group(1);
                moves.add(parseKeyMacroMove(keyAliases, keyOrAliasName, keyResolver, false, true,
                        MacroMoveDestination.MOUSEMASTER));
                parallels.add(new MacroParallel(moves, null,
                        Duration.ofMillis(Integer.parseUnsignedInt(heldTapMatcher.group(2)))));
                moves = new ArrayList<>();
                moves.add(parseKeyMacroMove(keyAliases, keyOrAliasName, keyResolver, false,
                        false, MacroMoveDestination.MOUSEMASTER));
                continue;
            }
            if (!token.matches("[+\\-#~].*")) {
                moves.add(parseKeyMacroMove(keyAliases, token, keyResolver, false, true, MacroMoveDestination.MOUSEMASTER));
                moves.add(parseKeyMacroMove(keyAliases, token, keyResolver, false, false, MacroMoveDestination.MOUSEMASTER));
            }
            else {
                moves.add(parseKeyMacroMove(name, keyAliases, keyResolver, token));
            }
        }
        if (!moves.isEmpty())
            parallels.add(new MacroParallel(moves, null, Duration.ZERO));
        return new Macro(name, new MacroSequence(parallels), aliasRemapByAliasName,
                outputAliasAllKeys);
    }

    public static String outputString(MacroSequence output) {
        List<String> tokens = new ArrayList<>();
        List<MacroParallel> parallels = output.parallels();
        boolean releaseWritten = false;
        for (int parallelIndex = 0; parallelIndex < parallels.size(); parallelIndex++) {
            MacroParallel parallel = parallels.get(parallelIndex);
            List<MacroMove> moves = parallel.moves();
            List<MacroMove> nextParallelMoves = parallelIndex + 1 < parallels.size() ?
                    parallels.get(parallelIndex + 1).moves() : List.of();
            boolean heldTapWritten = false;
            for (int moveIndex = releaseWritten ? 1 : 0; moveIndex < moves.size(); moveIndex++) {
                MacroMove move = moves.get(moveIndex);
                MacroMove nextMove = moveIndex + 1 < moves.size() ? moves.get(moveIndex + 1) : null;
                if (move instanceof KeyMacroMove keyMove && isTap(keyMove, nextMove)) {
                    tokens.add(keyMove.keyOrAlias().toString());
                    moveIndex++;
                }
                else if (move instanceof KeyMacroMove keyMove && nextMove == null &&
                         !parallel.settles() && !nextParallelMoves.isEmpty() &&
                         isTap(keyMove, nextParallelMoves.getFirst())) {
                    tokens.add(keyMove.keyOrAlias() + "-" + parallel.maxDuration().toMillis());
                    heldTapWritten = true;
                }
                else
                    tokens.add(switch (move) {
                        case KeyMacroMove keyMove -> keyMove.toString();
                        case StringMacroMove stringMove ->
                                "'" + withUnicodeEscapes(stringMove.string()) + "'";
                        case CommandMacroMove commandMove -> commandMove.toString();
                    });
            }
            releaseWritten = heldTapWritten;
            if (!heldTapWritten &&
                (parallelIndex < parallels.size() - 1 || parallel.maxDuration().isPositive() ||
                 parallel.settles()))
                tokens.add(!parallel.settles() ? "wait-" + parallel.maxDuration().toMillis() :
                           "settle-" + (parallel.minDuration().isPositive() ?
                                   parallel.minDuration().toMillis() + "-" : "") +
                           parallel.maxDuration().toMillis());
        }
        return String.join(" ", tokens);
    }

    private static boolean isTap(KeyMacroMove move, MacroMove nextMove) {
        return nextMove instanceof KeyMacroMove nextKeyMove &&
               move.destination() == MacroMoveDestination.MOUSEMASTER &&
               nextKeyMove.destination() == MacroMoveDestination.MOUSEMASTER &&
               move.press() && !nextKeyMove.press() && !move.negated() &&
               !nextKeyMove.negated() && nextKeyMove.keyOrAlias().equals(move.keyOrAlias()) &&
               // A token that starts with ' is a string.
               !move.keyOrAlias().toString().startsWith("'");
    }

    private static List<String> tokenize(String string) {
        List<String> tokens = new ArrayList<>();
        int i = 0;
        while (i < string.length()) {
            char c = string.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == '\'') {
                int end = string.indexOf('\'', i + 1);
                if (end == -1)
                    throw new IllegalArgumentException(
                            "Unclosed single quote in macro: " + string);
                tokens.add(string.substring(i, end + 1));
                i = end + 1;
            }
            else {
                int start = i;
                while (i < string.length() && !Character.isWhitespace(string.charAt(i)))
                    i++;
                tokens.add(string.substring(start, i));
            }
        }
        return tokens;
    }

    private static String parseUnicodeEscapes(String s) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            if (s.charAt(i) == '\\' && i + 5 < s.length() && s.charAt(i + 1) == 'u') {
                String hex = s.substring(i + 2, i + 6);
                sb.append((char) Integer.parseInt(hex, 16));
                i += 6;
            } else {
                sb.append(s.charAt(i));
                i++;
            }
        }
        return sb.toString();
    }

    private static String withUnicodeEscapes(String string) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < string.length(); i++) {
            char c = string.charAt(i);
            boolean endsTheString = c == '\'';
            boolean startsAnEscape =
                    c == '\\' && i + 1 < string.length() && string.charAt(i + 1) == 'u';
            if (endsTheString || startsAnEscape)
                sb.append(String.format("\\u%04x", (int) c));
            else
                sb.append(c);
        }
        return sb.toString();
    }

    private static KeyMacroMove parseKeyMacroMove(String name, Map<String, KeyAlias> keyAliases,
                                            KeyResolver keyResolver, String word) {
        Matcher moveMatcher = Pattern.compile("([+\\-#~])(!?)(.+)").matcher(word);
        if (!moveMatcher.matches())
            throw new IllegalArgumentException(
                    "Invalid macro move for " + name + ": " + word);
        boolean negated = !moveMatcher.group(2).isEmpty();
        String keyOrAliasName = moveMatcher.group(3);
        String prefix = moveMatcher.group(1);
        boolean press = prefix.equals("+") || prefix.equals("#");
        MacroMoveDestination destination = (prefix.equals("+") || prefix.equals("-"))
                ? MacroMoveDestination.OS
                : MacroMoveDestination.MOUSEMASTER;
        return parseKeyMacroMove(keyAliases, keyOrAliasName, keyResolver, negated,
                press, destination);
    }

    private static KeyMacroMove parseKeyMacroMove(
            Map<String, KeyAlias> keyAliases,
            String keyOrAliasName, KeyResolver keyResolver, boolean negated,
            boolean press, MacroMoveDestination destination) {
        KeyAlias alias = keyAliases.get(keyOrAliasName);
        KeyOrAlias keyOrAlias;
        if (alias != null)
            keyOrAlias = KeyOrAlias.ofAlias(alias);
        else {
            if (keyResolver.isVirtual(keyOrAliasName))
                // A virtual key has no OS side, so +/- and #/~ mean the same thing.
                destination = MacroMoveDestination.MOUSEMASTER;
            keyOrAlias = KeyOrAlias.ofKey(keyResolver.resolve(keyOrAliasName));
        }
        // A screen alias is a key alias of built-in keys, so an alias is checked key by key.
        for (Key key : keyOrAlias.possibleKeys()) {
            if (keyResolver.isBuiltIn(key.name()))
                throw new IllegalArgumentException(
                        "Virtual key " + key.name() +
                        " is built-in and cannot be pressed or released by a macro");
            if (keyResolver.isAnimation(key.name()))
                throw new IllegalArgumentException(
                        "Virtual key " + key.name() +
                        " is an animation and cannot be pressed or released by a macro");
        }
        return new KeyMacroMove(keyOrAlias, negated, press, destination);
    }

    public Set<String> outputAliasNames() {
        Set<String> names = new HashSet<>();
        for (MacroParallel parallel : output.parallels()) {
            for (MacroMove move : parallel.moves()) {
                if (move instanceof KeyMacroMove(KeyOrAlias keyOrAlias, boolean negated,
                        var __, var ___)) {
                    if (!negated && keyOrAlias.isAlias())
                        names.add(keyOrAlias.aliasName());
                }
            }
        }
        return names;
    }

    public Set<String> outputNegatedNames() {
        Set<String> names = new HashSet<>();
        for (MacroParallel parallel : output.parallels()) {
            for (MacroMove move : parallel.moves()) {
                if (move instanceof KeyMacroMove(KeyOrAlias keyOrAlias, boolean negated,
                        var __, var ___)) {
                    if (negated) {
                        String name = keyOrAlias.isAlias() ? keyOrAlias.aliasName()
                                : keyOrAlias.key().name();
                        names.add(name);
                    }
                }
            }
        }
        return names;
    }

    private AliasResolution applyAliasRemaps(AliasResolution original) {
        if (aliasRemapByAliasName.isEmpty())
            return original;
        Map<String, List<Key>> remappedKeysByAlias =
                new HashMap<>(original.keysByAlias());
        for (Map.Entry<String, AliasRemap<Key>> entry : aliasRemapByAliasName.entrySet()) {
            String aliasName = entry.getKey();
            Map<Key, Key> keyRemap = entry.getValue().remap();
            List<Key> keys = remappedKeysByAlias.get(aliasName);
            if (keys != null) {
                List<Key> remappedKeys = new ArrayList<>();
                for (Key key : keys)
                    remappedKeys.add(keyRemap.getOrDefault(key, key));
                remappedKeysByAlias.put(aliasName, remappedKeys);
            }
        }
        return new AliasResolution(original.negatedKeyByName(),
                remappedKeysByAlias);
    }

    public ResolvedMacro resolve(AliasResolution aliasResolution) {
        AliasResolution remappedAliasResolution = applyAliasRemaps(aliasResolution);
        List<ResolvedMacroParallel> resolvedParallels = new ArrayList<>();
        for (MacroParallel parallel : output.parallels()) {
            List<ResolvedMacroMove> resolvedMoves = new ArrayList<>();
            for (MacroMove move : parallel.moves()) {
                switch (move) {
                    case KeyMacroMove(KeyOrAlias keyOrAlias, boolean negated,
                                      boolean press,
                                      MacroMoveDestination destination) -> {
                        if (negated) {
                            String name = keyOrAlias.isAlias() ? keyOrAlias.aliasName()
                                    : keyOrAlias.key().name();
                            Key key = remappedAliasResolution.negatedKeyByName().get(name);
                            resolvedMoves.add(
                                    new ResolvedKeyMacroMove(key, press, destination));
                        }
                        else if (keyOrAlias.isAlias()) {
                            String aliasName = keyOrAlias.aliasName();
                            List<Key> keys = remappedAliasResolution.keysByAlias()
                                                                    .get(aliasName);
                            if (keys != null) {
                                for (Key key : keys)
                                    resolvedMoves.add(
                                            new ResolvedKeyMacroMove(key, press, destination));
                            }
                        }
                        else {
                            resolvedMoves.add(
                                    new ResolvedKeyMacroMove(keyOrAlias.key(), press, destination));
                        }
                    }
                    case StringMacroMove stringMove -> resolvedMoves.add(stringMove);
                    case CommandMacroMove commandMove -> resolvedMoves.add(commandMove);
                }
            }
            resolvedParallels.add(
                    new ResolvedMacroParallel(resolvedMoves, parallel.minDuration(),
                            parallel.maxDuration()));
        }
        return new ResolvedMacro(this, new ResolvedMacroSequence(resolvedParallels));
    }

    public static Set<String> aliasNamesUsedInOutput(String string,
                                                     Set<String> aliasNames) {
        Set<String> aliasNamesUsedInOutput = new HashSet<>();
        for (String token : tokenize(string)) {
            if (token.startsWith("'") && token.endsWith("'"))
                continue;
            Matcher moveMatcher = Pattern.compile("([+\\-#~])(!?)(.+)").matcher(token);
            if (moveMatcher.matches()) {
                boolean negated = !moveMatcher.group(2).isEmpty();
                if (negated)
                    continue;
                String keyOrAliasName = moveMatcher.group(3);
                if (aliasNames.contains(keyOrAliasName))
                    aliasNamesUsedInOutput.add(keyOrAliasName);
            }
            else {
                // No prefix: token itself is the key or alias name.
                if (aliasNames.contains(token))
                    aliasNamesUsedInOutput.add(token);
            }
        }
        return aliasNamesUsedInOutput;
    }

    public static Set<String> negatedNamesUsedInOutput(String string) {
        Set<String> names = new HashSet<>();
        for (String token : tokenize(string)) {
            if (token.startsWith("'") && token.endsWith("'"))
                continue;
            Matcher moveMatcher = Pattern.compile("([+\\-#~])(!?)(.+)").matcher(token);
            if (moveMatcher.matches() && !moveMatcher.group(2).isEmpty()) {
                names.add(moveMatcher.group(3));
            }
        }
        return names;
    }

}
