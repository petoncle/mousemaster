# Third-party notices

**mousemaster.exe**, **mousemaster.app** and the Linux archives embed the components below, and
their use is covered by the licenses shown.

| Component | Version | Copyright | License |
| --- | --- | --- | --- |
| [Qt](https://www.qt.io) (Qt6Core, Qt6Gui and the Qt platform plugins) | 6.8.2 | (C) The Qt Company Ltd. and other contributors | LGPL-3.0-only |
| [HarfBuzz](https://harfbuzz.github.io) (in Qt) | 10.2.0 | (C) Google, Inc. and other contributors | MIT |
| [libpng](http://www.libpng.org/pub/png/libpng.html) (in Qt) | 1.6.45 | (C) The PNG Reference Library Authors | libpng-2.0 |
| [zlib](https://zlib.net) (in Qt) | 1.3.1 | (C) Jean-loup Gailly and Mark Adler | Zlib |
| [PCRE2](https://www.pcre.org) (in Qt) | 10.44 | (C) University of Cambridge, Zoltan Herczeg | BSD-3-Clause |
| [SLJIT](https://github.com/zherczeg/sljit) (in Qt) | | (C) Zoltan Herczeg, Tilera Corporation | BSD-2-Clause |
| [double-conversion](https://github.com/google/double-conversion) (in Qt) | 3.3.0 | (C) the V8 project authors | BSD-3-Clause |
| [TinyCBOR](https://github.com/intel/tinycbor) (in Qt) | 0.6.0 | (C) Intel Corporation | MIT |
| [MD4C](https://github.com/mity/md4c) (in Qt) | 0.5.2 | (C) Martin Mitáš | MIT |
| [Easing equations](http://robertpenner.com/easing/) (in Qt) | | (C) Robert Penner | BSD-3-Clause |
| [WebGradients](https://webgradients.com) (in Qt) | | (C) itmeo | MIT |
| Image scaling, with code of Imlib2 (in Qt) | | (C) Daniel M. Duley, Carsten Haitzler and other contributors | BSD-2-Clause and Imlib2 |
| Region operations of the X server (in Qt) | | (C) X Consortium, Digital Equipment Corporation | X11 and HPND |
| The rasterizer of [FreeType](https://freetype.org) (in Qt) | | (C) 2000-2016 David Turner, Robert Wilhelm and Werner Lemberg | FTL (elected) or GPL-2.0-only |
| [Unicode Character Database](https://www.unicode.org/ucd/) (in Qt) | 30 | (C) Unicode, Inc. | Unicode-DFS-2016 |
| [Unicode CLDR](https://cldr.unicode.org) (in Qt) | 46 | (C) Unicode, Inc. | Unicode-3.0 |
| [Apache Tika](https://tika.apache.org) (its MIME types, in Qt) | 5101bc7f | (C) The Apache Software Foundation | Apache-2.0 |
| [forkfd](https://github.com/qt/qtbase/tree/v6.8.2/src/3rdparty/forkfd) (in Qt, only in mousemaster.app and the Linux archives) | | (C) Intel Corporation, Klarälvdalens Datakonsult AB | MIT |
| macOS event loop (in Qt, only in mousemaster.app) | | (C) Apple, Inc. | BSD-3-Clause |
| [QtJambi](https://github.com/OmixVisualization/qtjambi) | 6.8.2 | (C) OmixVisualization and other contributors | LGPL-2.1 (elected) or GPL-3.0 |
| [JNA](https://github.com/java-native-access/jna) | 5.13.0 | (C) Timothy Wall and other contributors | Apache-2.0 (elected) or LGPL-2.1-or-later |
| [logback](https://logback.qos.ch) | 1.6.6 | (C) QOS.ch Sarl | EPL-2.0 (elected) or LGPL-2.1 |
| [SLF4J](https://www.slf4j.org) | 2.0.19 | (C) QOS.ch Sarl | MIT |
| [Gson](https://github.com/google/gson) | 2.12.1 | (C) Google Inc. | Apache-2.0 |
| [jsoup](https://jsoup.org) | 1.24.1 | (C) Jonathan Hedley | MIT |
| [anyascii](https://github.com/anyascii/anyascii) | 0.3.3 | (C) Hunter WB | ISC |
| [PaddleOCR](https://github.com/PaddlePaddle/PaddleOCR) (the PP-OCRv6 tiny text detection model in text-detection.onnx; the PP-OCRv6 tiny text recognition model, modified by mousemaster, in each text-recognition-*.onnx; the PP-OCRv6 characters in text-recognition-latin-cyrillic.txt; the PP-OCRv5 characters in text-recognition-cjk.txt) | 3.7.0 | (C) PaddlePaddle Authors | Apache-2.0 |
| [Unicode CLDR](https://cldr.unicode.org) (its macOS keyboards, in macos-keyboard-layouts.json) | 43 | (C) Unicode, Inc. | Unicode-DFS-2016 |
| [karabiner-driverkit](https://crates.io/crates/karabiner-driverkit) (libdriverkit.dylib, modified by mousemaster, only in mousemaster.app) | 0.4.0 | (C) Psych3r | LGPL-3.0 |
| [GSL](https://github.com/microsoft/GSL) (in libdriverkit.dylib) | 4.2.2 | (C) Microsoft Corporation | MIT |
| [nod](https://github.com/fr00b0/nod) (in libdriverkit.dylib) | 0.5.4 | (C) Fredrik Berggren | MIT |
| [type_safe](https://github.com/foonathan/type_safe) (in libdriverkit.dylib) | 0.2.4 | (C) Jonathan Müller | MIT |

The text of every license shown accompanies this file. Each MIT, ISC, BSD and X11 text has the name
of its component, such as MIT-SLF4J.txt. The text of Imlib2 is in BSD-2-Clause-image-scaling.txt,
and the one of HPND is in X11-X-server-regions.txt.

Each text-recognition-*.onnx is the PP-OCRv6 tiny text recognition model, modified by mousemaster
for one group of scripts. It reads lines 32 pixels high and gives one output every 4 pixels, or 8
pixels for cjk and korean. Its output layer keeps the characters of the .txt file of the same name.
Its training continued on screen text.

Qt and QtJambi are embedded unmodified, as one library with only the parts that mousemaster uses,
which `src/main/qt/windows/build.ps1`, `src/main/qt/macos/build.sh` and
`src/main/qt/linux/build.sh` build. Their source is
available from https://code.qt.io/cgit/qt/qtbase.git and
https://github.com/OmixVisualization/qtjambi. The library also has the code of SipHash, which is in
the public domain (CC0-1.0). In mousemaster.exe, it is compiled with the Wintab headers of
LCS/Telegraphics, which have no conditions.

mousemaster.exe also has the code of [XZ for Java](https://tukaani.org/xz/java.html) 1.9, which is
in the public domain.

`src/main/driverkit/build.sh` downloads the source of libdriverkit.dylib, changes it so that it
prints no connection messages, applies each keyboard's function key map and swaps two keys of Apple's
ISO keyboards, and builds it. The library also has code of
https://github.com/pqrs-org/Karabiner-DriverKit-VirtualHIDDevice, which is in the public domain, and
of Asio and the pqrs libraries, which are licensed BSL-1.0.

`src/main/java/mousemaster/qt/ExpBlur.java` and `QtDropShadowFilter.java` are ports of Qt source,
licensed LGPL-3.0-only.

## Relinking

As required by LGPL-3.0 section 4(d)(0) and LGPL-2.1 section 6(a): you may modify Qt, QtJambi or
karabiner-driverkit, rebuild mousemaster from https://github.com/petoncle/mousemaster against your
modified version, and use the result; and you may reverse engineer mousemaster as far as needed to
debug such modifications. The comment at the top of `pom.xml` has the build steps.
