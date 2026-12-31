# mousemaster combo reference

## Contents
- [Overview](#overview)
- [Key moves](#key-moves)
- [Move sets and ordering](#move-sets-and-ordering)
- [Duration constraints](#duration-constraints)
- [Wait moves](#wait-moves)
- [Aliases](#aliases)
- [Negated moves](#negated-moves)
- [Optionality](#optionality)
- [Preconditions](#preconditions)
- [Virtual keys](#virtual-keys)
- [Combo preparation](#combo-preparation)
- [Multi-combo](#multi-combo)
- [Macro output syntax](#macro-output-syntax)
- [Examples](#examples)
- [Quick reference](#quick-reference)

## Overview

A **combo** is a pattern of keyboard events (presses and releases) that triggers an action. Combos are defined as property values in mode configuration:

```properties
idle-mode.to.normal-mode=combo              mode switch
normal-mode.press.left=combo                mouse press
normal-mode.release.left=combo              mouse release
normal-mode.macro.copyselection=combo -> output      macro
```

A combo expression has two parts: optional **preconditions** followed by a **move sequence**:

```
[preconditions...] move-sequence
```

## Key moves

A **move** is a single expected keyboard event. Moves are the building blocks of combo sequences.

### Press: `+key`

Matches a key press. The event is **eaten** (consumed, not passed to the OS).

```
+leftctrl       press leftctrl, eat the event
+a              press a, eat the event
```

### Non-eating press: `#key`

Matches a key press. The event is **not eaten** (still passed to the OS).

```
#rightctrl      press rightctrl, let it through to the OS
#a              press a, let it through
```

### Release: `-key`

Matches a key release. The release event is **eaten** if the corresponding press was eaten.

```
-leftctrl       release leftctrl
-a              release a
```

### Tap: `key`

Shorthand for press then release of the same key. Requires two events: a press followed by its matching release. The press and release events are **eaten**.

```
a               press a, then release a
leftctrl        press leftctrl, then release leftctrl
```

---

## Move sets and ordering

### Sequential moves (space-separated)

Moves separated by spaces form sequential **move sets**, each containing a single move. They must match in order.

```
+a +b           press a, then press b (strict order)
+a -a +b -b     press a, release a, press b, release b (strict order)
```

### Any-order moves (braces)

Moves inside `{}` form a single move set. All moves in the set must match, but in **any order**.

```
{+a +b}         press a and press b, in any order
{+a +b +c}      press a, press b, and press c, in any order
{-a -b -c}      release a, release b, and release c, in any order
```

### Combining sequential and any-order

```
+a {+b +c} -a     press a, then press b and c in any order, then release a
{+a +b} {-a -b}  press a+b in any order, then release a+b in any order
```

---

## Duration constraints

Duration constraints limit the time between consecutive moves in a combo. They are specified as suffixes on moves, in milliseconds. A duration suffix is shorthand for a plain `wait` between the move and the next:

```
+a-100-500 +b       shorthand for: +a wait-100-500 +b
+a-100 +b           shorthand for: +a wait-100 +b
```

### Minimum duration: `-min`

The next event must arrive **at least** `min` ms after this one.

```
+a-100 +b       after pressing and holding a, at least 100ms must pass before pressing b
```

### Min-max duration: `-min-max`

The next event must arrive between `min` and `max` ms after this one.

```
+a-0-250 -a     press a, then release within 250ms (a quick tap)
+a-100-500 +b   press a, then press b between 100ms and 500ms later
```

### Any-order move set duration: `{...}-min-max`

A duration suffix on an any-order move set applies to all moves inside. Each move in the set must arrive within the specified time window of the previous event.

```
{+a +b}-0-200       press a and b in any order, all within 200ms
{+a +b}-0-500 +c    press a and b within 500ms, then press c
```

This is equivalent to giving each move inside the set the same duration suffix. `wait` or ignored-key moves with a duration inside the set also set the move set duration:

```
{+a +b wait-0-200}      equivalent to: {+a +b}-0-200
{+a +b #{*}-0-200}      same duration as {+a +b}-0-200, and also ignores interleaved keys
```

### Default duration

Moves without an explicit duration suffix use the default: `0` (minimum 0ms, no maximum). This means the next event can arrive at any time.

A global default can be set to override this:

```properties
default-combo-move-duration-millis=0-250
```

This applies to all moves that don't have an explicit duration suffix.

---

## Wait moves

Wait moves insert a time window between other moves in a combo. The `#{...}` and `+{...}` wait moves can **ignore** interleaved events during that window, while plain `wait` enforces a time gap without ignoring any events.

A standalone wait (outside braces) is its own move set, placed between the preceding and following move sets.

### Ignore specific keys: `#{keys}`

Ignores events for the listed keys only. Events for unlisted keys are not ignored.

```
+a #{x} +b           press a, press b, ignore x events in between
+a #{x y}-0-500 +b   press a, press b within 500ms, ignore x and y events in between
```

### Ignore all keys: `#{*}`

Ignores events for any key.

```
+a #{*}-0-500 +b     press a, press b within 500ms, ignore all key events in between
```

### Ignore all presses: `#{+}`

Ignores press events only. Release events are not ignored.

```
+a #{+}-0-500 +b     press a, press b within 500ms, ignore press events in between
```

### Ignore all releases: `#{-}`

Ignores release events only. Press events are not ignored.

```
+a #{-}-0-500 +b     press a, press b within 500ms, ignore release events in between
```

### Ignore all except: `#!{keys}`

Ignores events for all keys **except** the listed ones. Events for the listed keys are not ignored (they pass through to subsequent moves or stop the wait).

```
+a #!{leftctrl}-0-200 +b      press a, press b within 200ms, ignore non-leftctrl events in between
+a #!{myalias}-0 {*myalias+}  press a, tap from myalias, ignore non-myalias events in between
```

### Eating ignored events: `+{...}`

With `#`, ignored events are **not eaten** (they still pass to the OS). Use `+` instead of `#` to eat them.

```
+a +{*}-0-500 +b     same as #{*}, but ignored events are eaten
+a +{+}-0-500 +b     same as #{+}, but ignored events are eaten
+a +{-}-0-500 +b     same as #{-}, but ignored events are eaten
+a +{x y} +b         same as #{x y}, but ignored events are eaten
+a +!{leftctrl} +b   same as #!{leftctrl}, but ignored events are eaten
```

### Plain wait: `wait`

A wait with no ignored keys. Just enforces a time gap.

```
+a wait-100 +b       press a, wait at least 100ms, press b
+a wait-100-500 +b   press a, wait 100-500ms, press b
```

### Duration on waits

```
#{*}                 ignore all, no time constraint (wait indefinitely)
#{*}-0               ignore all, minimum 0ms (trivially satisfied)
#{*}-100             ignore all, at least 100ms must pass
#{*}-100-500         ignore all, between 100-500ms
#!{myalias}-0-2000   ignore non-myalias keys for up to 2000ms
```

A combo made only of a wait, as `#{*}-100`, runs at each switch to the mode, when its wait ends.
A key that its wait ignores without eating it is not part of the combo: `isunhandledkeypressed`
and `mode-after-unhandled-key-press` still see that key.

### Wait inside any-order move sets

Inside braces, the wait applies to events interleaved between the other moves in the same set.

```
{-a -b #{*}}         -a and -b in any order, ignoring interleaved events
{+a +b #{x}-0-500}   +a and +b in any order, ignoring x events for up to 500ms
```

### Leading waits

When a combo starts with a wait move set, it is a **leading wait**. Leading waits enforce a time gap between the last non-ignored event and the first key move of the combo.

The minimum duration of a leading wait enforces a **cooldown**: the combo cannot match unless at least that much time has passed since the last non-ignored event. This is useful for preventing double/triple-taps from triggering the combo.

```
#!{leftshift}-200 +leftshift
```

Here `#!{leftshift}` ignores all keys except leftshift. Since leftshift events are **not** ignored, they reset the wait timer. The `-200` requires 200ms to pass since the last leftshift event. So if the user double-taps leftshift quickly (under 200ms between taps), the wait's minimum is not satisfied and the combo does not match. Only a press after a 200ms gap proceeds to `+leftshift`.

---

## Aliases

Key aliases are named groups of keys defined in the configuration:

```properties
key-alias.modifierkey.us-qwerty=leftshift leftctrl leftalt
key-alias.directionkey.us-qwerty=i k j l
key-alias.oneshotkey=leftshift leftctrl leftalt
```

### Single-key alias reference: `+alias`

An alias reference matches **any one key** from the alias.

```
+modifierkey         press leftshift, leftctrl, or leftalt
-directionkey        release i, k, j, or l
```

### Expanded alias: `+*alias` or `*alias`

With `*`, the alias expands into individual moves for **each key** in the alias.

**Outside braces** (sequential): expands into separate sequential move sets.

```
+*directionkey       equivalent to: +i +k +j +l (strict order, 4 move sets)
*directionkey        equivalent to: i k j l (4 sequential taps)
```

**Inside braces** (any-order): expands into moves within a single move set.

```
{+*modifierkey}      equivalent to: {+leftshift +leftctrl +leftalt} (any order)
{*directionkey}      equivalent to: {i k j l} (taps in any order)
```

### The press of a key that types: `+characterkey`

`characterkey` is a built-in alias: the press of a key that types a character, with the modifier
keys that are pressed. The active keyboard layout gives the character of the key. Shift and AltGr
change the character if they are pressed, and Caps Lock changes it if it is on. On macOS, AltGr
is Option, on either side. Space types a space, and a digit key of the numpad types its digit.

```
+characterkey        press a, 9, or 9 with Shift, but not 9 with Ctrl, enter or leftarrow
+!characterkey       press a key that types no character
```

A Ctrl key or a Windows key types no character, and on Windows and Linux, the left Alt key types no
character. A configuration cannot declare an alias with this name, and a precondition cannot have
it.

Caps Lock changes only the character, not the keys of the combos: `+A` is still a press of a
with Shift.

A dead key, such as ^ on `fr-azerty`, types its character with the keys after it: ^ then e types
ê, and ^ then x types ^x. On some layouts, it waits for two keys: on BÉPO, ´ then ´ then O types
Ő. Its press is a `characterkey` press that types no character yet: when a combo eats it, the
app does not get half a character. A press of Shift, AltGr or Caps Lock does not end the wait of
the dead key: ^ then Shift+e types Ê. Another key that types no character cancels it.

While a dead key waits, `iscomposing` is pressed. In a mode that waits for one character,
`^{iscomposing} +characterkey` completes at the character, not at the dead key.

In a mode with [`dead-keys-enabled=false`](configuration-reference.md#other-mode-properties), a
dead key does not wait: ^ types ^, and e after it types e.

### The press of an unhandled key: `+unhandledkey`

`unhandledkey` is a built-in alias: the press of a key that is not part of any other combo of
the current mode. The release of that key is a release of `unhandledkey`.

```
+unhandledkey                 press a key that is part of no other combo, and eat it
#unhandledkey                 the same press, and the app gets the key
+a +unhandledkey              press a, then such a key
#unhandledkey -unhandledkey   press such a key, then release it
```

A key that a combo matches as `unhandledkey` is part of that combo:
[`mode-after-unhandled-key-press`](configuration-reference.md#other-mode-properties) does not
switch the mode.

In the output of a macro, `unhandledkey` is the key that you pressed:

```properties
normal-mode.macro.pressleftalt=_{leftalt} +unhandledkey -> +leftalt +unhandledkey
```

While `leftalt` is held, the app gets a press of `leftalt`, then the key.

A configuration cannot declare an alias with this name. A precondition and a wait cannot have
it, `*` cannot expand it, and `!` cannot negate it.

### Aliases in wait moves

Aliases can be used in wait moves:

```
#{modifierkey}            ignore events for leftshift, leftctrl, leftalt
#!{oneshotkey}            ignore all events except oneshotkey
#!{letterkey oneshotkey}  ignore all except letterkey and oneshotkey
```

---

## Negated moves

The `!` modifier matches any key **except** the specified one from an alias.

```
+!modifierkey        press any key that is NOT in the modifierkey alias
-!directionkey       release any key that is NOT in the directionkey alias
```

---

## Optionality

### Optional: `?`

An optional move may or may not match. The combo succeeds either way. The `?` suffix works with any move type: press (`+key?`, `#key?`), release (`-key?`), and tap (`key?`).

```
{+a #b?}            +a is required, #b is optional
{+a +b? -c?}        +a required, +b and -c optional
{#a?}               all optional (0 or 1 events)
```

With alias expansion:

```
{+*myalias?}         all expanded press moves are optional (0 or more)
{*myalias?}          all expanded taps are optional
```

### At-least-one: `+` (suffix)

Requires **at least one** of the optional moves to match. Used with expanded aliases where individual moves are optional but the group as a whole must match at least once.

```
{*myalias+}          at least one key from the alias must complete a tap
{+*myalias+}         at least one key from the alias must be pressed
{*myalias+ +c}       at least one tap from myalias, plus required +c
```

### Summary

| Suffix | Meaning | Matches |
|--------|---------|---------|
| (none) | Required | All |
| `?` | Optional | 0 or more |
| `+` | At-least-one | 1 or more |

---

## Preconditions

Preconditions filter when a combo can match based on the current state of held keys or the active application. They appear before the move sequence.

A Shift or AltGr key that types a key of the combo does not count as pressed. On `fr-azerty`,
Shift and `;` type `.`, so `^{leftshift} +.` completes with them, and `_{leftshift} +.` does not.

### Unpressed precondition: `^{keys}`

All listed keys must **not** be pressed.

```
^{rightalt} +up              rightalt must be unpressed
^{rightalt leftalt} +up      both rightalt and leftalt must be unpressed
^{directionkey} +left        no key from directionkey alias may be pressed
```

### Pressed precondition: `_{keys}`

Specifies keys that must be pressed. Supports groups separated by `|` (OR logic).

**Single group**: each space-separated token is a key set, and at least one key from **each** set must be pressed (AND logic).

```
_{leftctrl} +a               leftctrl must be pressed
_{leftctrl leftshift} +a     both leftctrl and leftshift must be pressed
_{modifierkey} +a            at least one key from the modifierkey alias must be pressed
```

**Multiple groups** (OR): at least one group must be satisfied.

```
_{none | modifierkey} +a     either no keys pressed, or a modifier key pressed
_{leftctrl | leftshift} +a   either leftctrl or leftshift pressed
```

**The `none` keyword**: matches when no keys are pressed.

```
_{none} +a                   no keys may be pressed
_{none | leftctrl} +a        either no keys, or leftctrl pressed
```

**The `*` separator**: combines keys/aliases into a single key set (at least one must be pressed).

```
_{leftshift*leftctrl} +a     leftshift or leftctrl must be pressed
```

### Combining preconditions

Multiple preconditions can appear together. All must be satisfied.

```
^{rightalt} _{none | modifierkey} +up
  rightalt must not be pressed, AND (no keys or a modifier must be pressed)
```

Two preconditions of one kind hold as one. Each alternative of one goes with each alternative of
the other:

```
_{leftshift} _{leftctrl} +a      the same as _{leftshift leftctrl} +a
^{leftshift} ^{leftctrl} +a      the same as ^{leftshift leftctrl} +a
_{a | b} _{c} +x                 the same as _{a c | b c} +x
```

### A held Alt or Win key that the app gets alone

A pressed precondition does not eat its key. With `_{leftalt} +enter`, the app gets the press and
the release of `leftalt`, but not the `enter` that the combo eats. On Windows, an Alt press and
release with no key between them puts the focus on the menu bar of the app. A Win press and release
opens the Start menu. To prevent this, eat the key while the combo can still complete:

```properties
key-alias.alt=leftalt rightalt
idle-mode.to.hint-mode=_{alt} +enter
idle-mode.noop.eatleftalt=+leftalt {+rightalt?} +enter
idle-mode.noop.eatrightalt=+rightalt {+leftalt?} +enter
idle-mode.macro.pressleftalt=_{leftalt} #unhandledkey -> +leftalt
idle-mode.macro.pressrightalt=_{rightalt} #unhandledkey -> +rightalt
```

- Each `noop` eats the press of Alt while `enter` can still come. Another key, a button of the
  mouse or the release of Alt ends the combo. The app then gets Alt first: `Alt+Tab` still
  switches windows, and a tap still puts the focus on the menu bar.
- After `Alt+Enter`, the app does not have Alt. If you still hold Alt, a macro gives it to the
  app just before an [unhandled key](#the-press-of-an-unhandled-key-unhandledkey).

### App preconditions

Match based on the active application's process name.

```
^{rustdesk.exe} +space       combo only works when rustdesk is NOT active
_{firefox.exe | chrome.exe}  combo only works when Firefox or Chrome is active
```

---

## Virtual keys

A virtual key is a key with no hardware behind it, declared in the configuration and pressed by a macro. Virtual keys persist across mode switches, so combos and property values can change behavior based on runtime state.

### Declaring virtual keys

Each virtual key is declared on its own line, stating whether it starts pressed or released:

```properties
virtual-key.iszoom=released
virtual-key.showkeys=pressed
```

The line can sit anywhere, so put it next to the macros that press the key. A virtual key can never be produced by hardware, is never sent to the OS, and can only be pressed by a macro. Declaring it keeps typo detection: an undeclared unknown key name is still rejected at load time.

### Pressing and releasing

A macro presses a virtual key with `#name` and releases it with `~name`:

```properties
mode.macro.setiszoom=^{iszoom} +z -> #iszoom
mode.macro.unsetiszoom=_{iszoom} +z -> ~iszoom
```

A virtual key has no OS side, so `+name` and `-name` mean the same thing here — the distinction those prefixes draw for a real key does not apply.

Together those two lines are the toggle pattern: pressing z while it is released presses it, pressing z while it is pressed releases it.

When a combo runs a macro and also switches the mode, the macro runs first, up to its first `wait`. Then the mode switches. So a virtual key that the macro presses is already pressed when the mode switches:

```properties
virtual-key.isheld=released
normal-mode.macro.setheld=+a-250 -> #isheld
normal-mode.to.click-mode=+a-250
```

When you hold `a` for 250 ms, the macro presses `isheld`, then the mode switches to `click-mode`. `normal-mode` sees `isheld` before it ends, and `click-mode` starts with `isheld` pressed.

### Reading

A virtual key is read like any other key: `_{}` for pressed, `^{}` for not pressed.

```
_{iszoom}              iszoom is pressed
^{iszoom}              iszoom is not pressed
_{isslow iszoom}       both are pressed
_{isslow | iszoom}     either is pressed
_{rightalt iszoom}     a real key and a virtual key in one precondition
```

A virtual key goes in a `_{}` of its own or in one with the real keys. Two `_{}` of one kind hold
as one (see [Combining preconditions](#combining-preconditions)):

```
_{isslow iszoom} +a
_{isslow} _{iszoom} +a    the same
```

A pressed virtual key never disturbs a combo that does not mention it. It is not a key the user is pressing, so it does not break another combo's sequence and does not falsify `_{none}`.

### Built-in virtual keys

Some virtual keys are maintained by mousemaster. They can be read like any other but cannot be pressed or released from the configuration.

| Key                        | Pressed when                                                                                                        |
|----------------------------|------------------------------------------------------------------------------------------------------------------|
| `ismoving`                 | mousemaster is moving the mouse.                                                                                 |
| `istargetmoving`           | mousemaster is moving the target (`start-move-target`). When the mouse follows the target, it is pressed while the mouse moves. |
| `iswheeling`               | mousemaster is wheeling.                                                                                         |
| `ismousepressed`           | mousemaster is holding any mouse button.                                                                         |
| `isleftmousepressed`       | mousemaster is holding the left mouse button.                                                                    |
| `ismiddlemousepressed`     | mousemaster is holding the middle mouse button.                                                                  |
| `isrightmousepressed`      | mousemaster is holding the right mouse button.                                                                   |
| `isidling`                 | The mouse is neither moving, wheeling, nor pressing a button.                                                     |
| `isunhandledkeypressed`    | A key that is not part of any combo of the current mode is held.                                                  |
| `isoverlayempty`           | The current mode's overlay has been computed and holds no hint. While the hints are on the [matches](configuration-reference.md#the-match), it is pressed only if the scan found no text. Only [accessibility UI hints](configuration-reference.md#accessibility-ui-hints), [vision UI hints](configuration-reference.md#vision-ui-hints) and [OCR UI hints](configuration-reference.md#ocr-ui-hints) can be empty. |
| `isscanfailed`             | A [UI hint](configuration-reference.md#ui-hints) scan after the first one of the mode found no element, or failed. It is pressed until the next scan ends, or until a mode with another overlay or no overlay starts. |
| `isoverlaystale`           | A [UI hint](configuration-reference.md#ui-hints) overlay waits for the screen to be still after a wheel event, then until the next scan ends if the area changed. Also from a change of a quarter or more of the area after a click or a key, until the next scan ends. |
| `isscreensettled`          | After a wheel event, a click, a key press that the app gets, or a move of the overlay area, the area of a [UI hint](configuration-reference.md#ui-hints) overlay settles: it is still, and it differs from the last scan. It is pressed until the next scan starts, the next wheel event, or a mode with another overlay or no overlay. |
| `isscanning`               | A scan for the UI hints of the current mode's overlay runs: from the start of the scan until its hints show. A `ui-vision` or `ui-ocr` scan draws the layers that `isscanning` shows, then starts its capture. |
| `israngelost`              | A scan of a `ui-ocr` overlay did not find the text of the target, and the other end of the [range](configuration-reference.md#the-range) went to the target. It stays pressed until the next press or release of a key of the keyboard. |
| `istargetatlinestart`      | The target is on the first character of its line, in the text of a [`ui-ocr`](configuration-reference.md#ui-hints) overlay. An empty line is its first character. |
| `istargetonemptyline`      | The target is on an empty line, in the text of a [`ui-ocr`](configuration-reference.md#ui-hints) overlay. |
| `iscyclewrapped`           | A cycle of the hints, the matches or the saved positions went past one end and continued at the other end, with `cycle-wrap-enabled`. It stays pressed until the next press or release of a key of the keyboard. |
| `iscommandfailed`          | A command found no point to go to: a nudge by `cell` or `area`, a `nudge-wheel`, a `wheel-to`, a move of the target to a point of the text, or a cycle of the hints, the matches or the saved positions. It stays pressed until the next press or release of a key of the keyboard: usually the release of the key of the command. |
| `isoverlayareamoving`      | The overlay area of the current mode moves: an edge of the area moves or, with `area=active-window`, another window becomes active. A change of the content of the area does not press it. |
| `ishotspotscentered`       | The [hotspots](configuration-reference.md#hotspots) are at the centers of their cells: both cell percents are 0.5, and no nudge or move took them away. The cell character offset is also 0. |
| `ishotspotsmoving`         | mousemaster is moving the [hotspots](configuration-reference.md#hotspots) (`start-move-hotspots`). |
| `ismultiplying`            | There is a [multiplier](configuration-reference.md#multiplier). |
| `iscommandrunning`         | One of these runs: a move of the mouse, the target or the hotspots, a wheel scroll, or a pressed mouse button. [`stop.commands`](configuration-reference.md#other-mode-properties) stops them. |
| `ismacrorunning`           | A [macro](configuration-reference.md#macros) runs, or waits for its turn. A macro that ends at once presses it too, and releases it. [`stop.macros`](configuration-reference.md#macros) stops it. |
| `isrecording`              | A [recording](configuration-reference.md#record-and-play) runs. |
| `ismyregisterrecording`   | The register `my-register` of the [record and play](configuration-reference.md#record-and-play) example records. A register's key is `is`, its name without the hyphens, then `recording`. A register has it if a `start-recording` names it. |
| `isplaying`                | A [`play`](configuration-reference.md#record-and-play) runs. |
| `ismyregisterplaying`   | A play of the register `my-register` runs. A register has it if a `play` or a `type` names it. |
| `isplaystopped`            | A key that stopped a play is held: a press during a play, or after a play is asked for and before it starts, stops it and does nothing else. |
| `iskeyrepeating`           | A held key repeats in a mode with [key repeat](configuration-reference.md#key-repeat): from its first repeat until the repeat stops. |
| `isosthemedark`            | The OS has its dark theme. A change of the theme draws the layers again. |
| `iscapslockon`             | Caps Lock is on. |
| `iscomposing`              | A dead key waits for the key after it: from the press of the dead key to the press that ends it. |
| `isfieldempty`             | The current mode has a [field](configuration-reference.md#registers), and the text of the field is empty. |
| `isfieldinvalid`           | The text of the [field](configuration-reference.md#registers) is not empty and does not have its `field-syntax`. |
| `ismatchpatternempty`      | The current mode has no text to match: no [`match-pattern`](configuration-reference.md#the-match), or a pattern with no text. |
| `isnomatch`                | The [`match-pattern`](configuration-reference.md#the-match) has a text and no match in the text of the last scan. |
| `iswindows`, `ismacos`, `islinux` | mousemaster runs on that operating system.                                                                       |
| `isdragpositionhistoryempty` | The [position history](configuration-reference.md#position-history) `drag-position-history`, of the active app, holds no position. A history's key is `is`, its name without the hyphens, then `empty`. |
| `3840x2160-300%`           | The active screen matches that [screen filter](configuration-reference.md#screen-specific-values): a resolution, a scale (`300%`), or both. A `screen-alias` names a set of them. |

```
_{isidling} +a                                     combo only works while the mouse is idle
mode.indicator.fill-color=... | _{iswheeling} -> gray   wheel-only property value
_{300%} +a                                         combo only works on a 300% screen
mode.mouse.smooth-jump-velocity=30000 | _{300%} -> 20000   slower jumps on a 300% screen
```

A hint property is the exception: a hint mesh can span several screens at once, so a screen
there selects the screens the value applies to instead of being a condition on the active one.

`isenteringmode` and `isleavingmode` are not pressed like the keys above: each one is a combo
of its own. At each switch of mode, `+isleavingmode` runs in the mode that ends, at once: before
the mode that starts sees the key event of the switch. Then `+isenteringmode` runs in the mode
that starts, before its first key event. Such a combo has the key alone, after the
preconditions, and a combo of `+isleavingmode` cannot switch to another mode. A key that is
still held at the switch, and that the braces of the precondition do not list, does not make the
precondition false: for example the unhandled key that ended a mode. It sees the built-in keys of
its own mode: `+isleavingmode` those of the mode that ends, `+isenteringmode` those of the mode
that starts.

```properties
search-mode.clear.field=+isenteringmode
_indicator-mode.macro.releaseindicating=_{indicating} +isleavingmode -> ~indicating
search-mode.stop.combos=+isleavingmode
```

The mode that starts sees the key event of the switch, so a combo can start in one mode and
continue in the next. `stop.combos` on `+isleavingmode` stops this at each switch out
of the mode: the key of the switch runs no combo of the next mode, and the next mode does not see
its release. When a macro switches the mode with `@to.<mode>`, the mode that starts does not see
the key that started the macro.

### Mode property mutation

Properties can take different values depending on which virtual keys are pressed. `|` separates branches, `_{}` and `^{}` give the condition, and `->` points to the value:

```properties
mode.property=default | _{iszoom} -> zoomed-value
```

The last matching branch wins (rightmost has highest priority). The leftmost branch has no precondition and serves as the default.

```properties
# Single override
hint3-mode.zoom.percent=1 | _{iszoom} -> 30

# Several overrides
_hint-mode.overlay.box-color=#000000 | _{isslow} -> #00FF00 | _{iszoom} -> #FF00FF

# A virtual key and a real key
_hint-mode.overlay.box-border-color=#FFFF00 | _{iszoom} -> #00FF00 | _{rightalt} -> #FFFFFF
```

### Example: slow and zoom toggles

Toggle slow and zoom with keys, changing the hint box color accordingly:

```properties
virtual-key.isslow=released
virtual-key.iszoom=released

_hint-mode.macro.setisslow=^{isslow} +s -> #isslow
_hint-mode.macro.unsetisslow=_{isslow} +s -> ~isslow
_hint-mode.macro.setiszoom=^{iszoom} +z -> #iszoom
_hint-mode.macro.unsetiszoom=_{iszoom} +z -> ~iszoom

_hint-mode.overlay.box-color=#000000 | _{isslow} -> #00FF00 | _{iszoom} -> #FF00FF
```

### Example: zoom toggle

Toggle zoom with a key. The cell sizes are unzoomed pixels, so they follow the zoom on
their own and the grid keeps its shape:

```properties
virtual-key.iszoom=released

hint3-mode.macro.setiszoom=^{iszoom} +z -> #iszoom
hint3-mode.macro.unsetiszoom=_{iszoom} +z -> ~iszoom

hint3-mode.zoom.percent=1 | _{iszoom} -> 30
hint3-mode.overlay.grid-cell-width=10.7
hint3-mode.overlay.grid-cell-height=6.0
```

---

## Combo preparation

As key events arrive, mousemaster builds up a **combo preparation**, the sequence of recent events that might match a combo. This preparation carries across mode switches, allowing a combo to be initiated in one mode and completed in another.

```properties
normal-mode.press.left=+a
normal-mode.to.click-mode=+a
click-mode.release.left=+a -a
```

Here, pressing `a` in normal-mode triggers a left mouse press and switches to click-mode. In click-mode, the preparation already contains `+a`, so releasing `a` completes the `+a -a` combo and triggers a left mouse release.

### Keys from previous combos

Keys that are part of a previous combo don't need to be specified again in subsequent combos.

```properties
# This combo eats leftctrl, leftalt, and space when pressed
normal-mode.to.normal-mode=#leftshift | +leftctrl | +leftalt | +space

# This combo requires space to be held, then hint key to be pressed
# It works even if leftctrl, leftalt, or leftshift are also being held
normal-mode.to.hint-mode=_{space} +hint
```

In this example:
- The first combo doesn't change the mode but "eats" leftctrl, leftalt and space.
- Any key press that is part of a previous combo doesn't need to be specified again in subsequent combos.
- As long as those keys remain pressed, they don't need to be specified in combos that don't care whether they are pressed.

### Stopping the combos that started

`stop.combos` stops the combos that started before its own combo completed: it clears the combo preparation. The next combos start from the next key.

```properties
normal-mode.press.left=+a
normal-mode.to.click-mode=+a
normal-mode.stop.combos=+a
click-mode.release.left=+a -a
```

With `stop.combos=+a`, the `+a` of normal-mode does not continue in click-mode. The `+a -a` combo of click-mode needs a new press and release of `a`.

---

## Multi-combo

Multiple alternative combos can be defined in a single property, separated by `|` at the top level (outside braces).

```properties
normal-mode.to.idle-mode=+exit | -clickthendisable | +leftalt +enablebasekey
```

This defines three separate combos. The first one that matches triggers the action.

`none` defines no combo. A mode that extends another mode does not take that mode's combos for the command:

```properties
_base-mode.press.middle=+m
normal-mode=_base-mode
normal-mode.press.middle=none
```

---

## Macro output syntax

For `macro` properties, the output after `->` defines what to send.

### Output moves

```
+key              press key (send to OS)
-key              release key (send to OS)
#key              press key (send to mousemaster as from the keyboard: the combos, then the OS
                  if no combo eats it)
~key              release key (send to mousemaster as from the keyboard)
key               press key, then release key (send to mousemaster as from the keyboard)
@command          run the command, written as in a property without the mode name
```

### Typed text

Single-quoted strings send literal text:

```
'Hello'           types "Hello"
'% '              types "% "
```

### Wait in output

```
wait-50           pause 50ms between output events
wait-100          pause 100ms
settle-1000       wait until the screen changes and is still again, at most 1000ms
settle-1800-4000  the same, at least 1800ms and at most 4000ms
```

`settle-M` waits for the change that the moves before it make. In `a wait-100 b settle-1000 c`,
it compares the overlay area with a capture of it taken before b. Without an overlay, it
compares the active screen. The play takes that capture when `wait-100` starts. b plays at its
time, also when the capture is not done. A capture that ends after b can show the change that b
makes. A change and a still area are as for
[`isscreensettled`](configuration-reference.md#ui-hints). Without a change in 500 ms, the play
waits M ms. `settle-N-M` waits at least N ms.

### Alias references in output

Aliases used in the combo can be referenced in the output. The alias resolves to whichever key was actually matched.

```properties
key-alias.letters=a b c d e f

normal-mode.macro.ctrlkey=+letters -> +leftctrl +letters -letters -leftctrl
```

Here `letters` in the output resolves to the specific key that was matched in the combo. If the user presses `c`, the output sends Ctrl+C.

### Alias remap

Macros support an alias remap between combo and output: `combo -> remap -> output`.

**Broadcast** (one key for all alias keys):

```properties
key-alias.myalias=a b c
mode.macro.x=+myalias -> myalias=z -> +myalias
```

Any key from myalias is remapped to `z` in the output.

**Positional** (zip alias keys with the keys of the remap):

```properties
key-alias.myalias=i j k l
mode.macro.x=+myalias -> myalias=uparrow leftarrow downarrow rightarrow -> +myalias
```

`i` maps to `uparrow`, `j` to `leftarrow`, `k` to `downarrow`, `l` to `rightarrow`.

**Per-key**:

```properties
key-alias.myalias=a b c
mode.macro.x=+myalias -> myalias.a=x myalias.b=y -> +myalias
```

`a` is remapped to `x`, `b` is remapped to `y`, `c` is not remapped.

---

## Examples

### Simple mode toggle

```properties
idle-mode.to.normal-mode=_{none | modifierkey} +rightalt -rightalt
```

When no keys are pressed (or a modifier is held), tap right-alt to enter normal mode.

### Quick-tap detection with duration

```properties
normal-mode.press.left=+leftbutton
normal-mode.release.left=+leftbutton-0-250 -leftbutton
```

Press left mouse button to trigger press-left. Release within 250ms to trigger release-left.

### Ctrl+C macro

```properties
key-alias.copy=c
normal-mode.macro.copyselection=_{none} +copy -> +leftctrl +copy -copy -leftctrl
```

When no other keys are pressed, pressing the `copy` alias key sends Ctrl+C.

### Oneshot modifier

```properties
key-alias.oneshotkey=leftshift leftctrl leftalt
key-alias.letterkey=a b c d e f g h i j k l m n o p q r s t u v w x y z

idle-mode.macro.oneshot=#!{oneshotkey}-200 {*oneshotkey+} \
  #!{letterkey oneshotkey}-0-2000 +letterkey \
  -> +oneshotkey +letterkey -oneshotkey
```

Tap a modifier (e.g., leftshift), then press a letter within 2 seconds. The modifier is applied to the letter as if held.

Breakdown:
- `#!{oneshotkey}-200`: leading wait, requires 200ms since the last oneshotkey event. This prevents double/triple-tapping a modifier from triggering the oneshot. If the user taps leftshift twice quickly, the second tap resets the 200ms timer and the combo does not match.
- `{*oneshotkey+}`: tap at least one oneshotkey (e.g., leftshift press + release).
- `#!{letterkey oneshotkey}-0-2000`: wait up to 2 seconds, ignoring any non-letterkey/non-oneshotkey events.
- `+letterkey`: press a letter.
- `-> +oneshotkey +letterkey -oneshotkey`: output: press the matched modifier, press the matched letter, release the modifier.

### Tap-dance

Single tap F1 → b, double tap → c, triple tap → d. Each tap must happen within 200ms of the previous one.

```properties
idle-mode.macro.singletapf1=#!{f1}-200 +f1 -f1-200 -> +b -b
idle-mode.macro.doubletapf1=#!{f1}-200 +f1 -f1-0-200 +f1 -f1-200 -> +c -c
idle-mode.macro.tripletapf1=+f1 -f1-0-200 +f1 -f1-0-200 +f1 -f1 -> +d -d
idle-mode.stop.combos=+f1 -f1-0-200 +f1 -f1-0-200 +f1 -f1
```

Breakdown:
- `#!{f1}-200`: leading wait, requires 200ms since the last F1 event. Prevents rapid re-triggering.
- `-f1-0-200`: release F1 within 200ms (quick tap).
- `-f1-200`: release F1, then wait at least 200ms. This is what makes the single and double tap combos wait before firing, giving the longer combos a chance to match.
- `stop.combos` on the triple tap stops the combos that started, so the next taps start fresh.

### Tap-dance (eager)

Fires on each tap immediately without waiting. Double tap deletes the output of the single tap first.

```properties
idle-mode.macro.eagersingletapf1=#!{f1}-200 +f1 -f1 -> +b -b
idle-mode.macro.eagerdoubletapf1=#!{f1}-200 +f1 -f1-0-200 +f1 -f1 -> +backspace -backspace +c -c
idle-mode.stop.combos=+f1 -f1-0-200 +f1 -f1
```

The single tap fires immediately on release. If a second tap follows within 200ms, the double tap fires and sends backspace to delete the single tap's output before sending `c`.

### Tap-hold (press variant)

Capslock: tap → Escape, hold → Ctrl. The hold threshold is 200ms.

```properties
idle-mode.macro.caps-hold=+capslock #!{capslock}-200 -> +leftctrl
idle-mode.macro.caps-tap=+capslock #!{capslock}-0-200 -capslock -> +esc -esc
idle-mode.macro.caps-release=-capslock -> -leftctrl
```

Breakdown:
- `caps-hold`: press capslock, wait 200ms (ignoring non-capslock events) → send Ctrl press.
- `caps-tap`: press capslock, release within 200ms → send Escape tap.
- `caps-release`: release capslock → release Ctrl (cleans up after hold).

### Tap-hold (release variant)

Same as above, but `caps-hold` fires on the next key press/release while capslock is held, rather than after a fixed timeout.

```properties
idle-mode.macro.caps-hold=+capslock +!capslock -!capslock -> +leftctrl +!capslock -!capslock
idle-mode.macro.caps-tap=+capslock #!capslock? -capslock -> +esc -esc
idle-mode.macro.caps-release=-capslock -> -leftctrl
```

Breakdown:
- `caps-hold`: press capslock, then tap any other key → send Ctrl press and forward the tapped key.
- `caps-tap`: press capslock, optionally ignore non-capslock events, release capslock → send Escape.
- `caps-release`: same as press variant.

### Repeatable sequence

Hold `a` to type 'abc', then repeat every 1 second while still held.

```properties
normal-mode.to.abc-mode=+a
abc-mode.to.normal-mode=-a
abc-mode.macro.abc=_{a} -> 'abc'
abc-mode.to.abc-mode=wait-1000
```

Pressing `a` switches to abc-mode, which immediately runs the macro (since `a` is held, the `_{a}` precondition is satisfied). The self-switch `abc-mode.to.abc-mode=wait-1000` waits 1 second then re-enters the mode, re-triggering the macro.

### Caps-word

Typing letters while caps-word is active sends them shifted. Exits on space, punctuation, or 2 seconds of inactivity.

```properties
key-alias.letter=a b c d e f g h i j k l m n o p q r s t u v w x y z
idle-mode.to.capsword-mode=+capslock -capslock
capsword-mode.macro.capsword=+letter -> +leftshift +letter -letter -leftshift
capsword-mode.to.capsword-mode=+letter | +capslock
capsword-mode.to.idle-mode=#space | #. | #, | #; | wait-2000
```

Breakdown:
- Tap capslock to enter capsword-mode.
- Each letter press sends Shift+letter.
- Pressing a letter or capslock re-enters the mode, keeping it active.
- Space, period, comma, semicolon, or 2 seconds of inactivity exits back to idle.

### Chord

Press `a` and `b` together (within 200ms) to hold Tab. Release both to release Tab.

```properties
idle-mode.macro.presstab={+a +b wait-0-200} -> +tab
idle-mode.macro.releasetab={+a +b wait-0-200} wait-0-1000 {-a -b} -> -tab
```

Breakdown:
- `{+a +b wait-0-200}`: press `a` and `b` in any order within 200ms.
- `wait-0-1000` between the press and release sets decouples the duration, allowing the keys to be held for up to 1 second before releasing.
- `{-a -b}`: release both keys in any order.

### Sequence

Press capslock then type `g`, `s`, `t` (each within 1 second of the previous) to output 'git status'.

```properties
idle-mode.macro.gitstatus=+capslock #{-}-0-1000 +g #{-}-0-1000 +s #{-}-0-1000 +t -> 'git status'
```

`#{-}-0-1000` between each key ignores release events (so releasing capslock or previous keys doesn't break the sequence) and allows up to 1 second between presses.

### Zippy chord

Press `g` and `i` together to output 'git '. Follow with `c` for 'git checkout ', or punctuation for 'git.'.

```properties
key-alias.punctuation=. , ;
idle-mode.macro.git={+g +i}-0-500 -> 'git '
idle-mode.macro.git-punctuation={+g +i}-0-500 #{-}-0-1000 +punctuation -> +backspace -backspace +punctuation
idle-mode.macro.gitcheckout={+g +i}-0-500 #{-}-0-1000 +c -> 'checkout '
idle-mode.macro.gitcheckout-punctuation={+g +i}-0-500 #{-}-0-1000 +c -c +punctuation -> +backspace -backspace +punctuation
idle-mode.macro.gitcheckoutb={+g +i}-0-500 #{-}-0-1000 +c -c +b -> '-b'
```

Breakdown:
- `{+g +i}-0-500`: chord g+i pressed within 500ms.
- `git-punctuation`: if punctuation follows the chord, delete the trailing space and output the punctuation directly (e.g., 'git.').
- `gitcheckout`: if `c` follows, append 'checkout '.
- `gitcheckoutb`: if `b` follows `c`, append '-b'.
- `#{-}-0-1000` between moves ignores release events so releasing `g`/`i` doesn't break the sequence.

---

## Quick reference

| Syntax | Meaning |
|--------|---------|
| `+key` | Press key, eat event |
| `#key` | Press key, don't eat event |
| `-key` | Release key |
| `key` | Tap (press + release) |
| `{a b c}` | Any-order move set |
| `+key-100` | Move with min 100ms duration |
| `+key-0-250` | Move with 0-250ms duration |
| `#{keys}` | Ignore listed keys (don't eat) |
| `+{keys}` | Ignore listed keys (eat) |
| `#!{keys}` | Ignore all except listed (don't eat) |
| `+!{keys}` | Ignore all except listed (eat) |
| `#{*}` | Ignore all keys (don't eat) |
| `+{*}` | Ignore all keys (eat) |
| `#{+}` | Ignore all presses (don't eat) |
| `+{+}` | Ignore all presses (eat) |
| `#{-}` | Ignore all releases (don't eat) |
| `+{-}` | Ignore all releases (eat) |
| `wait-N` | Plain wait, min N ms |
| `wait-N-M` | Plain wait, N-M ms |
| `+alias` | Press any key in alias |
| `+*alias` | Expand alias into sequential press moves |
| `*alias` | Expand alias into sequential taps |
| `{+*alias}` | Expand alias into any-order press moves |
| `{*alias}` | Expand alias into any-order taps |
| `key?` | Optional tap |
| `{*myalias?}` | Tap any keys from alias (zero or more) |
| `{*myalias+}` | Tap any keys from alias (one or more) |
| `+!key` | Negated press (any key except this) |
| `^{keys}` | Precondition: keys must be unpressed |
| `_{keys}` | Precondition: keys must be pressed |
| `_{none}` | Precondition: no keys pressed |
| `_{a \| b}` | Precondition: a or b pressed |
| `virtual-key.a=released` | Declare a virtual key (`pressed` to start it pressed) |
| `combo -> #name` | Press a virtual key |
| `combo -> ~name` | Release a virtual key |
| `val \| _{name} -> val2` | Conditional property value |
| `combo1 \| combo2` | Alternative combos |
| `none` | No combo |
| `combo -> output` | Macro output |
| `-> +key` | Output: press key to OS |
| `-> -key` | Output: release key to OS |
| `-> #key` | Output: press key to ComboWatcher |
| `-> ~key` | Output: release key to ComboWatcher |
| `-> key` | Output: tap to ComboWatcher (`#key ~key`) |
| `-> key-N` | Output: held tap to ComboWatcher (`#key wait-N ~key`) |
| `-> 'text'` | Output: typed text |
| `-> wait-N` | Output: pause N ms |
| `-> settle-M` | Output: wait until the screen changes and is still again, at most M ms |
| `-> settle-N-M` | Output: as `settle-M`, but wait at least N ms |
| `combo -> remap -> output` | Macro with alias remap |
