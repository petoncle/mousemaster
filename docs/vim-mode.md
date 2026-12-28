# Vim mode

**Click, copy and search any text on the screen, without the mouse.** You move a colored box, the **target**.

Vim mode is built in: its modes, keys and colors are in
[vim.properties](../src/main/resources/vim.properties), a configuration file inside mousemaster.
Your configuration needs only a shortcut that opens Vim mode. A property in your configuration
replaces the property of `vim.properties` that has the same name. See
[Customize Vim mode](configuration-reference.md#customize-vim-mode).

https://github.com/user-attachments/assets/52172f4d-9b7f-4368-a3f0-8f48dd7e1bfc

## Quick start

[neru](neru.md), [warpd](warpd.md), [mouseable](mouseable.md),
[neo-mousekeys-ijkl](neo-mousekeys-ijkl.md), [neo-mousekeys-wasd](neo-mousekeys-wasd.md) and
[author](author.md#vim-mode) already have a shortcut.
For another configuration, add this line to it and save.

```properties
idle-mode.to.vim-mode=_{leftctrl leftshift} +v
```

Try copying a word from this sentence.

> The quick brown fox jumps over the lazy dog.

1. Press **Left Ctrl+Left Shift+V** or the shortcut of your configuration. Release the keys. Look for `NORMAL` at the bottom of the window.
2. Type `/quick` and press `Enter`. Use `n` to reach another match if needed.
3. Type `yiw` to copy the word. Check the copy in the [bar](#the-bar).
4. Press `Esc` to exit. Paste the word in any app.

Press `y`, `i`, `w` in order for `yiw`. Hold keys together for `Ctrl+D`.
Use **left Ctrl** for Ctrl commands. Capitals mean Shift. Numpad digits and Enter also work.
Each key is the character that your keyboard layout types: on `fr-azerty`, Shift and `é` are `2`.

| Task | Keys |
|---|---|
| [Jump to text](#jump-to-text) and [click](#click) | `s`, text, label, then `Enter` |
| [Click once and exit](#text-hints) | Type a word label |
| [Search](#search) or [click several matches](#click-several-matches) | `/` or `?`, text, `Enter`, then `n` or `ga` |
| [Move](#move-the-target), [change blocks](#change-blocks) or [scroll](#scroll) | Arrow keys, `Ctrl+W` or `Ctrl+D` |
| [Go back](#go-back) or [go to a mark](#marks) | `Ctrl+O`, or `ma` then `` `a `` |
| [Select](#select-text) or [copy directly](#copy-without-a-selection) | `v` or `y`, then a move |
| [Type, delete, paste or undo](#edit-text-in-the-app) | `i`, `dw`, `p` or `u` |
| [Record or replay keys](#record-and-replay-keys) | `qa` or `@a` |

### Cancel or exit

- **`Esc` cancels one step.** For example, press it once to end a selection and again to exit.
  In `NORMAL` with no pending command, `ZZ` and `ZQ` also exit.
- **`Ctrl+C` stops a running command.** In normal or visual mode with no pending command,
  it acts like `Esc`. In a search field it copies text.
- In normal and visual modes, the keys that type text control the target. Shortcuts such as
  `Ctrl+Tab`, `Shift+Tab`, `Alt+F` and `Win+D` reach the app, and `Cmd+W` on macOS. You can hold
  Ctrl through `Ctrl+Tab` and `Ctrl+D` to scroll the new tab.

## Read the screen

A **scan** reads the text of the active window. On Windows and macOS, it also reads the open menus
that go past the window.
The target starts on the character nearest the mouse. It flashes if a move fails.
The **lens** shows the text between spaces and highlights that character.

A **block** groups lines, for example in a column or sidebar. If the scan finds several blocks,
an outline shows the current one.

**Press `Ctrl+L` to scan again** if the target no longer fits the text. This also hides the search
highlights. A scan also starts after a scroll, after a window move or switch, and when a click or a
key changes the window. If the first scan finds no text, text hints close, and the bar says
`found no text`.

### The bar

The **bar** at the bottom of the window shows the mode, such as `NORMAL`, and the keys of a command
that is not finished, such as `3g`. In a visual mode, it shows the size of the selection:
`5 characters`, `3 lines`, or `3 lines, 4 columns`. The bar can also ask you to do something:

| The bar shows | What to do |
|---|---|
| `COMMAND` | Finish the field or supply the next key for `f`, `t` or `Ctrl+W`. |
| `PENDING` | Finish the move for `y`, `d`, `c`, `gs` or `gU`. The target has an outline. |
| `scanning…` | Wait for the target. A card appears after two seconds. |
| `not found` | Press `Backspace` to shorten the text. |
| `found no text` | The text of the previous scan stays, if there is one. Press `Ctrl+L` when the text appears. |
| `the text changed: the selection is gone` | Select again. Only the target character remains selected. |
| `search hit BOTTOM, continuing at TOP` | The search went past the last match to the first one. `TOP` and `BOTTOM` change places for a search back. |
| `mark not set` | Set the mark first, with `m` and the letter. |

## Move the target

### Characters and words

| Keys | Where the target goes |
|---|---|
| `h` / `l` or `←` / `→` | One character left / right. |
| `j` / `k` or `↓` / `↑` | One line down / up, in the same column. |
| `Space` / `Backspace` | One character forward / back, even across a line break. |
| `w` / `b` | Start of the next / previous word. |
| `e` / `ge` | End of this or the next word / end of the previous word. |
| `W` / `B` / `E` / `gE` | Same moves for long words. |
| `Left Shift+→` / `Left Shift+←` | Same as `w` / `b`. |
| `Ctrl+→` / `Ctrl+←` | Same as `W` / `B`. |

A **word** is a run of letters, digits and underscores, or a run of punctuation or symbols.
Spaces separate **long words**. In `foo.bar baz`, `w` from `f` stops on `.`.
`W` stops on `baz`. An empty line counts as a word of either kind.

Hold a key to repeat a move. At a line edge, tap `h` or `l` to cross to a block
on that side at about the same height. A held key stops at the edge.
At the bottom or top of the scroll area, `j` or `k` can scroll about a third of a window.

### Find a character on this line

| Keys | Where the target goes |
|---|---|
| `fx` / `Fx` | Next / previous `x`. Case matters. |
| `tx` / `Tx` | Just before the next `x` / just after the previous `x`. |
| `;` / `,` | Repeat the last character search in the same / opposite direction. |

Use any character, including a space. `Esc` cancels.
From `T` in `The quick brown fox`, `fo` finds the `o` in `brown`. Press `;` for the `o` in `fox`.

### Lines and counts

Type a number (a **count**) before a command. For example, `3w` moves three words.
`10j` moves ten lines. `0` alone goes to the line start.

**Line 1 is the first line that you see**, not the first line of the document.
After a scroll, it is the first line of the part that scrolls. Use [scroll keys](#scroll) for text outside the window.

| Keys | Where the target goes |
|---|---|
| `0`, `^` or `Home` | Start of the line. |
| `$` or `End` | End of the line. Then `j` and `k` follow line ends. |
| `+` or `Ctrl+M` / `-` | Start of the next / previous line. |
| `gM` | Middle of the line. `75gM` goes three quarters of the way across. |
| `5\|` | Column 5. Count from 1. |
| `gg`, `H` or `Ctrl+Home` | Start of the first line. |
| `M` | Start of the middle line. |
| `G` or `L` | Start of the last line. |
| `5gg`, `5G` or `5H` | Start of line 5. `5L` counts from the bottom. |
| `5` then `Ctrl+Home` / `Ctrl+End` | Start / end of line 5 from the top. |
| `25%` | A quarter of the way through the lines. |
| `go` / `Ctrl+End` | First / last character. `10go` goes to character 10. |
| `3$` / `3_` | End / start of the third line. Count this line as 1. |

### Sentences, paragraphs and brackets

| Keys | Where the target goes |
|---|---|
| `)` / `(` | Start of the next / previous sentence. |
| `}` / `{` | First empty line after / last empty line before the paragraph. |
| `%` | The partner of the first bracket at or after the target on this line. Works with `()`, `[]`, `{}` and `<>`. |
| `[(` / `])` | Left / right parenthesis around the target. |
| `[{` / `]}` | Left / right brace around the target. |
| `]]` / `[[` | Next / previous line with `{` in column 1. |
| `][` / `[]` | Next / previous line with `}` in column 1. |

For nested pairs, `2[(` reaches the second pair around the target.
If no line has the brace there, the target goes to the last or first line.

## Change blocks

Press `Ctrl+W`, then a key. You can hold Ctrl for both keys.
The target goes to the block start. A count before `Ctrl+W` moves several blocks.

| Key | Block |
|---|---|
| `h` / `j` / `k` / `l` | Nearest block to the left / below / above / to the right. |
| `w` / `W` | Next / previous block. After the last block, `w` returns to the first. |

## Scroll

Put the target in the pane to scroll. The mouse moves there first.
Keys that you press during a scroll wait for the new scan.

| Keys | What happens |
|---|---|
| `Ctrl+D` / `Ctrl+U` | Scroll down / up half a window. The target keeps its position on the screen. At a page edge it moves the rest of the distance. |
| `Ctrl+F` / `Ctrl+B` or `Page Down` / `Page Up` | Scroll down / up about 85% of a window. Land on the first / last line of the scroll area. |
| `Ctrl+E` / `Ctrl+Y` | Scroll down / up one line. The target stays on its text. |
| `zt` / `zz` / `zb` | Put the target line at the top / middle / bottom of the scroll area. |
| `z` then `Enter` / `z.` / `z-` | Same positions. Also move to the line start. |
| `zh` / `zl` or `z←` / `z→` | Scroll left / right one character. |
| `zH` / `zL` | Scroll left / right half a window. |
| `zs` / `ze` | Put the target character at the left / right edge. |

`5zt` goes to line 5 of the scroll area first, then puts it at the top. If Page Down cannot scroll, the target goes to the last line.
If Page Up cannot scroll, the target stays put.

## Jump to text

1. Press `s`. The bar says `JUMP`.
2. Type part of the text, or the starts of its words: `sas` finds `Save As`. A label appears
   just after each match.
3. Type the label to move to the **start** of that match. Or press `Enter` for the nearest match.

Type `squ`. If `a` labels `quick`, press `a` to reach `q`.
A jump moves only the target. **Press `Enter` after the jump to click.**

Nearby matches get short labels. A label cannot start with a letter that follows a match.
If you see no labels, type more text.

`Backspace` removes a label key first, then a text character. In an empty field it cancels the jump.
`Esc` cancels without a move.

## Search

Type `/` and some text. The target moves as you type. Solid lines mark matching letters.
Dashes connect them. The current match has a highlight. `[2/5]` means match 2 of 5.

| Keys | What happens |
|---|---|
| `/` or `?` | Search forward with `/` or backward with `?`. |
| `Ctrl+G` / `Ctrl+T` | Go to the next / previous match while the field stays open. |
| `Enter` | Save the search, even if it found nothing. An empty field repeats the last search. |
| `Esc` | Return to the starting point and keep the previous search text. |
| `n` / `N` | Repeat in the same / opposite direction. After `?`, `n` goes backward. |
| `gn` / `gN` | Select the current match. Outside a match, select the next / previous one. |
| `Ctrl+L` | Scan again and hide the highlights. `n` or `N` shows them again. |

### Type less

By default, `/` and `?` find consecutive letters anywhere or match parts of words in order.
The best match comes first. Word starts, fewer gaps and matching capitals help.
Direction breaks ties. Then `n` visits matches in reading order or reverse, one column at a time.
It wraps at either end.

| Search | Matches |
|---|---|
| `fs` | `File System`, `fileSize`, `font-size` and `offset`. In `files` the `s` is inside the word and separate from `f`, so it fails. |
| `user name` | `user_name` and `UserName`. A space requires a new word. |
| `user*name` | Also `username`. The star lets the next part start anywhere. |
| `lw` | `last word`, even across a line break. |

See [word starts](configuration-reference.md#word-starts) for the full rules.

For searches and jumps, `e` also finds `E` and `é`. An uppercase letter makes the whole query
case-sensitive. An accent in the query makes accents count. Plain letters also find letters of
other alphabets by their spelling: `strasse` finds `Straße`, and `oresund` finds `Øresund`.

### Search from the target

| Keys | What happens |
|---|---|
| `*` / `#` | Find the whole word under the target, forward / backward. On a symbol such as `=`, search for that symbol. |
| `g*` / `g#` | Also find the word inside longer words. For example, `line` matches `lines`. |
| `gd` / `gD` | Find the first occurrence of the word in this block / the scan. |

In a selection, `*` and `#` search for the selected text and end the selection.
To extend it instead, use `gn` for the end of the next match or `gN` for the start of the previous match.

### Edit the search field

Use `↑` / `↓` for earlier / later searches that start with the text in the field.
`Ctrl+P` / `Ctrl+N` recall searches without that filter. `Backspace` in an empty search cancels it.

These editing keys also work in jump and recording fields.

- The arrows, `Home`, `End`, `Backspace` and `Delete`. Hold Shift to select or Ctrl for words.
- `Ctrl+A`, `Ctrl+C`, `Ctrl+X`, `Ctrl+V`, `Ctrl+Z` and `Ctrl+Y`.
- `Ctrl+W` deletes the word before the caret. `Ctrl+U` deletes back to the start.
- `Ctrl+B` and `Ctrl+E` go to the start and the end.

On macOS, the usual Cmd and Option shortcuts also work.

Press `Ctrl+R`, then a key to insert text. The field shows `"` while it waits for the key. In a
search, the source is the end of the current match. Otherwise use the target.

| Next key | Insert |
|---|---|
| `/` | Last search. |
| `+` or `*` | Clipboard. |
| `Ctrl+W` | Insert the word. Skip the part you already typed. |
| `Ctrl+A` / `Ctrl+L` | Whole long word / line. |

For example, type `/brown f`, then `Ctrl+R` and `Ctrl+W` to complete `brown fox`.

### Search with a regular expression

Set `virtual-key.vimwordstartssearch=released` in your configuration.
Then `/` and `?` use Java regular expressions and go to the next match in the search direction.

- Type `\bcat\b` for the whole word `cat`. Use `\.` for a literal period.
- Start with `(?i)` to ignore case.
- Use `last\s+word` for spaces or a line break between the words.

## Go back

A jump saves the position of the target, then moves it: a search, `s`, a mark, `gg`, `G`, `H`,
`M`, `L`, `%`, and sentence, paragraph and bracket jumps.

| Keys | Where the target goes |
|---|---|
| `Ctrl+O` | The last saved position. Each press goes one position older. |
| `Ctrl+I` | One position newer, after `Ctrl+O`. |
| ` `` ` (two backticks) | The last saved position too, but a second ` `` ` comes back. It goes between two positions. |
| `''` | Same, at the start of the line. |

The jump history keeps up to 100 positions per app. Short moves such as `j` and `w` and scroll
keys save no position.

### Marks

A mark keeps a position of the target under a letter. First set the mark with `m`, then go to it
with `` ` `` or `'`.

| Keys | What it does |
|---|---|
| `ma` | Sets mark `a` at the target. The target does not move. |
| `` `a `` | Moves the target to mark `a`, at the exact character. |
| `'a` | Moves the target to the start of the line of mark `a`. |

For example, press `ma`, scroll with `Ctrl+F`, then press `'a` to return to the line.
`y'a` copies through that line, even across screens.

Each letter is a mark, and `a` and `A` are two marks. A mark stays until you set it again or
mousemaster stops.

**If the target flashes** after `Ctrl+O` or a mark, the text at the saved position was not found.
Go back to the same tab or bring the text into view.

## Click

In `NORMAL`, these commands move the mouse to the target and keep Vim mode open.

| Keys | Action |
|---|---|
| `Enter` or `gc` | Left-click the character. Holding `Enter` clicks once. |
| `gr` / `gm` | Right-click / middle-click. |
| `gh` | Move without clicking. |

- **Repeat a click** with a count. `2` then `Enter` double-clicks. `3gm` sends three middle clicks.
  The mouse stays at one point. Clicks are 150 ms apart.
- **Hold a modifier with `Enter`** to left-click with Ctrl, Shift, left Alt or left Cmd on macOS.
  You can combine Ctrl and Shift. The app decides what the click does.
- **Make the jump smooth** with `virtual-key.vimsmoothjump=pressed` in your configuration, for
  `gh`, a click and a text hint. An edit still puts the mouse at once.

### Make the mouse follow the target

Press `zm`: the mouse goes to the target and follows it. Press `zm` again to keep the mouse
still. To make it follow at each start, set `virtual-key.vimmousefollowstarget=pressed` in your
configuration. The mouse is then on the target when you exit.

### Click several matches

1. Search, press `Enter`, then type `ga`. `ALL` shows the click count.
   The first 100 matches at most are selected, in reading order.
2. Check the selected labels (white by default). Type a label to skip it. Type it again to add it
   at the end. Adding a match at the limit drops the oldest one. `Backspace` removes the last label key.
3. Press `c`, `r` or `m` for left, right or middle clicks in the saved order.
   **Press `Esc` to cancel or stop.**

Use this only when clicks leave the page in place. If the page changes, the next click can hit
another control. With no match, `ga` does nothing.

## Select text

| Keys | What happens |
|---|---|
| `v` | Select characters from the target (`VISUAL`). |
| `V` | Select full lines (`V-LINE`). |
| `Ctrl+V` | Select a rectangle (`V-BLOCK`). Use `$` to extend to each line end. |
| `o` | Move to the other end to adjust it. |
| `O` | In a rectangle, change corners on the same line. Otherwise, same as `o`. |
| `y` / `Y` | Copy the selection / its full lines to the clipboard and end the selection. |
| `Enter` | Drag the mouse across the text for the app to select it. Exit Vim mode. |
| `Esc` | Cancel the selection. |
| `gv` | In `NORMAL`, restore the last selection for this app, including its shape. |

Move, jump, search or scroll to extend the selection. Both ends count.
Repeat the selection key to cancel. Switch shapes to keep both ends.

- **`y` copies the scan**, including lines you scrolled past. From `u` in `quick`, `vlly` copies `uic`.
  The target returns to the start. Check the copy in the bar for scan errors.
- **`Enter` drags in the app** from the first character to the last. For the original text,
  use the app’s copy shortcut after the drag if the app supports selection.
- **In a table**, tap `l` at a cell edge to cross columns. With `v`, `y` copies in reading order.
  With `Ctrl+V`, `y` copies one line per row with tabs between columns.

### Select or copy a whole unit

After `v` or `y`, choose a text object. Use `i` for the inside or `a` to include the edges.

| Keys after `v` or `y` | What `i` takes | What `a` adds |
|---|---|---|
| `iw` / `aw` | Word, or the space between words. | Adjacent space. From a space, `aw` takes the next word too. |
| `iW` / `aW` | Long word. | Adjacent space. |
| `is` / `as` | Sentence. | Adjacent space. |
| `il` / `al` | Line without initial spaces. | Initial spaces and line break. |
| `ip` / `ap` | Paragraph in full lines. On an empty line, the group of empty lines. | Adjacent empty lines. From an empty line, `ap` takes the next paragraph too. |
| `ic` / `ac` | Whole block in full lines. | — |
| `i(` or `ib`, `i[`, `i{` or `iB`, `i<` | Text inside the pair. Either bracket works. | Both brackets. |
| `i"`, `i'` or `` i` `` | Text between quotes on this line. | Quotes and space after them. |
| `it` / `at` | Text between tags such as `<b>` and `</b>`. | Both tags. |

- On `quick`, `yiw` copies the word. `yaw` adds the next space, or the previous space if none follows.
  The same rule applies to sentences and paragraph gaps.
- In `call(red, blue)`, `vi(` on `red` selects `red, blue`. `va(` includes the parentheses.
  Outside a pair, try the next pair on the line. If none exists, the selection stays unchanged.
- Repeat `iw` to extend. A space counts as one unit, so `v3iw` on `quick` selects `quick brown`.
  Repeat `i(` for the outer pair. Repeat `it` to include the tags, then reach the outer pair.

## Copy without a selection

Press `y`, then a move or [text object](#select-or-copy-a-whole-unit). The target goes to the start of the copy.
`Esc` or a failed move cancels the copy.

| Keys | Text to copy |
|---|---|
| `yl` | Target character, even at the line end. |
| `yw` | Up to the next word. Exclude its first character and any line break at the line end. |
| `ye` / `y$` | Through the word end / line end. |
| `yy` or `Y` | Entire line with a line break. The target stays in place. |
| `yj` / `yk` | Current line and the line below / above. |
| `ygg` / `yG` | Full lines through the first / last line of the scan. |
| `yf,` / `yt,` | Through the next comma / just before it. |
| `y/` then text and `Enter` | Up to the match, without the match. |
| `yn` | Up to the next match of the last search. |
| `ygn` / `ygN` | Use a search match as the text object. |
| `ys` then text and a label | Up to the jump destination, without its first character. |

- **Counts multiply.** `3yy` copies three lines. `2y3w` moves six words for the copy.
- After `y`, use `v`, `V` or `Ctrl+V` for characters, lines or a rectangle.
  For example, `yvj` takes part of two lines. `yv` also reverses whether a character move includes its last character.
- Replace `y` with `gs` to drag across the text and exit. For example, `gsiw` selects a word in the app.
  Use `gsgs` for a full line.

## Edit text in the app

**Put the target in an editable field first.** These commands click the text and use
the app’s own keys. The app decides where the click places its text cursor.

### Type text

| Keys | Where you type |
|---|---|
| `i` or `Insert` | Before the target character. Use `a` to type after it. |
| `I` | At the line start. Use `A` for the line end. |
| `o` / `O` | On a new line below / above this line. |
| `gi` | Where the text cursor of the app is, with no click. |

A count types the text that many times: `3ixy` then `Esc` gives `xyxyxy`, and `3o` opens three
lines with the text.

In `INSERT`, type directly in the app.
`Ctrl+H` deletes the previous character, `Ctrl+W` the previous word and `Ctrl+U` back to the line start.

**Press `Esc` to return to `NORMAL`.** A new scan puts the target on the last character you typed.

### Delete or change text

Press `d` to cut or `c` to change, then a move or a [text object](#select-or-copy-a-whole-unit).
`c` cuts the text, then you type. The moves are the moves of `y`: `dt,` cuts up to the next comma.

| Keys | What happens |
|---|---|
| `dw` / `cw` | Cut the word and the space after it / change the word. |
| `dd` / `cc` | Cut / change the line. `3dd` cuts three lines. |
| `x` or `Del` / `X` | Cut the character at / before the target. |
| `D` / `C` | Cut / change the rest of the line. |
| `S` | Change the line. |
| `diw`, `ci(`, `dap` | Cut or change a text object. |

The app selects the text: a click at its start, then `Shift` and a click at its end. Then the app
cuts its own text, so the clipboard gets the exact text of the app. `p` pastes it elsewhere.

- If a scroll moved an end of the text out of the window, nothing changes and the target flashes.
- On the last line of a text, `dd` leaves an empty line.

### Replace or add lines

| Keys | What happens |
|---|---|
| `r` then a key | The key replaces the target character. Hold `Shift` for a capital letter. `3rx` replaces three characters. |
| `]` then `Space` / `[` then `Space` | Add an empty line below / above. |
| `]` then `e` / `[` then `e` | Move the line below the next line / above the line before. The clipboard gets the cut line. |

A count before `]e` or `[e` has no effect.

### Join, indent and change the case

| Keys | What happens |
|---|---|
| `J` | Join the next line to this line, with one space between them. `3J` joins three lines. |
| `gJ` | Join the next line as it is, with no space. |
| `>` / `<` then a move | Indent / unindent the lines. `>j` indents two lines. |
| `>>` / `<<` | Indent / unindent the line. `3>>` indents three lines. |
| `gU` / `gu` then a move | Put the text in capitals / small letters. `gUiw` changes a word. |
| `g~` then a move | Change the case of each letter. |
| `g?` then a move | Move each letter 13 letters further in the alphabet (rot13). |
| `gUU`, `guu`, `g~~` or `g??` | Do the same to the whole line. |
| `gq` then a move | Join the lines of each paragraph, and break them at 79 columns. `gqq` does the line. |
| `gw` then a move | Do the same as `gq`, and leave the cursor where it was. |
| `~` | Change the case of the target character, then go to the next one. `3~` changes three. |
| `Ctrl+A` / `Ctrl+X` | Add 1 to / subtract 1 from the number at the target, or the next one on the line. |

The app copies the text, the copy changes, and the app pastes it. The clipboard then has the
changed text. A count before `Ctrl+A` or `Ctrl+X` has no effect. One indent is a tab: set
[`indent-character` and `indent-length`](configuration-reference.md#customize-vim-mode) for
spaces, and [`text-width`](configuration-reference.md#customize-vim-mode) for another width.

### Edit a selection

| Keys in a selection | What happens |
|---|---|
| `d`, `x` or `Del` / `c` | Cut / change the selection. |
| `X` or `D` / `C`, `S` or `R` | Cut / change its full lines. |
| `p` or `P` | Replace the selection with the clipboard. Copied lines get lines of their own. The clipboard keeps its text. |
| `U` / `u` / `~` / `g?` | Change the selection as `gU`, `gu`, `g~` and `g?` do. The `g` keys also work. |
| `Ctrl+A` / `Ctrl+X` | Add 1 to / subtract 1 from the first number of each line of the selection. `3 Ctrl+A` adds 3. |
| `g Ctrl+A` / `g Ctrl+X` | Add / subtract 1, 2, 3 and on, down the lines that have a number. `3 g Ctrl+A` adds 3, 6, 9. |
| `J` / `gJ` | Join its lines, with / without spaces. |
| `>` / `<` | Indent / unindent its lines. `3>` adds three indents. |
| `gq` / `gw` | Join and break its lines, as `gq` and `gw` do. |
| `]` then `e` / `[` then `e` | Move its lines below the next line / above the line before, and select them again. |
| `r` then a key | Put the key in place of each selected character. |

In a rectangle (`Ctrl+V`), the keys act on the part of each line in it:

| Keys in a rectangle | What happens |
|---|---|
| `d`, `x` or `Del` | Delete the part of each line. The clipboard gets the text of the rectangle, as `y` copies it. |
| `c` | Type on the first line in place of its part. `Esc` types your keys on each other line. |
| `I` / `A` | Type before / after the part of the first line. `Esc` types your keys on each other line. |
| `J` / `gJ` | Join the lines of the rectangle. |

The other keys of the table above do nothing in a rectangle.

### Replace a pattern

`:` opens a command line in the bar. `:s/pattern/replacement/` replaces the first match of the
pattern in the line of the target. The pattern is a Java regular expression, as in a
[search with a regular expression](#search-with-a-regular-expression). Its matches show while you
type it.

| Line | What happens |
|---|---|
| `:s/cat/dog/` | Replace the first `cat` of the line. |
| `:s/cat/dog/g` | Replace each `cat` of the line. |
| `:%s/cat/dog/g` | Replace each `cat` of the text. |
| `:s/cat/dog/i` / `:s/Cat/dog/I` | Ignore / match the case. Without these flags, a pattern with a capital letter matches the case. |
| `:s//dog/` | Replace the text of the last search. |
| `:s/(\w+) (\w+)/$2 $1/` | Swap two words: `$1` is the text of the first group in parentheses. |
| `:s/, /\n/g` | Put each part after a comma on a line of its own. |
| `:s`, `:&` or `&` | Replace again with the last pattern and replacement, without the flags. |
| `:&&` | Replace again with the flags. |
| `g&` | Replace again in each line of the text, with the flags and the pattern of the last search. |

| Line | What happens |
|---|---|
| `:j` | Join the line and the next one. In a selection, join its lines. |
| `:>` / `:<` | Indent / unindent the line. |
| `:d` / `:y` | Cut / copy the line. |
| `:put` / `:put!` | Paste the clipboard on a line of its own below / above the line. |
| `:t` then a line | Copy the line, and paste it below the line that you type after `:t`: `:t.` pastes it below the line, and `:t0` above the first line. |
| `:m` then a line | Cut the line, and paste it below the line that you type after `:m`: `:m+1` moves it down one line, `:m0` to the top and `:m$` to the end. |
| `:sort` | Sort the lines of the whole text. `:sort!` sorts in descending order, `:sort n` by the first number of each line, `:sort i` with no case, and `:sort u` keeps one of each repeated line. |
| `:retab` | Write each run of blanks with a tab again, in the whole text: tabs then spaces, or spaces only with [`indent-character`](configuration-reference.md#customize-vim-mode) `space`. `:retab!` also writes again the runs of two spaces or more. |
| `:g/TODO/d` | Run a command on each line with a match: here, cut each line with `TODO`. Without a range, `:g` takes all the lines. |
| `:v/TODO/d` or `:g!/TODO/d` | Run a command on each line with no match. |
| `:norm Ax` or `:normal Ax` | Play keys of normal mode on the line, from its start: here, add `x` at its end. With a range, the keys play on each line of the range. An insert or a selection that the keys leave open ends as with `Esc`. For keys that the field cannot hold, such as `Esc`, record them with `q` and play them with `:norm @a`. |

`:` in a selection gives `:'<,'>`: the lines of the selection. `3:` takes the line of the target
and the two lines below it. Without a range, a command takes the line of the target, and `:sort`
and `:retab` take the whole text.

Before the name, a range takes other lines: `.` is the line of the target, `1` the first line, `$`
the last line, `'a` the line of mark `a`, and `+2` and `-1` the lines below and above. A comma
separates the first line from the last one: `:.,+2d` cuts three lines. Each line moves the
selection when it ends. A range cannot have other line numbers, as in `:3,5d`: the screen does not
tell which line is line 3.
`Backspace` in a range, or after `:m` or `:t`, clears the `:` line. When the line after `:m` is in
its range, `:m` also cuts the new lines, and `u` brings them back.

The command of `:g` and the keys of `:norm` are fields. At `Enter`, the cursor goes to each line,
from the first, and the keys play on it: for `:g`, as if you typed `:`, then the command and
`Enter`. Each line takes the time of its keys. A key during the play of a line stops `:g` and
`:norm`, and `Esc` also stops `:g`.
`:g//d` takes the pattern of the last search.

Type `\/` for a `/` in the pattern or the replacement. `Backspace` in an empty part goes back to
the part before it, and `Esc` closes the line.

The app copies the lines, the copy changes, and the app pastes it. After `:%s`, the app shows the
end of the text, where the paste ends.

### Paste, undo and redo

| Keys in `NORMAL` | Action |
|---|---|
| `p` / `P` | Paste after / before the target character. |
| `gp` / `gP` | Paste as `p` / `P`, then put the cursor just after the pasted text. |
| `]p` / `[p` | Paste lines below / above, moved so that the first one gets the indent of this line. The clipboard then has the moved lines. Other text pastes as with `p` / `P`. |
| `u` | Undo in the app (`Ctrl+Z` on Windows and Linux, `Cmd+Z` on macOS). |
| `Ctrl+R` | Redo in the app (`Ctrl+Y` on Windows and Linux, `Cmd+Shift+Z` on macOS). |

If the clipboard text ends with a line break, `p` pastes below the current line and `P` above it.
In an editor, `yyp` copies a line and pastes it below, and `ddp` moves it down one line.
A count repeats the action. `3p` pastes three times. The target then goes to the last character
you pasted, or to the first pasted line.

### Repeat an edit

**Press `.` in `NORMAL` to repeat the last edit,** as an insert, `dw`, `p` or `gUiw`. `.` types its
keys again, with the text you typed in `INSERT`. `3.` repeats it three times.

## Record and replay keys

Recordings store your keys, also the text you type in `INSERT`. A replay skips the waits in
which nothing happened. It waits for the app where the screen changed.
Use a letter or digit as the name.

1. Type `qa` to start. The bar shows `recording @a`. A new recording replaces `a` when you stop it, unless it is empty.
2. Type `j0` to move down one line and return to its start.
3. Press `q` in `NORMAL` to stop. Now `@a` repeats both moves.

| Keys | Action |
|---|---|
| `3@a` | Play `a` three times. |
| `@@` | Replay the last recording you played. |
| Any key during replay | Stop. The key has no other effect. |
| `g@a` | Edit the keys of `a` in the bar. `Enter` saves. `Esc` cancels. |

**Replay can click and type in the app.** It waits for you to release the keys and for scans to finish.
The bar shows progress, such as `playing @a 40%`.
`Esc` in `INSERT` keeps recording. Exiting Vim mode stops recording.

In the editor, `j` taps a key, `#j` presses it and `~j` releases it.
`j-80` holds it for 80 ms. `wait-450` pauses for 450 ms. `settle-900` waits until the screen
changes and is still again, at most 900 ms. To keep every wait, set
`virtual-key.vimkeepidlewaits=pressed`.
Fix any errors in the bar before saving. See [macro syntax](combo-reference.md#macro-output-syntax) and [recording rules](configuration-reference.md#record-and-play).

## Cursors

`Q` puts a cursor at the target, or takes it away. When an edit ends, it plays again at each
cursor, as `.` does. Each cursor then stays where its edit leaves it. Example: put a cursor on two
lines with `Q`, go to a third line, and type `A;` then `Esc`: each of the three lines ends with `;`.

`Ctrl+N` selects the word at the target and searches it. Each next `Ctrl+N` puts a cursor on the
selection and selects the next match. An edit of the selection then plays at each cursor on its
match. Example: on `foo`, type `Ctrl+N` two times, then `c`, `bar` and `Esc`: the first two `foo`
become `bar`. Then `Ctrl+L` and `.` change the next `foo`.

With follow on, a motion also moves each cursor. A motion that goes to the same place from each
cursor, as `G`, `gg`, `H`, a mark or `]C`, moves only the target. `Q` in a visual mode turns follow
on, and `Q` turns it off.

| Keys | Action |
|---|---|
| `Q` | Put a cursor at the target, or take it away. |
| `Q` in a visual mode | Put a cursor on each other line of the selection, at the column of the target. |
| `Ctrl+N` | Select the word at the target and search it. Take the cursors away. |
| `Ctrl+N` in a visual mode | Put a cursor on the selection and select the next match. When `Ctrl+N` did not make the selection, search the selection first. |
| `Ctrl+L` | Take the cursors away. |
| `gQ` | Put back the cursors that `Ctrl+L` took away. |
| `q=` | Turn follow on or off. |
| `]C` / `[C` | Go to the next or the previous cursor. After `Ctrl+L`, go to the cursors that it took away. |
| `g Ctrl+A` | Put a number before the target and before each cursor: 1, 2, 3 and up, in the reading order. A count gives the first number. |

`u` undoes the edit at one cursor at a time. A key during the edits at the cursors stops them.

## Text hints

For a single click, add this shortcut to your configuration.

```properties
idle-mode.to.vim-text-hint-mode=_{leftctrl leftshift} +t
```

Press **Left Ctrl+Left Shift+T** and release the keys. Type a label to left-click and exit.
`foo.bar` gets three labels, one each for `foo`, `.` and `bar`.
`Backspace` removes the last label key. `Esc` exits without a click.

## Other keys for the same commands

| Keys | Same as |
|---|---|
| `Ctrl+J`, `gj` / `Ctrl+P`, `gk` | `j` / `k` |
| `Ctrl+H` | `Backspace` |
| `g0`, `g^`, `_` / `g$`, `g_` | `0` / `$` |
| `gI` | `I` |
| `g-` / `g+` | `u` / `Ctrl+R` |

## Customize Vim mode

See the [settings and defaults](configuration-reference.md#vim-mode) to change the exit key,
scan area, OCR engine, search syntax, label keys, font, colors or theme.
