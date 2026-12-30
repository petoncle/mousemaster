# mousemaster configuration reference

A configuration file is a list of `<name>=<value>` properties, one on each line. A line that starts
with `#` is a comment. A line that ends with `\` continues on the next line. This reference
describes each property. For the combo syntax, see [combo-reference.md](combo-reference.md).

## Contents
- [Key aliases](#key-aliases)
- [Combos](#combos)
- [Modes](#modes)
- [Vim mode](#vim-mode)
- [Mode property mutation](#mode-property-mutation)
- [Target](#target)
- [Movement properties](#movement-properties)
- [Mouse commands](#mouse-commands)
- [Multiplier](#multiplier)
- [Key repeat](#key-repeat)
- [Indicator properties](#indicator-properties)
- [Animations](#animations)
- [Cursor properties](#cursor-properties)
- [Zoom properties](#zoom-properties)
- [Transitions](#transitions)
- [Easings](#easings)
- [Overlay properties](#overlay-properties)
- [App aliases](#app-aliases)
- [Position history](#position-history)
- [Macros](#macros)
- [Virtual keys](#virtual-keys)
- [Registers](#registers)
  - [Input fields](#input-fields)
  - [Field history](#field-history)
  - [Record and play](#record-and-play)
- [Patterns](#patterns)
- [Console window, exit and restart](#console-window-exit-and-restart)
- [Logging](#logging)
- [Keyboard layout](#keyboard-layout)

## Key aliases

A key alias gives a name to one or more keys:

```properties
key-alias.exit=q p
key-alias.up=w
```

A combo can use the alias in place of a key. This combo completes when you press `q` or `p`:

```properties
normal-mode.to.idle-mode=+exit
```

- An alias can name other aliases: `key-alias.digit=0 nonzerodigit`.
- An alias set to `none` has no key.
- `key-alias.<name>.<layout>` declares the alias for one [keyboard layout](#keyboard-layout):
  `key-alias.up.us-qwerty=w`. The declaration of the active layout applies. Without one, the
  declaration without a layout applies. With only `key-alias.up.us-qwerty=w`, `up` on `fr-azerty` is
  the key at the [place](#keyboard-layout) of `w`: `z`.
- For the key names, see [key-list.md](key-list.md).

## Combos

A combo is a sequence of key presses and releases that runs a command. This table gives the basic
syntax. For the full syntax, see [combo-reference.md](combo-reference.md).

| Syntax             | Meaning                                              |
|--------------------|------------------------------------------------------|
| `+key`             | Press. The combo eats the press: the OS does not get it. |
| `#key`             | Press. The OS also gets the press.                   |
| `-key`             | Release.                                             |
| `key`              | Tap: press, then release.                            |
| `{+a +b}`          | Key presses and releases in any order.               |
| `_{keys}`          | Precondition: the keys are pressed.                  |
| `^{keys}`          | Precondition: the keys are not pressed.              |
| `combo1 \| combo2` | Alternative combos.                                  |
| `none`             | No combo.                                            |

```properties
# Press e while leftctrl is pressed.
normal-mode.to.hint-mode=_{leftctrl} +e
# Press and release leftshift.
normal-mode.move-target-to.overlay-center=+leftshift -leftshift
# Two alternative combos for one command.
normal-mode.to.idle-mode=+q | +leftctrl +e
# Press a and b in any order (a chord).
normal-mode.to.grid-mode={+a +b}
```

## Modes

A mode has its own combos and properties. A mode name ends with `-mode`. A mode property has the
format `<mode>.<property>=<value>`:

```properties
normal-mode.indicator.enabled=true
normal-mode.mouse.initial-velocity=1600
ui-hint-mode.overlay.type=ui-vision
```

- The first mode is `idle-mode`.
- Each other mode must be reachable from `idle-mode` with mode switches, unless its name starts
  with `_`. Such a mode is only a [parent mode](#inheritance): no mode switch can go to it.

### Inheritance

A mode can take a set of properties from another mode:

```properties
slow-mode.indicator=normal-mode.indicator
slow-mode.indicator.fill-color=#0000FF
```

`slow-mode` takes all the `indicator` properties of `normal-mode`. Its own `fill-color` replaces the
`fill-color` of `normal-mode`.

A mode can also take all the properties of one or more parent modes:

```properties
slow-mode=_indicator-mode _clipboard-mode
```

- The properties of the mode come first, then each parent in order. The first one that sets a
  property gives its value.
- A set that names its source (`slow-mode.indicator=normal-mode.indicator`) takes its values from
  that source, not from a parent.
- A command set to `none` has no combo. The mode does not take the combos of the parent for that
  command: `slow-mode.press.middle=none`, `slow-mode.macro.paste=none`.

### Mode switches

`to.<mode>` switches to the mode:

```properties
idle-mode.to.normal-mode=_{leftctrl} +e
normal-mode.to.idle-mode=+q
```

A combo can start in one mode and continue in another:

```properties
normal-mode.press.left=+a
normal-mode.to.click-mode=+a
click-mode.release.left=+a -a
```

A press of `a` presses the left button and switches to `click-mode`. In `click-mode`, the release of
`a` releases the left button.

`stop.combos` stops the combos that started before its own combo completed:

```properties
normal-mode.stop.combos=+a
```

With this property, the `+a` of `normal-mode` does not continue in `click-mode`. `click-mode`
releases the left button only after a new press and release of `a`.

### Mode history

```properties
hint1-mode.push-mode-to-history-stack=true
hint2-mode.to.previous-mode-from-history-stack=+rightalt -rightalt
```

- **`push-mode-to-history-stack`**: If `true`, a switch from the mode to another mode adds the mode
  to the history stack. The stack holds each mode one time only. Default: `false`.
- **`to.previous-mode-from-history-stack`**: Switches to the last mode of the history stack.
- A switch to a mode that is in the stack removes that mode, and the modes added after it, from the
  stack.

### Other mode properties

```properties
normal-mode.stop.commands=_{leftctrl iscommandrunning} +c
normal-mode.stop.macros=_{leftctrl ismacrorunning} +c
normal-mode.mode-after-unhandled-key-press=idle-mode
normal-mode.dead-keys-enabled=false
```

- **`stop.commands`**: Stops the moves of the mouse, the target and the hotspots, stops the wheel
  scrolls, and releases the mouse buttons. `iscommandrunning` is pressed while one of them runs.
  Default: `+isenteringmode` for `idle-mode`, `none` for the other modes. With this default,
  each switch to `idle-mode` stops the commands.
- **`stop.macros`**: Stops the [macros](#macros). `ismacrorunning` is pressed while a macro runs.
- **`mode-after-unhandled-key-press`**: The mode to switch to when you press a key that no combo of
  the mode can use at that time.
- **`dead-keys-enabled`**: If `false`, a
  [dead key](combo-reference.md#the-press-of-a-key-that-types-characterkey) does not wait for the
  key after it: its press types its character. Default: `true`.

## Vim mode

[Vim mode](vim-mode.md) finds, selects, copies and clicks the text on the screen.
Its [text hints](vim-mode.md#text-hints) click one word and exit. Add one or both shortcuts:

```properties
idle-mode.to.vim-mode=_{leftctrl leftshift} +v
idle-mode.to.vim-text-hint-mode=_{leftctrl leftshift} +t
```

### Customize Vim mode

For example, exit with Right Ctrl, scan the whole screen and use an orange target:

```properties
key-alias.vimleavekey=rightctrl
virtual-key.vimscreenarea=pressed
color-alias.vimaccent=#FF8800
```

| Property | Default | Use |
|---|---|---|
| `virtual-key.vimscreenarea` | `released` | Scan the active window. Set to `pressed` to use the active screen for scans, text hints, the bar and cards. |
| `virtual-key.vimfastocr` | `released` | Scan with the `accurate` [OCR engine](#ocr-ui-hints). Set to `pressed` for the `fast` engine. |
| `virtual-key.vimmousefollowstarget` | `released` | Keep the mouse still until a command needs it. Set to `pressed` to make it follow the target. `zm` switches it. |
| `virtual-key.vimsmoothjump` | `released` | Put the mouse at once. Set to `pressed` for a [smooth jump](#movement-properties) of `gh`, of a click and of a text hint. An edit still puts the mouse at once. The speed is the `mouse.smooth-jump-velocity` of `_vim-base-mode`, and of `vim-text-hint-mode` and `vim-text-hint-click-mode` for a text hint. |
| `virtual-key.vimwordstartssearch` | `pressed` | Use [word starts](#word-starts) for `/` and `?`. Set to `released` for [regular expressions](vim-mode.md#search-with-a-regular-expression). `*` and `#` always use regular expressions. |
| `key-alias.vimleavekey` | `none` | Exit to `idle-mode` from any Vim mode. |
| `key-alias.vimjumpkey` | `a s d f g h j k l q w e r t y u i o p z x c v b n m` | Labels for `s` and text hints. |
| `key-alias.vimallmatcheskey` | `a s d f g h j k l q w e t y u i o p z x v b n` | Labels for `ga`. Keep `c`, `r` and `m` free for clicks. |
| `key-alias.vimrecordingkey` | `vimletter vimdigit` | Recording names after `q`, `@` and `g@`. |
| `_vim-overlay-mode.overlay.indent-character` | `tab` | The indent of `>` and `<`. Set to `space` for spaces. |
| `_vim-overlay-mode.overlay.indent-length` | `1` | The number of tabs or spaces in one indent of `>` and `<`. |
| `_vim-overlay-mode.overlay.text-width` | `79` | The most columns in a line after `gq` and `gw`. |

All keys are in [vim.properties](../src/main/resources/vim.properties). A line in your
configuration replaces the one there.

### Vim font and mode badge

Each text of Vim mode has a `font-name` line and a `font-size` line in vim.properties. Replace
them to change the font. The distances between the texts of the bar are in `em`: they follow
the font size.

A mode badge is 72 wide. A larger font makes the badge of a long name wider. Give every badge
one width again:

```properties
_vim-status-style-mode.mode-indicator.text-min-width=90
```

### Vim colors

`vimaccent` and `vimchip` accept [gradients](#gradients). Use a single color for the others.
The panels have the theme of the OS. In the dark panels, `vimdarksurface` (`#111111`),
`vimdarktext` (`#E5E5E5`), `vimdarktargetcharacter` (`#404040`) and `vimdarkrange` (`#1D4ED8`)
replace the colors without `dark`.

| Property | Default | Use |
|---|---|---|
| `color-alias.vimaccent` | `across-screen per-pixel top-to-bottom #EF4444 #F97316 #EAB308 #84CC16 #22C55E #14B8A6 #06B6D4 #3B82F6 #8B5CF6 #D946EF` | Target, matches, outlines, labels, lens border and spinner. |
| `color-alias.vimchip` | `across-box left-to-right #B89CFF #FF9565` | Mode badge border and tint. |
| `color-alias.vimaccenttext` | `#FFFFFF` | Label text. |
| `color-alias.vimlabelsurface` | `#FFFFFF` | Text hint borders and selected `ga` labels. |
| `color-alias.vimsurface` | `#FFFFFF` | Bar, lens and scan card in the light theme. |
| `color-alias.vimtext` | `#262626` | Text on these panels and borders on the bar and scan card. |
| `color-alias.vimtargetcharacter` | `#D4D4D4` | Highlight behind the target character in the lens. |
| `color-alias.vimrange` | `#93C5FD` | Background behind selected text in a field. |

For dark panels with every theme of the OS:

```properties
virtual-key.vimdarktheme=pressed
_vim-status-style-mode.macro.releasevimdarktheme=none
```

For light panels with every theme of the OS:

```properties
_vim-status-style-mode.macro.pressvimdarktheme=none
```

## Mode property mutation

A property can change its value while keys are pressed, without a mode switch:

```properties
<mode>.<property>=<default> | <combo1> -> <value1> | <combo2> -> <value2>
```

- The part without `->` is the default value.
- Each `<combo> -> <value>` part is a branch. A branch gives its value when its combo completes.
- If the preconditions of more than one branch are true at the same time, the rightmost of these
  branches gives the value.

```properties
hint-mode.overlay.box-border-color=#FFFFFF | _{leftshift} -> #00FFFF
```

The border is white. While `leftshift` is pressed, the border is cyan.

- If each branch of the property has only a precondition, such as `_{leftshift}`, the property
  returns to its default value when no precondition is true.
- If the property has a branch with a key sequence, such as `+move -> ...`, a value stays until
  another branch gives a value.
- A mode switch sets the default value again, unless the new mode has the same branch: the same
  combo with the same value.

A [virtual key](#virtual-keys) can control a mutation. A virtual key keeps its state after a mode
switch:

```properties
# z toggles iszoom. The zoom follows iszoom.
virtual-key.iszoom=released
hint-mode.macro.setiszoom=^{iszoom} +z -> #iszoom
hint-mode.macro.unsetiszoom=_{iszoom} +z -> ~iszoom
hint-mode.zoom.percent=1 | _{iszoom} -> 30
```

## Target

The target is the point where the mouse goes. A hint selection moves the target. So do
`move-target-to`, `nudge-target`, `start-move-target`, `swap.range`, `target.follows` and the
cycles of hints, matches and saved positions.

**`mouse.follows`**: Default: `target`.

- `target`: the target is at the cursor. A command that moves the target moves the mouse.
- `none`: the target is a separate point. A command that moves the target does not move the
  mouse. `move-to.target`, `nudge-wheel` and `wheel-to` put the mouse on the target. Use `none`
  for [multi-level hints](#multi-level-hints): the mouse moves only after the last selection.

## Movement properties

Four sets of properties set the speed of a move:

| Set        | What moves                                                                                     |
|------------|------------------------------------------------------------------------------------------------|
| `mouse`    | The mouse: `start-move`, `nudge` and the jumps.                                                |
| `target`   | The [target](#target), when the mouse does not follow it: `start-move-target`, `nudge-target`. |
| `hotspots` | The [hotspots](#hotspots): `start-move-hotspots`, `nudge-hotspots`.                            |
| `wheel`    | The wheel: `start-wheel`, `nudge-wheel`.                                                       |

```properties
normal-mode.mouse.initial-velocity=1600
normal-mode.wheel.max-velocity=2000
```

| Property                          | Default: `mouse`, `target`, `hotspots` | Default: `wheel` |
|-----------------------------------|----------------------------------------|------------------|
| `initial-velocity`                | `1000`                                 | `1000`           |
| `max-velocity`                    | `2200`                                 | `1000`           |
| `acceleration`                    | `3000`                                 | `500`            |
| `acceleration-easing`             | `smootherstep`                         | `1`              |
| `deceleration`                    | `20`                                   | `0`              |
| `nudge-distance`                  | `1`                                    | `1`              |
| `nudge-unit`                      | `pixel`                                | `pixel`          |
| `nudge-scrolls-at-last-cell`      | `false` (`mouse` and `target` only)    | Does not apply   |
| `nudge-leaves-block-at-last-cell` | `false` (`mouse` and `target` only)    | Does not apply   |
| `follows`                         | `target` ([`mouse`](#target)), `none` ([`target`](#how-the-target-follows-the-overlay)) | Does not apply   |
| `smooth-jump-enabled`             | `true` (`mouse` only)                  | Does not apply   |
| `smooth-jump-velocity`            | `30000` (`mouse` only)                 | Does not apply   |

- **Units**: A velocity of `mouse`, `target` and `hotspots` is in pixels per second at a 100%
  scale. On a 200% screen, the mouse moves two times more pixels. A velocity of `wheel` is in
  scroll units per second. On Windows and Linux, 120 scroll units are one wheel notch. On macOS, a
  scroll unit is a scroll pixel.
- **Speed**: The speed starts at `initial-velocity` and increases to `max-velocity`. `t` is the
  time in seconds since the move started:

  | `acceleration-easing`                                       | Speed, up to `max-velocity`                   |
  |-------------------------------------------------------------|-----------------------------------------------|
  | A number `p`                                                | `initial-velocity + acceleration × tᵖ`        |
  | `logarithmic`                                               | `initial-velocity + acceleration × ln(1 + t)` |
  | `exponential`                                               | `initial-velocity + acceleration × (eᵗ − 1)`  |
  | `smoothstep`, `smootherstep`, `exponential-out-<n>`, `step` | The [easing](#easings) from `initial-velocity` to `max-velocity`, in `(max-velocity − initial-velocity) / acceleration` seconds |

- **`deceleration`**: After you release the move keys, the speed decreases to 0 as
  `speed × e^(−deceleration × t)`. `0` stops the move immediately.
- **`nudge-distance`**: The distance of a nudge, in `nudge-unit`.
- **`nudge-unit`**:
  - `pixel`: pixels at a 100% scale.
  - `cell`: cells of the overlay. A horizontal nudge goes to the next cell of the row. A vertical
    nudge goes to the next row, to the cell nearest to the column where the vertical nudges
    started. In a [`ui-ocr`](#ocr-ui-hints) overlay, a row is a line of the text. The mouse or
    the target goes to the [hotspot](#hotspots) of the new cell. If no cell is on that side, it
    does not move. With `ocr-unit=block`, a nudge goes to the nearest block on that side.
  - `area`: a fraction of the overlay area. `0.5` is half its height, or half its width for a
    horizontal nudge.
  - `hotspots` takes only `pixel`. For the wheel, `cell` and `area` need a `ui-ocr` or `ui-vision`
    overlay.
- **`nudge-scrolls-at-last-cell`**: If `true`, a nudge up or down by `cell` scrolls the wheel by
  `wheel.nudge-distance` when no cell is on that side. It needs a `ui-ocr` overlay and
  `target.follows=text`.
- **`nudge-leaves-block-at-last-cell`**: If `true`, a nudge left or right by `cell` can leave its
  line. When the line has no character left on that side, the nudge goes to the nearest
  [block](#ocr-ui-hints) on that side. It needs a `ui-ocr` overlay with `ocr-unit=character`.
- **`smooth-jump-enabled`**: A jump puts the mouse at a new position, for example after a hint
  selection. If `true`, the mouse moves there along a [`smootherstep`](#easings) curve, and a
  click waits until the mouse is there. If `false`, the mouse goes there immediately.
- **`smooth-jump-velocity`**: The average speed of a smooth jump: the jump takes
  `distance / smooth-jump-velocity` seconds.

## Mouse commands

```properties
normal-mode.start-move.up=+i
normal-mode.stop-move.up=-i
normal-mode.nudge.up=_{leftalt} +i
# _{none | leftctrl}: the combo also completes while leftctrl is pressed, for a ctrl-click.
normal-mode.press.left=_{none | leftctrl} +f
normal-mode.release.left=-f
normal-mode.toggle.right=_{none | leftctrl} +g
normal-mode.start-wheel.down=+n
normal-mode.stop-wheel.down=-n
```

The directions are `up`, `down`, `left` and `right`. The buttons are `left`, `middle` and `right`.

| Command | Effect |
|---|---|
| `start-move.<direction>` / `stop-move.<direction>` | Start and stop a move of the mouse, with the `mouse` speed. |
| `nudge.<direction>` | Move the mouse by `mouse.nudge-distance`. |
| `press.<button>` / `release.<button>` / `toggle.<button>` | Press, release or toggle a mouse button. |
| `start-wheel.<direction>` / `stop-wheel.<direction>` | Start and stop a wheel scroll, with the `wheel` speed. |
| `nudge-wheel.<direction>` | Scroll by `wheel.nudge-distance`. |
| `wheel-to.<place>` | Scroll until the line of the [target](#target) is at a place of the viewport. |

**`nudge-wheel`** sends its wheel events to the window under the mouse. It measures on the
screen how far the text moved. If the text moved less or more than the distance, one more scroll
corrects the difference. Some apps scroll only whole notches: there, a nudge scrolls at least one
notch. The [`target.follows`](#how-the-target-follows-the-overlay) of the mode says what the
target does.

**The viewport** is the part of a `ui-ocr` overlay area where the text moved at the last scroll.
A title bar, a toolbar or a side panel does not move, so it is not in the viewport. While the
target is in the viewport, the [points of the text](#points-of-the-text) stay in it. So do the
nudges by `cell`, except with `ocr-unit=block`. A new active window, or a move of the window,
ends the viewport.

**`wheel-to`** needs a [`ui-ocr`](#ocr-ui-hints) overlay. With `target.follows=text`, the target
stays on its text.

| Place | Where the line or the character of the target goes |
|---|---|
| `viewport-top`, `viewport-center`, `viewport-bottom` | The line goes to the top, the center or the bottom of the viewport. With a [multiplier](#multiplier) n, the target first goes to line n of the viewport. |
| `viewport-left`, `viewport-right` | The character goes to the left or the right edge of the viewport. |

## Multiplier

Type a number before a command to multiply it. In this example, `3` then `j`
moves the mouse down three steps. `Esc` removes the number.

```properties
key-alias.nonzerodigit=1 2 3 4 5 6 7 8 9
key-alias.digit=0 nonzerodigit
normal-mode.write.multiplier=^{ismultiplying} +nonzerodigit | _{ismultiplying} +digit
normal-mode.clear.multiplier=_{ismultiplying} +esc
normal-mode.nudge.down=+j
```

- `write.multiplier` adds a digit. `ismultiplying` is pressed while there is a multiplier.
  Here, `0` is a digit only after another digit.
- `multiplier-keys` lists the digit keys in groups of ten, from 0 to 9. By default the first
  group is `0` to `9` and the second is `numpad0` to `numpad9`.
- The first command that uses the multiplier removes it. Commands on the same key share it.
- A key that runs another command ends the number. Numbers multiply: `2`, a switch to another mode,
  then `3` give 6. A `noop` does not end the number.
- `{multiplier}` in an [indicator text](#text) shows the multiplier.

| Command | With a multiplier of n |
|---|---|
| `nudge`, `nudge-target`, `nudge-hotspots`, `nudge-wheel` | Move n times the distance. |
| [`wheel-to`](#mouse-commands) | Align line n of the viewport at the top, center or bottom. To the left and right, the multiplier has no effect. |
| `move-to.first-hint`, `move-target-to.first-hint` | Go to hint n of the hints that match the typed keys, or to the last one. |
| `cycle-next`, `cycle-previous` | Go n hints, matches or saved positions further. If too few are left, stay. With `cycle-wrap-enabled=true`, continue at the other end. |
| `cycle-first`, `cycle-last` | Go to match or saved position n from the start or the end, or to the farthest one. |
| `move-target-to`, `move-caret-to`, `delete-field-to` | Depends on the [point of the text](#points-of-the-text). No effect on `matching-bracket`. |
| [`move-range-to`](#the-range) | Select n units or matches, or the pair n levels out. |
| `undo.field`, `redo.field`, [field history](#field-history) cycles | Go n steps or entries back or forward. |
| [`play`, `replay` and `type`](#record-and-play) | Play or type n times. |
| [`start-recording`](#record-and-play) | The recorded keys run n times: once as you type them, and n − 1 more times when the recording stops. |

A [macro](#macros) runs n times if all its keys go to the OS and none of its `@` commands uses a
multiplier. Any other macro runs once, and the commands in it use the multiplier. A macro with
only `@` commands also runs once if a virtual key completes its combo.

## Key repeat

```properties
normal-mode.key-repeat.enabled=true
normal-mode.nudge.down=+j
normal-mode.nudge.right=^{iskeyrepeating} +l
```

| Property | Default | Description |
|---|---|---|
| `key-repeat.enabled` | `false` | If `true`, a held key repeats in the mode: the combos of the mode get a press of the key again. A mode that sets another `key-repeat` property, and not `key-repeat.enabled`, enables it. |
| `key-repeat.delay-millis` | The repeat delay of the OS | The time from the press of the key to its first repeat. |
| `key-repeat.interval-millis` | The repeat rate of the OS | The time from a repeat to the next one. |

- The key that repeats is the last key that you press, if its press does not go to the app. It
  repeats until you release it or press another key. The OS repeats a key that goes to the app.
- A `#key` that a [macro](#macros) holds repeats as a key that you hold.
- A mode without key repeat stops the repeat. So does a repeat that no combo of the mode uses.
- A repeat waits while one of these runs: a command of `iscommandrunning`, a macro that does not
  hold the key, a scan or a `nudge-wheel`. It also waits while the overlay waits for a still
  screen. The repeats that the wait misses do not come later.
- `iskeyrepeating` is pressed from the first repeat until the repeat stops. A combo with
  `^{iskeyrepeating}` runs only at the first press: in the example, a held `l` nudges one time.
- A repeat is a new press. A combo that needs the key held for a time (`+j-500`) does not
  complete if a repeat comes first.

## Indicator properties

The indicator is one or more shapes on the screen, by default at the cursor. Each shape is a
layer, with a fill and a stroke. `<mode>.indicator.<property>` sets the `indicator` layer.
`<mode>.<name>-indicator.<property>` adds a layer with that name:

```properties
normal-mode.indicator.enabled=true
normal-mode.ring-indicator.size=40
normal-mode.ring-indicator.fill-opacity=0
```

- Each layer starts from the same defaults. A layer does not take the values of the `indicator`
  layer.
- A mode that sets a property of a layer, and not its `enabled`, enables that layer.
- A layer takes the properties of the layer with the same name in the parent modes.
- `<mode>.indicator=<other-mode>.indicator` takes all the layers of the other mode.
- A length is in pixels at a 100% scale. On a 200% screen, it is two times larger.
- An opacity is from `0` to `1`.
- `render-as-cursor` and `exclude-from-capture` apply to the whole indicator. Set them on
  `<mode>.indicator`.

### Colors

A color property takes:

- A hex color, such as `#FF0000`.
- A [gradient](#gradients), but not `in-turn`, `per-group`, `across-group` or `across-all-hints`.
  The gradient spans the active screen. A layer takes the color of the gradient at its center. With
  `per-pixel`, the gradient shows inside the layer. With `across-box`, the gradient spans the layer.
- A [color alias](#gradients).
- `last-selected-hint-box-color`: the `box-color` of the last selected hint, gradient included.
- `last-selected-hint-box-center-color`: the one color at the center of the box of the last selected
  hint.

Before the first hint selection, the last two are black.

```properties
# A click shows in the color of the hint that you selected.
_hint-indicator-mode.indicator.fill-color=last-selected-hint-box-center-color
```

### Mouse state

A [mutation](#mode-property-mutation) on a
[built-in virtual key](combo-reference.md#built-in-virtual-keys) gives a property a value for a
mouse state:

```properties
normal-mode.indicator.fill-color=#FF0000 | _{iswheeling} -> #FFFF00 | _{ismousepressed} -> #00FF00
normal-mode.indicator.fill-opacity=0 | _{isleftmousepressed ismoving} -> 1
```

### Shape

| Property         | Default  | Description |
|------------------|----------|-------------|
| `enabled`        | `false`  | If `true`, the layer shows. |
| `z`              | `0`      | The order of the layers and the overlay. A higher `z` is on top. Give layers that overlap different `z` values. |
| `shape`          | `circle` | `circle`, `triangle`, `rectangle`, `star`, `line`, `cross`, `path` or `text`. |
| `size`           | `26`     | The longest side of the box of the shape. |
| `aspect-ratio`   | `1`      | The width of the box divided by its height. |
| `border-radius`  | `0`      | The radius of the corners of a `rectangle`, a `triangle`, a `star` or a `path`. A `rectangle` takes one to four radii, as in CSS. `active-window` is the radius of the corners of the active window, and `0` on Linux. |
| `points`         | –        | The points of a `path`, such as `0,0 10,0 5,8`. Give at least three points. The points scale to the box. |
| `x` / `y`        | `0`      | An offset from the position of the layer. A positive `x` goes right. A positive `y` goes down. |
| `distance`       | `0`      | An offset in the direction of `angle`. |
| `angle`          | `0`      | The direction of `distance`, in degrees clockwise from 12 o'clock. |
| `rotation`       | `0`      | A rotation around the center of the layer, in degrees clockwise. |

- The overlay has its own `z` (`overlay.z`). A layer with a lower `z` is behind the overlay. At the
  same `z`, a layer is above the overlay.
- A `triangle`, a `star` and a `path` keep the proportions of their points. `aspect-ratio` then
  stretches them.
- An animation of `angle` moves the layer around its position: `distance=30` with
  `angle=0 | _{orbitanimation} -> 0% 0; 100% 360` turns the layer around the cursor (see
  [Keyframes](#keyframes)).

### Fill and stroke

| Property                | Default   | Description |
|-------------------------|-----------|-------------|
| `fill-color`            | `#FF0000` | The color of the inside of the shape. |
| `fill-opacity`          | `0.2`     | The opacity of the inside. |
| `stroke-thickness`      | `1`       | The thickness of the stroke. The stroke is centered on the edge of the shape. |
| `stroke-color`          | `#FF0000` | The color of the stroke. |
| `stroke-opacity`        | `1`       | The opacity of the stroke. |
| `stroke-length-percent` | `1`       | The part of the stroke that shows, from `-1` to `1`. A negative value goes counterclockwise. |
| `stroke-start-angle`    | `0`       | The start of a partial stroke, in degrees clockwise from 12 o'clock. |
| `stroke-anchor`         | `start`   | `start` grows a partial stroke from its start angle. `middle` grows it in the two directions. |
| `stroke-dash-length`    | `0`       | The length of a dash. |
| `stroke-dash-gap`       | `0`       | The gap between two dashes. The dashes show only if the length and the gap are more than `0`. |
| `stroke-dash-offset`    | `0`       | The offset of the dashes along the stroke. |
| `stroke-cap`            | `flat`    | The ends of the stroke and of the dashes: `flat`, `round` or `square`. |
| `stroke-edges`          | `top right bottom left` | The edges of a `rectangle` that have the stroke. With fewer than four edges, `stroke-length-percent`, `stroke-start-angle` and `stroke-anchor` do not apply. |

- For a second stroke, add a second layer.
- A `line`, a `cross` and the letters of a `text` always have their full stroke.

### Text

| Property             | Default  | Description |
|----------------------|----------|-------------|
| `text`               | –        | The text. |
| `font-name`          | `Arial` on Windows and macOS, `Sans Serif` on Linux | The font. |
| `font-size`          | `8`      | The size of the font, in points. |
| `font-weight`        | `normal` | `thin`, `extra-light`, `light`, `normal`, `medium`, `demi-bold`, `bold`, `extra-bold` or `black`. |
| `font-vertical-alignment` | `cap-height` | What goes at the middle of the layer: `cap-height`, the capitals; `middle`, the letters; `baseline`, the box of the text. |
| `text-style-sheet`   | –        | CSS for a rich text (see below). |
| `text-min-width`     | `0`      | The smallest width of a rich text. The HTML places a narrower text in this width: `<table align=center>` centers it. |
| `text-max-width`     | –        | The largest width of a rich text. |
| `text-ellipsis`      | `none`   | What happens to a rich text wider than `text-max-width`, or than its layer. `none`: the text wraps. `start`, `middle` or `end`: the text does not wrap, and that part of it is cut. With a [field](#input-fields) in the text, only the field is cut, and the caret always shows. |
| `text-ellipsis-text` | `…`      | The rich text that replaces the cut characters. `<span></span>` cuts with no mark. |
| `text-caret-width`   | `0`      | The width of a line at the caret of a [field](#input-fields), in the color of the text there. It blinks at the rate of the system. `0`: no line. |

With `shape=text`, the letters are the shape. The fill colors them and the stroke draws their edges.
The font sets their size: `size` does not apply.

```properties
typing-mode.text-indicator.shape=text
typing-mode.text-indicator.text=n
typing-mode.text-indicator.font-name=Consolas | _{ismacos} -> Menlo | _{islinux} -> Monospace
```

With another shape, the text is rich text: the HTML subset that Qt draws. The text shows over the
shape, and the shape takes the size of the text: `size` and `aspect-ratio` do not apply. With an
`area` or an `end-position`, the text takes the width of the layer. The fill, the stroke and
`border-radius` style the box around the text. `text-style-sheet` styles the text with CSS:

```properties
normal-mode.cheatsheet-indicator.shape=rectangle
normal-mode.cheatsheet-indicator.position=active-screen-center
normal-mode.cheatsheet-indicator.text-style-sheet=td { color: #A9B1D6; } .key { color: #E0AF68; }
normal-mode.cheatsheet-indicator.text=<table cellpadding=14><tr><td class=key>{exit}<td>exit</table>
normal-mode.cheatsheet-indicator.border-radius=14
normal-mode.cheatsheet-indicator.fill-color=#1A1B26
```

- The letters take their color from the style sheet. Without it, they take the text color of the
  system, usually black. Qt ignores a `body` rule: put a default color on the elements of the text,
  such as `td`.
- A [color alias](#gradients) with one color can be the value of a CSS property:
  `td { color: accent; }`.
- `font-size` sets the size of the whole text. In the style sheet, use relative sizes: `small`,
  `medium`, `large`, `x-large` and `xx-large`. An absolute size ignores `font-size`.
- A length of the style sheet can be in `em`, the font size of the layer.
- The padding of an outer table is the margin between the text and its box. The width of the table
  is where the text wraps: `<table width=200>`.

A text can show these values:

| Value | Shows |
|---|---|
| `{<alias>}` | The keys of a [key alias](#key-aliases): the character that a key types, or else its name. `{exit}` shows `q p`. |
| `{multiplier}` | The [multiplier](#multiplier), or nothing without one. |
| `{targetcharacter}`, `{targetword}`, `{targetlongword}`, `{targetline}`, `{targetsentence}` | The [object](#points-of-the-text) at the target of a `ui-ocr` overlay. The character of the target is in `<span class=target>`, which the style sheet can style. |
| `{matchcount}` | The number of [matches](#the-match) in the text of the last scan. |
| `{matchindex}` | The index of the match that the target is in, from 1, or `-` if the target is in no match. |
| `{rangesize}` | The size of the [range](#the-range) while `range-enabled` is `true`. A range in one line shows `5 characters`, unless `range-unit` is `line`. Any other range shows `3 lines`. A rectangle of 3 lines and 4 columns shows `3 lines, 4 columns`. In a table, a row counts as one line, and the columns of its cells add up. |
| `{copiedtext}` | The text of the last copy. A space separates its lines. |
| `{savedhintcount}` | The number of [saved hints](#saved-hints) of the overlay. |
| `{fieldtext}`, `{fielderror}`, `{openedtextkey}` | The text of the field, why it is not valid, and the key of the text that it opened (see [Input fields](#input-fields)). |
| `{<name>-register}` | The text of the [register](#registers), as plain text. `{clipboard-register}` is not valid: use `{copiedtext}`. |
| `{recordingkey}`, `{playkey}`, `{playpercent}` | See [Record and play](#record-and-play). |

```properties
normal-mode.lens-indicator.shape=rectangle
normal-mode.lens-indicator.position=target-cell-top
normal-mode.lens-indicator.text-style-sheet=td { color: #C0CAF5; } .target { background-color: #7AA2F7; font-weight: bold; }
normal-mode.lens-indicator.text=<table cellpadding=3><tr><td>{targetlongword}</table>
```

A text can also show the keys that you press:

- If the value of `text` comes from a combo, `{alias}` shows the symbols of the alias keys that the
  combo pressed: `I`, `⇧`, `␣`. `{!alias}` shows the key that a `+!alias` pressed.
- A remap between the combo and the value gives each key its own text: with
  `| +move -> move=up left down right -> {move}`, a press of `j` shows `left` (see
  [alias remap](combo-reference.md#alias-remap)).
- A value from a combo stays after the release of its keys:

  ```properties
  key-alias.move=i j k l
  keycast-animation.duration-millis=1000
  normal-mode.start.keycast-animation=+move
  normal-mode.keycast-indicator.enabled=false | _{keycastanimation} -> true
  normal-mode.keycast-indicator.shape=rectangle
  normal-mode.keycast-indicator.text-style-sheet=td { color: #FFFFFF; }
  normal-mode.keycast-indicator.text= | +move -> <table cellpadding=6><tr><td>You pressed <b>{move}</b></table>
  ```

### Position

| Property              | Default | Description |
|-----------------------|---------|-------------|
| `position`            | `mouse` | Where the layer is (see the values below). |
| `end-position`        | –       | Where a layer that runs between two points stops. It takes the values of `position`. |
| `position-anchor`     | `point` | Where the layer starts on a hint (see below). |
| `end-position-anchor` | `point` | Where the layer stops on a hint (see below). |
| `follows`             | `true`  | If `false`, the layer stays where it was (see below). |
| `area`                | –       | The area that the layer covers (see below). |

| `position`      | Position |
|-----------------|----------|
| `mouse` | The cursor. The layer is behind the cursor: use a low opacity. |
| `mouse-top-left`, `mouse-top-right`, `mouse-bottom-left`, `mouse-bottom-right` | That corner of the cursor. Near a screen edge, the layer goes to the other side of the cursor. |
| `active-screen-center` | The center of the screen with the cursor. |
| `active-screen-top-left`, `active-screen-top-right`, `active-screen-bottom-left`, `active-screen-bottom-right` | That corner of the screen with the cursor. |
| `target` | The [target](#target). |
| `target-cell-top`, `target-cell-bottom`, `target-cell-left`, `target-cell-right` | Outside the cell of the overlay that has the target, or the nearest cell, centered on that edge of the cell. Without a cell, next to the target. If the layer does not fit on that side of the screen, it goes to the other side of the cell. |
| `last-selected-hint` | The hotspot of the last selected hint. Before the first selection, the cursor. |
| `active-window-center` | The center of the active window. |
| `active-window-top-left`, `active-window-top-right`, `active-window-bottom-left`, `active-window-bottom-right` | That corner of the active window. |
| `last-overlay-area-center` | The center of the area of the overlay of the previous mode. |
| `position-history`, `<name>-position-history` | Each position of the [history](#position-history), in the order of the saves. With no position, the layer does not show. |

**`end-position`**: The layer starts at `position` and stops at `end-position`. `size` is its
thickness. A layer with a text has the height of the text as its thickness. `rotation` turns it
from the line between the two points. `aspect-ratio` cannot be set.

- From a position to the same position, the layer runs from each point to the next point.
- Without two points, the layer does not show.
- Between two corners on one side of the screen or of the active window, the layer is inside it.

```properties
# A line from the last selected hint to the target.
grid-mode.line-indicator.shape=line
grid-mode.line-indicator.position=last-selected-hint
grid-mode.line-indicator.end-position=target
# A line from each saved position to the next one.
ui-hint-mode.save.click-position-history=+f1
ui-hint-mode.line-indicator.shape=line
ui-hint-mode.line-indicator.position=click-position-history
ui-hint-mode.line-indicator.end-position=click-position-history
# A strip along the bottom of the active window, as high as its text, with a line on its top.
normal-mode.bar-indicator.shape=rectangle
normal-mode.bar-indicator.position=active-window-bottom-left
normal-mode.bar-indicator.end-position=active-window-bottom-right
normal-mode.bar-indicator.text=<table cellpadding=6><tr><td>&nbsp;</table>
normal-mode.bar-indicator.stroke-edges=top
```

**`position-anchor`** and **`end-position-anchor`**: Some positions have a hint.
`last-selected-hint` has one after the first selection. A saved position has one if you saved it at
the hotspot of the last selected hint.

- `point`: the layer starts or stops at the point.
- `hint-box-edge`: at the edge of the hint box. If the overlay does not draw the box, at the edge of
  the cell.
- `hint-cell-edge`: at the edge of the hint cell.
- Without `end-position`, a hint anchor puts the layer over the hint box or the hint cell, as an
  `area` does.

```properties
# Lines from the box of each saved hint to the box of the next one.
ui-hint-mode.line-indicator.position-anchor=hint-box-edge
ui-hint-mode.line-indicator.end-position-anchor=hint-box-edge
```

**`follows`**: With `true`, a layer moves with what it is on: the cursor, the target, a hint, a
saved position or an area. With `false`, the layer stays where it was at the last of these events:

- The layer was enabled.
- Its keyframes started again.
- Its `position`, `end-position`, anchors or `area` changed.

**`area`**: The layer covers an area. It takes the values of the overlay `area`, with
`area-width-percent`, `area-height-percent`, the `area-*-inset` properties and `area-center` (see
[Overlay area and grid](#overlay-area-and-grid)). The area sets the position and the size of the
layer: `position`, `end-position`, `size` and `aspect-ratio` cannot be set. The stroke is centered on
the edge of the area. An inset of minus half the stroke thickness puts the stroke outside the area:

```properties
# A box around the element of the last selected UI hint.
grid-mode.overlay.area=last-selected-hint-cell
grid-mode.element-indicator.shape=rectangle
grid-mode.element-indicator.area=last-selected-hint-cell
grid-mode.element-indicator.area-top-inset=-0.5
grid-mode.element-indicator.area-bottom-inset=-0.5
grid-mode.element-indicator.area-left-inset=-0.5
grid-mode.element-indicator.area-right-inset=-0.5
grid-mode.element-indicator.fill-opacity=0
```

A layer also takes these areas of the text of a `ui-ocr` overlay. The layer shows on each line of
the area.

| `area` | Text |
|---|---|
| `target-match` | The [match](#the-match) that the target is in. With no such match, the layer does not show. |
| `target-match-fragments` | Each fragment of that match. A [`word-starts`](#word-starts) match can have many. Any other match is one fragment. |
| `matches`, `match-fragments` | The same, for all the matches. |
| `match-gaps` | The text of each match that is in no fragment. |
| `range` | The [range](#the-range). |
| `last-copy` | The text of the last copy, where it was at the copy. |
| `saved-positions` | The character at each position of the [`saved-hints`](#saved-hints) history of the overlay. |

### Shadow

| Property                   | Default   | Description |
|----------------------------|-----------|-------------|
| `shadow-opacity`           | `0`       | The opacity of the shadow. |
| `shadow-blur-radius`       | `10`      | The blur radius, from `0` to `1000`. |
| `shadow-color`             | `#000000` | The color of the shadow. |
| `shadow-stack-count`       | `1`       | How many times the shadow is drawn on itself, from `1` to `100`. More times make it darker. |
| `shadow-horizontal-offset` | `0`       | The horizontal offset, from `-100` to `100`. |
| `shadow-vertical-offset`   | `0`       | The vertical offset, from `-100` to `100`. |

- A shadow shows only if `shadow-opacity` and `shadow-blur-radius` are more than `0`.
- Each layer casts its own shadow from its whole shape, whatever its fill and stroke opacities.
  Layers with the same shadow cast it as one shape.

### System cursor

```properties
normal-mode.indicator.render-as-cursor=true
```

**`render-as-cursor`**: If `true`, some layers are drawn into the image of the system cursor, under
the cursor. They move with the cursor without delay. These layers are at `mouse`, follow it, and
have no text and no `end-position`. The other layers stay in windows. Windows only. Default:
`false`.

- While `hide-cursor` is enabled, the cursor image has the layers without the cursor.
  `hide-cursor.idle-duration-millis` does not apply.
- The indicator is then the cursor: what hides the cursor also hides the indicator. The Windows
  option "Hide pointer while typing" hides the cursor at each key press until the mouse moves. To
  keep the indicator, clear this option in Mouse Properties > Pointer Options > Visibility. See
  [#86](https://github.com/petoncle/mousemaster/issues/86).

### Capture exclusion

**`exclude-from-capture`**: If `true`, the indicator does not show in screenshots and screen
recordings. It stays on the screen. The layers in the cursor image follow the cursor option of the
capture tool. Windows and macOS only. Default: `false`.

```properties
# Exclude the indicator only while the screenshot flash shows.
screenshot-animation.duration-millis=300
normal-mode.start.screenshot-animation=#printscreen
normal-mode.flash-indicator.enabled=false | _{screenshotanimation} -> true
normal-mode.indicator.exclude-from-capture=false | _{screenshotanimation} -> true
```

## Animations

An animation is a named clock. You define it one time for the whole configuration. Combos start and
stop it:

```properties
click-burst-animation.duration-millis=500
_indicator-mode.start.click-burst-animation=+isleftmousepressed | +isrightmousepressed
_indicator-mode.stop.click-burst-animation=_{clickburstanimation ismousepressed} wait-250
```

| Property                           | Default   | Description |
|------------------------------------|-----------|-------------|
| `<name>-animation.duration-millis` | –         | The length of one cycle. Required. |
| `<name>-animation.repeat`          | `1`       | The number of cycles, from `1` to `10000`, or `loop`. |
| `<name>-animation.direction`       | `forward` | `forward`, or `alternate`: each even-numbered cycle plays backward. |
| `<name>-animation.overlap`         | `nowhere` | Where a restart lets a copy of the old run play to its end. `nowhere`, `anywhere`, or `elsewhere`: only at another place than the old run. A loop cannot overlap. |

- **`start.<name>-animation`**: Starts the animation. A start of an animation that runs starts it
  again. To start an animation on each switch to the mode, use
  `<mode>.start.<name>-animation=+isenteringmode`.
- **`stop.<name>-animation`**: Stops the animation. A `loop` runs until you stop it.
- While an animation runs, a key with its name without hyphens is pressed: `clickburstanimation`.
  `_{clickburstanimation}` is true while it runs. `-clickburstanimation` occurs when it ends or
  stops.
- With `overlap=anywhere`, a restart leaves a copy of the layers that the animation changes. The
  copy stays where it is and plays its keyframes to the end.
- With `overlap=elsewhere`, a restart at the place of the old run leaves no copy. Two clicks at
  one point then show one burst, and two clicks at two points show two bursts.
- An animation continues after a mode switch. Then the keyframes of the new mode apply.

### Keyframes

A branch on an animation can give a property keyframes in place of a value:

```properties
click-rest-animation.duration-millis=80
_indicator-mode.start.click-rest-animation=-clickburstanimation
_indicator-mode.indicator.size=26 | _{clickrestanimation} -> 0% current; 100% 26 0.7 | _{clickburstanimation} -> 0% 13; 100% 78 exponential-out-10
_indicator-mode.indicator.stroke-opacity=1 | _{clickburstanimation} -> 0% 1; 250ms 1; 500ms 0 0.7
```

- A keyframe is a time, a value and an optional [easing](#easings). The time is a percent of one
  cycle, or milliseconds in the cycle (`250ms`).
- The easing shapes the change that ends at the keyframe. Default: `1` (linear).
- `current` is the value of the property when the branch started.
- A number and a color follow the easing to the value of the next keyframe. So does a
  [gradient](#gradients), to a gradient with the same number of colors. A keyframe value is one
  word, so a gradient needs a color alias.
- Other values, such as a shape, a text or `follows`, change at their keyframe.
- Keyframes need a branch with exactly one animation. Only indicator properties and `hide-cursor`
  properties take keyframes. The overlay and the zoom change with [transitions](#transitions).

## Cursor properties

```properties
hint1-mode.hide-cursor.enabled=true
hint1-mode.hide-cursor.idle-duration-millis=0
```

- **`hide-cursor.enabled`**: If `true`, the cursor is hidden in the mode. A mode that sets another
  `hide-cursor` property, and not `hide-cursor.enabled`, enables it. Windows and macOS only.
  Default: `false`.
- **`hide-cursor.idle-duration-millis`**: The cursor hides after this time without a move, a wheel
  scroll or a button press from mousemaster. `0` hides the cursor immediately. While the overlay
  shows, only `0` hides the cursor. Default: `0`.

## Zoom properties

```properties
hint2-mode.zoom.percent=5
hint2-mode.zoom.center=last-selected-hint
```

- **`zoom.percent`**: The magnification, from `1` (no zoom) to `100`. With `5`, the content shows 5
  times larger. Default: `1`.
- **`zoom.center`**: The point at the center of the zoom. It takes the values of
  [`area-center`](#overlay-area-and-grid). With `mouse` or `target`, the zoom follows that point.
  Default: `active-screen-center`.
- **`zoom.area-size-source`**: What sets the zoom. Default: `percent`.
  - `percent`: `zoom.percent`.
  - `last-selected-hint-cell`: the largest zoom that keeps the cell of the last selected hint on the
    screen. Use it with `zoom.center=last-selected-hint`. Without a cell, `zoom.percent` applies.
- **`zoom.area-width-percent`** / **`zoom.area-height-percent`**: With `last-selected-hint-cell`,
  scale the cell before the zoom fits it. More than `0`, up to `100`. Default: `1`.
- **`zoom.transition-*`**: See [Transitions](#transitions).
- On macOS, the zoom needs the Screen Recording permission. On KDE Plasma before 6.8, it needs a
  step of the [installation](../README.md#linux).

## Transitions

A transition moves what the overlay or the zoom shows to its new state. Each transition has three
properties: `-enabled`, `-duration-millis` and `-easing` (see [Easings](#easings)).

| Properties             | What moves | Defaults: `-enabled`, `-duration-millis`, `-easing` |
|------------------------|------------|-----------------------------------------------------|
| `overlay.transition-*` | The cells of a grid when its hints change, and the box of the selected hint at the end of a selection. | `true`, `100`, `smootherstep` |
| `overlay.fade-*`       | The overlay when it shows or hides. | `true`, `100`, `smootherstep` |
| `zoom.transition-*`    | The zoom when it changes. | `false`, `200`, `smootherstep` |

```properties
zoom-mode.zoom.transition-enabled=true
zoom-mode.zoom.transition-duration-millis=300
zoom-mode.zoom.transition-easing=smootherstep
```

- A transition uses the settings of the state it goes to. When the overlay hides, or the zoom returns
  to `1`, the transition uses the settings of the state it leaves.
- `overlay.transition-*` moves only the hints of a grid. UI hints and position history hints change
  immediately.
- The overlay hides when the zoom starts to move, and it shows again when the zoom stops.

## Easings

An easing is the shape of a change from 0 to 1. `u` is the part of the duration that is done, from 0
to 1:

| Easing                | Value at `u`                       | Shape                                  |
|-----------------------|------------------------------------|----------------------------------------|
| A number `p`          | `uᵖ`                               | `1` is linear. More than `1` starts slowly. |
| `smoothstep`          | `3u² − 2u³`                        | Slow at the start and at the end.      |
| `smootherstep`        | `6u⁵ − 15u⁴ + 10u³`                | Slower at the start and at the end.    |
| `logarithmic`         | `log₂(1 + u)`                      | Fast at the start.                     |
| `exponential`         | `(eᵘ − 1) / (e − 1)`               | Slow at the start.                     |
| `exponential-out-<n>` | `(1 − 2^(−n·u)) / (1 − 2^(−n))`    | Very fast at the start. A larger `n` is faster. |
| `step`                | `0` until `u = 1`, then `1`        | No change until the end.               |

## Overlay properties

The overlay is what a mode shows over the screen to pick a place: a grid, boxes on UI elements or
saved positions. Each grid cell, UI element or saved position gets a hint. `selection-keys` labels
the hints with the keys to type. The cell of a UI hint is its element.

An overlay property has the format `<mode>.overlay.<property>=<value>`. This section writes the
overlay properties without `overlay.`.

| Property               | Default | Description |
|------------------------|---------|-------------|
| `visible`              | `true`  | If `false`, the overlay does not show. The indicator and the zoom stay. |
| `exclude-from-capture` | `false` | If `true`, the overlay stays on the screen but does not show in screenshots and screen recordings. Windows and macOS only. |
| `z`                    | `0`     | The place of the overlay in the order of the indicator layers (see [Shape](#shape)). |

### Overlay types

```properties
ui-hint-mode.overlay.type=ui-vision
```

**`type`**: The hints that the overlay shows. Default: `grid`.

| Value | Hints |
|-------|-------|
| `grid` | A grid of cells over the area. |
| `position-history`, `<name>-position-history` | The saved positions of the [history](#position-history). |
| `ui-accessibility` | The UI elements that the accessibility API finds (see [Accessibility UI hints](#accessibility-ui-hints)). |
| `ui-vision` | The elements that a screen capture shows (see [Vision UI hints](#vision-ui-hints)). |
| `ui-ocr` | The text that a screen capture shows (see [OCR UI hints](#ocr-ui-hints)). |

A mode can have settings for each type. A branch on `type` shows the hints of that type, with the
settings of the mode for that type:

```properties
virtual-key.isgrid=released
ui-hint-mode.overlay.type=ui-vision | _{isgrid} -> grid
ui-hint-mode.overlay.vision-density=6
ui-hint-mode.overlay.grid-max-row-count=20
```

### Overlay area and grid

```properties
hint-mode.overlay.area=active-screen
hint-mode.overlay.area-center=active-screen-center
hint-mode.overlay.grid-cell-width=74
hint-mode.overlay.grid-cell-height=36
hint-mode.overlay.group-row-count=6
hint-mode.overlay.group-column-count=5
```

`area` sets the size of the area. `area-center` sets the point at its center.

**`area`**: Default: `active-screen`.

| Value | Area |
|-------|------|
| `active-screen` | The screen with the cursor. |
| `active-window` | The active window. On GNOME, it needs the [extension](../README.md#linux). |
| `all-screens` | Each screen, with one grid on each screen. `area-center` does not apply. |
| `last-selected-hint-cell` | The cell of the last selected hint, for [multi-level hints](#multi-level-hints). A mode switch forgets the cell, unless the new mode has this `area` or `zoom.center=last-selected-hint`. |
| `last-overlay-area` | The area of the overlay of the previous mode, when this mode started. It is the area that the [overlay commands](#overlay-commands) left, or the cells that the typed selection keys keep. |
| `target-cell` | The cell of the overlay that has the target, or the cell nearest to the target. Not for a `grid` overlay. |
| `target-character`, `target-word`, `target-line`, `target-paragraph`, `target-block` | That [object](#points-of-the-text) of the text at the target, in the last scan of a `ui-ocr` overlay. If the target is on no text, the nearest one. Not for a `grid` overlay. |

```properties
# Shrink a grid, then show a grid with labels in what stays of it.
screen-grid-mode.to.hint-mode=+h
hint-mode.overlay.area=last-overlay-area
hint-mode.overlay.selection-keys=selectionkey
```

**`area-width-percent`** / **`area-height-percent`**: Scale the area around `area-center`, more than
`0`, up to `100`. `0.5` gives half the width. A value more than `1` makes the area larger. Default:
`1`.

**`area-top-inset`** / **`area-bottom-inset`** / **`area-left-inset`** / **`area-right-inset`**:
Margins cut from the scaled area, in pixels at a 100% scale. A negative inset makes the area larger.
Default: `0`.

**`area-center`**: The point at the center of the area. The default depends on `area`.

| Value | Point | Default for |
|-------|-------|-------------|
| `active-screen-center` | The center of the screen with the cursor. | `active-screen` |
| `mouse` | The cursor. | |
| `target` | The [target](#target). | |
| `last-selected-hint` | The hotspot of the last selected hint. Before the first selection, the center of the screen with the cursor. | `last-selected-hint-cell` |
| `active-window-center` | The center of the active window. | `active-window` |
| `last-overlay-area-center` | The center of `last-overlay-area`. | `last-overlay-area` |

- You can use any `area-center` with any `area` except `all-screens`. `area=active-window` with
  `area-center=mouse` is a grid with the size of the window, at the cursor.
- With `mouse` or `target`, a grid follows that point.

**`grid-cell-width`** / **`grid-cell-height`**: The size of a cell, in pixels at a 100% scale.
Default: `73` / `36`.

- In an `active-window`, `last-overlay-area` or `last-selected-hint-cell` area, a cell covers the
  same content at each [zoom](#zoom-properties). The grid keeps its shape and its labels.
- In an `active-screen` or `all-screens` area, a zoom makes the cells larger: the grid has fewer
  cells.

**`grid-max-row-count`** / **`grid-max-column-count`**: The maximum number of rows and columns, from
`1` to `200`. Default: `200`.

**`grid-cell-sizing`**: How the grid gets its number of cells and their size. Default: `fixed`.

- `fixed`: the number of cells is the area divided by the cell size, at least 1, up to the maximum
  counts. The cells then stretch to fill the area. Exception: if a maximum count limits the grid, and
  the space that stays is at least one cell, the cells keep their size. The grid is then at the
  center of the area.
- `fit`: the grid has `grid-max-row-count` × `grid-max-column-count` cells, and the cells fill the
  area. `grid-cell-width` and `grid-cell-height` do not apply. Use it for a grid with a fixed shape,
  such as 3×3, on any screen.

**`group-row-count`** / **`group-column-count`**: A group has `group-row-count` ×
`group-column-count` cells. The grid is made of groups. Default: `1000000` / `1`, one group for
each column.

- The [prefix](#hint-prefix) of a label names the group of the hint. The rest of the label names
  the cell of the hint in its group.
- A grid with no more cells than selection keys gives each hint one key, with no prefix.
- Else, a label has two keys: one for the group and one for the cell. This needs no more groups
  than selection keys, and no more cells in a group than selection keys.
- With too many groups or cells for the selection keys, the labels are the shortest labels,
  without a prefix.
- The groups do not change the number of rows and columns of the grid.

**`grid-order`**: The order of the groups, and of the cells in each group, for labels with a
prefix. The first ones get the first keys. Default: `top-to-bottom`.

- `top-to-bottom`: in rows from the top. Each row goes from left to right.
- `left-to-right`: in columns from the left. Each column goes from top to bottom.

### Screen-specific values

Some overlay properties can have a different value on each screen. Use the screen as a precondition
of a [mutation](#mode-property-mutation):

```properties
# Larger cells on a 4K screen at 100%.
hint1-mode.overlay.grid-cell-width=74 | _{3840x2160-100%} -> 96
hint1-mode.overlay.grid-cell-height=41 | _{3840x2160-100%} -> 54
```

- These overlay properties can have a value for each screen: `selection-keys`, `grid-*`, `group-*`
  and the [Hint appearance](#hint-appearance) properties. Examples are `box-*`, `font-*` and
  `ui-element-box-*`. `box-center` cannot.
- A screen filter is a resolution (`3840x2160`), a scale (`150%`), or both (`3840x2160-150%`). A
  filter without a scale matches the resolution at each scale.
- The most specific filter that matches a screen gives the values: a resolution and a scale first,
  then a resolution, then a scale. A screen that no filter matches takes the default values.
- A property that a filter does not set takes the default value, not the value of a less specific
  filter.
- A space means "and", so two filters must be alternatives:
  `box-border-radius=1 | _{3840x2160-300% | 1366x768-100%} -> 3`.
- A length (a padding, a border thickness, a radius, a shadow blur or offset) is in pixels at a
  100% scale. The scale of the screen makes it larger, as it does a font size. To get an exact
  pixel count at one scale, divide: `box-border-thickness=1 | _{150%} -> 0.67` draws one pixel at
  150%.

On each other property, a screen filter is a
[built-in virtual key](combo-reference.md#built-in-virtual-keys), pressed while the active screen
matches it:

```properties
normal-mode.mouse.smooth-jump-velocity=30000 | _{300%} -> 20000
normal-mode.indicator.size=12 | ^{300%} -> 8 | _{300% leftshift} -> 24
normal-mode.press.left=_{3840x2160-300%} +f
```

`screen-alias.<name>` gives a name to a set of screen filters. The alias matches a screen that one of
its filters matches. An alias can name another alias:

```properties
screen-alias.largescreen=3840x2160-100% 3440x1440-100%
screen-alias.mediumscreen=3840x2160-150% 2560x1440-100%
screen-alias.smallscreen=1920x1080-125% 1366x768-100%
screen-alias.tunedscreen=largescreen mediumscreen smallscreen

hint1-mode.overlay.grid-cell-sizing=fit
hint1-mode.overlay.grid-max-column-count=25 | _{mediumscreen | largescreen} -> 40
hint1-mode.overlay.grid-max-row-count=30 | _{smallscreen} -> 20 | _{mediumscreen | largescreen} -> 40
```

### UI hints

UI hints are the `ui-accessibility`, `ui-vision` and `ui-ocr` types. They share these properties.

`area`, `area-width-percent`, `area-height-percent` and `area-center` set the area of the scan
(see [Overlay area and grid](#overlay-area-and-grid)):

```properties
# Hints only near the cursor.
ui-hint-mode.overlay.area-width-percent=0.33
ui-hint-mode.overlay.area-height-percent=0.33
ui-hint-mode.overlay.area-center=mouse
```

**`ui-order`**: The order of the elements. The first elements get the shortest labels. Default:
`top-to-bottom`.

- `top-to-bottom`, `bottom-to-top`: the elements are in rows from that edge. Each row goes from
  left to right.
- `left-to-right`, `right-to-left`: the elements are in columns from that edge. Each column goes
  from top to bottom.
- A value of [`area-center`](#overlay-area-and-grid): the elements nearest to that point come
  first.
- `random`: an order that looks random but does not change. The same elements always get the same
  labels.
- `reading`, for a [`ui-ocr`](#ocr-ui-hints) overlay only: the reading order of the text.

**`label-length`**: The length of the labels. It also applies to position history hints. Default:
`shortest`.

- `shortest`: the first elements get labels one key shorter than the others. The labels need the
  fewest key presses.
- `equal`: all the labels have the same length: the shortest length that gives each element a label.
  The first elements get the labels with the first keys. With the keys `a b c d`, the order is
  `aa ab ba bb ac ca bc cb cc ad`.

**`same-key-labels-first`**: If `true`, of the labels of one length, the labels whose keys are all
the same come first, as `aa` or `ttt`. It also applies to position history hints. Default:
`false`.

**`buffer-key-events-until-scan`**: If `true`, the keys that you press wait until a scan ends.
They wait during the first scan of a mode, and after a wheel event or a large change of the area.
They then run in order. If the scan finds nothing, the key presses are dropped. Default: `false`.

#### Scans

A UI hint overlay scans its area when its mode starts, unless the mode before it scanned the same
elements. A change of the screen does not start a new scan: the `scan` command does. A `ui-vision`
or `ui-ocr` scan can start less than 500 ms after a key or a click that the app gets. It then
waits until its area is still, at most 500 ms: the scan shows the key. Ctrl, Shift, Alt or Win
alone do not make it wait. It always waits for the end of an animation that the indicator shows, as
a click burst.
These [built-in virtual keys](combo-reference.md#built-in-virtual-keys) tell the state of the scan:

| Key | Pressed when |
|---|---|
| `isscanning` | A scan runs. |
| `isoverlayempty` | The first scan of the mode found no element, or failed. The mode shows no hint. |
| `isscanfailed` | A later scan found no element, or failed. The hints of the scan before stay. |
| `isscreensettled` | The area changed and is still again. This comes after a click, a key press that the app gets, a wheel event or a move of the overlay area. |
| `isoverlaystale` | A wheel event came, or a quarter or more of the area changed. It stays pressed until the next scan ends, or until the area is still with no change. |

```properties
# Leave the mode when it finds nothing.
ui-hint-mode.to.normal-mode=_{isoverlayempty}
# Scan again when the screen changed.
text-mode.scan=+isscreensettled
```

- On Windows and Linux, the clicks and the wheel events of the mouse count too. On macOS, only
  those of the commands count.
- In a `ui-ocr` overlay, the commands that scroll to reach a place scan by themselves. They are
  `nudge-wheel`, `wheel-to`, a nudge with `nudge-scrolls-at-last-cell`, and a cycle that scrolls
  to a saved position.

During a scan, `select`, `deselect` and `deselect-all` use the hints on the screen. They do nothing
during the first scan of a mode, or a scan after a wheel event or a large change of the area.
A later scan keeps the label of each element that is still at the same place, if the new labels
have it. The typed selection keys stay if a hint that starts with them keeps its label.

#### Element box

**`ui-element-box-*`**: The box of each element, behind its hint box. These properties are the same
as the `box-*` properties (see [Hint appearance](#hint-appearance)):

| Property                            | Default   |
|-------------------------------------|-----------|
| `ui-element-box-color`              | `#000000` |
| `ui-element-box-opacity`            | `0`       |
| `ui-element-box-border-thickness`   | `1`       |
| `ui-element-box-border-length`      | `10000`   |
| `ui-element-box-border-color`       | `#FFFFFF` |
| `ui-element-box-border-opacity`     | `0`       |
| `ui-element-box-border-radius`      | `0`       |
| `ui-element-box-horizontal-padding` | `0`       |
| `ui-element-box-vertical-padding`   | `0`       |
| `ui-element-box-shadow-*`           | The `box-shadow-*` defaults |

The box is the element, and its border is inside it. The paddings make the box larger than the
element. With paddings equal to the border thickness, the border goes around the element:

```properties
ui-hint-mode.overlay.ui-element-box-border-color=#2EA043
ui-hint-mode.overlay.ui-element-box-border-opacity=1
ui-hint-mode.overlay.ui-element-box-border-thickness=2
ui-hint-mode.overlay.ui-element-box-horizontal-padding=2
ui-hint-mode.overlay.ui-element-box-vertical-padding=2
```

### Accessibility UI hints

Accessibility UI hints are on the UI elements: buttons, links, text fields, checkboxes. On Windows,
UI Automation gives the elements. On macOS, the Accessibility API gives them, and mousemaster needs
the Accessibility permission. On Linux, AT-SPI gives them. On GNOME, these hints need the
[extension](../README.md#linux).

```properties
ui-hint-mode.overlay.type=ui-accessibility
ui-hint-mode.overlay.area=active-screen
ui-hint-mode.overlay.selection-keys=selectionkey
```

**`area`**: Where the scan finds the elements:

| Value | Area |
|-------|------|
| `active-screen` | Each visible window on the screen with the cursor. |
| `all-screens` | Each visible window on each screen. |
| `active-window` | The active window. On Windows, the area also has its popups: menus, lists, dialogs. |
| `last-selected-hint-cell` | The cell of the last selected hint. |
| `last-overlay-area` | The area of the overlay of the previous mode. |

- An `active-window` area that you scale, move or inset is scanned as an `active-screen` area:
  each visible window in the rectangle.
- A scan of more than one window takes more time. The hints show when the scan ends.
- On Linux, Chromium browsers and Electron apps give their elements only when you start them with
  `--force-renderer-accessibility`.

### Vision UI hints

Vision UI hints come from a screen capture, not from the accessibility API. The scan finds the
ink: the pixels that are different from their background. Ink that is close together gets one
hint. Vision UI hints also work on games, canvases and remote desktops. They do not know what an
element is.

```properties
ui-hint-mode.overlay.type=ui-vision
ui-hint-mode.overlay.area=active-screen
ui-hint-mode.overlay.vision-density=6
```

- The capture is the rectangle of the area, with what is on top of it. On Windows and macOS, the
  capture of an `active-window` area also has the open menus and popups that go past the window.
  It does not have them if you scale, move or inset the area.
- On macOS, the capture needs the Screen Recording permission. On KDE Plasma before 6.8, it needs
  a step of the [installation](../README.md#linux).

**`vision-density`**: How much the scan finds, from `1` to `8`. A higher value gives more hints,
on smaller things. Default: `6`.

- `1` ignores plain text. It finds the ink that has no gap: an icon, a filled button, a checkbox, a
  picture. It also finds what a border surrounds on all sides: a field, a button with a border.
- `2` to `7` find bounded regions: a button, a field, a panel. Each step accepts a smaller margin
  between the border of a region and its content.
- `8` adds the ink that no region holds, cut at its gaps.

A hint shows that something is drawn there, not that you can click it. Decrease the density when the
labels hide what you read. Increase it when something that you can click has no hint.

**`vision-min-size`**: The minimum size of an element, from `0` to `1000`, in pixels at a 100%
scale. An element narrower or shorter than this size gets no hint. Use it to ignore thin lines,
such as separators. Default: `0`.

### OCR UI hints

For built-in navigation and word labels, see [Vim mode](#vim-mode).
To make your own text hints, set `overlay.type=ui-ocr`.

The built-in OCR models read text from a screen capture, even if the app supplies no
accessibility text. They support Latin, Cyrillic, Greek, Chinese, Japanese, Korean, Arabic,
Hebrew and Thai.

```properties
text-hint-mode.overlay.type=ui-ocr
text-hint-mode.overlay.area=active-window
text-hint-mode.overlay.ocr-unit=word
```

| Property | Default | Description |
|----------|---------|-------------|
| `ocr-unit` | `word` | The [object of the text](#points-of-the-text) that gets a hint: `character`, `word`, `long-word`, `line` or `block`. |
| `ocr-language` | – | The language that the OCR engine reads, as a language tag: `fr-FR`, `ja`. Without it, the engine finds the script by itself. |
| `ocr-engine` | `accurate` | `accurate` or `fast`. The `fast` engine reads faster and gets fewer words right. Without an `ocr-language`, it can make errors on the lines in another script than most of the screen. |

- The capture rules of [vision UI hints](#vision-ui-hints) apply.
- A block is the words that are together on the screen, such as a column, a sidebar or a card.
- The reading order is block by block, then line by line.
- A gap between two lines of a block that has room for one line or more is empty lines. Each
  empty line is a cell.
- A switch between two `ui-ocr` modes with the same `area`, `ocr-language` and `ocr-engine` does
  not scan again. The hints come from the text of the last scan.

### The match

A `ui-ocr` overlay can find the matches of a [pattern](#patterns) in its text. Each part of the
text that the pattern finds is a match.

```properties
search-register.text=save as
search-pattern.register=search-register
search-mode.overlay.type=ui-ocr
search-mode.overlay.match-pattern=search-pattern
search-mode.overlay.filter=matches
```

| Property        | Default | Description |
|-----------------|---------|-------------|
| `match-pattern` | –       | The pattern whose matches the overlay finds. |
| `filter`        | `none`  | Which hints the overlay keeps. `none`: the hints of the `ocr-unit`. `matches`: one hint for each match, whatever the `ocr-unit`. |

- A match is in the text of one block. It can go across the lines of the block.
- The cell of the hint of a match is its characters on the line of its first character.
- `isnomatch` is pressed while the pattern has a text and no match in the text of the last scan.
  `ismatchpatternempty` is pressed while the mode has no text to match: no `match-pattern`, or a
  pattern with no text.
- `{matchcount}` and `{matchindex}` show the matches in an [indicator text](#text).

### The range

A `ui-ocr` overlay has a range of its text. The target is one end of the range. While
`range-enabled` is `true`, the other end stays where it is when the target moves.

```properties
visual-mode.overlay.type=ui-ocr
visual-mode.overlay.range-enabled=true
visual-mode.swap.range=+o
visual-mode.range-indicator.shape=rectangle
visual-mode.range-indicator.area=range
```

| Property | Default | Description |
|----------|---------|-------------|
| `range-enabled` | `false` | If `true`, the other end is where the target is when the value becomes `true`. If `false`, the range is the unit at the target. |
| `range-unit` | `character` | The range grows at its two ends to full units: `character`, `word`, `long-word`, `line`, `sentence`, `paragraph`, `gap` or `block` (see [Points of the text](#points-of-the-text)). |
| `range-end-included` | `true` | If `false`, the last unit of the range, in the order of the text, is not in the range. A range with its two ends on one character keeps that character. |
| `range-rectangle-enabled` | `false` | If `true`, the range is the rectangle around its two end characters. A rectangle does not take `range-unit`. |

| Command | Effect |
|---|---|
| `swap.range` | The target and the other end change places. |
| `swap.range-columns` | The target and the other end change their x coordinates. For a rectangle, this changes the corner of the target. |
| `move-range-to.<object>` | Makes an object of the text the range (see below). |
| `copy.range` | Copies the text of the range to the copy destination (see [Registers](#registers)). Without text in the range, it does nothing. |
| `copy.<unit>` | Copies the unit at the target, as `copy.range` does with that `range-unit`: `copy.word`. The range does not change. On a match, the unit is at the last character of the match. |
| `copy-pattern.range` | Copies the text of the range as a `regular-expression` that finds only this text. |
| `copy-word-pattern.range` | The same, with `\b` at each end that is a letter, a digit or `_`. The pattern then finds only whole words: `\bcat\b` does not find `cats`. |

- Without `range-enabled`, the two `swap` commands and `move-range-to` do nothing.
- In a copy, a line break separates two lines. Each line after the first starts at the left edge
  of its block: spaces give its indentation. With a `range-unit` of `line`, `paragraph`, `gap` or
  `block`, the first line does too, and the text ends with a line break.
- The copy of a rectangle has one line for each of its rows. A tab separates two columns of a
  table.
- A scroll can move a part of the range out of the area. The range keeps that part, and
  `copy.range` copies it with the rest.
- After a scan, the other end moves with the text. When a scan does not find the text of the
  target, the other end goes to the target. `israngelost` is then pressed until the next key
  event.

**`move-range-to.<object>`**: Makes an object of the text the range. The other end goes to the
first character of the object, and the target to its last one.

| Object | The range |
|---|---|
| `character`, `word`, `long-word`, `line`, `sentence`, `paragraph`, `gap`, `block` | The [object](#points-of-the-text) at the target. On a blank between two words, the word is the blank. |
| `parentheses`, `square-brackets`, `braces`, `angle-brackets` | The text in the nearest pair around the target. Out of a pair, the next pair of the line. |
| `double-quotes`, `single-quotes`, `backticks` | The text between two quotes of the line of the target. Out of quotes, the next pair after the target. |
| `tag` | The text between an XML tag and its end tag, in the block of the target. |
| `match` | The [match](#the-match) that has the target, or else the next match. |
| `previous-match` | The match that has the target, or else the match before. The target goes to its first character. |

- `<object>-outer` also takes what is around the object. For a word, a long word or a sentence,
  it is the blank after it. For a paragraph, it is the gap after it. If none is after, it is the
  one before. For brackets, quotes and a tag, it is the brackets, the quotes or the two tags.
- When the range has more than one character, the command can make it larger. It then adds an
  object or a match, or it takes more of the pair.
- With a [multiplier](#multiplier) n, the range gets n objects or n matches. A blank or a gap
  counts as one object. For brackets and a tag, the range is the n-th pair around.

### Hint selection

```properties
key-alias.selectionkey=a b c d e f g h i j k l m n o p q r s t u v w x y z
hint-mode.overlay.selection-keys=selectionkey
hint-mode.select=+selectionkey
hint-mode.deselect=backspace
hint-mode.to.normal-mode=+selectionkey
```

| Property | Default | Description |
|----------|---------|-------------|
| `selection-keys` | – | The keys that select the hints. Without selection keys, the hints have no labels, and `select`, `deselect` and `deselect-all` are errors. `none` gives no selection keys. |
| `eat-unused-selection-keys` | `true` | If `false`, a selection key that no hint uses can complete other combos. |
| `label-override` | – | A fixed label in each hint, in place of the keys of the hint. Give a key name: `plus` shows `+`. You still type the real keys. |
| `label-case` | `uppercase` | `uppercase`: the labels show each key in uppercase, and the keys `a` and `A` both show `A`. `exact`: each key keeps its case. |

A selection key can be a character that the active layout types with shift or altgr, as `A` or
`€` (see [key-list.md](key-list.md)). To type it in a label, press its key with those modifiers.

#### How the target follows the overlay

Set `target.follows` to one of these values. Default: `none`. A wheel action uses the mode in effect
when the scroll starts, including for `nudge-wheel`.

| Value | Where the target goes |
|---|---|
| `none` | No automatic move. |
| `overlay-center` | Center of the overlay when it appears or its area or hints change. |
| `next-match` / `previous-match` | Next / previous best [match](#the-match) when the overlay appears or matches change. |
| `text` | Follow the same [scanned text](#ocr-ui-hints) as it moves. |
| `wheel` | Keep the same screen position. If `nudge-wheel` falls short, move the remaining distance in the scroll direction. |
| `page` | After scrolling down / up, go to the start of the first / last line in the [viewport](#mouse-commands). |

`text`, `wheel` and `page` require `ui-ocr`. With `page`, a horizontal scroll follows the text.
If a `nudge-wheel` cannot scroll down, the target goes to the last line. If it cannot scroll up, the target stays put.

**`next-match` goes to the best match.** [Word starts](#word-starts) gives each match a score. With another
syntax, all scores are 0. Of the best matches, the target goes to the first one after a start point.

- The start point is where the target was when the mode opened. Without a match, the target goes back there.
- A `cycle-next` or `cycle-previous` of the `match-pattern` moves the start point. So when you type more text,
  the target stays on the match that you cycled to.

#### Hint commands

- **`select`**: The combo that selects a hint. To select while `leftshift` is pressed, use
  `hint-mode.select=_{none | leftshift} +selectionkey`.
- **`deselect`**: Removes the last typed selection key.
- **`deselect-all`**: Removes all the typed selection keys. A selected hint that leads to a mode
  with its own hints keeps the keys before its last key when its hints show again.
  `pick-mode.deselect-all=wait-0` removes them.
- **`to.<mode>`**: Switches to the mode after a selection: `hint-mode.to.normal-mode=+selectionkey`.
- **`move-to.<point>`** / **`move-target-to.<point>`**: Move the mouse or the target to a point:

| Point | Place |
|---|---|
| `target` (`move-to` only) | The [target](#target). |
| `mouse` (`move-target-to` only) | The cursor. |
| `last-selected-hint` | The [hotspot](#hotspots) of the last selected hint. |
| `overlay-center` | The center of the hints that the typed selection keys keep. |
| `first-hint` | The hotspot of the first hint that the typed selection keys keep, in the order of the hints. |
| `cell-center` | The center of the cell that the mouse or the target is in, or of the nearest cell. |
| `cell-top`, `cell-bottom`, `cell-left`, `cell-right` | The nearest point of a cell edge on that side of the mouse or the target. |
| `range-start`, `range-end` | The first and the last character of the [range](#the-range), in the order of the text. The range stays the same. |
| `next-saved-position`, `previous-saved-position` (`move-target-to` only) | The character of the next or the previous position of the [`saved-hints`](#saved-hints) history, in the order of the text. After the last one, the first one comes. |
| `change-start`, `change-end` (`move-target-to` only) | The start and the end of the change. The change is the text that the last scan shows in place of the text of the scan before it. When the text changed at more than one place, the change is the place nearest to the target. |
| A [point of the text](#points-of-the-text) (`move-target-to` only) | See below. |

With a wait, the mouse goes to a hint one second after the last key event, and the mode ends. The
hint is the first hint that the typed selection keys keep:

```properties
hint-mode.move-to.first-hint=wait-1000
hint-mode.to.normal-mode=+selectionkey | wait-1000
```

`selection-keys=none` with a mutation shows the labels only while a key is pressed:

```properties
virtual-key.labels=released
grid-mode.overlay.selection-keys=none | _{labels} -> selectionkey
```

### Points of the text

In a [`ui-ocr`](#ocr-ui-hints) overlay, `move-target-to.<point>` also takes the points of the
text. A point is the center of a character or of an empty line. The points start from the character
nearest to the target, and go across lines in the reading order. The name of each point has one
object of the text:

| Object | Text |
|--------|------|
| `character` | A letter with its combining marks, another character, the blank between two words of a line, or an empty line. |
| `word` | Letters, digits and `_`, or other characters that are not a blank. `foo.bar` has three words: `foo`, `.` and `bar`. An empty line is a word. |
| `long-word` | The characters between two blanks. `foo.bar` is one long word. An empty line is a long word. |
| `line` | The words of one row of a block, or an empty line. |
| `sentence` | The words up to a long word that ends with `.`, `!` or `?`, and `)`, `]`, `"` or `'` after them. A sentence does not go out of its block. An empty line is a sentence. |
| `paragraph` | The lines of a block between two gaps. |
| `gap` | The empty lines between two paragraphs of a block. |
| `block` | The words of a [block](#ocr-ui-hints), and its empty lines. |

| Point | Without a multiplier | With a [multiplier](#multiplier) n |
|-------|----------------------|------------------------------------|
| `next-<object>-start`, `next-<object>-end` | The nearest first or last character of an object, after the target. | The n-th one. |
| `previous-<object>-start`, `previous-<object>-end` | The nearest first or last character of an object, before the target. | The n-th one. |
| `next-character`, `previous-character` | The next or the previous character. | The n-th one. |
| `<object>-start`, `<object>-end` | The first or the last character of the object at the target. | Of the n-th object, where the object at the target is the first. |
| `<object>-middle` | The character at 50 percent of the columns of the object at the target. | At n percent. |
| `<object>-column` | The first character of the object at the target. | The character at column n of the object. |
| `first-<object>`, `last-<object>` | The first character of the first or the last object of the overlay. | Of the n-th object, or of the n-th object from the end. |
| `middle-<object>` | The first character of the object at 50 percent of the objects of the overlay. | At n percent. |
| `parentheses-outer-start`, `square-brackets-outer-start`, `braces-outer-start` | The `(`, the `[` or the `{` of the nearest pair around the target. | Of the n-th pair around the target. |
| `parentheses-outer-end`, `square-brackets-outer-end`, `braces-outer-end` | The `)`, the `]` or the `}` of the nearest pair around the target. | Of the n-th pair around the target. |
| `matching-bracket` | The bracket that pairs with the first bracket of the line from the target on: `()`, `[]`, `{}` or `<>`. | – |

- A character is its own start and end, so it has no `-start`, `-end`, `-middle` or `-column`.
- A `next-` point with fewer than n starts or ends after the target goes to the last character.
  A `previous-` point with fewer than n before the target goes to the first character.
- Any other point with fewer than n objects goes to the farthest one.
- A `line` point goes from the whole line of the target: from the middle of a line,
  `previous-line-start` goes to the line before.
- A column has the median width of the characters of the block. A wide character takes two
  columns. The columns of a line start at the left edge of its block.
- A point that finds no character does not move the target: `gap-start` outside a gap, or
  `first-gap` in a text with no gap.
- After `line-end`, `next-line-end` or `previous-line-end`, a vertical nudge by `cell` goes to
  the last cell of each line.

### Hotspots

The hotspot of a hint is the point where a selection of the hint puts the target. The box of a
hint stays where [`box-center`](#box) puts it, at the center of its cell by default.

```properties
hint-mode.hotspots.cell-x-percent=0.5 | _{ishotspotscentered} +leftarrow -> 0 \
    | +1 -> 0 | +2 -> 0.125 | +3 -> 0.25
hint-mode.nudge-hotspots.left=^{ishotspotscentered} +leftarrow
hint-mode.hotspots.nudge-distance=4 | _{leftctrl} -> 2
```

Here, the first press of `leftarrow` moves the hotspots to the left edges of their cells. The next
presses nudge them. A press of `3` moves them a quarter across.

| Property | Default | Description |
|----------|---------|-------------|
| `hotspots.cell-x-percent` | `0.5` | The place of the hotspot across its cell, from `0` to `1`. `1` is the last pixel of the cell. |
| `hotspots.cell-y-percent` | `0.5` | The place of the hotspot down its cell, from `0` to `1`. |

The speed and nudge properties of `hotspots` are in [Movement properties](#movement-properties).

- **`nudge-hotspots.<direction>`**: Moves the hotspots by `hotspots.nudge-distance`.
- **`start-move-hotspots.<direction>`** / **`stop-move-hotspots.<direction>`**: Start and stop a
  move of the hotspots, with the `hotspots` speed.
- In a `ui-ocr` overlay, with a percent other than `0.5`, the hotspot is the center of a
  character. It is the nearest character on the nearest line to that point.
- A hotspot can go out of its cell, but not out of the screen of its hint.
- A new `cell-x-percent` cancels the horizontal nudges and moves. A new `cell-y-percent` cancels the
  vertical ones.
- Two modes have the same overlay settings if they have the same values of `type`, `area`,
  `area-*`, `grid-*`, `group-row-count`, `group-column-count`, `ui-order`, `label-length`,
  `same-key-labels-first`, `vision-*`, `ocr-*` and `box-center`. A mode with the same overlay
  settings keeps the hotspots where the commands put them.
- `ishotspotscentered` is pressed while the hotspots are at the centers. `ishotspotsmoving` is
  pressed while they move.
- When the hotspots are not at the centers, the overlay draws the hotspot of each hint with the
  [`hotspot-box-*` and `hotspot-line-*`](#hotspot-box-and-line) properties. Their opacities are
  `0` by default: set them to show the hotspots.

### Hint appearance

Each color property takes a hex color, a [gradient](#gradients) or a color alias. An opacity is from
`0` to `1`.

```properties
hint-mode.overlay.box-opacity=0.4
hint-mode.overlay.font-size=18
```

#### Box

Outside a grid, the box of a hint is the background of its label: a hint without a label has no
box.

| Property | Default | Description |
|----------|---------|-------------|
| `box-center` | `cell-center` | Where the center of a box is. `cell-center`: the center of its cell. `next-character`, in a [`ui-ocr`](#ocr-ui-hints) overlay only: the character after the cell. The box then does not hide the text of its cell. |
| `box-color` | `#000000` | The fill of a hint box. |
| `box-opacity` | `0.3` | The opacity of the fill. |
| `box-border-thickness` | `1` | The thickness of the border. |
| `box-border-length` | `10000` | The border goes half this length from each corner of a box. A low value draws short marks at the corners. |
| `box-border-color` | `#FFFFFF` | The color of the border. |
| `box-border-opacity` | `0.4` | The opacity of the border. |
| `box-border-radius` | `0` | The radius of the corners, from `0` to `1000`. With a radius, each box has its full border: `box-framed` and `box-border-length` do not apply. |
| `box-framed` | `true` | If `false`, only the lines between the boxes show, with no frame around the grid. |
| `box-width-percent` / `box-height-percent` | `1` | The size of a box in its grid cell. Less than `1`, a box is at least the size of its label and padding: `0` fits each box to its label. Grid only. |
| `box-horizontal-padding` / `box-vertical-padding` | `0` | For a hint that is not in a grid, the space between the label and the edge of the box. In a grid, each box is larger than its cell by the padding on each side. |

#### Box shadow

| Property | Default | Description |
|----------|---------|-------------|
| `box-shadow-opacity` | `0` | The opacity of the shadow. `0` shows no shadow. |
| `box-shadow-blur-radius` | `10` | The blur radius, from `0` to `1000`. |
| `box-shadow-color` | `#000000` | The color of the shadow. |
| `box-shadow-stack-count` | `1` | How many times the shadow is drawn on itself, from `1` to `100`. |
| `box-shadow-horizontal-offset` / `box-shadow-vertical-offset` | `0` | The offset, from `-100` to `100`. |

#### Font

| Property | Default | Description |
|----------|---------|-------------|
| `font-name` | `Consolas` on Windows, `Menlo` on macOS, `Monospace` on Linux | The font of the labels. |
| `font-weight` | `normal` | `thin`, `extra-light`, `light`, `normal`, `medium`, `demi-bold`, `bold`, `extra-bold` or `black`. |
| `font-size` | `18` | The size, in points. |
| `font-color` | `#FFFFFF` | The color of the letters. |
| `font-opacity` | `1` | The opacity of the letters. |
| `font-spacing-percent` | `0.7` | The space between the letters: `0` is no space, `1` spreads the letters evenly across the box, `0.5` is a small space with alignment. For hints that are not in a grid, a value more than `0.5` acts as `0.5`. |
| `font-vertical-alignment` | `cap-height` | `baseline`, `middle` or `cap-height`. |
| `font-outline-thickness` | `0` | The thickness of the outline of the letters. |
| `font-outline-color` | `#000000` | The color of the outline. |
| `font-outline-opacity` | `0.5` | The opacity of the outline. |
| `font-shadow-opacity` | `1` | The opacity of the shadow of the letters. |
| `font-shadow-blur-radius` | `10` | The blur radius of the shadow, from `0` to `1000`. |
| `font-shadow-color` | `#FFFFFF` | The color of the shadow. |
| `font-shadow-stack-count` | `1` | How many times the shadow is drawn on itself, from `1` to `100`. |
| `font-shadow-horizontal-offset` / `font-shadow-vertical-offset` | `0` | The offset of the shadow, from `-100` to `100`. |

For the selected, focused, saved and prefix keys, see [Hint font states](#hint-font-states).

#### Background

The background is one box behind the hints. Behind a grid, it covers the screen, or the active
window with `area=active-window`. Behind UI hints, it covers the overlay area.

| Property | Default | Description |
|----------|---------|-------------|
| `background-color` | `#000000` | The color of the background. |
| `background-opacity` | `0` | The opacity. `0` shows no background. |
| `background-border-thickness` | `1` | The thickness of the border. The border is inside the edge of the background. It also shows without a background. |
| `background-border-color` | `#FFFFFF` | The color of the border. |
| `background-border-opacity` | `0` | The opacity of the border. `0` shows no border. |
| `background-border-radius` | `8` | The radius of the corners, from `0` to `1000`. |

#### Group box

The group box is a box around the hints of each [group](#overlay-area-and-grid). Grid only.

| Property | Default | Description |
|----------|---------|-------------|
| `group-box-enabled` | `false` | If `true`, the group boxes show. A mode that sets another `group-box-*` property, and not `group-box-enabled`, enables the group boxes. |
| `group-box-border-thickness` | `2` | The thickness of the border. |
| `group-box-border-length` | `10000` | The length of the border, as `box-border-length`. |
| `group-box-border-color` | `#FFD93D` | The color of the border. |
| `group-box-border-opacity` | `0.8` | The opacity of the border. |
| `group-box-framed` | `true` | If `false`, only the lines between the group boxes show, with no frame around the grid. |

A hint box draws no border where the group box draws one.

#### Hotspot box and line

The hotspot box shows the [hotspot](#hotspots) of a hint that is not at the center of its cell. The
hotspot line goes from the edge of the hint box to a hotspot that is out of the hint box.

| Property | Default |
|----------|---------|
| `hotspot-box-width` / `hotspot-box-height` | `8` |
| `hotspot-box-color` | `#000000` |
| `hotspot-box-opacity` | `0` |
| `hotspot-box-border-thickness` | `1` |
| `hotspot-box-border-color` | `#FFFFFF` |
| `hotspot-box-border-opacity` | `0` |
| `hotspot-box-border-radius` | `0` |
| `hotspot-box-shadow-*` | The `box-shadow-*` defaults |
| `hotspot-line-thickness` | `1` |
| `hotspot-line-color` | `#FFFFFF` |
| `hotspot-line-opacity` | `0` |
| `hotspot-line-shadow-*` | The `box-shadow-*` defaults |

A radius of half the size makes the hotspot box a dot.

The `saved-` box properties are in [Saved hints](#saved-hints). The transition and fade properties
are in [Transitions](#transitions).

### Gradients

A color can be a gradient: two or more colors with equal spaces between them. The colors blend in
the OkLab color space. An opacity applies to the whole gradient.

```properties
hint-mode.overlay.box-color=#FF0000 #FFA500 #FFFF00 #00FF00 #800080
hint-mode.overlay.background-color=across-screen per-pixel left-to-right #FF6B00 #FF006E
hint-mode.overlay.box-border-color=across-screen per-pixel center-to-edge #F97316 #3B82F6
```

Keywords can be anywhere among the colors, in any order:

- **Direction**: `top-to-bottom` (default), `bottom-to-top`, `left-to-right`, `right-to-left`, the
  four diagonals (`top-left-to-bottom-right` and the others), `center-to-corner`, `corner-to-center`,
  `center-to-edge` and `edge-to-center`. `center-to-corner` and `center-to-edge` go from the first
  color at the center to the last color at the corners or at the edges. `corner-to-center` and
  `edge-to-center` go the other way.
- **Span**: the area of one sweep of the gradient. From the smallest:
  - `across-box`: each box. The colors always blend inside the box.
  - `across-group`: each [group](#overlay-area-and-grid). The gradient repeats.
  - `across-all-hints`: the hints on the screen.
  - `across-area` (default): the area of `area`, also where there is no hint.
  - `across-screen` and `across-all-screens`.
- **Step**:
  - `per-hint` (default): each hint has one color, the color at its center.
  - `per-group`: each group has one color. It needs a span larger than a group: not
    `across-group` or `across-box`.
  - `per-pixel`: the colors blend inside each box, and continue into the next box.
- **`in-turn`**, in place of a direction: the colors do not blend. Each hint (with `per-hint`) or
  each group (with `per-group`) takes the next color, in the order of the hints. After the last
  color, the first color comes again. You cannot use `in-turn` with an `across-` keyword, with
  `per-pixel` or in an indicator color.

```properties
hint-mode.overlay.box-color=per-group in-turn #E06C75 #98C379 #61AFEF
```

- Hints without a grid (UI hints and position history hints) are in groups too. The hints with
  labels that differ only in the last key are one group. With the labels `a b c da db dc`, `a b c`
  is a group and `da db dc` is another.
- A label takes one font, outline and shadow color: the letters never blend.

`color-alias.<name>` gives a name to a color or a gradient. Each color property can use the name as
its value. A CSS property of a [text style sheet](#text) can use an alias with one color:

```properties
color-alias.accent=left-to-right #FF6B00 #FF006E
hint-mode.overlay.box-border-color=accent
```

### Decorations

Decorations are grids over the hints. They do not select. There are three levels, with the same
properties. Each property name starts with the level:

- `decoration-`: one grid over the whole hint grid, as one big cell.
- `subdecoration-`: a grid in each hint cell, such as a preview of the next level.
- `subsubdecoration-`: a grid in each subdecoration cell.

Grid only. You can use the three levels at the same time.

```properties
hint-mode.overlay.subdecoration-max-row-count=3
hint-mode.overlay.subdecoration-max-column-count=3
hint-mode.overlay.subdecoration-box-border-opacity=0.5
```

| Property | Default | Description |
|----------|---------|-------------|
| `<level>-max-row-count` / `<level>-max-column-count` | `1` | The number of rows and columns. |
| `<level>-label-keys` | `none` | The keys of the labels in the cells, or a key alias. Give at least 2 keys. The labels follow the rules of grid labels. |
| `<level>-label-override` | – | A fixed label in each cell. Give a key name: `plus` shows `+`. It replaces `label-keys`. |
| `<level>-label-case` | `uppercase` | The case of the labels in the cells: `uppercase` or `exact`, as `label-case` for the hints. |
| `<level>-box-color` / `<level>-box-opacity` | `#000000` / `0` | The fill of the cells. |
| `<level>-box-border-thickness` | `1` | The thickness of the lines. |
| `<level>-box-border-length` | `10000` | The length of the lines, as `box-border-length`. A low value draws short marks, such as a `+` at the center of a 2×2 decoration. |
| `<level>-box-border-color` / `<level>-box-border-opacity` | `#FFFFFF` / `1` | The color and the opacity of the lines. |
| `<level>-box-border-radius` | `0` | The radius of the corners. |
| `<level>-box-framed` | `false` | If `true`, the level draws its own frame. A decoration has the same size as its parent box, so its frame is on the border of the parent. |
| `<level>-box-horizontal-padding` / `<level>-box-vertical-padding` | `0` | Make each box larger than its cell, as `box-horizontal-padding` does for a hint box in a grid. |
| `<level>-font-*` | Size `10`, spacing `0`, shadow opacity `0`. The other defaults are the `font-*` defaults. | The font of the labels: `-font-name`, `-font-weight`, `-font-size`, `-font-color`, `-font-opacity`, `-font-spacing-percent`, `-font-vertical-alignment`, `-font-outline-*` and `-font-shadow-*`. |

A level with one row and one column shows only if it has label keys, a label override, a frame or a
fill.

```properties
# A frame around the grid, where the element box of a UI hint is.
refine-ui-hint-mode.overlay.box-framed=false
refine-ui-hint-mode.overlay.decoration-box-framed=true
refine-ui-hint-mode.overlay.decoration-box-border-radius=1
refine-ui-hint-mode.overlay.decoration-box-horizontal-padding=1
refine-ui-hint-mode.overlay.decoration-box-vertical-padding=1
```

### Hint prefix

The prefix of a label is its first keys, which all the hints of its [group](#overlay-area-and-grid)
share. For example, the prefix of `JKK` is `J` or `JK`, by the number of groups. Grid only.

- **`prefix-in-background`**: If `true`, the overlay shows the prefix of each group one time, in
  the background of the group. Default: `false`.
- The [group box](#group-box) draws a box around each group.
- A grid whose labels have no prefix (see [groups](#overlay-area-and-grid)) shows no prefix and no
  group box.

### Hint font states

Each key of a label has a state:

- **Focused**: the next key to type.
- **Selected**: a key that you typed.
- **Normal**: the other keys.

At the start, `J` of `JKK` is focused. After you type `J`, `J` is selected and the first `K` is
focused.

Each state has its own font properties:

| Keys | Properties | Fallback when not set |
|------|------------|-----------------------|
| Normal | `font-*` | – |
| Selected | `selected-font-*` | `font-*` |
| Focused | `focused-font-*` | `font-*` |
| Prefix, normal | `prefix-font-*` | `font-*` |
| Prefix, selected | `prefix-selected-font-*` | `prefix-font-*`, `selected-font-*`, `font-*` |
| Prefix, focused | `prefix-focused-font-*` | `prefix-font-*`, `focused-font-*`, `font-*` |
| [Saved hint](#saved-hints), all states | `saved-font-*` | `font-*` |
| Saved hint, prefix | – | `prefix-font-*`, `saved-font-*`, `font-*` |

- Each state has the properties of the [Font](#font) table, except `font-spacing-percent` and
  `font-vertical-alignment`. `prefix-font-spacing-percent` and `prefix-font-vertical-alignment`
  apply only to a prefix in the background.
- A [mutation](#mode-property-mutation) of a font property also changes the properties that fall
  back to it, if they are not set.

### Multi-level hints

The first level selects an area. The second level shows a smaller grid there:

```properties
key-alias.selectionkey=a b c d e f g h i j k l m n o p q r s t u v w x y z
hint1-mode.overlay.selection-keys=selectionkey
hint1-mode.to.hint2-mode=+selectionkey
# The mouse does not move after the first selection.
hint1-mode.mouse.follows=none

hint2-mode.overlay.area-center=last-selected-hint
hint2-mode.overlay.grid-max-row-count=3
hint2-mode.overlay.grid-max-column-count=8
hint2-mode.overlay.grid-cell-width=30
hint2-mode.overlay.grid-cell-height=20
hint2-mode.overlay.font-size=7
hint2-mode.overlay.selection-keys=selectionkey
hint2-mode.to.normal-mode=+selectionkey
```

### Overlay commands

These commands act on the overlay of the mode. The overlay area is the area of
the overlay, or the cells that the typed selection keys keep. An overlay without `selection-keys` has
no labels and selects nothing: it is a grid to shrink and to move.

```properties
grid-mode.overlay.grid-cell-sizing=fit
grid-mode.overlay.grid-max-row-count=2
grid-mode.overlay.grid-max-column-count=2
grid-mode.target.follows=overlay-center
# Keep the half of the grid in that direction.
grid-mode.shrink-overlay.up=+uparrow
# Move the grid to the area of the same size above it.
grid-mode.move-overlay-to.area-above=_{leftshift} +uparrow
# Move the target to the nearest cell edge above it.
grid-mode.move-target-to.cell-top=_{leftctrl} +uparrow
grid-mode.move-target-to.overlay-center=+space
grid-mode.start-move-target.up=_{leftalt} +uparrow
grid-mode.stop-move-target.up=-uparrow
grid-mode.nudge-target.up=_{leftalt leftshift} +uparrow
```

| Command | Effect |
|---|---|
| `shrink-overlay.<direction>` | Keeps the half of the overlay area on that side. |
| `move-overlay-to.<area>` | Moves the overlay area to `area-above`, `area-below`, `area-left` or `area-right`: the area of the same size next to it on that side. The center of the area stays on a screen. |
| `scan` | Scans the area of a [UI hint](#ui-hints) overlay again. The hints of the new scan replace the hints of the overlay. |
| `move-target-to.<point>` / `move-to.<point>` | See [Hint commands](#hint-commands). |
| `cycle-next.hint` / `cycle-previous.hint` | Move the target to the hotspot of the next or the previous hint. A grid has its hints row by row from the top, and UI hints are in their `ui-order`. |
| `cycle-next.<pattern>` / `cycle-previous.<pattern>` | Move the target to the next or the previous match of a [pattern](#patterns), in the text of the last scan. The hints of the overlay do not change. |
| `cycle-first.<pattern>` / `cycle-last.<pattern>` | Move the target to the first or the last match of a pattern. |
| `start-move-target.<direction>` / `stop-move-target.<direction>` | Start and stop a move of the target, with the `target` speed. `istargetmoving` is pressed while the target moves. |
| `nudge-target.<direction>` | Moves the target by `target.nudge-distance`. |
| `nudge-hotspots`, `start-move-hotspots`, `stop-move-hotspots` | See [Hotspots](#hotspots). |

- After the last hint or match, or before the first one, a cycle does not move the target, and
  `iscommandfailed` is pressed. With `cycle-wrap-enabled=true`, the cycle continues at the other
  end: `overlay.cycle-wrap-enabled` for the hints, and the property of the
  [pattern](#patterns) for the matches. Default: `false`.
- While the mouse follows the target, `start-move-target` and `nudge-target` move the mouse, with
  the `mouse` speed and `mouse.nudge-distance`.
- After `shrink-overlay` or `move-overlay-to`, the overlay shows what is in its new area. A
  grid puts its cells in it. UI hints scan it. Position history hints show the positions in it.
- A mode with the same overlay settings (see [Hotspots](#hotspots)) keeps the overlay area where
  the commands put it.
- `scan=-isoverlayareamoving wait-100` scans again 100 ms after the overlay area stops. With
  `area=active-window`, a switch to another window moves the area.

The name of a command tells what it moves:

| What moves | Jump to a place | Move by a distance | Start and stop a move |
|------------|-----------------|--------------------|-----------------------|
| The mouse | `move-to` | `nudge` | `start-move`, `stop-move` |
| The target | `move-target-to` | `nudge-target` | `start-move-target`, `stop-move-target` |
| The hotspots | – | `nudge-hotspots` | `start-move-hotspots`, `stop-move-hotspots` |
| The overlay area | `move-overlay-to`, `shrink-overlay` | – | – |
| The caret of a [field](#input-fields) | `move-caret-to` | – | – |
| The wheel | `wheel-to` | `nudge-wheel` | `start-wheel`, `stop-wheel` |

## App aliases

An app alias gives a name to one or more apps, by their executable names:

```properties
app-alias.browserapp=firefox.exe chrome.exe msedge.exe
```

- The names must match exactly, with the same uppercase and lowercase letters.
- On macOS and Linux, put a name that has a space in double quotes:
  `app-alias.settingsapp="System Settings"`. On Windows, write the name without its spaces.
- On Linux, the name of an app that is a script is the name of the script. The name of a Windows
  app in Wine is the name of its `.exe` file. On GNOME, a precondition with an app needs the
  [extension](../README.md#linux).
- On COSMIC, labwc, River and the other desktops that do not tell which process shows a window, the
  name is the app id of the window, for example `org.gnome.TextEditor`. The
  [Linux page](linux.md#what-each-desktop-supports) lists these desktops. Most apps give the name of
  their `.desktop` file, without `.desktop`.

A precondition can use the alias. `_{browserapp}` is true when one of the apps is the active app.
`^{browserapp}` is true when another app is the active app:

```properties
idle-mode.to.browser-mode=_{browserapp}
browser-mode.to.idle-mode=^{browserapp}
```

## Position history

A position history keeps positions of the [target](#target). While the mouse follows the target,
these are mouse positions. A hint mode can show the saved positions as hints.

```properties
position-history.max-count=16
normal-mode.save.position-history=+f1
normal-mode.clear.position-history=+f2
normal-mode.to.position-hint-mode=+p
position-hint-mode.overlay.type=position-history
position-hint-mode.overlay.selection-keys=selectionkey
```

The name of a history ends with `-position-history`, or is `position-history`. The history exists
when a mode or a [macro](#macros) has a command for it. Each command names its history.

| Property | Default | Description |
|----------|---------|-------------|
| `<history>.max-count` | `16` | The maximum number of positions, from `1` to `100`. When the history is full, a save removes the oldest position. |
| `<history>.isolation` | `none` | `none` keeps one list of positions. `active-app` keeps a separate list for each app. `combo-completing-key` keeps a separate list for each key that completes the combo of a command. |
| `<history>.follows` | `none` | `none` keeps each position at its point of the screen. `text` keeps it on its text: see [Positions that follow the text](#positions-that-follow-the-text). |
| `<history>.cycle-wrap-enabled` | `true` | `true` continues a cycle at the other end. `false` makes the history a list with an end. |
| `<history>.cycle-unsave-enabled` | `false` | `true` makes a cycle unsave the position that it goes to: each cycle goes to a new position. |

| Command | Effect |
|---|---|
| `save.<history>` | Saves the position of the target. If the target is on the hotspot of the last selected hint, the history also keeps that hint (see [Saved hints](#saved-hints)). |
| `save-hints.<history>` | Saves the hotspot of each hint that the mode shows, in the order of the hints. |
| `save-range.<history>` | Saves the part of each line of the [range](#the-range), from the first line. |
| `save-match-lines.<history>`, `save-no-match-lines.<history>` | Save the start of each line of the range that has a [match](#the-match) of the `match-pattern`, or that has none. Without `range-enabled`, they take the lines of all the text of the last scan. |
| `unsave.<history>` | Removes the saved position that the target is on. |
| `toggle-save.<history>` | Removes the saved position that the target is on. If the target is not on a saved position, saves the position. |
| `clear.<history>` | Removes all the positions. |
| `sort-in-reading-order.<history>` | Puts the positions in the reading order of the last scan (see [OCR UI hints](#ocr-ui-hints)). |
| `cycle-next.<history>` / `cycle-previous.<history>` | Move the target to the next or the previous saved position. |
| `cycle-first.<history>` / `cycle-last.<history>` | Move the target to the first or the last saved position. |

- Without a position to go to, a cycle does not move the target, and `iscommandfailed` is pressed.
- With `isolation=active-app`, the commands and the hints use the list of the active app.
  `max-count` applies to each list.
- With `isolation=combo-completing-key`, a command uses the list of the key that completes its
  combo. Only commands can use such a history: not `overlay.type`, `overlay.saved-hints`, the
  position of an indicator or the `is…empty` key below.
- With `cycle-wrap-enabled=false`, `cycle-previous` after a save first saves the place that the
  target leaves. `cycle-next` can then come back to it.
- If the history has no position, a built-in virtual key is pressed: `is`, the name of the history
  without its hyphens, then `empty`. `_{isdragpositionhistoryempty}` is true while
  `drag-position-history` is empty.

```properties
# Firefox, Chrome and Edge each keep their own 4 positions. F4 clears only those of the active app.
browser-position-history.isolation=active-app
browser-position-history.max-count=4
normal-mode.save.browser-position-history=_{browserapp} +f3
normal-mode.clear.browser-position-history=+f4
```

### Positions that follow the text

With `follows=text`, a position that is saved on a `ui-ocr` overlay belongs to its text.

```properties
# Alt+A saves a position under A. Right Alt+A goes back to its text, also after a scroll.
mark-position-history.max-count=1
mark-position-history.isolation=combo-completing-key
mark-position-history.follows=text
text-mode.save.mark-position-history=_{leftalt} +letter
text-mode.cycle-next.mark-position-history=_{rightalt} +letter
```

- Each scan measures how far the text moved, and the position moves with it. It can go out of the
  window.
- A cycle to a position out of the window scrolls back to it.
- A scroll of several screens with the mouse is not measured. The cycle then goes to the text
  only if it is on the screen.
- If the text is not found, the cycle fails: the target stays, and `iscommandfailed` is pressed.

### Position history hints

A hint mode with the history as its `overlay.type` shows one hint for each saved position, on the
screen of that position.

- `area` does not apply. `shrink-overlay` and `move-overlay-to` can limit the hints to an area.
- A selection of a hint moves the target to the position.
- If the history has no position, the mode saves the target first, so its hint shows.
- A mutation on `overlay.type` lets one mode show different histories:

  ```properties
  position-hint-mode.overlay.type=position-history | _{browserapp} -> browser-position-history
  ```

### Saved hints

An overlay can show which hints are saved. `saved-hints` names the position history that saves
them. The `saved-` properties style them:

```properties
ui-hint-mode.save.drag-position-history=+f5
ui-hint-mode.overlay.saved-hints=drag-position-history
ui-hint-mode.overlay.saved-box-color=#00FF00
ui-hint-mode.overlay.saved-box-opacity=0.5
ui-hint-mode.overlay.saved-ui-element-box-border-color=#00FF00
ui-hint-mode.overlay.saved-font-color=#000000
```

- A hint is saved if `save-hints` saved it, or if you saved a position of the history on its
  hotspot after you selected the hint.
- These properties replace the values of the box for a saved hint: `saved-box-color`,
  `saved-box-opacity`, `saved-box-border-color`, `saved-box-border-opacity` and the same four
  properties with `saved-ui-element-box-` and `saved-hotspot-box-`.
- The `saved-font-*` properties replace the font of all the keys of a saved hint (see
  [Hint font states](#hint-font-states)).
- A saved hint stays when the typed keys hide the other hints.

## Macros

A macro sends key presses and releases, and runs commands, when its combo completes:

```properties
<mode>.macro.<name>=<combo> -> <output>
```

| Output     | Meaning                                                             | Example     |
|------------|---------------------------------------------------------------------|-------------|
| `+key`     | Press the key. The OS gets it.                                      | `+leftctrl` |
| `-key`     | Release the key. The OS gets it.                                    | `-leftctrl` |
| `'text'`   | Type the text. The OS gets it.                                      | `'hello'`   |
| `#key`     | Press the key. The combos get it, as a key of the keyboard.         | `#rightalt` |
| `~key`     | Release the key. The combos get it, as a key of the keyboard.       | `~rightalt` |
| `wait-N`   | Wait N milliseconds.                                                | `wait-50`   |
| `settle-M` | Wait until the screen changes and is still again, at most M milliseconds. | `settle-900` |
| `key`      | Tap: `#key ~key`.                                                   | `rightalt`  |
| `key-N`    | Held tap: `#key wait-N ~key`.                                       | `j-300`     |
| `@command` | Run the command. Write it as in a property, without the mode name.  | `@exit`     |

```properties
# v sends ctrl+v.
normal-mode.macro.paste=+v -> +leftctrl +v -v -leftctrl
# win+f1 opens notepad once the run dialog shows.
idle-mode.macro.notepad=_{leftwin} +f1 -> +leftwin +r -r -leftwin settle-900 'notepad' +enter -enter
# f12 taps c, then k. In neo-mousekeys-ijkl, c shows the screen hints, and k selects screen 2.
normal-mode.macro.selectsecondscreen=+f12 -> c k
# f9 clicks, then sends ctrl+v.
normal-mode.macro.clickpaste=+f9 -> @press.left @release.left +leftctrl +v -v -leftctrl
```

- On Windows and macOS, `'text'` types any character. On Linux, it types with the keys of the active
  [keyboard layout](#keyboard-layout), and leaves out a character that they do not type.
- The OS gets a `#key` or a `~key` when no combo eats it.
- A key that `+key` presses repeats until its release, as a held key does.
- A macro runs its moves in order. A move waits for the command before it to end: a
  `nudge-wheel`, a `wheel-to` or a `scan`, for example. A `start-` command runs until its stop:
  the next move does not wait for it.
- A key or a command of the output runs in the mode that is current when the macro reaches it.
  After `@to.hint-mode`, the combos of `hint-mode` get the next keys.
- A command that reads the key, as `select` does, gets the key that completed the combo of the
  macro.
- A macro runs the commands and the virtual keys at its start as soon as its combo completes. If
  the same combo also switches the mode, they run first, then the mode switches.
- A macro that sends keys to the OS waits for the previous one to end.
- When a command of a macro fails, the macro stops, and it releases the keys that it pressed.
  [`iscommandfailed`](combo-reference.md#built-in-virtual-keys) is then pressed.
- For the full output syntax, see [combo-reference.md](combo-reference.md#macro-output-syntax).

`stop.macros` stops the macros that run and the macros that wait for their turn. It releases the
keys that they pressed:

```properties
normal-mode.stop.macros=+esc
```

## Virtual keys

A virtual key is a key that only mousemaster knows. Declare it with its start state, `pressed` or
`released`:

```properties
virtual-key.drilling=released
```

- No keyboard can press a virtual key, and the OS never gets it. A macro presses and releases it with
  `#` and `~`. On a virtual key, `+` and `-` do the same as `#` and `~`.
- A combo, a precondition and a [mutation](#mode-property-mutation) can use it as a key.
- A virtual key keeps its state after a mode switch. A configuration reload returns it to its start
  state.
- A key name that is not declared and is not a real key is an error when the configuration loads.

```properties
# drilling is pressed while the macro runs. The overlay hides while drilling is pressed.
virtual-key.drilling=released
grid-mode.macro.drill=+g -> #drilling k k ~drilling
grid-mode.overlay.visible=true | _{drilling} -> false
```

For more, see [virtual keys](combo-reference.md#virtual-keys).

## Registers

A register holds text. Its name ends in `-register`. Use it as a [search pattern](#patterns),
an input field, a copy destination, a paste source or a [recording](#record-and-play).
Set its initial text with `text`.

```properties
search-register.text=save as
```

### Input fields

A field lets you edit a register with the keyboard. In this example, press `F1` to search the
active window. Type a word and press `Enter` to move the mouse to the next match. Press
`Enter` again to continue, `↑` to recall a search with the same prefix, or `Esc` to exit.

```properties
idle-mode.to.search-mode=+f1
search-mode.to.idle-mode=+esc
search-mode.overlay.type=ui-ocr
search-mode.overlay.area=active-window
search-mode.overlay.visible=false
search-mode.mouse.follows=target
search-mode.indicator.shape=rectangle
search-mode.indicator.position=active-window-bottom-left
search-mode.indicator.text=Find {fieldtext}
search-pattern.register=search-register
search-pattern.cell-x-percent=0
search-pattern.cycle-wrap-enabled=true
search-mode.field-register=search-register
search-mode.clear.field=+isenteringmode
search-mode.write.field=+characterkey
search-mode.delete-field-to.previous-character=+backspace
search-mode.cycle-next.search-pattern=+enter
search-mode.save.search-field-history=+enter
search-mode.cycle-previous-completion.search-field-history=+uparrow
```

The field and the pattern share `search-register`. Each [typing key](combo-reference.md#the-press-of-a-key-that-types-characterkey)
edits the query. `{fieldtext}` shows it in the indicator. `Enter` saves it in the
[field history](#field-history). Reopening the mode clears the field and keeps the history.

To select text, hold Shift while moving the caret. These extra lines keep the other end
of the selection in place while you hold Shift.

```properties
key-alias.shift=leftshift rightshift
search-mode.move-caret-to.previous-character=+leftarrow
search-mode.move-caret-to.next-character=+rightarrow
search-mode.field-range-enabled=false | _{shift} -> true
```

| Property | Default | Description |
|---|---|---|
| `field-register` | – | The register that the field commands of the mode change. Without it, the field commands do nothing. It cannot be `clipboard-register`. |
| `field-range-enabled` | `false` | If `true`, the other end of the range stays where it is when the caret moves. If `false`, it moves with the caret. |
| `field-caret-text` | – | A text that shows at the caret, as `"` while a key waits for its next key. It is not in the text of the field. |
| `field-syntax` | `text` | `text`, or `macro-output`: the output of a [macro](#macros). While the text is not empty and does not have that syntax, `isfieldinvalid` is pressed, and `{fielderror}` in an [indicator text](#text) shows why. |

| Field command | Effect |
|---|---|
| `write.field` | Writes the character that the key types at the caret. The character replaces the range. |
| `move-caret-to.<point>` | Moves the caret to a [point of the text](#points-of-the-text) in the field. The points are `next-character`, `previous-character`, and the `-start` and `-end` points of `word`, `long-word`, `sentence` and `line`. The field is one line: `line-start` and `line-end` are the start and the end of the text. |
| `move-field-range-to.all` | Makes all the text the range, with the caret at the end. |
| `delete-field-to.<point>` | Removes the text between the caret and a point of `move-caret-to`. With a range, removes the range only. |
| `clear.field` | Removes all the text. |
| `copy.field` | Copies the range to the copy destination. Without a range, copies all the text. An empty text is not copied. |
| `cut.field` | Does `copy.field`, then removes the text that it copied. |
| `paste.field` | Writes the text of the paste source at the caret. The text replaces the range. A line break at the end of the text is left out, and each other line break becomes a space. |
| `complete.field` | Does `paste.field`, without the start of the text that the word before the range already has. With `fo` before the caret, a paste source of `foobar` writes `obar`. |
| `undo.field`, `redo.field` | Go one step back or forward in the changes of the text. The writes that come one after the other are one step. The field keeps its last 100 steps. |
| `open.<register>` | Puts the text of the register into the field, in place of its text, with the caret at the end. |
| `save.<register>` | Puts the text of the field into the register. An empty text is not saved. |

- `{fieldtext}` in an [indicator text](#text) shows the text of the field. The field is in
  `<span class=field>`, the range in `<span class=range>`, and the character after the caret in
  `<span id=caret>`. The style sheet gives the look: `#caret { background-color: #C0CAF5; }`.
- `isfieldempty` is pressed while the text of the field is empty:
  `search-mode.to.idle-mode=_{isfieldempty} +backspace` leaves the mode on Backspace in an empty
  field.
- On one key, the field commands run after the hint selection, and before the other commands. A
  key that writes and runs `cycle-next.<pattern>` goes to a match of the new text.
- While the overlay matches the register of the field, a change of the text builds the hints again
  from the text of the last scan.

#### Copy and paste

| Command | Effect |
|---|---|
| `set-copy-destination-to.<register>` | `copy.field`, `cut.field`, `copy.<register>`, [`copy.range`](#the-range) and `copy.<unit>` put their text into this register. At the start, the copy destination is `clipboard-register`: the clipboard. |
| `set-paste-source-to.<register>` | `paste.field`, `complete.field` and the replace commands take their text from this register. At the start, the paste source is `clipboard-register`. |
| `copy.<register>` | Copies the text of the register to the copy destination. |

- On one key, these two `set-` commands run before the field commands:
  `set-copy-destination-to.search-register=+enter` and `copy.field=+enter` copy the field into
  `search-register`.
- `isclipboardlines` is pressed while the text of the clipboard ends with a line break, as the
  text that `copy.range` copies with a `range-unit` of `line`. A macro that pastes with the keys
  of the app can then put the text on a line of its own.

#### Change the text of a register

Each of these commands takes a register: `uppercase.<register>`.

| Command | Effect on the text of the register |
|---|---|
| `uppercase`, `lowercase`, `toggle-case`, `rot13` | Change the letters: capitals, small letters, the other case, or each Latin letter 13 letters further in the alphabet. |
| `increment-number`, `decrement-number` | Add the [multiplier](#multiplier), or 1, to the first number of each line, or subtract it. A number is decimal, or hexadecimal after `0x` and binary after `0b`. |
| `increment-number-sequence`, `decrement-number-sequence` | The same, but the n-th line with a number gets n times the multiplier, or n. |
| `join`, `join-without-space` | Make the lines one line. `join` takes the blanks off the start of each line after the first, and puts one space before it. |
| `indent`, `unindent` | Add one indent to the start of each line that is not empty, or take one away. The multiplier gives the number of indents. |
| `retab`, `retab-all-blanks` | Write each run of blanks that holds a tab again with `overlay.indent-character`. `retab-all-blanks` also writes again the runs of two spaces or more. |
| `end-with-line-break` | Add a line break at the end of the text, if it has none. |
| `format` | Join the lines of each paragraph, then break them at blanks to fit `overlay.text-width` columns. An empty line ends a paragraph. |
| `match-indent` | Put the lines of the paste source in place of the text, with the indent of the first line of the text. |
| `sort-lines` | Sort the lines, with the `overlay.sort-*` properties. |
| `replace-matches`, `replace-first-match-of-each-line` | Replace each match of the `overlay.match-pattern`, or the first match of each line, with the text of the paste source. The replacement has the syntax of java.util.regex: `$1` is the text of the first group of the match, and `$0` the match. |
| `replace-characters` | Put the text of the paste source in place of each character, except line breaks. |

| Property | Default | Description |
|---|---|---|
| `overlay.indent-character` | `tab` | The character of an indent: `tab` or `space`. |
| `overlay.indent-length` | `1` | The number of tabs or spaces in one indent. |
| `overlay.text-width` | `79` | The most columns in a line after `format`. |
| `overlay.sort-key` | `text` | `text`, or `number`: the first number of each line. |
| `overlay.sort-case` | `exact` | `exact` or `ignore`. |
| `overlay.sort-unique` | `false` | If `true`, the sort keeps the first of each run of equal lines. |
| `overlay.sort-order` | `ascending` | `ascending` or `descending`. |

- These commands fail when they find nothing to change: a number command without a number, a join
  with one line, a replace without a match.
- With `clipboard-register`, these commands change the text that another app copies after the
  last command that copies into the clipboard. They wait for that text one second at most, and
  fail without it. A macro runs a copy command, such as `copy.range`, then the copy keys of the
  app, the command and the paste keys.

#### Type a word, then its label

A jump to a word of the screen takes a few keys: you type the start of the word, then the label
of its hint. The same letters write into the field and select a hint:

```properties
jump-pattern.register=jump-register
jump-mode.overlay.type=ui-ocr
jump-mode.overlay.match-pattern=jump-pattern
jump-mode.overlay.filter=matches
jump-mode.overlay.selection-keys=a s d f g h j k l
jump-mode.field-register=jump-register
jump-mode.clear.field=+isenteringmode
jump-mode.write.field=+characterkey
```

- A key selects if it is the next key of a label. Else it writes into the field, and its other
  commands do not run.
- The labels never take a letter that you type for the word: no label starts with a character
  that comes right after a match. If the register has `ba`, which matches `bad` and `bag`, no
  label starts with `d` or `g`.

### Field history

A field history stores previous entries. Use [the search example](#input-fields) to recall
them with `↑`. Add this line to go forward through the same completions.

```properties
search-mode.cycle-next-completion.search-field-history=+downarrow
```

Name the history `field-history` or end its name with `-field-history`.
Set `max-count` as for a [position history](#position-history). Use `isolation=none` to share
entries or `active-app` for separate lists per app. For `search-field-history`,
`issearchfieldhistoryempty` is pressed while the list is empty.

| Command | Effect |
|---|---|
| `save.<history>` | Save the field text as the newest entry. Move duplicates to the end. Ignore empty text. |
| `unsave.<history>` | Remove the entry that matches the field text. |
| `toggle-save.<history>` | Remove the entry if present, otherwise save it. |
| `clear.<history>` | Remove all entries. |
| `cycle-previous.<history>` / `cycle-next.<history>` | Recall an older / newer entry. Put the caret at the end. |
| `cycle-previous-completion.<history>` / `cycle-next-completion.<history>` | Recall only entries that start with the original field text. |

The cycle runs from oldest to newest, includes the original field text and wraps.
From the original text, `cycle-previous` recalls the newest entry.
`undo.field` reverses a recall in one step. Editing a recalled entry starts a new cycle
and leaves the saved entry unchanged.

### Record and play

Record keystrokes in a register. Play them through your bindings, or
[edit them in a field](#input-fields) as [macro output](combo-reference.md#macro-output-syntax).

```properties
key-alias.slot=f6 f7
my-register.isolation=combo-completing-key
idle-mode.start-recording.my-register=_{leftctrl} +slot
idle-mode.stop-recording.my-register=_{isrecording} +f8
idle-mode.play.my-register=^{leftctrl} +slot
idle-mode.replay.my-register=+f9
```

1. Press **Left Ctrl+F6**, release both keys and type the keys to record. They still run.
2. Press **F8** to stop. Press **F6** to play. Use **F7** the same way for a second recording.
3. Press **F9** to repeat the last playback. **Press any key during playback to stop it.**
   That key does nothing else.

| Command | Effect |
|---|---|
| `start-recording.<register>` | Start a recording of the register. A recording of the same register stops and saves first. The recordings of the other registers go on. |
| `stop-recording.<register>` | Save this recording. An empty recording leaves the old one intact. After a start with a [multiplier](#multiplier), the recorded keys run again now. |
| `cancel-recording.<register>` | Stop this recording without saving: the register keeps its text, and the recorded keys do not run again. |
| `play.<register>` | Run the register’s current text as a macro. With a [multiplier](#multiplier) of 3, it plays three times. Empty or invalid text does nothing. |
| `replay.<register>` | Play the current text for the same key again. Works only if the last `play` used this register. |
| `type.<register>` | Type the register’s text, as from the keyboard. Each character is the key that types it on the active keyboard layout, and it goes through the combos. A text with a character that no key types does nothing. It runs as a play: a key stops it. |

By default, `<register>.isolation=none` gives the register one value.
You can supply a macro in the configuration, for example `my-register.text=@nudge-target.down`.

With `isolation=combo-completing-key`, the final key of the combo selects a separate value.
In the example, Left Ctrl+F6 writes to F6. This register cannot have a `text` property or
serve as a field, pattern source, copy destination or paste source. To edit one recording,
use `open.<register>` and `save.<register>` in a separate field. Set `field-syntax=macro-output`
to show syntax errors with `{fielderror}`. Guard the save combo with `^{isfieldinvalid}`.

**What gets recorded**

- The keys that you press between start and stop. The key events that start and stop this
  recording stay out of it.
- A release counts only if the recording includes the press. A key that
  is still down at the end gets a release.
- `#j` presses J, `~j` releases it, `j` taps it and `j-80` holds it for 80 ms.

**Waits**

A recording keeps only the waits that change something. For example, it keeps a wait while a
macro, a move or a scan runs, or while a combo waits for a duration to pass.

After a key changes the screen, the recording writes
[`settle-M`](combo-reference.md#wait-in-output) in place of the wait. The play then waits until
the screen is still again, at most M ms. When the screen changed again after a still screen, the
recording writes `settle-N-M`: the play waits at least N ms.

On Windows, while the recording watches the screen, the indicator and the overlay do not show in
screenshots and screen recordings.

| Property | Default | Description |
|---|---|---|
| `<mode>.keep-idle-waits-in-recording` | `false` | If `true`, a recording that starts in that mode keeps each wait as you made it. |
| `<register>.keep-settles-in-recording` | `true` | If `false`, the recordings of that register write no `settle-M`: they do not watch the screen. |

**Playback** waits for you to release all keys. It also waits for scans before sending
the next key. A recorded shortcut runs the binding active at playback time.

Use `isrecording`, `is<register>recording`, `isplaying`, `is<register>playing` and `isplaystopped` in
[conditions](combo-reference.md#built-in-virtual-keys). Each register records on its own: the
[vim mode](vim-mode.md) records the last insert for `.` while a `q` recording runs.
An [indicator](#text) can show `{recordingkey}` or `{playkey}` for per-key recordings,
and `{playpercent}` for elapsed playback time as a percentage. With per-key texts,
`{openedtextkey}` shows the key of the text that `open.<register>` put into the field.

## Patterns

A `-pattern` searches the last [OCR scan](#ocr-ui-hints) for text from a [register](#registers).
This example binds `n` to the next lowercase `x` on the current line.

```properties
character-register.text=x
character-pattern.register=character-register
character-pattern.case=exact
character-pattern.area=target-line
line-mode.cycle-next.character-pattern=+n
```

| Property | Default | Description |
|----------|---------|-------------|
| `register` | – | Source of the search text. An empty register gives no matches. It cannot be `clipboard-register`. |
| `syntax` | `literal` | Use plain text (`literal`), a Java `regular-expression` or [`word-starts`](#word-starts). |
| `case` | `exact-if-uppercase` | `exact`: each character matches only itself. `ignore`: each character matches itself in each case. `exact-if-uppercase`: `exact` if the text has an uppercase letter, else `ignore`. |
| `area` | – | Where the matches are. The values of the overlay `area`: `target-line` keeps the matches whose center is on the line of the target. Without an area, the matches are in all the text of the last scan. |
| `cell-x-percent` | `0.5` | Where a cycle puts the target across the cell of a match, from `0` to `1`. `0` is the start of the match. |
| `cell-y-percent` | `0.5` | Where a cycle puts the target down the cell of a match, from `0` to `1`. |
| `cell-character-offset` | `0` | The target goes this number of [characters](#points-of-the-text) after the first character of the match. A negative number counts back: `-1` puts the target on the character before the match. |
| `cycle-move-required` | `true` | If `true`, a cycle must move the target to another character. When the match of the cycle would keep the target on its character, the cycle takes the next match. |
| `cycle-wrap-enabled` | `false` | If `true`, the match after the last one is the first one, and the match before the first one is the last one. |

- With `case=exact-if-uppercase`, a text of lowercase ASCII letters also finds letters with
  diacritics and other spellings. `e` finds `é`, `o` finds `ø` and `strasse` finds `Straße`.
- Invalid regular expressions and searches that exceed the 50 ms time limit give no matches.
- In a regular expression, `^` and `$` match at the start and the end of each line, and `\s+`
  also matches a line break. `\w`, `\d`, `\s` and `\b` take the letters and the digits of all
  languages. An escaped class such as `\S` does not force exact case.

Use `<pattern>=<other pattern>` to inherit settings. Override only what changes.

```properties
before-character-pattern=character-pattern
before-character-pattern.cell-character-offset=-1
```

Use `cycle-next.<pattern>`, `cycle-previous.<pattern>`, `cycle-first.<pattern>` or
`cycle-last.<pattern>` to move between matches. Set [`overlay.match-pattern`](#the-match) to show them.

### word-starts

[Vim mode](vim-mode.md#search) uses `syntax=word-starts` for `/` and `?` by default.
For a custom pattern, set it explicitly.

```properties
search-pattern.register=search-register
search-pattern.syntax=word-starts
```

| Query | Rule | Example |
|---|---|---|
| `fs` | Match consecutive letters anywhere or fragments at word starts, in order. | Finds `offset`, `File System`, `fileSize` and `font-size`. Skips `files`. |
| `namef` | In a split match, the first fragment can start inside a word if it has at least three characters. | Finds `username field`. `naf` fails. |
| `user name` | A space requires a later word start. | Finds `user_name` and `UserName`. |
| `user*name` | `*` lets the next fragment start anywhere. | Also finds `username`. |

**Word starts** include the first letter after a separator, a capital after a noncapital,
the last capital before a lowercase letter (`C` in `URLConnection`), each digit and each ideograph.

- With `case=exact-if-uppercase`, one capital makes the whole query case-sensitive.
  With `case=ignore` and a mixed-case query, a capital after the first letter can start a
  fragment only at a capital or a word start. `file*Size` finds `file_size` but skips `fileresize`.
- A line break acts like a space. A match can skip up to two words across it.
  Both `lw` and `last word` find `last of the` followed by `word` on the next line.
  Punctuation does not count as a skipped word. An empty line stops the match.
- A query of only spaces finds nothing. Over 100 characters, the query matches literally,
  except that spaces can still match line breaks.

**Which match wins?** Single-line matches take priority over overlapping matches across lines.
Use the earliest end. For ties, prefer the latest word start, then the latest other start.
In `show status bar`, `sb` matches `status b`.

**Score** determines the first target for `next-match` and `previous-match`.
Matches at word starts score much higher. Matching capitals also help. Each fragment and skipped
word reduces the score. Position on the line has no effect. For `fs`, `File System` beats `offset`.

## Console window, exit and restart

```properties
hide-console=true
```

- **`hide-console`**: If `true`, the console window is hidden. Windows only. Default: `false`.
- Without the console, you do not see the errors and the logs. `logging.to-file=true` writes them to
  a file (see [Logging](#logging)).
- **`exit`**: Stops mousemaster: `normal-mode.exit=+leftctrl +leftalt +q`. On Windows, you can also
  stop mousemaster in the Task Manager, or with `taskkill /F /IM mousemaster.exe`.
- **`restart`**: Restarts mousemaster with the same arguments:
  `normal-mode.restart=+leftctrl +leftalt +r`.

## Logging

```properties
logging.level=INFO
logging.key-redaction=pseudonymize
logging.to-file=true
log-last-key-events-on-exit=true
```

| Property | Default | Description |
|----------|---------|-------------|
| `logging.level` | `DEBUG` | `ERROR`, `WARN`, `INFO`, `DEBUG` or `TRACE`. `DEBUG` and `TRACE` log more, and can make mousemaster slower. |
| `logging.key-redaction` | `none` | How the log shows a key that types a character (see below). |
| `logging.to-file` | `false` | If `true`, the log also goes to `mousemaster.log`, in the working directory. |
| `log-last-key-events-on-exit` | `false` | If `true`, the last key events are logged when mousemaster stops (see below). |

**`logging.key-redaction`**:

- `none`: the name of the key.
- `pseudonymize`: a name such as `key#1`. The name stays the same until the configuration loads
  again, so a press and its release have the same name.
- `anonymize`: `<redacted>` for all keys.
- A key that types no character, such as a modifier, an arrow or a function key, always shows its
  name.

**`log-last-key-events-on-exit`**:

- They are the key events of the last 15 seconds, and at least the last 128 events.
- The format is the combo syntax, with the milliseconds between the events:
  `[+a-377 -a-32 #leftwin]`. `+` is a press that a combo ate. `#` is a press that the OS also
  got.
- On Windows, they are also logged when a stuck key is found.

## Keyboard layout

On Windows, the active layout is the keyboard layout of the active window. On macOS, it is the
selected input source. On Linux, it is the layout that the desktop uses.
`forced-active-keyboard-layout` replaces it:

```properties
forced-active-keyboard-layout=us-dvorak
```

The layout names are `de-qwertz`, `es-qwerty`, `fr-azerty`, `it-qwerty`, `jp-kana-ansi`,
`jp-kana-jis`, `pt-qwerty-abnt2`, `ru-jcuken`, `sv-qwerty`, `uk-qwerty`, `us-dvorak`, `us-halmak`,
`us-qwerty` and `zh-qwerty-pinyin`. A layout can also be a Windows keyboard layout identifier, such
as `00000409`.

On macOS, ten names are macOS layouts, with the identifier and the name of the layout in the Unicode
CLDR 43. The other names stay Windows layouts.

| Name              | macOS layout                            |
|-------------------|-----------------------------------------|
| `de-qwertz`       | `de-t-k0-osx` (German)                  |
| `es-qwerty`       | `es-t-k0-osx-extended` (Spanish - ISO)  |
| `fr-azerty`       | `fr-t-k0-osx-qwerty` (French-PC)        |
| `it-qwerty`       | `it-t-k0-osx-extended` (Italian - Pro)  |
| `pt-qwerty-abnt2` | `pt-t-k0-osx-extended` (Brazilian-ABNT2) |
| `ru-jcuken`       | `ru-t-k0-osx-extended` (RussianWin)     |
| `sv-qwerty`       | `sv-t-k0-osx` (Swedish)                 |
| `uk-qwerty`       | `en-GB-t-k0-osx` (British)              |
| `us-dvorak`       | `en-t-k0-osx-dvorak` (Dvorak)           |
| `us-qwerty`       | `en-t-k0-osx` (U.S.)                    |

A layout can also be the CLDR identifier of a macOS layout, such as `de-CH-t-k0-osx` for Swiss
German.

`configuration-keyboard-layout` is the layout of the keys in the configuration. Each key becomes
the key at the same place (the same scan code) on the active layout. For example, with
`configuration-keyboard-layout=us-qwerty`, a combo with `0` completes on the `à` key of `fr-azerty`.
`us-qwerty` has `\` at two places. On `uk-qwerty`, one of them is `\` and the other is `#`: a `\`
of the configuration is the `\` key.
Default: the active layout when the configuration loads.
