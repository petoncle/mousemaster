# macOS

On macOS, the keys reach mousemaster through the virtual keyboard of
[Karabiner-Elements](https://karabiner-elements.pqrs.org), which needs macOS 13 or later. This page
tells what each permission is for, and how to run an app that you downloaded in a browser.

## Permissions

macOS asks for these permissions under **System Settings > Privacy & Security**. macOS gives them
to the terminal that runs mousemaster, so they stay when you replace **mousemaster.app** with a new
build. After you give one, quit and reopen the terminal.

- **Input Monitoring**: the keys that you press. Always needed.
- **Accessibility**: [accessibility UI hints](configuration-reference.md#accessibility-ui-hints),
  the `active-window` area, and the keys that other apps send, such as a software KVM or a remote
  desktop. Without it, the `active-window` area is the whole screen.
- **Screen Recording**: [zoom](configuration-reference.md#zoom-properties),
  [vision](configuration-reference.md#vision-ui-hints) and
  [OCR](configuration-reference.md#ocr-ui-hints) UI hints, `nudge-wheel`, recordings and `settle`
  waits.

## An app downloaded in a browser

A browser marks the app that it downloads as quarantined, and macOS refuses to start a quarantined
app that Apple did not notarize, such as mousemaster. Remove the mark before the first run:

```
xattr -dr com.apple.quarantine /Applications/mousemaster.app
```

Or let macOS refuse the app once, then click **Open Anyway** under **System Settings > Privacy &
Security > Security**.
