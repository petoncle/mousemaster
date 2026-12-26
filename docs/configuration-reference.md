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
- An alias set to `none` has no key: no combo of it completes.
- The name of an alias cannot end with `-` and digits: in a [macro](#macros), `up-300` is a held
  tap.
- `key-alias.<name>.<layout>` declares the alias for one keyboard layout:
  `key-alias.up.us-qwerty=w`. mousemaster uses the declaration of the active layout. If no
  declaration has the active layout, mousemaster uses the declaration without a layout. For the
  layout names, see [Keyboard layout](#keyboard-layout).
- For the key names, see [key-list.md](key-list.md).

## Combos

A combo is a sequence of key presses and releases that runs a command. This table gives the basic
syntax. For the full syntax, see [combo-reference.md](combo-reference.md).

| Syntax             | Meaning                                                    |
|--------------------|------------------------------------------------------------|
| `+key`             | Press. mousemaster eats the press: the OS does not get it. |
| `#key`             | Press. The OS also gets the press.                         |
| `-key`             | Release.                                                   |
| `key`              | Tap: press, then release.                                  |
| `{+a +b}`          | Key presses and releases in any order.                     |
| `_{keys}`          | Precondition: the keys are pressed.                        |
| `^{keys}`          | Precondition: the keys are not pressed.                    |
| `combo1 \| combo2` | Alternative combos.                                        |
| `none`             | No combo.                                                  |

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

A mode is a state of mousemaster with its own combos and properties. A mode name ends with `-mode`.
A mode property has the format `<mode>.<property>=<value>`:

```properties
normal-mode.indicator.enabled=true
normal-mode.mouse.initial-velocity=1600
ui-hint-mode.overlay.type=ui-vision
```

- mousemaster starts in `idle-mode`. The configuration must give `idle-mode` at least one property.
- Each mode other than `idle-mode` must be reachable from `idle-mode` with mode switches, unless its
  name starts with `_`. Such a mode is only a [parent mode](#inheritance): no mode switch can go to
  it.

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

- **`stop.commands`**: Stops the moves of the mouse, the target and the hotspots and the wheel
  scrolls, and releases the mouse buttons. A macro runs on. `iscommandrunning` is pressed while
  one of these commands runs, and `ismacrorunning` while a macro runs. In the example, Ctrl+C
  stops them all: [`stop.macros`](#macros) stops the macros. Default: `+isenteringmode` for
  `idle-mode`, `none` for the other modes: each switch to `idle-mode` stops the commands.
  - With `idle-mode.stop.commands=none`, a move that a held key started in another mode
    continues. The release of that key comes in `idle-mode`, where no combo stops the move.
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
| `virtual-key.vimfastocr` | `pressed` | Scan with the `fast` [OCR engine](#ocr-ui-hints). Set to `released` for the `accurate` engine. |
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
- If more than one branch applies at the same time, the rightmost branch gives the value.

```properties
hint-mode.overlay.box-border-color=#FFFFFF | _{leftshift} -> #00FFFF
```

The border is white. While `leftshift` is pressed, the border is cyan.

- If each branch of the property has only a precondition, such as `_{leftshift}`, the property
  returns to its default value when no precondition is true.
- If the property has a branch with a key sequence, such as `+move -> ...`, a value stays until
  another branch gives a value.
- After a mode switch, the value stays if the new mode has the same branch: the same combo with the
  same value. Two modes with the same parent mode can have the same branch. Any other mode switch
  sets the default value again.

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

The target is the point where the mouse goes. These move the target: a hint selection,
`move-target-to`, `nudge-target`, `start-move-target`, `cycle-next`, `cycle-previous`,
`swap.range` and `target.follows`.

- **`mouse.follows`**: With `target`, the target is at the cursor, and a command that moves
  the target moves the mouse. With `none`, the target is a separate point, and the mouse stays where
  it is, until a scroll puts it on the target. A change from `target` to `none` puts the target at
  the cursor. `move-to.target` moves the
  mouse to the target. Use `none` when the next mode shows another grid. Then
  `move-to.last-selected-hint` moves the mouse there. Default: `target`.

## Movement properties

Four sets of properties set the speed of a move:

| Set        | What moves                                                                                |
|------------|-------------------------------------------------------------------------------------------|
| `mouse`    | The mouse: `start-move`, `nudge` and the jumps.                                           |
| `target`   | The [target](#target), when the mouse does not follow it: `start-move-target`, `nudge-target`. |
| `hotspots` | The [hotspots](#hotspots): `start-move-hotspots`, `nudge-hotspots`.                       |
| `wheel`    | The wheel: `start-wheel`, `nudge-wheel`.                                                  |

```properties
normal-mode.mouse.initial-velocity=1600
normal-mode.wheel.max-velocity=2000
```

| Property               | Default: `mouse`, `target`, `hotspots` | Default: `wheel` |
|------------------------|----------------------------------------|------------------|
| `initial-velocity`     | `1000`                                 | `1000`           |
| `max-velocity`         | `2200`                                 | `1000`           |
| `acceleration`         | `3000`                                 | `500`            |
| `acceleration-easing`  | `smootherstep`                         | `1`              |
| `deceleration`         | `20`                                   | `0`              |
| `nudge-distance`       | `1`                                    | `1`              |
| `nudge-unit`           | `pixel`                                | `pixel`          |
| `nudge-scrolls-at-last-cell` | `false` (`mouse` and `target` only) | Does not apply   |
| `follows`              | `target` (`mouse`), `none` (`target`)  | Does not apply   |
| `smooth-jump-enabled`  | `true` (`mouse` only)                  | Does not apply   |
| `smooth-jump-velocity` | `30000` (`mouse` only)                 | Does not apply   |

- **Units**: A velocity of `mouse`, `target` and `hotspots` is in pixels per second, and a distance
  in `pixel` is in pixels, at a 100% scale. On a 200% screen, the mouse moves two times more
  pixels. A velocity of `wheel` is in scroll units per second, and the screen scale does not apply
  to it. On Windows, 120 scroll units are one wheel notch. On macOS, a scroll unit is a scroll
  pixel.
- **Speed**: The speed starts at `initial-velocity` and increases to `max-velocity`. `t` is the
  time in seconds since the move started:

  | `acceleration-easing`                                       | Speed, up to `max-velocity`                   |
  |-------------------------------------------------------------|-----------------------------------------------|
  | A number `p`                                                | `initial-velocity + acceleration × tᵖ`        |
  | `logarithmic`                                               | `initial-velocity + acceleration × ln(1 + t)` |
  | `exponential`                                               | `initial-velocity + acceleration × (eᵗ − 1)`  |
  | `smoothstep`, `smootherstep`, `exponential-out-<n>`, `step` | The [easing](#easings) from `initial-velocity` to `max-velocity`, in `(max-velocity − initial-velocity) / acceleration` seconds |

  If `initial-velocity` is equal to or more than `max-velocity`, the speed is immediately
  `max-velocity`.
- **`deceleration`**: After you release the move keys, the speed decreases to 0 as
  `speed × e^(−deceleration × t)`. `0` stops the move immediately.
- **`nudge-distance`**: The distance of a nudge, in `nudge-unit`.
- **`nudge-unit`**: `pixel`, or for `mouse`, `target` and `wheel`, `cell` or `area`. `cell` is a
  number of cells of the overlay. `area` is a fraction of the area of the overlay: `0.5` is half
  its height, or half its width for a horizontal nudge.
  - For the wheel, `cell` and `area` need a `ui-ocr` or `ui-vision` overlay. One cell is the
    distance from the start of the cell of the target to the start of the next cell. At the last
    cell, it is the distance to the cell before.
  - For `mouse` and `target`, with `cell`:
    - A horizontal nudge goes to the next cell of the row.
    - A vertical nudge goes to the next row. In a series of vertical nudges, it goes to the cell
      nearest to the column where the series started.
    - In a [`ui-ocr`](#ocr-ui-hints) overlay, a row is a line of the text. A vertical nudge goes
      only to the lines of the blocks that share columns with the block that it leaves. When blocks
      are side by side below or above, it goes into the one nearest to the column where the series
      started.
    - With `ocr-unit=character`, the blank between two words is a cell.
    - With `ocr-unit=block`, a nudge goes to the nearest block on that side of the block of the
      target: a block that overlaps it by at most half of the shorter of the two in that
      direction. The blocks that share rows with that block come first, or columns for a nudge up
      or down. The nearest one has the smallest gap to it plus two times its gap to the row of the
      target, or for a nudge up or down to the column where the series started.
    - The mouse or the target goes to the [hotspot](#hotspots) of the new cell. If no cell is on
      that side, it does not move.
- **`nudge-scrolls-at-last-cell`**: For `mouse` and `target`: if `true`, a nudge up or down by
  `cell` scrolls the wheel when no cell is on that side. It needs a `ui-ocr` overlay and
  `target.follows=text`. The nudge goes to the last cell, then the wheel scrolls by
  `wheel.nudge-distance`, and the target stays on its text. After the scan, the nudge continues
  with the cells that are left, and it can scroll again. If a scroll moves nothing, the text is at
  its end on that side. Then a nudge to that side in the same [viewport](#mouse-commands) does not
  scroll until the next wheel event, or the next scan that is not after a wheel event.
  - Without a viewport that has the target in it, the nudge can be at the edge of one when it
    leaves a block of text. If the block has at least as many lines as the active window has after
    it, the nudge first sends one notch of the wheel. When the text moves, the scan gives the
    viewport, and the nudge continues in it. When nothing moves in 250 milliseconds, the nudge
    leaves the block. With `ocr-unit=block`, the nudge sends no notch.
- **`nudge-leaves-block-at-last-cell`**: For `mouse` and `target`: if `true`, a nudge left or right
  by `cell` in a [`ui-ocr`](#ocr-ui-hints) overlay with `ocr-unit=character` goes to the nearest
  block on that side when the line has no character left on that side. The block is the one of a
  nudge with `ocr-unit=block`. The nudge goes to the line of that block nearest to the target: to
  its first character, or to its last one for a nudge left.
- **`smooth-jump-enabled`**: When mousemaster puts the mouse at a new position, for example after a
  hint selection, the mouse jumps there. If `true`, the mouse moves there with a
  [`smootherstep`](#easings) curve. A command that acts outside mousemaster, such as a click,
  waits until the mouse is there. The commands after it, the keys you type and the keys of a macro
  wait with it.
  If `false`, the mouse goes there immediately.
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

- **`start-move.<direction>`** / **`stop-move.<direction>`**: Start and stop a move of the mouse,
  with the `mouse` speed. The directions are `up`, `down`, `left` and `right`.
- **`nudge.<direction>`**: Moves the mouse by `mouse.nudge-distance`.
- **`press.<button>`** / **`release.<button>`** / **`toggle.<button>`**: Press, release or toggle
  a mouse button. The buttons are `left`, `middle` and `right`.
- **`start-wheel.<direction>`** / **`stop-wheel.<direction>`**: Start and stop a wheel scroll, with
  the `wheel` speed. The directions are `up`, `down`, `left` and `right`.
- **`nudge-wheel.<direction>`**: Scrolls by `wheel.nudge-distance`. The wheel event goes to the
  window under the mouse. With `mouse.follows=none`, the mouse first goes to the target,
  immediately. The `target.follows` of the mode where the nudge starts says what the
  target does.
  - Each app scrolls its own number of pixels for a scroll unit. The pixels of a scroll unit are
    kept for each app, from the measured scrolls. A scroll that went less far than expected
    changes them only if the text then scrolls again. If not, the end of the text stopped it.
  - The scans of a `ui-ocr` overlay measure each scroll. Without a `ui-ocr` overlay, two captures
    of the active window measure it: one before the scroll, and one when the window is
    [still](#ui-hints). A `ui-vision` overlay scans again when the nudge ends.
  - The first nudge in an app sends half a notch or less, then the rest of the distance. If that
    first scroll moves nothing, the nudge sends the rest of the notch. If the screen then moves,
    the app scrolls only whole notches. Each later scroll in the app is whole notches, and a
    nudge sends one notch at least.
  - A later nudge in the app sends all its distance at once.
  - After the distance, if the scrolled distance and the asked distance differ, one correction
    scrolls the difference. With a `ui-ocr` overlay, the rest and the correction do not scroll if
    they are half the pitch of the lines or less.
  - Any other scroll that moves nothing ends the nudge. A scroll that the nudge cannot measure
    also ends it, and the next nudge in the app is a first one. With a `ui-ocr` overlay, the
    target moves as if the text moved by the expected distance.
  - A nudge in the same direction, before the last one ends, adds its distance. A nudge in another
    direction replaces it. It cannot measure its scroll, so it sends only its first scroll.
  - With a `ui-ocr` overlay, a nudge cannot measure its scroll before the scan of a wheel event
    ends, or after a scan that finds nothing. It then sends only its first scroll.
  - `start-wheel` during a nudge ends it, with no correction. On Windows, a scroll of the mouse
    wheel does the same.
  - On macOS, the first nudge in an app also sends all its distance at once.
  - With a `ui-ocr` overlay, each scroll gives the viewport: the part of the overlay area where the
    text moved at the last scroll in the active window. It is made of the lines of text that have a
    word that moved with the scroll, before and after the scroll. A title bar, a toolbar, a side
    panel or a status bar does not move, so it is not in the viewport. The next scrolls can make the
    viewport larger, because a line at its edge can be empty. It gets smaller only when it has text
    that did not move. The viewport counts only while the target is in it, and until another window
    is active, or the active window moves or changes its size. While it counts, a
    [point of the text](#points-of-the-text) and a nudge by `cell` move the target only to the text
    of the viewport. The [range](#the-range) has only that text. A pattern matches all the text of
    the area. A nudge by `cell` with `ocr-unit=block` can leave the viewport.
- **`wheel-to.<place>`**: Scrolls until the line of the [target](#target) is at the top, the
  center or the bottom of the viewport: `viewport-top`, `viewport-center` and
  `viewport-bottom`. With `viewport-left` and `viewport-right`, the character of the target
  goes to the left or the right edge of the viewport. It needs a [`ui-ocr`](#ocr-ui-hints)
  overlay, and it takes the line and the character from the last scan. It scrolls as
  `nudge-wheel` does. When the line or the character is at the place already, within half the
  pitch of the lines, it does not scroll. With `target.follows=text`, the target stays
  on its text.
  - In an app that scrolls only whole notches, the line stops less than a notch from the top or
    the bottom, and stays in the viewport.
  - With `target.follows=text`, the command looks at the place of the line again after
    the scroll, and corrects it one time. The target moves after that.
  - Without a viewport, the command first scrolls one line toward the place, or one column for
    `viewport-left` and `viewport-right`. That scroll gives the viewport, and the command then
    scrolls the rest. If that scroll moves nothing, the command stops, and `iscommandfailed` is
    pressed.
  - With a [multiplier](#multiplier) n, the target first goes to line n of the viewport, to the
    character that has the same number in its line. `viewport-left` and `viewport-right` do
    not take the multiplier.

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
- A key that runs another command ends the number. Numbers multiply: `2`, a switch to another mode,
  then `3` give 6. A `noop` does not end the number.
- `{multiplier}` in an [indicator text](#text) shows the multiplier, or nothing without one.
- The first command that uses the multiplier removes it. Commands on the same key share it.
  `clear.multiplier` removes it before the other commands of its key run.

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
| [`play` and `replay`](#record-and-play) | Play n times. |
| [`start-recording`](#record-and-play) | The recorded keys run n times, as in a macro: once as you type them, and n − 1 more times at once when the recording stops. The register gets them one time. |

A [macro](#macros) runs n times if all its keys go to the OS and none of its `@` commands uses a
multiplier. A `wait` at its end is then between two runs. Any other macro runs once, and the
commands in it use the multiplier. A macro with only `@` commands runs once if a virtual key
completes its combo. The multiplier then stays for the next command that uses it.

## Key repeat

```properties
normal-mode.key-repeat.enabled=true
normal-mode.nudge.down=+j
normal-mode.nudge.right=^{iskeyrepeating} +l
```

- **`key-repeat.enabled`**: If `true`, a held key repeats in the mode. The combos of the mode get
  a press of the key again, with no release before it. A mode that sets another `key-repeat`
  property, and not `key-repeat.enabled`, enables it. Default: `false`.
- **`key-repeat.delay-millis`**: The time from the press of the key to its first repeat. Default:
  the repeat delay of the OS, read at each press.
- **`key-repeat.interval-millis`**: The time from a repeat to the next one. Default: the repeat
  rate of the OS, read at each press.
- The key that repeats is the last key that you press, if its press does not go to the app. It
  repeats until you release it or press another key. The OS repeats a key that goes to the app. A
  `#key` that a macro holds repeats as a key that you hold. A play releases a key only after the
  other macros end. During this wait, the delay stops. Thus a play repeats the key as often as the
  recording did.
- Each repeat goes to the current mode, and the settings of that mode give the time to the next
  repeat. A mode without key repeat stops the repeat, and so does a repeat that no combo of the
  mode uses.
- A repeat waits while:
  - a command of `iscommandrunning` runs.
  - a macro that does not hold the key runs.
  - a scan or a `nudge-wheel` runs.
  - the overlay waits for a still screen.

  The repeats that the wait misses do not come later: nothing repeats after you release the key.
- `iskeyrepeating` is pressed from the first repeat until the repeat stops. A combo with
  `^{iskeyrepeating}` runs only at the first press: in the example, a held l nudges one time.
- A combo that needs the key held for a time (`+j-500`) does not complete if a repeat comes first:
  the repeat is a new press.

## Indicator properties

The indicator is one or more shapes that mousemaster draws on the screen, by default at the cursor.
Each shape is a layer, with a fill and a stroke. `<mode>.indicator.<property>` sets the `indicator`
layer. `<mode>.<name>-indicator.<property>` adds a layer with that name:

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
- A length is in pixels at a 100% scale. On a 200% screen, it is two times larger. A layer takes
  the scale of the screen that its position is on.
- An opacity is from `0` to `1`.
- `render-as-cursor` and `exclude-from-capture` apply to the whole indicator. Set them on
  `<mode>.indicator`. They do not enable a layer.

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
| `z`              | `0`      | The order of the layers and the overlay. A higher `z` is on top. With the same `z`, the order of two layers depends on the modes that set them: give layers that overlap different `z` values. |
| `shape`          | `circle` | `circle`, `triangle`, `rectangle`, `star`, `line`, `cross`, `path` or `text`. |
| `size`           | `26`     | The longest side of the box of the shape. |
| `aspect-ratio`   | `1`      | The width of the box divided by its height. |
| `border-radius`  | `0`      | The radius of the corners of a `rectangle`, a `triangle`, a `star` or a `path`. A `rectangle` takes one to four radii, as in CSS: top-left, top-right, bottom-right, bottom-left. The other shapes take the first radius for each corner. A radius can be `active-window`: the radius of the corners of the active window, 0 when they are square, as when the window is maximized, snapped or in full screen. When the two radii of a side are longer than the side, all the radii shrink by one factor, as in CSS: a large radius makes a pill. |
| `points`         | –        | The points of a `path`, such as `0,0 10,0 5,8`. Give at least three points. They cannot all have the same x, or all have the same y. The unit does not matter: mousemaster scales the points to the box. |
| `x` / `y`        | `0`      | An offset from the position of the layer. A positive `x` goes right. A positive `y` goes down. |
| `distance`       | `0`      | An offset in the direction of `angle`. |
| `angle`          | `0`      | The direction of `distance`, in degrees clockwise from 12 o'clock. |
| `rotation`       | `0`      | A rotation around the center of the layer, in degrees clockwise. |

- The overlay has its own `z` (`overlay.z`). A layer with a lower `z` is behind the overlay. At the
  same `z`, a layer is above the overlay. At the same `z`, a layer that follows the cursor or the
  screen with the cursor is below the other layers.
- On a layer with one position, a `triangle`, a `star` and a `path` keep the proportions of their
  points. `aspect-ratio` then stretches them.
- An animation of `angle` moves the layer around its position. `rotation` turns the layer where it
  is. `distance=30` with `angle=0 | _{orbitanimation} -> 0% 0; 100% 360` turns the layer around the
  cursor (see [Keyframes](#keyframes)).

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
| `stroke-dash-gap`       | `0`       | The gap between two dashes. The dashes show only if the length and the gap are more than `0`. With only one edge in `stroke-edges`, as `bottom`, each dash is whole, and the stroke starts and ends with a gap. The gaps then get a bit longer or shorter, so that they all have the same length. |
| `stroke-dash-offset`    | `0`       | The offset of the dashes along the stroke. |
| `stroke-cap`            | `flat`    | The ends of the stroke and of the dashes: `flat`, `round` or `square`. |
| `stroke-edges`          | `top right bottom left` | The edges of a `rectangle` that have the stroke. With a `border-radius`, a corner has the stroke if its two edges have it. With fewer than four edges, `stroke-length-percent`, `stroke-start-angle` and `stroke-anchor` do not apply. |

- For a second stroke, add a second layer.
- A `line`, a `cross` and the letters of a `text` always have their full stroke.

### Text

| Property             | Default  | Description |
|----------------------|----------|-------------|
| `text`               | –        | The text. |
| `font-name`          | `Arial`  | The font. |
| `font-size`          | `8`      | The size of the font, in points. |
| `font-weight`        | `normal` | `thin`, `extra-light`, `light`, `normal`, `medium`, `demi-bold`, `bold`, `extra-bold` or `black`. |
| `font-vertical-alignment` | `cap-height` | What goes at the middle of the layer: `cap-height`, the capitals; `middle`, the letters; `baseline`, the box of the text. With `cap-height` and `baseline`, the letters do not move the baseline. |
| `text-style-sheet`   | –        | CSS for a rich text (see below). |
| `text-min-width`     | `0`      | The smallest width of a rich text. The HTML places a narrower text in this width: `<table align=center>` centers it. With an `area` or an `end-position`, the layer gives the width. |
| `text-max-width`     | –        | The largest width of a rich text, with the padding and the margins of its outer table. |
| `text-ellipsis`      | `none`   | Where a rich text wider than `text-max-width`, or than its layer, is cut: `start`, `middle` or `end` of the whole text, not of each line. The text does not wrap, even when its shortest cut is still wider. `none`: the text wraps. With a [field](#registers) in the text, only the field is cut, as in a text field that scrolls: the kept characters stay until the caret goes out of them, and then move by the fewest characters that keep the caret. |
| `text-ellipsis-text` | `…`      | The rich text that replaces the cut characters. `<span></span>` cuts with no mark. |
| `text-caret-width`   | `0`      | The width of a line at the caret of a [field](#registers), between two characters, in the color of the text there. It blinks at the rate of the system. `0`: no line. |

With `shape=text`, the letters are the shape. The fill colors them and the stroke draws their edges.
The font sets their size: `size` does not apply. An `aspect-ratio` other than `1` cuts the letters.

```properties
typing-mode.text-indicator.shape=text
typing-mode.text-indicator.text=n
typing-mode.text-indicator.font-name=Consolas | _{ismacos} -> Menlo
```

With another shape, the text is rich text: the HTML subset that Qt draws. The text shows over the
shape. Without an `area` or an `end-position`, the shape takes the size of the text: `size` and
`aspect-ratio` do not apply. With one, the text takes the width of the layer, as in a CSS box: the
HTML places the text in that width, and `text-ellipsis` cuts it at the end of the layer. The fill,
the stroke and `border-radius` style the box around the text. `text-style-sheet` styles the text
with CSS:

```properties
normal-mode.cheatsheet-indicator.shape=rectangle
normal-mode.cheatsheet-indicator.position=active-screen-center
normal-mode.cheatsheet-indicator.text-style-sheet=td { color: #A9B1D6; } .key { color: #E0AF68; }
normal-mode.cheatsheet-indicator.text=<table cellpadding=14><tr><td class=key>{exit}<td>exit</table>
normal-mode.cheatsheet-indicator.border-radius=14
normal-mode.cheatsheet-indicator.fill-color=#1A1B26
# Along the bottom of the window, the text stops 280 pixels before the right corner.
normal-mode.message-indicator.shape=rectangle
normal-mode.message-indicator.position=active-window-bottom-left
normal-mode.message-indicator.end-position=active-window-bottom-right
normal-mode.message-indicator.text-style-sheet=table { margin-right: 280px; }
normal-mode.message-indicator.text-ellipsis=end
normal-mode.message-indicator.text=<table cellpadding=3><tr><td>Typing into the app</table>
```

- The letters take their color from the style sheet. Without it, they take the text color of the
  system, usually black. Qt ignores a `body` rule: put a default color on the elements of the text,
  such as `td`.
- A [color alias](#gradients) can be the value of a CSS property: `td { color: accent; }`. The
  alias must have one color.
- `font-size` sets the size of the whole text. In the style sheet, use relative sizes: `small`,
  `medium`, `large`, `x-large` and `xx-large`. An absolute size ignores `font-size`.
- A length of the style sheet can be in `em`, the font size of the layer:
  `table { margin-left: 2em; }` follows `font-size`.
- The padding of an outer table is the margin between the text and its box. The width of the table
  is where the text wraps: `<table width=200>`.

`{targetcharacter}`, `{targetword}`, `{targetlongword}`, `{targetline}` and `{targetsentence}` in
a text show the [object](#points-of-the-text) at the target of a `ui-ocr` overlay. On a blank
between two words or two sentences, they show the blank. Their characters show as text, `<`
included, and a space is a no-break space. The character of the target is in
`<span class=target>`, which the style sheet can style:

```properties
normal-mode.lens-indicator.shape=rectangle
normal-mode.lens-indicator.position=target-cell-top
normal-mode.lens-indicator.text-style-sheet=td { color: #C0CAF5; } .target { background-color: #7AA2F7; font-weight: bold; }
normal-mode.lens-indicator.text=<table cellpadding=3><tr><td>{targetlongword}</table>
```

Keys in a text:

- `{alias}` shows the keys of a [key alias](#key-aliases): the character that a key types, or else
  its name. `{exit}` shows `q p`, and `{help}` shows `?` for `key-alias.help=questionmark`.
- A key alias cannot have the name of a built-in value, such as `{multiplier}` or `{fieldtext}`:
  the configuration does not load.
- If the value comes from a combo, `{alias}` shows the symbols of the alias keys that the combo
  pressed: `I`, `⇧`, `␣`. `{!alias}` shows the key that a `+!alias` pressed.
- A remap between the combo and the value gives each key its own text: with
  `| +move -> move=up left down right -> {move}`, a press of `j` shows `left` (see
  [alias remap](combo-reference.md#alias-remap)).
- A value from a combo stays after the release of its keys. A text can show the last key that you
  pressed while an animation runs:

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
| `mouse-top-left`, `mouse-top-right`, `mouse-bottom-left`, `mouse-bottom-right` | That corner of the cursor. Near a screen edge, the layer goes to the other side of the cursor. A layer with a text goes inward. |
| `active-screen-center` | The center of the screen with the cursor. |
| `active-screen-top-left`, `active-screen-top-right`, `active-screen-bottom-left`, `active-screen-bottom-right` | That corner of the screen with the cursor. |
| `target` | The [target](#target). |
| `target-cell-top`, `target-cell-bottom`, `target-cell-left`, `target-cell-right` | Outside the cell of the overlay that has the target, or the nearest cell, centered on that edge of the cell. Without a cell, next to the target. If the layer does not fit on that side of the screen, it goes to the other side of the cell. |
| `last-selected-hint` | The hotspot of the last selected hint. Before the first selection, the cursor. |
| `active-window-center` | The center of the active window. |
| `active-window-top-left`, `active-window-top-right`, `active-window-bottom-left`, `active-window-bottom-right` | That corner of the active window. |
| `last-overlay-area-center` | The center of the area of the overlay of the previous mode. |
| `position-history`, `<name>-position-history` | Each position of the [history](#position-history), in the order of the saves. With no position, the layer does not show. |

While the mouse follows the target, the target is at the cursor. mousemaster draws a layer at
`target` again at each mouse move. To draw at the cursor, use `mouse`.

**`end-position`**: The layer starts at `position` and stops at `end-position`. `size` is its
thickness, and the two points give its length. A layer with a text has the height of the text as
its thickness, and the text takes its length. `rotation` turns it from the line between the two
points. `aspect-ratio` cannot be set.

- The layer runs from each point of `position` to each point of `end-position`.
- From a position to the same position, the layer runs from each point to the next point.
- Without two points, the layer does not show.
- Between two corners on one side of the screen or of the active window, the layer is inside it.
- When its two points are on different screens, the layer stops at the edge of the first screen
  and starts again at the edge of the other screen. Each part takes the scale of its screen.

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

- `point`: the layer starts or stops at the point. The hint does not apply.
- `hint-box-edge`: at the edge of the hint box. If the overlay does not draw the box, at the edge of
  the cell.
- `hint-cell-edge`: at the edge of the hint cell.
- At a position without a hint, or outside its hint box or cell, the layer starts or stops at the
  point.
- Without `end-position`, a hint anchor puts the layer over the hint box or the hint cell, as an
  `area` does. The `area-*-inset` properties of the layer apply.

```properties
# Lines from the box of each saved hint to the box of the next one.
ui-hint-mode.line-indicator.position-anchor=hint-box-edge
ui-hint-mode.line-indicator.end-position-anchor=hint-box-edge
```

**`follows`**: With `follows=true`, a layer moves with what it is on. This is the cursor, the screen
with the cursor, the target, the last selected hint, the saved positions or the area. A layer with an
`end-position` follows its two positions. With `false`, the layer stays where it was at the last of
these events:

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
grid-mode.element-indicator.shape=rectangle
grid-mode.element-indicator.area=last-selected-hint-cell
grid-mode.element-indicator.area-top-inset=-0.5
grid-mode.element-indicator.area-bottom-inset=-0.5
grid-mode.element-indicator.area-left-inset=-0.5
grid-mode.element-indicator.area-right-inset=-0.5
grid-mode.element-indicator.fill-opacity=0
```

A layer also takes these areas of the text of a `ui-ocr` overlay. The overlay `area` does not
take them.

- `target-match`: the [match](#the-match) that the target is in. With no target match, the
  layer does not show. The layer shows on each line of the match.
- `target-match-fragments`: each fragment of the `target-match`. A
  [`word-starts`](#word-starts) match can have many. Any other match is one fragment.
- `matches`: each line of each match.
- `match-fragments`: each fragment of each match.
- `match-gaps`: the text of each match that is in no fragment.
- `range`: each line of the [range](#the-range). The layer shows on each one.
- `last-copy`: each line of the text of the last copy, where it was at the copy. The layer
  shows on each one. A copy of a field has no line on the screen.
- `saved-positions`: the character at each position of the [`saved-hints`](#saved-hints) history
  of the overlay. The layer shows on each one.

On these areas and on `target-character`, `target-word`, `target-line`, `target-paragraph` and
`target-block`, a layer is as high as the letters of each line. A [cell](#ocr-ui-hints) is
higher. The lines of a `range` and of a `last-copy` meet where their cells meet.

### Shadow

| Property                   | Default   | Description |
|----------------------------|-----------|-------------|
| `shadow-opacity`           | `0`       | The opacity of the shadow. |
| `shadow-blur-radius`       | `10`      | The blur radius, from `0` to `1000`. |
| `shadow-color`             | `#000000` | The color of the shadow. |
| `shadow-stack-count`       | `1`       | How many times mousemaster draws the shadow on itself, from `1` to `100`. More times make it darker. |
| `shadow-horizontal-offset` | `0`       | The horizontal offset, from `-100` to `100`. |
| `shadow-vertical-offset`   | `0`       | The vertical offset, from `-100` to `100`. |

- A shadow shows only if `shadow-opacity` and `shadow-blur-radius` are more than `0`.
- Each layer casts its own shadow from its whole shape, whatever its fill and stroke opacities.
- Layers with the same shadow cast it as one shape.
- mousemaster never draws a shadow over a layer. This is also true for a transparent layer.

### System cursor

```properties
normal-mode.indicator.render-as-cursor=true
```

**`render-as-cursor`**: If `true`, mousemaster draws some layers into the image of the system
cursor. These layers are at `mouse`, follow it, and have no text and no `end-position`. The cursor
is on top of these layers. They move with the cursor without delay. The other layers stay in
windows. Windows only.
Default: `false`.

- While `hide-cursor` is enabled, the cursor image has the layers without the cursor.
- The indicator is then the cursor: what hides the cursor also hides the indicator. The Windows
  option "Hide pointer while typing" hides the cursor at each key press until the mouse moves. To
  keep the indicator, clear this option in Mouse Properties > Pointer Options > Visibility. See
  [#86](https://github.com/petoncle/mousemaster/issues/86).

### Capture exclusion

**`exclude-from-capture`**: If `true`, the indicator does not show in screenshots and screen
recordings. It stays on the screen. It applies to the windows of the indicator. The layers in the
cursor image follow the cursor option of the capture tool. Default: `false`.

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
| `<name>-animation.overlap`         | `nowhere` | Where a restart lets a copy of the old run play to its end (see below): `nowhere`, `anywhere`, or `elsewhere`, only at another place than the old run. A loop cannot overlap. |

The commands:

- **`start.<name>-animation`**: Starts the animation. A start of an animation that runs starts it
  again. To start an animation on each switch to the mode, use
  `<mode>.start.<name>-animation=+isenteringmode`.
- **`stop.<name>-animation`**: Stops the animation. A `loop` runs until you stop it.

Rules:

- While an animation runs, a key with its name without hyphens is pressed: `clickburstanimation`.
  `_{clickburstanimation}` is true while it runs. `-clickburstanimation` occurs when it ends or
  stops.
- With `overlap=anywhere`, the restart leaves a copy of the layers that the animation changes. The
  copy is below the layers with the same `z`. It stays where it is and plays its keyframes to the
  end. The copy does not press the animation key: combos and `stop` see only the new run.
- With `overlap=elsewhere`, a layer that the restart puts at the place of the old run leaves no
  copy: it starts again. Thus two clicks at one point show one burst, and two clicks at two points
  show two bursts.
- An animation continues after a mode switch. Then the keyframes of the new mode apply: a branch
  of the new mode on the animation plays from the time that the animation has reached.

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
- mousemaster draws the frame at 100% before the animation ends.
- `current` is the value of the property when the branch started.
- A number follows the easing to the value of the next keyframe.
- A color follows the easing to the color of the next keyframe. A [gradient](#gradients) follows it
  to a gradient with the same number of colors: each color goes to the color at the same place. A
  keyframe value is one word, so a gradient needs a color alias.
- Other values change at their keyframe: a shape, a text, `follows`, or a color and a gradient with
  different numbers of colors.
- Keyframes need a branch with exactly one animation. Only indicator properties and `hide-cursor`
  properties take keyframes. The overlay and the zoom change with [transitions](#transitions).

## Cursor properties

```properties
hint1-mode.hide-cursor.enabled=true
hint1-mode.hide-cursor.idle-duration-millis=0
```

- **`hide-cursor.enabled`**: If `true`, mousemaster hides the cursor in the mode. A mode that sets
  another `hide-cursor` property, and not `hide-cursor.enabled`, enables it. Default: `false`.
- **`hide-cursor.idle-duration-millis`**: The cursor hides after this time without a move, a wheel
  scroll or a button press from mousemaster. While the overlay shows, the time starts again at each
  frame. `0` hides the cursor immediately, also while the overlay shows. Default: `0`.
- While the indicator is the cursor (`indicator.render-as-cursor=true`), the cursor image shows only
  the layers, immediately. `idle-duration-millis` does not apply.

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
    screen. Before the first hint selection, `zoom.percent` applies.
- **`zoom.area-width-percent`** / **`zoom.area-height-percent`**: With `last-selected-hint-cell`,
  scale the cell before the zoom fits it. More than `0`, up to `100`. Default: `1`.
- The zoom is always from `1` to `100`.
- **`zoom.transition-*`**: See [Transitions](#transitions).
- On macOS, the zoom needs the Screen Recording permission.

## Transitions

A transition moves what the overlay or the zoom shows to its new state. You set its duration and its
easing. Each transition has three properties: `-enabled`, `-duration-millis` and `-easing` (see
[Easings](#easings)).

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
- A new transition does not stop a transition that runs. The old transition does its part of the
  change, and the new transition adds the rest. What shows keeps its position. With an easing that
  starts at rest, such as `smootherstep`, it also keeps its speed.
- A change without a transition (`-enabled=false` or `-duration-millis=0`) stops the transitions
  that run.
- The overlay does not show while the zoom moves. It hides without a fade when the zoom starts to
  move, and it shows again without a fade when the zoom stops.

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
overlay properties without `overlay.`. The `hotspots.*` properties have the format
`<mode>.hotspots.<property>=<value>`.

| Property               | Default | Description |
|------------------------|---------|-------------|
| `visible`              | `true`  | If `false`, the overlay does not show. The indicator and the zoom stay. |
| `exclude-from-capture` | `false` | If `true`, the overlay does not show in screenshots and screen recordings. It stays on the screen. |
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
| `active-window` | The active window. |
| `all-screens` | Each screen, with one grid on each screen. `area-center` does not apply. |
| `last-selected-hint-cell` | The cell of the last selected hint, for [multi-level hints](#multi-level-hints). |
| `last-overlay-area` | The area of the overlay of the previous mode, when this mode started. It is the area that the [overlay commands](#overlay-commands) left, or the cells that the typed selection keys keep. |
| `target-cell` | The cell of the overlay that has the target, or the cell nearest to the target. Not for a `grid` overlay. |
| `target-character`, `target-word`, `target-line`, `target-paragraph`, `target-block` | That unit of the text at the target, in the last scan of a `ui-ocr` overlay: the character, the [word](#points-of-the-text), the line, the paragraph, the [block](#ocr-ui-hints). An indicator layer with `target-block` does not show while its area is all the text. The `ocr-unit` of the overlay does not change the unit. If the target is on no text, the nearest one. On a blank between two words, `target-word` is the blank. On an empty line, `target-paragraph` is the empty lines of the gap. A `ui-ocr` overlay with one of these areas does not scan after a mode whose `ui-ocr` overlay has the same `ocr-language` and `ocr-engine`. Its hints are then those of the last scan that are in the area. After another mode, it scans that area. An indicator layer with one of these areas does not show while the last scan has no text. Not for a `grid` overlay. |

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

- The zoom also scales the cells. In an `active-window`, `last-overlay-area` or
  `last-selected-hint-cell` area, a cell covers the same content at each zoom. With
  `zoom.percent=5`, a cell with `grid-cell-width=10` is 50 pixels wide on the screen. The grid keeps
  its shape and its labels.
- An `active-screen` or `all-screens` area does not change with the zoom. With `zoom.percent=5`, the
  cells are 5 times larger and there are 5 times fewer cells on each line.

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

- The [prefix](#hint-prefix) of a label names the group of the hint. All the hints of a group have
  the same prefix. The rest of the label names the cell of the hint in its group.
- The prefix has one key if there are no more groups than selection keys. The rest of the label has
  one key if a group has no more cells than selection keys.
- If the grid has 100 hints or more, the prefix or the rest of the label can have two keys. Both can
  have two keys only with 6 selection keys or fewer.
- If this does not fit, the labels are the shortest labels, without a prefix.
- A grid with no more cells than selection keys gives each hint one key, with no prefix.
- The groups do not change the number of rows and columns of the grid. `grid-cell-sizing` sets
  them.
- `group-row-count=1` with a column count larger than the grid gives one prefix for each row.

**`grid-order`**: The order of the groups, and of the cells in each group. The first ones get the
first keys. Default: `top-to-bottom`.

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
  and the [Hint appearance](#hint-appearance) properties, such as `box-*`, `font-*` and
  `ui-element-box-*`.
- A screen filter is a resolution (`3840x2160`), a scale (`150%`), or both (`3840x2160-150%`). A
  filter without a scale matches the resolution at each scale. Give the scale on each filter to keep
  each filter exact.
- The most specific filter that matches a screen gives the values: a resolution and a scale first,
  then a resolution, then a scale. A screen that no filter matches takes the default values.
- A property that a filter does not set takes the default value, not the value of a less specific
  filter.
- The appearance properties take the value of the screen where mousemaster draws them.
- With `all-screens`, the grids take their `grid-cell-sizing` values from the active screen, and
  their groups, `grid-order` and selection keys from the screen on the left.
- One grid on more than one screen takes its `selection-keys`, `grid-*` and `group-*` values from
  one screen. This is the active screen, or with `active-window`, the screen nearest to the center
  of the window.
- A length (a padding, a border thickness, a radius, a border length, a shadow blur or offset) is in
  pixels at a 100% scale. The scale of the screen makes it larger, as it does a font size. A hint
  keeps its proportions on a 200% screen. To get an exact pixel count at one scale, divide:
  `box-border-thickness=1 | _{150%} -> 0.67` draws one pixel at 150%.

```properties
# Two screens. A space means "and", so two filters must be alternatives.
hint1-mode.overlay.box-border-radius=1 | _{3840x2160-300% | 1366x768-100%} -> 3
# Two screens with a key: one filter in each branch.
hint1-mode.overlay.box-border-radius=1 | _{leftshift 3840x2160-300%} -> 3 \
    | _{leftshift 1366x768-100%} -> 3
```

On each other property, a screen filter is a
[built-in virtual key](combo-reference.md#built-in-virtual-keys). mousemaster presses it while the
active screen matches it:

```properties
normal-mode.mouse.smooth-jump-velocity=30000 | _{300%} -> 20000
normal-mode.indicator.size=12 | ^{300%} -> 8 | _{300% leftshift} -> 24
normal-mode.press.left=_{3840x2160-300%} +f
```

`screen-alias.<name>` gives a name to a set of screen filters. The alias matches a screen that one of
its filters matches. A screen alias cannot have the name of a key alias. An alias can name another
alias:

```properties
screen-alias.largescreen=3840x2160-100% 3440x1440-100%
screen-alias.mediumscreen=3840x2160-150% 2560x1440-100%
screen-alias.smallscreen=1920x1080-125% 1366x768-100%
screen-alias.tunedscreen=largescreen mediumscreen smallscreen

hint1-mode.overlay.grid-cell-sizing=fit
hint1-mode.overlay.grid-max-column-count=25 | _{mediumscreen | largescreen} -> 40
hint1-mode.overlay.grid-max-row-count=30 | _{smallscreen} -> 20 | _{mediumscreen | largescreen} -> 40
```

With aliases, a property names a set of screens. To change the values of a screen, move it to
another set.

### UI hints

UI hints are the `ui-accessibility`, `ui-vision` and `ui-ocr` types. They share these properties.

`area`, `area-width-percent`, `area-height-percent` and `area-center` set where mousemaster finds
the elements (see [Overlay area and grid](#overlay-area-and-grid)). With `all-screens`,
mousemaster scales each screen around its own center, and the scan covers the rectangle around the
scaled screens.

```properties
# Hints only near the cursor.
ui-hint-mode.overlay.area-width-percent=0.33
ui-hint-mode.overlay.area-height-percent=0.33
ui-hint-mode.overlay.area-center=mouse
```

**`ui-order`**: The order of the elements. The first elements get the shortest labels. Default:
`top-to-bottom`.

- An edge: `top-to-bottom`, `bottom-to-top`, `left-to-right` or `right-to-left`.
  - With `top-to-bottom` and `bottom-to-top`, the elements are in rows from that edge. Each row goes
    from left to right.
  - With `left-to-right` and `right-to-left`, the elements are in columns from that edge. Each column
    goes from top to bottom.
  - A row or a column continues while each next center is at most 6 pixels further from the edge
    than the center before it. The 6 pixels are at a 100% scale. For example, with
    `left-to-right`, the icons of a taskbar on the left edge are one column.
- A value of [`area-center`](#overlay-area-and-grid): the elements nearest to that point come
  first. The point is where it was when the scan started. In a [`ui-ocr`](#ocr-ui-hints)
  overlay, it is where it is when the hints are made. A new text of the match register makes
  them again.
- `random`: an order that looks random but does not change. The same elements always get the same
  labels.
- `reading`, for a [`ui-ocr`](#ocr-ui-hints) overlay only: the elements are in the reading order
  of the text.

**`label-length`**: The length of the labels. It also applies to position history hints. Default:
`shortest`.

- `shortest`: the first elements get labels one key shorter than the others. The labels need the
  fewest key presses.
- `equal`: all the labels have the same length: the shortest length that gives each element a label.
  The first elements get the labels with the first keys. With the keys `a b c d`, the order is
  `aa ab ba bb ac ca bc cb cc ad`. mousemaster sorts the labels by:
  1. The last selection key that the label uses.
  2. The sum of the positions of its keys in `selection-keys`.
  3. The order of `selection-keys`.

**`same-key-labels-first`**: If `true`, of the labels of one length, the labels whose keys are all
the same come first, as `aa` or `ttt`. It also applies to position history hints. Default:
`false`.

With the keys `a b c d`, the `equal` labels are then `aa bb cc dd ab ba ac ca bc cb`, and the
`shortest` labels of 5 elements are `a b c dd da`.

If the first scan of the mode finds no element, or fails, the mode shows no hint, and the built-in
virtual key `isoverlayempty` is pressed. A combo can then leave the mode:

```properties
ui-hint-mode.to.normal-mode=_{isoverlayempty}
```

If a later scan finds no element, or fails, the hints of the scan before stay. `isscanfailed`
is pressed until the next scan ends, or until a mode with another overlay or no overlay starts.

After a wheel event, the overlay waits for the screen to be still. A wheel event comes from a wheel
command, or on Windows from the mouse wheel. The overlay does not scan by itself: when the screen is
still, and the area differs from the last scan, `isscreensettled` is pressed, as after a click
(see below). The built-in virtual key `isoverlaystale` is pressed from the wheel event until the
next scan ends, or until the wait ends with no change.

- Each 40 ms, the overlay captures a band across the middle of its area. Each row of the band is
  divided into ten chunks.
- The screen moved when a quarter or more of the chunks changed from the band of the last scan.
  The chunks of one color in both captures do not count.
- The screen is still when it does not move in two captures in a row. The overlay waits 500 ms at
  most for the move, then 500 ms at most for the still screen.
- After one more wheel event, the screen must move again from the last capture.
- If the band does not move in 500 ms, the overlay compares all its area with the last scan. One
  character that changed is a change.
- In a `ui-ocr` overlay, the commands that scroll to reach a place scan by themselves when the
  screen is still: they end with the new text. They are `nudge-wheel`, `wheel-to`, a nudge with
  `nudge-scrolls-at-last-cell`, and a `cycle-next` or `cycle-previous` that scrolls to a saved
  position.

After a click, a key press that the app gets, or a move of the overlay area, the overlay waits for
its area to change, then to be still. A click comes from a press or a release command, or on Windows
from a mouse button. A key comes from the keyboard or from a macro. The overlay does not scan by
itself: the built-in virtual key `isscreensettled` is pressed when the area settles: it is still,
and it differs from the last scan. It stays pressed until the next scan starts, the next wheel
event, or a mode with another overlay or no overlay. The configuration scans on it:

```properties
text-mode.scan=+isscreensettled
```

- Each 40 ms, the overlay captures a thumbnail of its area, at an eighth of the size of the capture
  of a scan, and compares it with the thumbnail of the last scan. One chunk that changed is a
  change.
- After a change, the area is still when it does not change in two captures in a row. The overlay
  waits 500 ms at most for the change, then 500 ms at most for the still area: an app can take that
  long to change its screen, and a spinner does not stop the wait.
- After a move of the overlay area, the overlay does not compare the new area with a scan of
  another area. It waits only for the new area to be still.
- Another click or key press during the wait starts its 500 ms again.
- While an indicator animation that has an end plays, as a click burst, the wait takes no capture:
  the captures would cost frames of the animation. The 500 ms start when the animation ends. An
  animation that repeats without end does not hold the wait.
- A change of a quarter or more of the chunks, as a new page, presses `isoverlaystale` until the
  next scan ends. A smaller change, as a blinking caret or one edited line, does not, and its scan
  does not either.
- A click or a key press during the wait after a wheel event starts no other wait: the wait after
  the wheel event presses `isscreensettled` if the area changed.
- A scan that starts during the wait, such as the scan of a `scan` command, ends the wait: that
  scan reads the area as it is.

**`buffer-key-events-until-scan`**: If `true`, the key events wait in a buffer until a scan ends:
during the first scan of a mode, and while `isoverlaystale` is pressed, after a wheel event or a big
change of the area. They also stop waiting when the wait ends with no change. Without a scan on
`isscreensettled`, they wait until the next scan. They then run in order, and the app gets each
one that no combo eats. While a `start-wheel` scrolls, the key events run at once. If the
last scan found no element, or failed, the key presses in the buffer are dropped. The release of a
key that was down before the wait still runs. Default: `false`.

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

- The box is the element. Its border is inside it, as in a hint box.
- The paddings make the box larger than the element. With paddings equal to the border thickness, the
  border goes around the element and does not cover it.
- The shadow is only outside the box, so it does not cover the element.

```properties
ui-hint-mode.overlay.ui-element-box-border-color=#2EA043
ui-hint-mode.overlay.ui-element-box-border-opacity=1
ui-hint-mode.overlay.ui-element-box-border-thickness=2
ui-hint-mode.overlay.ui-element-box-horizontal-padding=2
ui-hint-mode.overlay.ui-element-box-vertical-padding=2
```

### Accessibility UI hints

Accessibility UI hints are on the UI elements: buttons, links, text fields, checkboxes. On Windows,
mousemaster finds the elements with UI Automation. On macOS, it finds them with the Accessibility
API, and needs the Accessibility permission.

```properties
ui-hint-mode.overlay.type=ui-accessibility
ui-hint-mode.overlay.area=active-screen
ui-hint-mode.overlay.selection-keys=selectionkey
```

**`area`**: Where mousemaster finds the elements:

| Value | Area |
|-------|------|
| `active-screen` | Each visible window on the screen with the cursor. |
| `all-screens` | Each visible window on each screen. |
| `active-window` | The active window. On Windows, the area also has its popups (menus, lists, dialogs), with their parts outside the window. On macOS, only the active window. |
| `last-selected-hint-cell` | The cell of the last selected hint. |
| `last-overlay-area` | The area of the overlay of the previous mode. |

- If you scale, move or inset an `active-window` area, mousemaster scans it as an `active-screen`
  area: each visible window in the rectangle.
- A scan of more than one window takes more time. The hints show when the scan ends. mousemaster
  continues to respond during the scan.
- On Windows, an element gets a hint if its center is in its window and in the area, and no other
  window covers its center. The element keeps its full size. mousemaster ignores minimized windows
  and windows that let clicks through.
- On macOS, mousemaster cuts each element to the area. An element that is fully under a window in
  front gets no hint. Menus, the Dock and the menu bar do not count as windows.
- mousemaster also ignores the windows of other virtual desktops and of suspended apps.

### Vision UI hints

mousemaster finds vision UI hints in a screen capture, not with the accessibility API. It finds the
ink: the pixels that are different from their background. Ink that is close together gets one hint.
Vision UI hints also work on games, canvases and remote desktops. They do not know what an element
is.

```properties
ui-hint-mode.overlay.type=ui-vision
ui-hint-mode.overlay.area=active-screen
ui-hint-mode.overlay.vision-density=6
```

- The capture is the rectangle of the area, with what is on top of it. The capture of an
  `active-window` area also has the popups of the window, with their parts outside the window: on
  Windows its menus, lists and dialogs, as with accessibility UI hints, and on macOS the windows of
  its app in front of it, such as an open menu. Nothing around the window and its popups gets a
  hint. The popups count only for an `active-window` area that you do not scale, move or inset.
- On macOS, the capture needs the Screen Recording permission.

**`vision-density`**: How much the detection finds, from `1` to `8`. A higher value gives more hints,
on smaller things. Default: `6`.

- `1` ignores plain text. It finds the ink that has no gap: an icon, a filled button, a checkbox, a
  picture. It also finds what a border surrounds on all sides: a field, a button with a border.
- `2` to `7` find bounded regions: a button, a field, a panel. Each step accepts a smaller margin
  between the border of a region and its content.
- `8` adds the ink that no region holds, cut at its gaps.
- At each density, a gap between ink of two colors cuts a region. From density `2`, a link in a
  sentence, or gray text next to black text, gets its own hint.

A hint shows that something is drawn there, not that you can click it. Decrease the density when the
labels hide what you read. Increase it when something that you can click has no hint.

**`vision-min-size`**: The minimum size of an element, from `0` to `1000`, in pixels at a 100%
scale. An element narrower or shorter than this size gets no hint. mousemaster measures the element
before it trims the element to its ink. Use it to ignore thin lines, such as separators. Default:
`0`.

```properties
ui-hint-mode.overlay.vision-min-size=6
```

### OCR UI hints

For built-in navigation and word labels, see [Vim mode](#vim-mode).
To make your own text hints, set `overlay.type=ui-ocr`.

The built-in OCR models read text from a screen capture, even if the app supplies no
accessibility text. They support Latin, Cyrillic, Greek, Chinese, Japanese, Korean, Arabic,
Hebrew and Thai. A new scan reads only lines whose pixels changed.

```properties
text-hint-mode.overlay.type=ui-ocr
text-hint-mode.overlay.area=active-window
text-hint-mode.overlay.ocr-unit=word
```

- The capture rules of [vision UI hints](#vision-ui-hints) apply.
- The words that are together on the screen, such as a column, a sidebar or a card, are in one
  block. Two words are in the same block if they are near, they have the same
  background, even a blurred one, and no line is between them. A highlighted item of a list
  stays in the block of the list. Line numbers are a block of their own.
- The reading order is block by block, then line by line. The gaps that go fully across
  the screen give the order of the blocks. The gaps from left to right give rows. Without
  them, the gaps from top to bottom give columns. Each row or column gets its order in the same
  way. Without either kind of gap, the top block comes first, and the others get their
  order in the same way.
- On a screen at 300% or more, the OCR engine reads the capture at a lower resolution. The
  scan is faster, and the text stays at 150% of its size or more.
- For 10 minutes after a scan, a scan of an area that did not change shows its hints at once.
  Both scans must have the same `ocr-language` and `ocr-engine`. A background scan reads an area
  again once it changed and then stayed the same for half a second. The background scan waits while
  hints show or the mouse or the target moves. On Windows, it also waits while an indicator that is
  not excluded from captures ([`exclude-from-capture`](#capture-exclusion)) shows.
  - A scan after `shrink-overlay` or `move-overlay-to`, or with an `area` of the text at the
    target, gets no background scan.
  - On Windows 10, every scan captures the screen, and no background scan runs.
  - Before Windows 11 24H2, an area changes when anything on its screen changes.

**`ocr-unit`**: The [object of the text](#points-of-the-text) that gets a hint: `character`,
`word`, `long-word`, `line` or `block`. Default: `word`.

- The gaps in the ink of a word give the cells of its characters. Characters whose ink touches
  get equal parts of that ink.
- The cell of a word goes from its first character to its last character.
- The cells of a line reach the middle of the gaps to the lines above and below it, so the cells
  of a block meet. An empty line has cells of its own.

A switch between two modes that differ only by `ocr-unit`, `ui-order` or `box-center` builds the
hints from the text of the last scan: it does not scan again.

With `target.follows=text`, after a new scan, the target stays on its text if that text
moved. The move of the text is the offset by which the most words of the block of the target
moved. The move counts only if a quarter or more of the words that are still in the area moved by
it. If the text of the target left the [viewport](#mouse-commands), the target goes to the
nearest character in the viewport. Without a viewport that has the target in it, the area takes
its place. A target outside the area does not move. The first scan of a mode does not move the
target.

A gap between two lines of a block that has room for one line or more is empty lines. Each
empty line is a cell at the left edge of the block, with each `ocr-unit`. The number of empty
lines is the height of the gap divided by the pitch of the lines. The pitch is the height of a
line plus the smallest gap between two lines of the block.


**`ocr-language`**: The language that the OCR engine reads, as a language tag: `fr-FR`, `ja`.
Default: none, which finds the script of each line. The engine reads a language other than
Chinese, Japanese, Korean, Arabic, Persian, Urdu, Hebrew and Thai as Latin, Cyrillic and Greek text.

```properties
text-hint-mode.overlay.ocr-language=fr-FR
```

**`ocr-engine`**: The OCR engine that reads the text: `accurate` or `fast`. Default: `accurate`.
The `fast` engine reads faster and gets fewer words right. Without an `ocr-language`, it reads all
the lines of a screen in the script of most of its widest lines. When no script has most of them,
each line gets its own script. It reads a line in another script only when it cannot read the line
well. So it can read some lines of another script wrong, such as the Korean labels of an app around
an English text.

```properties
text-hint-mode.overlay.ocr-engine=fast
```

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

- A match is on the text of a block: its lines, with a line break between two lines. Each
  character is at its [column](#points-of-the-text), and a blank column is a space: a line starts
  with its indentation. An empty line has no text.
- In a `regular-expression`, `^` and `$` match at the start and the end of each line. `\A` and `\z`
  match at the start and the end of the block.
- In a `regular-expression`, `\s+` also matches a line break: `last\s+word` finds the two words
  on one line or on two.
- In a `regular-expression`, a letter after `\` is no uppercase letter for
  `case=exact-if-uppercase`: `\S` is a class.
- In a `regular-expression`, `\w`, `\d`, `\s` and `\b` take the letters and the digits of all
  languages: `\bcafé\b` finds `café`.
- A pattern that is not valid matches nothing. A pattern match stops after 50 milliseconds with no
  match: some patterns take a very long time on some texts.
- Matches do not overlap: the next match starts after the end of a match. `aa` finds one match in
  `aaa`. In a pattern, the end of a line is a match only before the other matches of its line.
- The cell of the hint of a match is its characters on the line of its first character. The
  cell of a `word-starts` match also has the characters between its fragments.
- A match can have no character on the screen: `^`, `$`, a line break or the indentation of a
  line. Its cell is then the next character of its line, or else the previous one. On an empty
  line, its cell is the empty line.
- While the hints are on the matches, `isoverlayempty` is pressed only if the scan found no text:
  no match leaves it released.
- `isnomatch` is pressed while the text of the register is not empty and has no match in the text
  of the last scan. `ismatchpatternempty` is pressed while the mode has no text to match: no
  `match-pattern`, or a pattern with no text.
- `{matchcount}` in the [text](#text) of an indicator layer shows the number of matches in the
  text of the last scan, whatever the `filter`. `{matchindex}` shows the index of the match that
  the target is in, from 1, or `-` if the target is in no match.
- A switch between two modes that differ only by these properties builds the hints from the text
  of the last scan.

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
| `range-end-included` | `true` | If `false`, the last unit of the range, in the order of the text, is not in the range, unless the two ends are on one character. A range that ends on the first character of a line thus ends at the end of the line before, without the line break. When a `next-<object>-start` puts the target on the last character because no start follows, the range keeps that character. |
| `range-rectangle-enabled` | `false` | If `true`, the range is the rectangle around its two end characters. It has the characters of each block that have their center in it. A rectangle does not take `range-unit`. |

- The range goes from the character nearest to the target to the character nearest to the
  other end.
- After a scan, the other end moves by the distance that the text at the target moved.
- A scroll can move a part of the range out of the area: the viewport while the target is in
  it, else the area of the overlay. The range keeps that part, and `copy.range` copies it with
  the rest. A layer with `area=range` shows only the part in the area.
- When a scan does not find the text of the target, the other end goes to the target.
  `israngelost` is then pressed until the next key event.
- **`swap.range`**: The target and the other end change places.
- **`swap.range-columns`**: The target and the other end change their x coordinates. A
  rectangle thus changes the corner of the target.
- **`move-range-to.<object>`**: Makes the [object](#points-of-the-text) at the target the range:
  the other end goes to its first character, and the target to its last one. On a blank
  between two words, the word is the blank. On an empty line, the paragraph is the gap.
  - `<object>-outer` takes the object and the blank or the gap after it, or before it if none
    is after. On a blank, it takes the blank and the object after it. A character, a line and a
    block have no blank or gap around them.
  - The range becomes the object when it is one character. For `line`, `paragraph`, `gap` and
    `block`, it also becomes the object when it is in one line and does not have all the
    object. Else the range grows at the target by one object: after the target, or before it
    when the target is the first end. For these four objects, it grows from the end of the line
    of the target. When it grows before the target, it grows from the start of that line.
  - With a [multiplier](#multiplier) n, the range gets n objects. A blank or a gap counts as
    one: `move-range-to.word` with 3 takes a word, the blank after it, and the next word.
    Characters stay on the line of the target.
  - `parentheses`, `square-brackets`, `braces` and `angle-brackets`: the text in the nearest
    pair around the target. Out of a pair, the next pair of the line of the target. A range of
    more than one character takes the nearest pair around it that has more text. The outer
    object has the brackets. A multiplier n takes the n-th pair around.
  - `double-quotes`, `single-quotes` and `backticks`: the text between two quotes of the line of
    the target. The quotes pair up from the start of the line, and a quote after `\` does not
    count. Out of quotes, the next pair after the target. A range that already is the text
    between the quotes, or a multiplier of 2, also takes the quotes. The outer object has the
    quotes and the blank after them, or before them if none is after.
  - `tag`: the text between an XML tag and its end tag in the block of the target. The outer
    object has the two tags. A range of more than one character takes the next larger text:
    the text of its pair, its two tags, then the text of the pair around it. A multiplier n
    takes the n-th pair around. A tag with no end tag, as `<br>`, is in no pair.
  - `match`: the [match](#the-match) of the `match-pattern` of the overlay that has the
    target, or else the next match. `previous-match`: the match that has the target, or
    else the match before, and the target goes to its first character. A range of more than
    one character grows: `match` puts the target on the last character of the next match,
    and `previous-match` on the first character of the match before. A multiplier n takes
    n matches. The matches wrap with the `cycle-wrap-enabled` of the pattern.
- Without `range-enabled`, the two `swap` commands and `move-range-to` do nothing.
- While a vertical nudge goes to the last cell of each line (see
  [Points of the text](#points-of-the-text)), a rectangle goes to the end of each of its lines.
- **`copy.range`**: Copies the text of the range to the copy destination (see
  [Registers](#registers)). Each character is at its column, and a blank column is a space.
  A line break separates two lines.
  - The first line starts at its first character. Each other line starts at the left edge of
    its block: its indentation is spaces.
  - With a `range-unit` of `line`, `paragraph`, `gap` or `block`, the first line also starts at
    the left edge of its block, and the text ends with a line break.
  - With `range-rectangle-enabled`, the range is a box on the screen, and the copy has one line for
    each row of text in the box. A tab separates two columns of a table:

    ```
    a.mp3<tab>Monday
    b.mp3<tab>Tuesday
    ```

    An empty cell keeps its tab, so the columns stay aligned. Lines that start farther to the right
    than the other lines of their column keep that indentation as spaces.
  - Without text in the range, it does nothing.
- **`copy.<unit>`**: Copies the unit at the target as `copy.range` does with that `range-unit`,
  and the range does not change. The units are the values of `range-unit`: `copy.word`, for
  example. When the target is on a match, the unit is at the last character of the match: in a
  search field, the word where the search ends.
- **`copy-pattern.range`**: Copies the text of the range as a `regular-expression` that finds
  only this text. A `\` goes before each character with a meaning in a regular expression,
  as `.` or `(`.
- **`copy-word-pattern.range`**: Copies the text of the range as `copy-pattern.range` does,
  with `\b` at each end that is a letter, a digit or `_`. The pattern then finds only whole
  words: `\bcat\b` does not find `cats`.
- `{copiedtext}` in the [text](#text) of an indicator layer shows the text of the last
  copy: `copy.range`, `copy.<unit>`, `copy-pattern.range`, `copy-word-pattern.range`,
  `copy.field`, `cut.field` or `copy.<register>`. A space separates its lines.
- `{rangesize}` in the [text](#text) of an indicator layer shows the size of the range while
  `range-enabled` is `true`: `3x4` for a rectangle of 3 lines and 4 columns, else the number of
  lines, or the number of columns of a range in one line with a `range-unit` other than `line`.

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
If the page cannot scroll down, the target goes to the last line. If it cannot scroll up, the target stays put.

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
  with its own hints keeps the keys before its last key when its hints show again. You can then
  select a neighbor hint with one key. With `deselect-all` in the mode that shows the hints again,
  no key stays typed: `pick-mode.deselect-all=wait-0`.
- **`to.<mode>`**: Switches to the mode after a selection: `hint-mode.to.normal-mode=+selectionkey`.
- **`move-to.<point>`** / **`move-target-to.<point>`**: Move the mouse or the target to a point:
  - `target` (`move-to` only) and `mouse` (`move-target-to` only).
  - `last-selected-hint`: the [hotspot](#hotspots) of the last selected hint.
  - `overlay-center`: the center of the hints that the typed selection keys keep. It is the point of
    `target.follows=overlay-center`.
  - `first-hint`: the hotspot of the first hint that the typed selection keys keep, in the order of
    the hints. With a [multiplier](#multiplier) n, the n-th one, or the last one if there are fewer.
  - `cell-center`: the center of the cell that the mouse or the target is in, or of the nearest cell.
    If it is in more than one cell, such as nested UI elements, the smallest cell applies.
  - `cell-top`, `cell-bottom`, `cell-left` and `cell-right`: the nearest point of a cell edge on that
    side of the mouse or the target. The edge of the cell that it is in comes first, the smallest
    cell as for `cell-center`. If it is in no cell and no cell edge is on that side, it goes back
    to the nearest edge of that type: for `cell-left`, the nearest left edge of a cell. A right or
    bottom edge is the last pixel of its cell, so the point stays in the cell.
  - `next-saved-position` and `previous-saved-position` (`move-target-to` only): the character of
    the next or the previous position of the [`saved-hints`](#saved-hints) history, in the order
    of the text, from the target. After the last one, the first one comes. With a
    [multiplier](#multiplier) n, the n-th one. Without a position on the text apart from the
    target, the command fails.
  - `range-start` and `range-end`: the first and the last character of the
    [range](#the-range), in the order of the text. The range stays the same: when the target
    goes to one of these characters, the other end goes to the other one. A `move-to` fails
    when a scroll moved that character out of the area.
  - The [points of the text](#points-of-the-text) (`move-target-to` only).
  - `change-start` and `change-end` (`move-target-to` only): the first and the last new character of
    the change. The change is the text that the last scan shows in place of the text of the scan
    before it: a line that changed in place, or a run of lines where lines came or went, without the
    characters at its start and its end that stayed the same. The lines of the two scans pair in
    their order on the screen, from top to bottom and from left to right: a change can make the scan
    read the blocks in another order. A line break counts as a character: the join of two lines is a
    change. A scan of the same screen keeps the change. When the text changed at more than one
    place, the change is the place nearest to the target. When the change only removed text,
    `change-start` is the character after the removed text and `change-end` the character before it.
    At the end of a line, `change-start` is the character before it too. Without a change, the
    command fails.

With a wait, the mouse goes to a hint one second after the last key event, and the mode ends. The
hint is the first hint that the typed selection keys keep. With no typed selection key, it is the
first hint of the overlay:

```properties
hint-mode.move-to.first-hint=wait-1000
hint-mode.to.normal-mode=+selectionkey | wait-1000
```

`selection-keys=none` with a mutation shows the labels only while a key is pressed. `select` then
works with the keys of each branch:

```properties
virtual-key.labels=released
grid-mode.overlay.selection-keys=none | _{labels} -> selectionkey
```

`target.follows=overlay-center` does nothing for a grid that follows the target: a grid with
`area-center=target`, or with `area-center=mouse` while the mouse follows the target.

### Points of the text

In a [`ui-ocr`](#ocr-ui-hints) overlay, `move-target-to.<point>` also takes the points of the
text. A point is the center of a character or of an empty line. The points start from the character
nearest to the target, and go across lines in the reading order. If the target is to the left or to
the right of a line, inside the block of that line, the points start from the nearest character of
that line. A click in a text field does the same. The name of each point has one object of the
text:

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
- If there are fewer than n, the point goes to the farthest one. A `next-` or `previous-` point then
  continues to the last or the first character.
- A `line` point goes from the whole line of the target: from the middle of a line,
  `previous-line-start` goes to the line before.
- When no start or end comes after the target, a `next-` point goes to the last character. From
  the last word, `next-word-start` goes to the last character. When none comes before the target,
  a `previous-` point goes to the first character.
- A percent rounds up: of four lines, `middle-line` goes to the second. More than 100 percent does
  not move the target.
- A column has the median width of the characters of the block. A wide character takes two
  columns, and a blank between two words takes one column. The columns of a line start at
  the left edge of its block. A line end takes no column, and an empty line takes one. A column
  past the end gives the last character.
- A point that finds no character does not move the target: `gap-start` outside a gap, or
  `first-gap` in a text with no gap.
- On a blank that is in no object, the object is the blank, as for `move-range-to`: on the blank
  of `foo bar`, `word-end` is the blank.
- After `line-end`, `next-line-end` or `previous-line-end`, a vertical nudge goes to the last
  cell of each line.

### Hotspots

The hotspot of a hint is the point where a selection of the hint puts the target. (The hotspot of a
cursor is the point that clicks.) The box of a hint stays where [`box-center`](#box) puts it, at
the center of its cell by default.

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

In a `ui-ocr` overlay, the hotspot is the center of a character of its cell. It is the character
at the point that `cell-x-percent` and `cell-y-percent` give. Else, it is the nearest character on
the nearest line to that point.

The speed and nudge properties of `hotspots` are in [Movement properties](#movement-properties).

- **`nudge-hotspots.<direction>`**: Moves the hotspots by `hotspots.nudge-distance`.
- **`start-move-hotspots.<direction>`** / **`stop-move-hotspots.<direction>`**: Start and stop a
  move of the hotspots, with the `hotspots` speed.
- A hotspot can go out of its cell, but not out of the screen of its hint. When each hotspot is at
  the edge of its screen, a nudge or a move in that direction does nothing.
- A new `cell-x-percent` cancels the horizontal nudges and moves. A new `cell-y-percent` cancels the
  vertical ones.
- A mode without hints cancels the nudges and moves, and stops a move.
- Two modes have the same overlay settings if they have the same `type`, `area`, `area-*`, `grid-*`,
  `group-*`, `ui-order`, `label-length`, `same-key-labels-first` and `vision-*` values. A mode
  with the same overlay settings keeps the hotspots where the commands put them:
  `pick-mode.overlay=hint-mode.overlay` with `pick-mode.hotspots=hint-mode.hotspots`.
- A hint without a cell, such as a saved position, has its hotspot at its center.
- A [saved hint](#saved-hints) has its hotspot at the position where you saved it. It does not move
  with the other hotspots.
- `ishotspotscentered` is pressed while the hotspots are at the centers. `ishotspotsmoving` is
  pressed while they move. See [built-in virtual keys](combo-reference.md#built-in-virtual-keys).
- When the hotspots are not at the centers, the overlay draws the hotspot of each hint behind the
  boxes, with the `hotspot-box-*` and `hotspot-line-*` properties. Their opacities are `0` by
  default: set them to show the hotspots. While the hotspots are at the centers, the overlay draws
  only the hotspot of a saved hint that is not at its center.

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
| `box-center` | `cell-center` | Where the center of a box is. `cell-center`: the center of its cell. `next-character`, in a [`ui-ocr`](#ocr-ui-hints) overlay only: the character after the cell. After the last character of a line, a place of the size of that character, after it. The box then does not hide the text of its cell. |
| `box-color` | `#000000` | The fill of a hint box. |
| `box-opacity` | `0.3` | The opacity of the fill. |
| `box-border-thickness` | `1` | The thickness of the border. |
| `box-border-length` | `10000` | The length of the border from each corner of a box. A low value draws short marks at the corners. |
| `box-border-color` | `#FFFFFF` | The color of the border. |
| `box-border-opacity` | `0.4` | The opacity of the border. |
| `box-border-radius` | `0` | The radius of the corners, from `0` to `1000`. |
| `box-framed` | `true` | If `false`, only the lines between the boxes show, with no frame around the grid. |
| `box-width-percent` / `box-height-percent` | `1` | The size of a box in its grid cell. Less than `1`, a box is at least the size of its label and padding: `0` fits each box to its label. Grid only. |
| `box-horizontal-padding` / `box-vertical-padding` | `0` | For a hint that is not in a grid, the space between the label and the edge of the box. In a grid, each box is larger than its cell by the padding on each side. |

#### Box shadow

| Property | Default | Description |
|----------|---------|-------------|
| `box-shadow-opacity` | `0` | The opacity of the shadow. `0` shows no shadow. |
| `box-shadow-blur-radius` | `10` | The blur radius, from `0` to `1000`. |
| `box-shadow-color` | `#000000` | The color of the shadow. Where two shadows meet, their colors mix. |
| `box-shadow-stack-count` | `1` | How many times mousemaster draws the shadow on itself, from `1` to `100`. |
| `box-shadow-horizontal-offset` / `box-shadow-vertical-offset` | `0` | The offset, from `-100` to `100`. |

#### Font

| Property | Default | Description |
|----------|---------|-------------|
| `font-name` | `Consolas` on Windows, `Menlo` on macOS | The font of the labels. |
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
| `font-shadow-stack-count` | `1` | How many times mousemaster draws the shadow on itself, from `1` to `100`. |
| `font-shadow-horizontal-offset` / `font-shadow-vertical-offset` | `0` | The offset of the shadow, from `-100` to `100`. |

For the selected, focused, saved and prefix keys, see [Hint font states](#hint-font-states).

#### Background

The background is one box behind the hints. It covers the overlay area, not only the hints.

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
| `group-box-border-length` | `10000` | The length of the border from each corner. |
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

- Each hotspot box casts its own shadow, only outside the box. The hotspot lines cast one shadow
  together: where the shadows of two lines meet, their colors mix. A line is drawn over its shadow.
- The shadow of a hotspot box has one color: the color of the gradient at the center of the box.

The `saved-` box properties are in [Saved hints](#saved-hints). The transition and fade properties
are in [Transitions](#transitions).

### Gradients

A color can be a gradient: two or more colors with equal spaces between them. The colors blend in
the OkLab color space. An opacity applies to the whole gradient.

```properties
hint-mode.overlay.box-color=#FF0000 #FFA500 #FFFF00 #00FF00 #800080
hint-mode.overlay.background-color=across-screen left-to-right #FF6B00 #FF006E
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
  - `per-hint` (default): each hint has one color.
  - `per-group`: each group has one color. It needs a span larger than a group: not
    `across-group` or `across-box`.
  - `per-pixel`: the colors blend inside each box, and continue into the next box.
- **`in-turn`**, in place of a direction: the colors do not blend. Each hint (with `per-hint`) or
  each group (with `per-group`) takes the next color. The order is the order of the hints: a
  grid row by row from the top, UI hints in their `ui-order`. After the last color, the first color
  comes again. You cannot use `in-turn` with an `across-` keyword, with `per-pixel` or in an
  indicator color.

```properties
hint-mode.overlay.box-color=per-group in-turn #E06C75 #98C379 #61AFEF
```

- With `per-hint`, each hint takes the color at its center. Its boxes and its hotspot line show that
  color. With `top-to-bottom`, a grid row has one color.
- A grid without groups, such as a grid without `selection-keys`, is one group. With `per-group`,
  all its boxes have one color.
- Hints without a grid (UI hints and position history hints) are in groups too. The hints with
  labels that differ only in the last key are one group. With the labels `a b c da db dc`, `a b c`
  is a group and `da db dc` is another. With `per-group in-turn` and labels of 2 keys, each first
  key then gets its own color.
- mousemaster draws a decoration cell and the background as boxes. A shadow takes its color at each
  box, as a box does.
- A label takes one font, outline and shadow color: the color at its hint (`per-hint`), of its
  group (`per-group`), or its turn color (`in-turn`). The letters never blend, and `per-pixel`
  does not change this. A decoration label takes the color at its cell.
- Where the shadows of labels of different colors meet, their colors mix.

`color-alias.<name>` gives a name to a color or a gradient. Each color property can use the name as
its value, and so can a CSS property of a [text style sheet](#text):

```properties
color-alias.accent=left-to-right #FF6B00 #FF006E
hint-mode.overlay.box-border-color=accent
```

### Decorations

Decorations are grids that mousemaster draws over the hints. They do not select. There are three
levels, with the same properties. Each property name starts with the level:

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
| `<level>-box-border-length` | `10000` | The length of the lines from each corner. A low value draws short marks, such as a `+` at the center of a 2×2 decoration. |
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

### Hint font states

Each key of a label has a state:

- **Focused**: the next key to type.
- **Selected**: a key that you typed.
- **Normal**: the other keys.

At the start, `J` of `JKK` is focused. After you type `J`, `J` is selected and the first `K` is
focused. After you type `K`, `J` and the first `K` are selected, and the last `K` is focused.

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

- Each state has these properties: `font-name`, `font-weight`, `font-size`, `font-color`,
  `font-opacity`, `font-outline-thickness`, `font-outline-color`, `font-outline-opacity`,
  `font-shadow-blur-radius`, `font-shadow-color`, `font-shadow-opacity`, `font-shadow-stack-count`,
  `font-shadow-horizontal-offset` and `font-shadow-vertical-offset`.
- `font-spacing-percent` and `font-vertical-alignment` have no states. `prefix-font-spacing-percent`
  and `prefix-font-vertical-alignment` apply only to a prefix in the background.
- The fallback looks at the properties of the mode first, then at the properties of its parent.
- A [mutation](#mode-property-mutation) of a font property also changes the properties that fall
  back to it, if they are not set. For example, a mutation of `font-color` also changes
  `selected-font-color`, if `selected-font-color` is not set.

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

These commands act on the overlay of the mode, whatever its type. The overlay area is the area of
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

- **`shrink-overlay.<direction>`**: Keeps the half of the overlay area on that side.
- **`move-overlay-to.<area>`**: Moves the overlay area to `area-above`, `area-below`, `area-left` or
  `area-right`: the area of the same size next to it on that side. The center of the area stays on a
  screen.
- **`scan`**: Scans the area of a [UI hint](#ui-hints) overlay again, for example after a click
  changed the window. The hints of the new scan replace the hints of the overlay.
  `scan=-isoverlayareamoving wait-100` scans again 100 ms after the overlay area stops. With
  `area=active-window`, a switch to another window moves the area.
- **`move-target-to.<point>`** / **`move-to.<point>`**: See [Hint selection](#hint-selection).
- **`cycle-next.hint`** / **`cycle-previous.hint`**: Move the target to the hotspot of the next or
  the previous hint. A grid has its hints row by row from the top, and UI hints are in their
  `ui-order`.
  - The cycle counts from a cell, and from the side of the hotspot of that cell that the target is
    on. The cell is the cell that the target is in, or else the nearest cell at the height of the
    target.
  - With no cell at the height of the target, the next hint is the first hint below the target.
  - With `ui-order=reading`, the cycle counts from the character nearest to the target, in the
    reading order.
  - After the last hint, or before the first one, the target does not move, and `iscommandfailed` is
    pressed.
  - **`overlay.cycle-wrap-enabled`**: If `true`, the hint after the last one is the first one, and
    the hint before the first one is the last one. Default: `false`.
- **`cycle-next.<pattern>`** / **`cycle-previous.<pattern>`**: Move the target to the next or the
  previous match of a [pattern](#patterns), in the text of the last scan. The hints of the overlay
  do not change.
  - The next match is the first match that starts after the character of the target. For
    `cycle-previous`, it is the last match that starts before it. The character of the target is
    the character nearest to the target.
  - After the last match, or before the first one, the target does not move, and `iscommandfailed`
    is pressed. A pattern with no text has no match.
  - A cycle of the `overlay.match-pattern` moves the start point of `target.follows`.
- **`cycle-first.<pattern>`** / **`cycle-last.<pattern>`**: Move the target to the first or the
  last match of a [pattern](#patterns), in the text of the last scan. With a
  [multiplier](#multiplier) n, the target goes to the n-th match from the first one, or from the
  last one. Without a match, the target does not move, and `iscommandfailed` is pressed.
- **`start-move-target.<direction>`** / **`stop-move-target.<direction>`**: Start and stop a move of
  the target, with the `target` speed. While the mouse follows the target, they move the mouse, with
  the `mouse` speed. A switch to a mode where the mouse follows the target stops a move of the
  target. `istargetmoving` is pressed while the target moves.
- **`nudge-target.<direction>`**: Moves the target by `target.nudge-distance`. While the mouse
  follows the target, it moves the mouse by `mouse.nudge-distance`.
- **`nudge-hotspots`**, **`start-move-hotspots`**, **`stop-move-hotspots`**: See
  [Hotspots](#hotspots).

The name of a command tells what it moves:

| What moves | Jump to a place | Move by a distance | Start and stop a move |
|------------|-----------------|--------------------|-----------------------|
| The mouse | `move-to` | `nudge` | `start-move`, `stop-move` |
| The target | `move-target-to` | `nudge-target` | `start-move-target`, `stop-move-target` |
| The hotspots | – | `nudge-hotspots` | `start-move-hotspots`, `stop-move-hotspots` |
| The overlay area | `move-overlay-to`, `shrink-overlay` | – | – |
| The caret of a [field](#registers) | `move-caret-to` | – | – |
| The wheel | `wheel-to` | `nudge-wheel` | `start-wheel`, `stop-wheel` |

After `shrink-overlay` or `move-overlay-to`, the overlay shows what is in its new area:

- A grid puts its cells in it.
- UI hints find the elements in it, with a new scan.
- Position history hints show the positions in it.

A mode with the same overlay settings (see [Hotspots](#hotspots)) keeps the overlay area where the
commands put it.

## App aliases

An app alias gives a name to one or more apps, by their executable names:

```properties
app-alias.browserapp=firefox.exe chrome.exe msedge.exe
```

- The names must match exactly, with the same uppercase and lowercase letters.
- On macOS, put a name that has a space in double quotes: `app-alias.settingsapp="System Settings"`.
  On Windows, write the name without its spaces.

A precondition can use the alias. `_{browserapp}` is true when one of the apps is the active app.
`^{browserapp}` is true when another app is the active app:

```properties
idle-mode.to.browser-mode=_{browserapp}
browser-mode.to.idle-mode=^{browserapp}
```

## Position history

A position history keeps positions of the [target](#target). While the mouse follows the target,
these are mouse positions. A hint mode can show the saved
positions as hints.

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
| `<history>.isolation` | `none` | `active-app` keeps a separate list of positions for each app, by its executable name. `combo-completing-key` keeps a separate list for each key that completes the combo of a command. `none` keeps one list. |
| `<history>.follows` | `none` | `text` keeps each position on its text: see [Positions that follow the text](#positions-that-follow-the-text). `none` keeps it at its point of the screen. |
| `<history>.cycle-wrap-enabled` | `true` | `true` continues a cycle at the other end. `false` makes the history a list with an end: see the rules below. |
| `<history>.cycle-unsave-enabled` | `false` | `true` makes a cycle unsave the position that it goes to: each cycle goes to a new position. A cycle that fails because the text of its position is not on the screen any more also unsaves it. `unsave` after the cycle cannot do this: it unsaves the position at the target, and a failed cycle leaves the target where it was. |

The commands:

- **`save.<history>`**: Saves the position of the target. If the target is on the hotspot of the
  last selected hint, the history also keeps that hint (see [Saved hints](#saved-hints) and the
  indicator [`position-anchor`](#position)).
- **`save-hints.<history>`**: Saves the hotspot of each hint that the mode shows, in the order
  of the hints. A hint that the typed selection keys hide is not saved. Of more hints than
  `max-count`, it saves the first ones.
- **`save-range.<history>`**: Saves the part of each line of the [range](#the-range) as a saved
  range, from the first line. A cycle to a saved range moves the target to the character of its
  part on the side of the target. While the range is on, the other end of the range goes to the
  character on the other side.
- **`save-match-lines.<history>`**, **`save-no-match-lines.<history>`**: Save the start of each line
  of the [range](#the-range) that has a [match](#the-match) of the `match-pattern`, or that has
  none. A match is on the line of its first character. Without `range-enabled`, they take the lines
  of all the text of the last scan.
- **`unsave.<history>`**: Removes the saved position that the target is on.
- **`toggle-save.<history>`**: Removes the saved position that the target is on. If the target is
  not on a saved position, saves the position.
- **`clear.<history>`**: Removes all the positions.
- **`sort-in-reading-order.<history>`**: Puts the positions in the reading order of the last scan
  (see [OCR UI hints](#ocr-ui-hints)): `cycle-first` then goes to the first one in the text.
  Without a text, `iscommandfailed` is pressed.
- **`cycle-next.<history>`** / **`cycle-previous.<history>`**: Move the target to the next or the
  previous saved position. The mouse follows, unless `mouse.follows=none`. They take the
  [multiplier](#multiplier). Without a position to go to, the target does not move, and
  `iscommandfailed` is pressed.
- **`cycle-first.<history>`** / **`cycle-last.<history>`**: Move the target to the first or the
  last saved position. With a [multiplier](#multiplier) n, the target goes to the n-th position
  from the first one, or from the last one. Without a position, the target does not move, and
  `iscommandfailed` is pressed.

Rules:

- Each history has its own positions and its own cycle position.
- With `isolation=active-app`, the commands and the hints use the list of the active app.
  `max-count` applies to each list. `clear` removes only the positions of the active app.
- With `isolation=combo-completing-key`, a command uses the list of the key that completes its
  combo. Only commands can use such a history: not `overlay.type`, `overlay.saved-hints`, the
  position of an indicator or the `is…empty` key below.
- With `cycle-wrap-enabled=false`, a save puts the position at the end of the list. If the list
  already has that position, the older one is removed. It is the same position when it is on the
  same pixel. With `follows=text`, it is the same one up to half a line away in the same text,
  because two scans can give the same character at points that are some pixels apart.
- With `cycle-wrap-enabled=false`, `cycle-previous` after a save starts from the end: it first saves
  the place that the target leaves, so that `cycle-next` can come back to it.
- If the history has no position, a built-in virtual key is pressed: `is`, the name of the history
  without its hyphens, then `empty`. `_{isdragpositionhistoryempty}` is true while
  `drag-position-history` is empty. With `isolation=active-app`, it is the list of the active app.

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
- After an edit, a position stays on its character if the edit keeps that character. A position
  that is saved after an edit, before the next scan, belongs to the text of that scan.
- A cycle to a position out of the window scrolls back to it. A macro waits for the end of that
  scroll before its next move, and the keys that you type wait too, with
  `buffer-key-events-until-scan=true`.
- At the end of the scroll, the target goes to the text of the position: the text can be some
  lines away, when the app added lines above it.
- When no scan measured a scroll, as a scroll of several screens with the mouse, or when the
  window shows another tab, the distance is not known. Then the target goes to the text only if it
  is on the screen. If the window shows the same text again, the distance is known again.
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

- A hint is saved if you saved a position of the history on its hotspot, after you selected the
  hint. The overlay finds the hint again by its element (UI hints), by its cell (grids), or else by
  its center. A position saved at another place marks no hint.
- These properties replace the values of the box for a saved hint: `saved-box-color`,
  `saved-box-opacity`, `saved-box-border-color`, `saved-box-border-opacity` and the same four
  properties with `saved-ui-element-box-` and `saved-hotspot-box-`. A value that is not set is the
  value of the box, with its mutations.
- The `saved-font-*` properties replace the font of all the keys of a saved hint (see
  [Hint font states](#hint-font-states)).
- A saved hint stays when the typed keys hide the other hints.
- A save, an unsave or a clear of the history shows on the overlay immediately.
- `{savedhintcount}` in the [text](#text) of an indicator layer shows the number of saved hints of
  the overlay.

## Macros

A macro sends a sequence of key presses and releases, and runs commands, when its combo completes:

```properties
<mode>.macro.<name>=<combo> -> <output>
```

The output sends keys to the OS or to mousemaster, and runs commands:

| Output     | Meaning                                                             | Example     |
|------------|---------------------------------------------------------------------|-------------|
| `+key`     | Press the key. The OS gets it.                                      | `+leftctrl` |
| `-key`     | Release the key. The OS gets it.                                    | `-leftctrl` |
| `'text'`   | Type the text, whatever the active keyboard layout. The OS gets it. | `'hello'`   |
| `#key`     | Press the key. mousemaster gets it as from the keyboard.            | `#rightalt` |
| `~key`     | Release the key. mousemaster gets it as from the keyboard.          | `~rightalt` |
| `wait-N`   | Wait N milliseconds.                                                | `wait-50`   |
| `key`      | Tap: `#key ~key`.                                                   | `rightalt`  |
| `key-N`    | Held tap: `#key wait-N ~key`.                                       | `j-300`     |
| `@command` | Run the command. Write it as in a property, without the mode name.  | `@exit`     |

A key that `+key` presses repeats until its release, as a held key does, at the repeat delay and the
repeat rate of the OS.

The combos get a `#key` or `~key` move as a key of the keyboard, and the OS gets it when no combo
eats it. It waits as a key of the keyboard does: while the hints build, while
`buffer-key-events-until-scan` holds the keys and while a command waits for a smooth jump. A
virtual key does not wait, and the OS never gets it. When a key of the macro starts a jump, the
key after it keeps the time at which it was due, as a key that you type during a jump keeps its
time: `a-40` stays a 40 ms tap for `+a-0-200 -a`.

A command of the output runs as the same command of a combo runs, in the mode that is current when
the macro reaches it. A command that reads the key, as `select` does, gets the key that completed
the combo of the macro. `@` alone is a tap of the key that types `@`.

A macro runs its moves in order: a move waits for the commands before it to end. A `nudge-wheel`,
a `wheel-to`, a cycle that scrolls to a saved position and a `scan` end on their own. So does a
command that changes the text of `clipboard-register`. A `start-` command runs until its stop: the
next move does not wait for it.

A macro runs its moves up to its first `wait` as soon as its combo completes. If the same combo
also switches the mode, the macro runs first, then the mode switches.

The mode you are in when a `#` or `~` move runs sees it:

```properties
virtual-key.isdual=released
idle-mode.macro.open=+d -> @to.hint-mode #isdual
```

`hint-mode` sees the press of `isdual`, because the macro switches to `hint-mode` first.

A macro that sends keys to the OS waits for the previous one to end. A macro sends its keys to
the OS one at a time, about 1 ms apart. When the keys come all at once, some apps apply them in
the wrong order: Notepad on Windows 11 can do a Backspace before the Ctrl+V that comes before it.

A key that you press while such a macro sends its keys waits for the keys and the other moves up
to the next `wait` of the macro. The OS gets a key that you press during a `wait` after the keys
that the macro sends after the wait. The combos of that key run at once: `stop.macros` can stop
the macro.

A key that you press waits while a macro waits for its commands or during a `settle`. It also
waits while a macro that another macro started waits for its turn to send keys to the OS. Its
combos then see what the macro changed: after a `settle` and a `scan`, the new text of the screen.
A key that a macro or a play sends as from the keyboard waits for the other macros in the same way.
Between the plays of a [count](#multiplier), a key does not wait: `stop.macros` stops the plays
that are left.

For the full output syntax, see [combo-reference.md](combo-reference.md#macro-output-syntax).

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

`stop.macros` stops the macros that run and the macros that wait for their turn, also a macro
whose own key runs it: none of them runs another move. mousemaster releases the keys that macros
pressed with `+`, also a key that a macro which ended holds, and the keys that the stopped macros
pressed with `#`.

```properties
normal-mode.stop.macros=+esc
```

When a command of a macro fails, the macro stops: it runs no more move. It releases the keys that
it pressed, as `stop.macros` does, and the other macros continue.
[`iscommandfailed`](combo-reference.md#built-in-virtual-keys) lists the commands that can fail.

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
- The name of a virtual key cannot end with `-` and digits: in a [macro](#macros), `drilling-300`
  is a held tap.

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

- **`field-register`**: The register that the field commands of the mode change. Default: none,
  and the field commands do nothing. When a mode switch changes the field register, the caret goes
  to the end of the text, with no range. Undo and redo then have no step.
- **`write.field`**: Writes the character that the key types at the caret, as
  [`characterkey`](combo-reference.md#the-press-of-a-key-that-types-characterkey) gives it. The
  character replaces the range. A key that types no character writes nothing.
- **`move-caret-to.<point>`**: Moves the caret to a [point of the text](#points-of-the-text) in
  the field. Without `field-range-enabled`, the other end of the range moves with the caret. From
  a range, `previous-character` and `next-character` then go to the end of the range on that side.
  - The points are `next-character`, `previous-character`, and each point of `word`, `long-word`,
    `sentence` and `line` that ends with `-start` or `-end`: `previous-word-start`, for example.
  - At a `-start` point, the caret goes before the first character of the object. At an `-end`
    point, it goes after the last character.
  - Each blank of the field is a character. The field is one line: `line-start` and `line-end` are
    the start and the end of the text.
  - With no such start or end after the caret, a `next-` point is the end of the text. With none
    before the caret, a `previous-` point is the start.
  - The object of `<object>-start` and `<object>-end` is the object after the caret, or else the
    object before it.
- **`field-range-enabled`**: If `true`, the other end of the range stays where it is when the
  caret moves. Default: `false`.
- **`field-caret-text`**: A text that shows at the caret, before the character after it, as
  `"` while a key waits for its next key. It is not in the text of the field. Default: none.
- **`field-syntax`**: What the text of the field has to be: `text`, the default, or
  `macro-output`, the output of a [macro](#macros). While the text is not empty and does not have
  that syntax, the built-in virtual key `isfieldinvalid` is pressed, and `{fielderror}` in the
  [text](#text) of an indicator layer shows why.
- **`move-field-range-to.all`**: Makes all the text the range, with the caret at the end.
- **`delete-field-to.<point>`**: Removes the text between the caret and a point of
  `move-caret-to`. With a range, removes the range only.
- **`clear.field`**: Removes all the text.
- **`copy.field`**: Copies the range to the copy destination. Without a range, copies all the
  text. An empty text is not copied: the copy destination keeps its text.
- **`cut.field`**: Does `copy.field`, then removes the text that it copied.
- **`paste.field`**: Writes the text of the paste source at the caret. The text replaces the
  range. A line break at the end of the text is left out, and each other line break becomes a
  space. A clipboard with no text, or an empty register, writes nothing.
- **`complete.field`**: Does `paste.field`, without the start of the text that the word before
  the range already has. A word is letters, digits and `_`. With `fo` before the caret, a paste
  source of `foobar` writes `obar`. When the word before the range is not the start of the
  text, all the text goes in.
- **`open.<register>`**: Puts the text of the register into the field, in place of its text, with
  the caret at the end. With [`combo-completing-key`](#record-and-play), it is the text under the
  key that completes the combo of the command. As the open of a file in an editor, it has no undo
  step. The field remembers what it opened until the next `open`, or until the field register
  changes. `{openedtextkey}` in the [text](#text) of an indicator layer shows the key of that text.
- **`save.<register>`**: Puts the text of the field into the register. With
  `combo-completing-key`, it is the text under the key of the `open` of the register: with no such
  `open`, the register does not change. An empty text is not saved, as in a
  [field history](#field-history).
- **`copy.<register>`**: Copies the text of the register to the copy destination. An empty
  register is copied too: the copy destination becomes empty.
  `set-copy-destination-to.search-register` then `copy.searchfield-register` puts the text of
  one register into another.
- **`set-copy-destination-to.<register>`**: `copy.field`, `cut.field`, `copy.<register>`,
  [`copy.range`](#the-range) and `copy.<unit>` put their text into this register until the next
  `set-copy-destination-to`. `clipboard-register` is the clipboard, and it is the copy
  destination at the start. `field-register` and the register of a [pattern](#patterns) cannot
  be `clipboard-register`: the configuration does not load.
- **`set-paste-source-to.<register>`**: `paste.field`, `complete.field` and the replace commands
  take their text from this register until the next `set-paste-source-to`. At the start, the
  paste source is `clipboard-register`.
- The built-in virtual key `isclipboardlines` is pressed while the text of the clipboard ends with
  a line break, as the text that `copy.range` copies with a `range-unit` of `line`. A macro that
  pastes with the keys of the app can then put the text on a line of its own. The text that
  another app copies is read only in a mode whose combos use `isclipboardlines`, and while a
  command waits for it. It is read 100 ms after the last change of the clipboard: a read during
  a copy can make the copy fail.
- When one key event runs one of these two commands and field commands, the command runs first:
  `set-copy-destination-to.search-register=+enter` and `copy.field=+enter` copy the field into
  `search-register`.
- **`uppercase.<register>`**, **`lowercase.<register>`**, **`toggle-case.<register>`**,
  **`rot13.<register>`**: Change the letters of the text of the register: capitals, small
  letters, the other case, or each Latin letter 13 letters further in the alphabet.
- **`increment-number.<register>`**, **`decrement-number.<register>`**: Add the
  [multiplier](#multiplier), or 1, to the first number of each line of the text, or subtract it.
  A number is decimal, or hexadecimal after `0x` and binary after `0b`. Its digits keep their
  count when it starts with a zero. Without a number, the command fails.
- **`increment-number-sequence.<register>`**, **`decrement-number-sequence.<register>`**: The
  same, but the n-th line with a number gets n times the multiplier, or n.
- **`join.<register>`**, **`join-without-space.<register>`**: Make the lines of the text one
  line. A line break at the end of the text stays. `join` takes the blanks off the start of each
  line after the first, and puts one space before it. No space goes before an empty line or a
  `)`, after a line that ends with a blank, or after an empty text. `join-without-space` keeps
  each line as it is. With one line, the command fails.
- **`indent.<register>`**, **`unindent.<register>`**: Add one indent to the start of each line
  that is not empty, or take one away. The [multiplier](#multiplier) gives the number of indents.
  `overlay.indent-character` (`tab`, the default, or `space`) and `overlay.indent-length`
  (`1` by default) give one indent. The new indent has tabs, then spaces, or spaces only. A tab
  ends at the next column that is a multiple of 8.
- **`retab.<register>`**, **`retab-all-blanks.<register>`**: Write each run of blanks that holds a
  tab again with `overlay.indent-character`: tabs then spaces, or spaces only. `retab-all-blanks`
  also writes again the runs of two spaces or more.
- **`end-with-line-break.<register>`**: Add a line break at the end of the text, if it has none.
- **`format.<register>`**: Join the lines of each paragraph of the text, then break them at blanks
  so that each line has at most `overlay.text-width` columns (`79` by default). An empty line
  ends a paragraph. The first line keeps its indent, and the next lines get none. A word longer
  than the width gets a line of its own.
- **`match-indent.<register>`**: Put the lines of the paste source in place of the text, moved so
  that the first one gets the indent of the first line of the text. Each other line keeps its
  indent beside the first one, and an empty line stays empty. The new indents are written with
  `overlay.indent-character`.
- **`sort-lines.<register>`**: Sort the lines of the text, with these overlay properties:
  `overlay.sort-key` (`text`, the default, or `number`: the first number of each line, and a line
  without a number comes first), `overlay.sort-case` (`exact`, the default, or `ignore`),
  `overlay.sort-unique` (`false` by default; `true` keeps the first of each run of equal lines)
  and `overlay.sort-order` (`ascending`, the default, or `descending`).
- **`replace-matches.<register>`**, **`replace-first-match-of-each-line.<register>`**: Replace each
  match of the [pattern](#patterns) of `overlay.match-pattern` in the text, or the first match
  of each line, with the text of the paste source. A match belongs to the line where it starts.
  The replacement has the syntax of java.util.regex. `$1` is the text of the first group of the
  match, `${name}` the text of a named group, and `$0` the match. A backslash before a character
  gives that character. `\n` gives the line break of the text, `\r\n` or `\n`, and `\t` a tab.
  Without a match, or with a pattern or a replacement that is not valid, the command fails.
- **`replace-characters.<register>`**: Put the text of the paste source in place of each character
  of the text, except line breaks. With only line breaks, the command fails.
- With `clipboard-register`, these commands change the text that another app copies after the
  last command that copies into the clipboard. They wait for that text one second at most, and
  fail without it. A macro runs a copy command, such as `copy.range`, then the copy keys of the
  app, the command and the paste keys. The clipboard keeps the new text.
- **`undo.field`**, **`redo.field`**: Go one step back or forward in the changes of the text.
  Each command that changes the text is a step, and the writes that come one after the other are
  one step. The field keeps its last 100 steps.
- The field commands of a key run after its hint selection commands and before its other
  commands. A key that writes and runs `cycle-next.<pattern>` goes to a match of the new text.
- The built-in virtual key `isfieldempty` is pressed while the text of the field is empty:
  `search-mode.to.idle-mode=_{isfieldempty} +backspace` leaves the mode on Backspace in an empty
  field.
- While the overlay matches the register of the field, a change of the text builds the hints again
  from the text of the last scan.
- `{fieldtext}` in the [text](#text) of an indicator layer shows the text of the field. Each
  character shows as text, and a space is a no-break space. The field is in `<span class=field>`,
  the range in `<span class=range>`, and the character after the caret in `<span id=caret>`: at
  the end of the text, that span has a space. The style sheet gives the look:
  `#caret { background-color: #C0CAF5; }` fills the character after the caret. In a mode without a
  field, `{fieldtext}` shows nothing.
- `{<name>-register}` in the [text](#text) of an indicator layer shows the text of the register as
  plain text. `{clipboard-register}` is not valid: use `{copiedtext}`.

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

At each key:

- The key selects if it is the next key of a label: the first key, or the key after the label keys
  that you typed. A key after a
  [dead key](combo-reference.md#the-press-of-a-key-that-types-characterkey) does not select:
  ^ then a writes â.
- Else it writes into the field, and its other commands do not run.
  `eat-unused-selection-keys` does not apply to it.

The labels never take a letter that you type for the word:

- While the register is empty, the overlay has no hint, so the first letter writes.
- No label starts with a character that comes right after a match. If the register has `ba`,
  which matches `bad` and `bag`, no label starts with `d` or `g`: `d` and `g` write.
- If each selection key comes right after a match, no hint has a label: type more of the text.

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
| `type.<register>` | Type the register’s text, as from the keyboard: each character is the key that types it on the active keyboard layout, and it goes through the combos. With a [multiplier](#multiplier) of 3, the text is typed three times. A text with a character that no key types does nothing. It runs as a play: `isplaying` and `is<register>playing` are pressed, and a key stops it. |

By default, `<register>.isolation=none` gives the register one value.
You can supply a macro in the configuration, for example `my-register.text=@nudge-target.down`.

With `isolation=combo-completing-key`, the final key of the combo selects a separate value.
In the example, Left Ctrl+F6 writes to F6. This register cannot have a `text` property or
serve as a field, pattern source, copy destination or paste source. To edit one recording,
use `open.<register>` and `save.<register>` in a separate field. Set `field-syntax=macro-output`
to show syntax errors with `{fielderror}`. Guard the save combo with `^{isfieldinvalid}`.

**What gets recorded**

- The keyboard events between start and stop. The key events that start and stop this
  recording stay out of it. A key that starts or stops the recording of another register is in it.
- The keys that a macro sends after it starts the recording, and those of the macro whose key
  started that macro, and so on: a play of the recording does not run these macros.
  `+f6 -> +x -x @start-recording.my-register +y -y` records `y`, then the keys that you type.
  The keys of the other macros stay out of it.
- A release counts only if the recording includes the press. A key that
  is still down at the end gets a release.
- `#j` presses J, `~j` releases it, `j` taps it and `j-80` holds it for 80 ms.

**Waits**

A recording keeps only the waits that change something. It keeps a wait while:

- a macro runs.
- the mouse, the target, the hotspots or the wheel moves.
- a scan runs.
- a held key can repeat.
- an animation that a combo reads runs.
- a combo waits for a duration to pass, as in `+a-0-250 -a` or `wait-300 +b`.

It also keeps the wait up to the end of a combo that completes at the end of its wait, and up
to a mode timeout.

After a key changes the screen, the part of the wait that the recording does not keep becomes
[`settle-M`](combo-reference.md#wait-in-output). M is the length of that part in ms. The play
waits until the screen is still again, at most M ms.

After your key, the screen can change more than once. Example: a page goes blank at once,
stays blank for 1 s, and then loads for 800 ms. The recording watches the screen until your
next key. When the screen changed again after a still screen, it writes `settle-N-M`:

- N is the time in ms from your key to the last change: here 1800.
- The play waits at least N ms, and then until the screen is still. So it does not stop at the
  blank page.

While the recording watches, the indicator and the overlay do not show in screenshots and
screen recordings.

With `<mode>.keep-idle-waits-in-recording=true`, a recording that starts in that mode keeps each
wait as you made it. The default is `false`.

With `<register>.keep-settles-in-recording=false`, the recordings of that register write no
`settle-M`: they do not watch the screen, and a change of the screen after a key counts as an
idle wait. The default is `true`.

**Playback** waits for you to release all keys. It also waits for scans before sending
the next key. A recorded shortcut runs the binding active at playback time.

Use `isrecording`, `is<register>recording`, `isplaying`, `is<register>playing` and `isplaystopped` in
[conditions](combo-reference.md#built-in-virtual-keys). Each register records on its own: the
[vim mode](vim-mode.md) records the last insert for `.` while a `q` recording runs.
An [indicator](#text) can show `{recordingkey}` or `{playkey}` for per-key recordings,
and `{playpercent}` for elapsed playback time as a percentage.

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
| `register` | – | Source of the search text. An empty register gives no matches. |
| `syntax` | `literal` | Use plain text (`literal`), a Java `regular-expression` or [`word-starts`](#word-starts). |
| `case` | `exact-if-uppercase` | `exact-if-uppercase`: `exact` if the text has an uppercase letter, else `ignore`. A text without an uppercase letter and without a diacritic also finds the letters with diacritics: `e` finds `E` and `é`, `é` finds `É`, and `É` finds only `É`. A text of ASCII characters also finds other letters and scripts by their spelling in ASCII letters: `o` finds `ø` and `strasse` finds `Straße`. `exact`: each character matches only itself. `ignore`: each character matches itself in each case (`É` finds `é`). |
| `area` | – | Where the matches are. The values of the overlay `area`: `target-line` keeps the matches whose center is on the line of the target. Without an area, the matches are in all the text of the last scan. |
| `cell-x-percent` | `0.5` | Where a cycle puts the target across the cell of a match, from `0` to `1`. `0` is the start of the match. |
| `cell-y-percent` | `0.5` | Where a cycle puts the target down the cell of a match, from `0` to `1`. The target then goes to the middle of a character, as a [hotspot](#hotspots) of a `ui-ocr` overlay does. |
| `cell-character-offset` | `0` | The target goes in the character that is this number of [characters](#points-of-the-text) after the first character of the match. The count follows the reading order. A negative number counts the characters before it: `-1` puts the target on the character before the match. A match of blanks only has no character. There, the count starts at the blank: `-1` is the character before the blank, and `1` the character after it. |
| `cycle-move-required` | `true` | If `true`, a cycle must move the target to another character. When the match of the cycle would keep the target on its character, the cycle takes the next match. With `false` and `cell-character-offset=-1`, the target can stay on the character just before a match. |
| `cycle-wrap-enabled` | `false` | If `true`, the match after the last one is the first one, and the match before the first one is the last one. |

Invalid regular expressions and searches that exceed the 50 ms time limit give no matches.
In a regular expression, `^` and `$` match line boundaries. An escaped class such as `\S`
does not force exact case.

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

- **`hide-console`**: If `true`, mousemaster hides its console window. Windows only. Default:
  `false`.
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
| `logging.to-file` | `false` | If `true`, mousemaster also writes the log to `mousemaster.log`, in the working directory. |
| `log-last-key-events-on-exit` | `false` | If `true`, mousemaster logs the last key events when it stops (see below). |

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
  `[+a-377 -a-32 #leftwin]`. `+` is a press that mousemaster ate. `#` is a press that the OS also
  got.
- On Windows, mousemaster also logs them when it finds a stuck key.

## Keyboard layout

On Windows, mousemaster uses the keyboard layout of the active window. On macOS, it uses the
selected input source. mousemaster follows the layout when it changes.
`forced-active-keyboard-layout` replaces the layout that mousemaster finds:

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

`configuration-keyboard-layout` is the layout of the keys in the configuration. mousemaster changes
each key to the key at the same place (the same scan code) on the active layout. For example, with
`configuration-keyboard-layout=us-qwerty`, a combo with `0` completes on the `à` key of `fr-azerty`.
Default: the active layout when the configuration loads.
