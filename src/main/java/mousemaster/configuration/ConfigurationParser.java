package mousemaster.configuration;

import ch.qos.logback.classic.Level;
import mousemaster.Os;
import mousemaster.animation.AnimationConfiguration;
import mousemaster.animation.AnimationDirection;
import mousemaster.animation.AnimationOverlap;
import mousemaster.animation.Easing;
import mousemaster.animation.Timeline;
import mousemaster.combo.AppAlias;
import mousemaster.combo.Combo;
import mousemaster.combo.ComboMap;
import mousemaster.combo.ComboMove.KeyComboMove;
import mousemaster.combo.ComboMove.PressComboMove;
import mousemaster.combo.ComboMoveDuration;
import mousemaster.combo.ComboPrecondition;
import mousemaster.combo.ComboSequence;
import mousemaster.combo.UnresolvedAliasComboPropertyValue;
import mousemaster.command.Command;
import mousemaster.hint.Decoration;
import mousemaster.hint.HintCellSizing;
import mousemaster.hint.HintFilter;
import mousemaster.hint.HintFontStyle;
import mousemaster.hint.HintGridOrder;
import mousemaster.hint.HintGridShape;
import mousemaster.hint.HintGridShape.HintGridShapeBuilder;
import mousemaster.hint.HintManager;
import mousemaster.hint.HintMeshConfiguration;
import mousemaster.hint.HintMeshConfiguration.HintMeshConfigurationBuilder;
import mousemaster.hint.HintMeshKeys;
import mousemaster.hint.HintMeshKeys.HintMeshKeysBuilder;
import mousemaster.hint.HintMeshStyle;
import mousemaster.hint.HintMeshStyle.HintMeshStyleBuilder;
import mousemaster.hint.HintMeshType;
import mousemaster.hint.HotspotConfiguration.HotspotConfigurationBuilder;
import mousemaster.hint.LabelCase;
import mousemaster.hint.LabelLength;
import mousemaster.hint.UiHintOrder;
import mousemaster.history.HistoryConfiguration;
import mousemaster.history.Isolation;
import mousemaster.indicator.IndicatorConfiguration.IndicatorConfigurationBuilder;
import mousemaster.indicator.IndicatorLayerConfiguration;
import mousemaster.indicator.IndicatorLayerConfiguration.IndicatorLayerConfigurationBuilder;
import mousemaster.indicator.IndicatorPosition;
import mousemaster.indicator.IndicatorShape;
import mousemaster.indicator.PositionAnchor;
import mousemaster.indicator.StrokeAnchor;
import mousemaster.indicator.StrokeCap;
import mousemaster.indicator.TextEllipsis;
import mousemaster.keyboard.AliasRemap;
import mousemaster.keyboard.BuiltInVirtualKey;
import mousemaster.keyboard.Key;
import mousemaster.keyboard.KeyAlias;
import mousemaster.keyboard.KeyOrAlias;
import mousemaster.keyboard.KeyRedaction;
import mousemaster.keyboard.KeyRepeatConfiguration.KeyRepeatConfigurationBuilder;
import mousemaster.keyboard.KeyResolver;
import mousemaster.keyboard.KeyboardLayout;
import mousemaster.macro.CommandMacroMove;
import mousemaster.macro.KeyMacroMove;
import mousemaster.macro.Macro;
import mousemaster.macro.MacroMove;
import mousemaster.macro.MacroParallel;
import mousemaster.mode.Mode;
import mousemaster.mode.ModeMap;
import mousemaster.mode.ModePropertyPath;
import mousemaster.mode.ModeTimeout;
import mousemaster.mode.ModeTimeout.ModeTimeoutBuilder;
import mousemaster.mouse.Follows;
import mousemaster.mouse.HideCursor;
import mousemaster.mouse.HideCursor.HideCursorBuilder;
import mousemaster.mouse.MovementConfiguration.MovementConfigurationBuilder;
import mousemaster.mouse.NudgeUnit;
import mousemaster.mouse.VelocityConfiguration;
import mousemaster.mouse.VelocityConfiguration.VelocityConfigurationBuilder;
import mousemaster.mouse.Wheel.WheelBuilder;
import mousemaster.ocr.OcrEngine;
import mousemaster.ocr.OcrUnit;
import mousemaster.ocr.RecognizedText;
import mousemaster.ocr.RecognizedText.TextObject;
import mousemaster.pattern.MatchCase;
import mousemaster.pattern.MatchSyntax;
import mousemaster.pattern.PatternConfiguration;
import mousemaster.pattern.ReplacedMatches;
import mousemaster.platform.App;
import mousemaster.register.FieldSyntax;
import mousemaster.register.IndentCharacter;
import mousemaster.register.RegisterConfiguration;
import mousemaster.register.SortKey;
import mousemaster.register.SortOrder;
import mousemaster.register.TextConversion;
import mousemaster.screen.Area;
import mousemaster.screen.AreaCenter;
import mousemaster.screen.AreaSize;
import mousemaster.screen.AreaSizeSource;
import mousemaster.screen.Point;
import mousemaster.screen.RectangleEdge;
import mousemaster.screen.ScreenFilter;
import mousemaster.screen.ScreenFilterMap.ScreenFilterMapBuilder;
import mousemaster.style.BorderRadius;
import mousemaster.style.BorderRadius.CornerRadius;
import mousemaster.style.Color;
import mousemaster.style.FontStyle;
import mousemaster.style.FontVerticalAlignment;
import mousemaster.style.FontWeight;
import mousemaster.style.GradientColor;
import mousemaster.style.Shadow;
import mousemaster.vision.Vision;
import mousemaster.zoom.ZoomAreaSizeSource;
import mousemaster.zoom.ZoomConfiguration;
import mousemaster.zoom.ZoomConfiguration.ZoomConfigurationBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static mousemaster.command.Command.*;
import static mousemaster.screen.ScreenFilter.AnyScreenFilter;

public class ConfigurationParser {

    private static final Logger logger = LoggerFactory.getLogger(ConfigurationParser.class);

    private static final Pattern appAliasPattern = Pattern.compile("\"([^\"]*)\"|(\\S+)");
    private static final Pattern propertyLinePattern = Pattern.compile("(.+?)=(.+)");
    // a-mode.overlay.grid-cell-width
    // a-mode.overlay.grid-cell-width.1920x1080-100%
    private static final Pattern modeKeyPattern =
            Pattern.compile("([^.]+-mode)(\\.([^.]+)(\\.([^.]+))?(\\.([^.]+))?)?");
    private static final Map<String, Property<?>> defaultPropertyByName = defaultPropertyByName();
    private static final Map<String, Command> textPointCommandByName = textPointCommandByName();
    private static final Map<String, Command> rangeObjectCommandByName =
            rangeObjectCommandByName();
    private static final Map<String, Command> copyCommandByName = copyCommandByName();
    private static final List<TextObject> fieldTextObjects = List.of(TextObject.CHARACTER,
            TextObject.WORD, TextObject.LONG_WORD, TextObject.SENTENCE, TextObject.LINE);
    private static final Map<String, Command> caretPointCommandByName =
            startAndEndPointCommandByName(fieldTextObjects, MoveCaretToNextObjectStart::new,
                    MoveCaretToPreviousObjectStart::new, MoveCaretToNextObjectEnd::new,
                    MoveCaretToPreviousObjectEnd::new, MoveCaretToObjectStart::new,
                    MoveCaretToObjectEnd::new);
    private static final Map<String, Command> deleteFieldPointCommandByName =
            startAndEndPointCommandByName(fieldTextObjects, DeleteFieldToNextObjectStart::new,
                    DeleteFieldToPreviousObjectStart::new, DeleteFieldToNextObjectEnd::new,
                    DeleteFieldToPreviousObjectEnd::new, DeleteFieldToObjectStart::new,
                    DeleteFieldToObjectEnd::new);
    private static final List<String> vimModeProperties = vimModeProperties();
    // The vim mode also adds to idle-mode, the mode that it goes back to.
    private static final Set<String> vimModeNames =
            vimModeProperties.stream()
                             .map(property -> propertyKey(property).split("\\.")[0])
                             .filter(name -> name.endsWith("-mode") &&
                                             !name.equals(Mode.IDLE_MODE_NAME))
                             .collect(Collectors.toSet());
    // td { color: vimtext; }: a word after a colon and before a ; or a }
    private static final Pattern styleSheetColorAliasPattern =
            Pattern.compile("(?<=:)(\\s*)([a-zA-Z][\\w-]*)(?=\\s*[;}])");
    private static final Pattern vimModeNamePattern = Pattern.compile(
            "(?<![\\w-])(" + String.join("|", vimModeNames) + ")(?![\\w-])");

    private static Map<String, Property<?>> defaultPropertyByName() {
        AtomicReference<Boolean> pushModeToHistoryStack = new AtomicReference<>(false);
        AtomicReference<String> modeAfterPressingUnhandledKeysOnly = new AtomicReference<>();
        AtomicReference<String> fieldRegister = new AtomicReference<>();
        AtomicReference<Boolean> fieldRangeEnabled = new AtomicReference<>(false);
        AtomicReference<Boolean> keepIdleWaitsInRecording = new AtomicReference<>(false);
        AtomicReference<Boolean> deadKeysEnabled = new AtomicReference<>(true);
        AtomicReference<FieldSyntax> fieldSyntax = new AtomicReference<>(FieldSyntax.TEXT);
        AtomicReference<String> fieldCaretText = new AtomicReference<>("");
        AtomicReference<List<Key>> multiplierKeys = new AtomicReference<>(Stream.of(
                "0 1 2 3 4 5 6 7 8 9 numpad0 numpad1 numpad2 numpad3 numpad4 numpad5 numpad6 numpad7 numpad8 numpad9"
                        .split(" ")).map(Key::ofName).toList());
        MovementConfigurationBuilder mouse = new MovementConfigurationBuilder();
        mouse.velocity().initialVelocity(1000d)
                 .maxVelocity(2200d)
                 .acceleration(3000d)
                 .accelerationEasing(new Easing.Smootherstep())
                 .deceleration(20d);
        mouse.smoothJumpEnabled(true)
             .smoothJumpVelocity(30000d)
             .nudgeDistance(1d)
             .nudgeUnit(NudgeUnit.PIXEL)
             .nudgeScrollsAtLastCell(false)
             .nudgeLeavesBlockAtLastCell(false)
             .follows(Follows.TARGET);
        MovementConfigurationBuilder target = new MovementConfigurationBuilder();
        target.smoothJumpEnabled(false)
              .smoothJumpVelocity(0d)
              .follows(Follows.NONE);
        extendMovement(target, mouse);
        HotspotConfigurationBuilder hotspots = new HotspotConfigurationBuilder();
        hotspots.cellXPercent(0.5)
                  .cellYPercent(0.5);
        extendMovement(hotspots.movement(), target);
        WheelBuilder wheel = new WheelBuilder();
        wheel.velocity().initialVelocity(1000d)
                 .maxVelocity(1000d)
                 .acceleration(500d)
                 .accelerationEasing(new Easing.Polynomial(1))
                 .deceleration(0d);
        wheel.nudgeDistance(1d).nudgeUnit(NudgeUnit.PIXEL);
        HintMeshConfigurationBuilder hintMesh = defaultHintMesh();
        // The deprecated grid's defaults.
        HintMeshConfigurationBuilder gridHintMesh = defaultHintMesh();
        gridHintMesh.visible(false);
        gridHintMesh.type().gridShape(AnyScreenFilter.ANY_SCREEN_FILTER)
                    .cellSizingType(HintCellSizing.HintCellSizingType.FIT)
                    .maxRowCount(2)
                    .maxColumnCount(2);
        gridHintMesh.style(AnyScreenFilter.ANY_SCREEN_FILTER)
                    .boxColor(GradientColor.parse("#FF0000"))
                    .boxOpacity(0.1d)
                    .boxBorderColor(Color.parse("#FF0000"))
                    .boxBorderOpacity(1d);
        ModeTimeoutBuilder timeout =
                new ModeTimeoutBuilder().enabled(false).onlyIfIdle(true);
        IndicatorConfigurationBuilder indicator =
                new IndicatorConfigurationBuilder().renderAsCursor(false).excludeFromCapture(false);
        IndicatorLayerConfigurationBuilder layer = indicator.layer("indicator");
        layer.enabled(false).z(0);
        layer.shape(IndicatorShape.CIRCLE)
             .size(26)
             .aspectRatio(1)
             .borderRadius(BorderRadius.of(0))
             .points(List.of())
             .x(0)
             .y(0)
             .distance(0)
             .angle(0)
             .rotation(0)
             .fillColor(Color.parse("#FF0000"))
             .fillOpacity(0.2)
             .position(IndicatorPosition.PointIndicatorPosition.MOUSE)
             .positionAnchor(PositionAnchor.POINT)
             .endPositionAnchor(PositionAnchor.POINT)
             .follows(true);
        layer.area()
             .widthPercent(1d)
             .heightPercent(1d)
             .topInset(0d)
             .bottomInset(0d)
             .leftInset(0d)
             .rightInset(0d);
        layer.stroke()
             .thickness(1)
             .color(Color.parse("#FF0000"))
             .opacity(1.0)
             .startAngle(0)
             .lengthPercent(1)
             .anchor(StrokeAnchor.START)
             .dashLength(0)
             .dashGap(0)
             .dashOffset(0)
             .cap(StrokeCap.FLAT)
             .edges(Set.of(RectangleEdge.values()));
        layer.shadow()
             .blurRadius(10d)
             .color(Color.parse("#000000"))
             .opacity(0d)
             .horizontalOffset(0d)
             .verticalOffset(0d)
             .stackCount(1);
        layer.text("")
             .fontName(Os.windows || Os.macos ? "Arial" : "Sans Serif")
             .fontSize(8)
             .fontWeight(FontWeight.NORMAL)
             .fontVerticalAlignment(FontVerticalAlignment.CAP_HEIGHT)
             .textStyleSheet("")
             .textMinWidth(0)
             .textEllipsis(TextEllipsis.NONE)
             .textEllipsisText("…")
             .textCaretWidth(0);
        HideCursorBuilder hideCursor =
                new HideCursorBuilder().enabled(false).idleDuration(Duration.ZERO);
        KeyRepeatConfigurationBuilder keyRepeat =
                new KeyRepeatConfigurationBuilder().enabled(false);
        ZoomConfigurationBuilder zoom = new ZoomConfigurationBuilder();
        zoom.percent(1.0)
            .areaSizeSource(ZoomAreaSizeSource.PERCENT)
            .areaWidthPercent(1.0)
            .areaHeightPercent(1.0)
            .center(AreaCenter.ACTIVE_SCREEN_CENTER);
        zoom.transition()
            .enabled(false)
            .duration(Duration.ofMillis(200))
            .easing(new Easing.Smootherstep());
        // @formatter:off
        return Stream.concat(Stream.<Property<?>>of( //
                new Property<>("push-mode-to-history-stack", pushModeToHistoryStack),
                new Property<>("mode-after-unhandled-key-press", modeAfterPressingUnhandledKeysOnly),
                new Property<>("field-register", fieldRegister),
                new Property<>("field-range-enabled", fieldRangeEnabled),
                new Property<>("keep-idle-waits-in-recording", keepIdleWaitsInRecording),
                new Property<>("dead-keys-enabled", deadKeysEnabled),
                new Property<>("field-syntax", fieldSyntax),
                new Property<>("field-caret-text", fieldCaretText),
                new Property<>("multiplier-keys", multiplierKeys),
                new Property<>("key-repeat", keyRepeat),
                new Property<>("mouse", mouse),
                new Property<>("target", target),
                new Property<>("hotspots", hotspots),
                new Property<>("wheel", wheel),
                new Property<>("grid", gridHintMesh),
                new Property<>("overlay", hintMesh),
                new Property<>("timeout", timeout), 
                new Property<>("indicator", indicator), 
                new Property<>("hide-cursor", hideCursor),
                new Property<>("zoom", zoom),
                new Property<>("macro", Map.of()),
                new Property<>("mutate-mode", Map.of())
        ), ComboMapConfigurationBuilder.commandPropertyNames.stream()
                .map(commandPropertyName -> new Property<>(commandPropertyName, Map.of()))
        ).collect(Collectors.toMap(property -> property.propertyKey.propertyName, Function.identity()));
        // @formatter:on
    }

    private static HintMeshConfigurationBuilder defaultHintMesh() {
        HintMeshConfigurationBuilder hintMesh =
                new HintMeshConfigurationBuilder();
        hintMesh.enabled(false)
                .visible(true)
                .excludeFromCapture(false);
        hintMesh.keys(AnyScreenFilter.ANY_SCREEN_FILTER)
                .selectionKeys(List.of())
                .rowKeyOffset(0);
        HintMeshStyleBuilder hintMeshStyleBuilder =
                hintMesh.style(AnyScreenFilter.ANY_SCREEN_FILTER);
        hintMeshStyleBuilder.fontStyle().defaultFontStyle()
                            .name(FontStyle.defaultName)
                            .weight(FontWeight.NORMAL)
                            .size(18d)
                            .color(Color.parse("#FFFFFF"))
                            .opacity(1d)
                            .outlineThickness(0d)
                            .outlineColor(Color.parse("#000000"))
                            .outlineOpacity(0.5d)
                            .verticalAlignment(FontVerticalAlignment.CAP_HEIGHT);
        hintMeshStyleBuilder.fontStyle()
                            .spacingPercent(0.7d);
        hintMeshStyleBuilder.fontStyle().defaultFontStyle().shadow()
                            .blurRadius(10d)
                            .color(Color.parse("#FFFFFF"))
                            .opacity(1d)
                            .horizontalOffset(0d)
                            .verticalOffset(0d)
                            .stackCount(1);
        hintMeshStyleBuilder
                .prefixInBackground(false)
                .boxColor(GradientColor.parse("#000000"))
                .boxOpacity(0.3d)
                .boxBorderThickness(1d)
                .boxBorderLength(10_000d)
                .boxBorderColor(Color.parse("#FFFFFF"))
                .boxBorderOpacity(0.4d)
                .boxBorderRadius(0d)
                .boxFramed(true);
        hintMeshStyleBuilder.transition()
                .enabled(true)
                .duration(Duration.ofMillis(100))
                .easing(new Easing.Smootherstep());
        hintMeshStyleBuilder.fade()
                .enabled(true)
                .duration(Duration.ofMillis(100))
                .easing(new Easing.Smootherstep());
        hintMeshStyleBuilder.boxShadow()
                .blurRadius(10d)
                .color(Color.parse("#000000"))
                .opacity(0d)
                .horizontalOffset(0d)
                .verticalOffset(0d)
                .stackCount(1);
        hintMeshStyleBuilder.uiElementBox().shadow().extend(hintMeshStyleBuilder.boxShadow());
        hintMeshStyleBuilder.hotspotBoxShadow().extend(hintMeshStyleBuilder.boxShadow());
        hintMeshStyleBuilder.hotspotLineShadow().extend(hintMeshStyleBuilder.boxShadow());
        hintMeshStyleBuilder
                .groupBoxEnabled(false)
                .groupBoxBorderThickness(2d)
                .groupBoxBorderLength(10_000d)
                .groupBoxBorderColor(Color.parse("#FFD93D"))
                .groupBoxBorderOpacity(0.8d)
                .groupBoxFramed(true);
        hintMeshStyleBuilder.uiElementBox()
                .color(GradientColor.parse("#000000"))
                .opacity(0d)
                .borderThickness(1d)
                .borderLength(10_000d)
                .borderColor(Color.parse("#FFFFFF"))
                .borderOpacity(0d)
                .borderRadius(0d)
                .horizontalPadding(0d)
                .verticalPadding(0d);
        hintMeshStyleBuilder
                .hotspotBoxWidth(8d)
                .hotspotBoxHeight(8d)
                .hotspotBoxColor(GradientColor.parse("#000000"))
                .hotspotBoxOpacity(0d)
                .hotspotBoxBorderThickness(1d)
                .hotspotBoxBorderColor(Color.parse("#FFFFFF"))
                .hotspotBoxBorderOpacity(0d)
                .hotspotBoxBorderRadius(0d)
                .hotspotLineThickness(1d)
                .hotspotLineColor(Color.parse("#FFFFFF"))
                .hotspotLineOpacity(0d)
                .boxWidthPercent(1d)
                .boxHeightPercent(1d)
                .boxHorizontalPadding(0d)
                .boxVerticalPadding(0d)
                .backgroundColor(Color.parse("#000000"))
                .backgroundOpacity(0d)
                .backgroundBorderThickness(1d)
                .backgroundBorderColor(Color.parse("#FFFFFF"))
                .backgroundBorderOpacity(0d)
                .backgroundBorderRadius(8d)
                .labelOverride(List.of())
                .labelCase(LabelCase.UPPERCASE);
        // Decoration defaults: index 0 = whole-area decoration, 1 = subdecoration,
        // 2 = subsubdecoration. Disabled by default (a 1x1 grid draws nothing).
        for (int decorationIndex = 0; decorationIndex < 3; decorationIndex++) {
            Decoration.DecorationBuilder decoration =
                    hintMeshStyleBuilder.decoration(decorationIndex);
            decoration.maxRowCount(1).maxColumnCount(1)
                      .labelKeys(List.of()).labelOverride(List.of()).labelCase(LabelCase.UPPERCASE)
                      .boxColor(GradientColor.parse("#000000")).boxOpacity(0d)
                      .boxBorderThickness(1d).boxBorderLength(10_000d)
                      .boxBorderColor(Color.parse("#FFFFFF")).boxBorderOpacity(1d)
                      .boxBorderRadius(0d).boxFramed(false)
                      .boxHorizontalPadding(0d).boxVerticalPadding(0d);
            decoration.fontStyle().defaultFontStyle()
                      .name(FontStyle.defaultName).weight(FontWeight.NORMAL).size(10d)
                      .color(Color.parse("#FFFFFF")).opacity(1d)
                      .outlineThickness(0d).outlineColor(Color.parse("#000000"))
                      .outlineOpacity(0.5d)
                      .verticalAlignment(FontVerticalAlignment.CAP_HEIGHT);
            decoration.fontStyle().spacingPercent(0d);
            decoration.fontStyle().defaultFontStyle().shadow()
                      .blurRadius(10d).color(Color.parse("#FFFFFF")).opacity(0d)
                      .horizontalOffset(0d).verticalOffset(0d).stackCount(1);
        }
        hintMesh.eatUnusedSelectionKeys(true);
        hintMesh.filter(HintFilter.NONE);
        hintMesh.cycleWrapEnabled(false);
        hintMesh.bufferKeyEventsUntilScan(false);
        hintMesh.rangeEnabled(false);
        hintMesh.rangeUnit(TextObject.CHARACTER);
        hintMesh.rangeRectangleEnabled(false);
        hintMesh.rangeEndIncluded(true);
        hintMesh.indent().character(IndentCharacter.TAB).length(1);
        hintMesh.textWidth(79);
        hintMesh.sort()
                .key(SortKey.TEXT)
                .matchCase(MatchCase.EXACT)
                .unique(false)
                .order(SortOrder.ASCENDING);
        hintMesh.z(0);
        HintMeshType.HintMeshTypeBuilder hintMeshTypeBuilder = hintMesh.type();
        hintMeshTypeBuilder.type(HintMeshType.HintMeshTypeType.GRID)
                           .gridShape(AnyScreenFilter.ANY_SCREEN_FILTER)
                           .maxRowCount(200)
                           .maxColumnCount(200)
                           .cellSizingType(HintCellSizing.HintCellSizingType.FIXED)
                           .cellWidth(73d)
                           .cellHeight(36d)
                           .groupRowCount(1_000_000)
                           .groupColumnCount(1)
                           .order(HintGridOrder.TOP_TO_BOTTOM);
        Area.AreaBuilder areaBuilder = hintMesh.type().area();
        areaBuilder.source(AreaSizeSource.ACTIVE_SCREEN)
                   .widthPercent(1.0)
                   .heightPercent(1.0)
                   .topInset(0d)
                   .bottomInset(0d)
                   .leftInset(0d)
                   .rightInset(0d);
        hintMeshTypeBuilder.uiOrder(UiHintOrder.TOP_TO_BOTTOM);
        hintMeshTypeBuilder.labelLength(LabelLength.SHORTEST);
        hintMeshTypeBuilder.sameKeyLabelsFirst(false);
        hintMeshTypeBuilder.visionDensity(6);
        hintMeshTypeBuilder.visionMinSize(0d);
        hintMeshTypeBuilder.ocrUnit(OcrUnit.WORD);
        hintMeshTypeBuilder.boxCenter(HintMeshType.BoxCenter.CELL_CENTER);
        hintMeshTypeBuilder.ocrEngine(OcrEngine.ACCURATE);
        return hintMesh;
    }

    private record Aliases(Map<String, LayoutKeyAlias> layoutKeyAliasByName,
                           Map<String, AppAlias> appAliasByName,
                           Map<String, Set<ScreenFilter>> screenFilterAliasByName,
                           Map<String, GradientColor> colorAliasByName) {

    }

    private static class LayoutKeyAlias {

        // Raw tokens from the property value, before alias reference expansion.
        List<String> noLayoutTokens = null;
        Map<KeyboardLayout, List<String>> tokensByLayout = new HashMap<>();

    }

    private record ForcedActiveAndConfigurationKeyboardLayouts(
            KeyboardLayout forcedActiveKeyboardLayout,
            KeyboardLayout configurationKeyboardLayout) {

    }

    private static List<String> vimModeProperties() {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                ConfigurationParser.class.getResourceAsStream("/vim.properties"),
                StandardCharsets.UTF_8))) {
            return PropertiesReader.readPropertiesFile(reader);
        }
        catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String propertyKey(String property) {
        return property.split("=", 2)[0].strip();
    }

    /** The layout of key-alias.up.us-qwerty is not part of the name of the alias. */
    private static String propertyKeyWithoutLayout(String property) {
        return propertyKey(property).replaceFirst("^(key-alias\\.[^.]+)\\..*", "$1");
    }

    /**
     * The properties, and the properties of the vim mode when they name one of its modes. A
     * property replaces the property of the vim mode that has the same key.
     */
    private static List<String> withVimMode(List<String> properties) {
        if (properties.stream().noneMatch(property -> vimModeNamePattern.matcher(property).find()))
            return properties;
        Set<String> propertyKeys = properties.stream()
                                             .map(ConfigurationParser::propertyKeyWithoutLayout)
                                             .collect(Collectors.toSet());
        List<String> propertiesAndVimMode = new ArrayList<>(properties);
        for (String property : vimModeProperties)
            if (!propertyKeys.contains(propertyKey(property)))
                propertiesAndVimMode.add(property);
        return propertiesAndVimMode;
    }

    public static Configuration parse(List<String> properties,
                                      KeyboardLayout platformActiveKeyboardLayout) {
        properties = withVimMode(properties);
        properties = desugarOverlayKeys(properties);
        properties = desugarBuiltInVirtualKeyNames(properties);
        properties = desugarDeprecatedValues(properties);
        properties = desugarGradientKeywords(properties);
        properties = desugarIndicatorStates(properties);
        properties = desugarIndicatorAndZoomKeys(properties);
        properties = desugarMouseMovement(desugarGrid(properties));
        properties = desugarOverlayFollows(properties);
        properties = desugarPositionHistoryAndAnimationCommands(properties);
        properties = desugarOverlaySelect(properties);
        properties = desugarStopCommandsFromPreviousMode(properties);
        properties = desugarBreakCommands(properties);
        properties = desugarHistoryMaxSize(properties);
        ForcedActiveAndConfigurationKeyboardLayouts
                forcedActiveAndConfigurationKeyboardLayouts = parseForcedAndConfigurationLayouts(properties);
        KeyboardLayout activeKeyboardLayout =
                forcedActiveAndConfigurationKeyboardLayouts.forcedActiveKeyboardLayout == null ?
                        platformActiveKeyboardLayout :
                        forcedActiveAndConfigurationKeyboardLayouts.forcedActiveKeyboardLayout;
        KeyboardLayout configurationKeyboardLayout =
                forcedActiveAndConfigurationKeyboardLayouts.configurationKeyboardLayout == null ?
                        activeKeyboardLayout :
                        forcedActiveAndConfigurationKeyboardLayouts.configurationKeyboardLayout;
        Map<String, AnimationConfiguration> animationConfigurationByName =
                parseAnimationConfigurations(properties);
        Map<String, PatternConfiguration> patternConfigurationByName =
                parsePatternConfigurations(properties);
        Set<String> historyNames = parseHistoryNames(properties);
        Set<String> positionHistoryNames = historyNames.stream()
                .filter(ConfigurationParser::isPositionHistoryName)
                .collect(Collectors.toSet());
        Set<String> historyAndRegisterKeyNames = Stream.of(
                historyNames.stream().map(BuiltInVirtualKey::historyIsEmptyKey),
                parseRegisterNames(properties, "start-recording").stream()
                        .map(BuiltInVirtualKey::registerIsRecordingKey),
                parseRegisterNames(properties, "play").stream()
                        .map(BuiltInVirtualKey::registerIsPlayingKey),
                parseRegisterNames(properties, "type").stream()
                        .map(BuiltInVirtualKey::registerIsPlayingKey))
                .flatMap(keys -> keys).map(Key::name).collect(Collectors.toSet());
        DeclaredVirtualKeyNames declaredVirtualKeyNames =
                parseDeclaredVirtualKeyNames(properties, animationConfigurationByName.keySet(),
                        historyAndRegisterKeyNames);
        KeyResolver keyResolver =
                new KeyResolver(activeKeyboardLayout, configurationKeyboardLayout,
                        declaredVirtualKeyNames.names(), animationConfigurationByName.keySet(),
                        historyAndRegisterKeyNames);
        Aliases configurationAliases = parseAliases(properties);
        Map<String, KeyAlias> keyAliases = buildKeyAliasesForActiveKeyboardLayout(
                configurationAliases.layoutKeyAliasByName, activeKeyboardLayout,
                configurationKeyboardLayout);
        configurationAliases.screenFilterAliasByName.forEach((aliasName, screenFilters) -> {
            if (keyAliases.put(aliasName, new KeyAlias(aliasName,
                    screenFilters.stream()
                                 .map(BuiltInVirtualKey::screenFilterKey)
                                 .toList())) != null)
                throw new IllegalArgumentException("Screen alias " + aliasName +
                                                   " collides with a key alias name");
        });
        if (keyAliases.put(KeyAlias.CHARACTER_KEY, new KeyAlias(KeyAlias.CHARACTER_KEY,
                activeKeyboardLayout.characterKeys())) != null)
            throw new IllegalArgumentException("Key alias " + KeyAlias.CHARACTER_KEY +
                                               " is an alias of mousemaster");
        if (keyAliases.put(KeyAlias.UNHANDLED_KEY,
                new KeyAlias(KeyAlias.UNHANDLED_KEY, List.of())) != null)
            throw new IllegalArgumentException("Key alias " + KeyAlias.UNHANDLED_KEY +
                                               " is an alias of mousemaster");
        Map<String, AppAlias> appAliases = configurationAliases.appAliasByName;
        Set<String> allVariableNames = parseVariableNames(properties, keyAliases, keyResolver);

        String logLevel = null;
        KeyRedaction keyRedaction = KeyRedaction.NONE;
        boolean logLastKeyEventsOnExit = false;
        boolean logToFile = false;
        boolean hideConsole = false;
        ComboMoveDuration defaultComboMoveDuration =
                new ComboMoveDuration(Duration.ZERO, null);
        Map<String, HistoryConfiguration> positionHistoryConfigurationByName =
                new HashMap<>();
        Map<String, HistoryConfiguration> fieldHistoryConfigurationByName = new HashMap<>();
        for (String historyName : historyNames)
            (isFieldHistoryName(historyName) ? fieldHistoryConfigurationByName :
                    positionHistoryConfigurationByName).put(historyName,
                    new HistoryConfiguration(16, Isolation.NONE, false, true, false));
        Set<String> initiallySetVariables = new HashSet<>();
        Map<String, ModeBuilder> modeByName = new HashMap<>();
        Map<PropertyKey, Property<?>> propertyByKey = new HashMap<>();
        // mousemaster starts in idle-mode, also with an empty configuration.
        modeByName.put(Mode.IDLE_MODE_NAME, new ModeBuilder(Mode.IDLE_MODE_NAME, propertyByKey));
        Set<PropertyKey> nonRootPropertyKeys = new HashSet<>();
        Set<String> modeReferences = new HashSet<>();
        Map<String, Set<String>> referencedModesByReferencerMode = new HashMap<>();
        Map<PropertyKey, Set<PropertyKey>> childPropertiesByParentProperty =
                new HashMap<>();
        Map<String, List<String>> parentModesByChildMode = new HashMap<>();
        Map<String, RegisterConfiguration> registerConfigurationByName = new HashMap<>();
        Set<String> visitedPropertyKeys = new HashSet<>();
        for (String property : properties) {
            checkPropertyLineCorrectness(property, visitedPropertyKeys);
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            //noinspection ResultOfMethodCallIgnored
            lineMatcher.matches();
            String propertyKey = lineMatcher.group(1).strip();
            String propertyValue = lineMatcher.group(2).strip();
            if (propertyKey.equals("logging.level")) {
                if (Level.toLevel(propertyValue, null) == null)
                    throw new IllegalArgumentException(
                            "Invalid property value in " + propertyKey + "=" + propertyValue +
                            ": expected one of " + List.of("ERROR", "WARN", "INFO", "DEBUG", "TRACE"));
                logLevel = propertyValue;
                continue;
            }
            else if (propertyKey.equals("logging.redact-keys")) {
                logger.warn(
                        "logging.redact-keys has been deprecated: use logging.key-redaction=none, pseudonymize or anonymize instead");
                keyRedaction = Boolean.parseBoolean(propertyValue) ?
                        KeyRedaction.ANONYMIZE : KeyRedaction.NONE;
                continue;
            }
            else if (propertyKey.equals("logging.key-redaction")) {
                keyRedaction = parseKeyRedaction(propertyKey, propertyValue);
                continue;
            }
            else if (propertyKey.equals("logging.to-file")) {
                logToFile = Boolean.parseBoolean(propertyValue);
                continue;
            }
            else if (propertyKey.equals("default-combo-move-duration-millis")) {
                defaultComboMoveDuration = parseComboMoveDuration(propertyKey, propertyValue);
                continue;
            }
            else if (propertyKey.equals("max-position-history-size")) {
                throw new IllegalArgumentException(
                        "max-position-history-size has been deprecated and removed: use position-history.max-count instead");
            }
            else if (isHistoryProperty(propertyKey)) {
                int dotIndex = propertyKey.indexOf('.');
                String historyName = propertyKey.substring(0, dotIndex);
                boolean fieldHistory = isFieldHistoryName(historyName);
                Map<String, HistoryConfiguration> historyConfigurationByName = fieldHistory ?
                        fieldHistoryConfigurationByName : positionHistoryConfigurationByName;
                String historyKind = fieldHistory ? "field history" : "position history";
                HistoryConfiguration history = historyConfigurationByName.get(historyName);
                if (history == null)
                    throw new IllegalArgumentException(
                            "Invalid property key " + propertyKey +
                            ": undefined " + historyKind + " " + historyName);
                historyConfigurationByName.put(historyName, parseHistoryProperty(propertyKey,
                        propertyValue, propertyKey.substring(dotIndex + 1), fieldHistory,
                        history));
                continue;
            }
            else if (propertyKey.equals("log-last-key-events-on-exit")) {
                logLastKeyEventsOnExit = Boolean.parseBoolean(propertyValue);
                continue;
            }
            else if (propertyKey.equals("hide-console")) {
                hideConsole = Boolean.parseBoolean(propertyValue);
                continue;
            }
            else if (propertyKey.startsWith("variable.")) {
                if (!propertyValue.equals("true") && !propertyValue.equals("false"))
                    throw new IllegalArgumentException(
                            "Invalid property value in " + propertyKey + "=" +
                            propertyValue + ": should be true or false");
                if (propertyValue.equals("true"))
                    initiallySetVariables.add(
                            propertyKey.substring("variable.".length()));
                continue;
            }
            else if (propertyKey.equals("virtual-keys") ||
                     propertyKey.startsWith("virtual-key.")) {
                // Read by parseDeclaredVirtualKeyNames, before the keys are resolved.
                continue;
            }
            else if (isRegisterProperty(propertyKey)) {
                int dotIndex = propertyKey.indexOf('.');
                String registerName = propertyKey.substring(0, dotIndex);
                RegisterConfiguration register = registerConfigurationByName.getOrDefault(
                        registerName, new RegisterConfiguration("", Isolation.NONE, true));
                switch (propertyKey.substring(dotIndex + 1)) {
                    case "text" -> registerConfigurationByName.put(registerName,
                            new RegisterConfiguration(propertyValue, register.isolation(),
                                    register.keepSettlesInRecording()));
                    case "isolation" -> registerConfigurationByName.put(registerName,
                            new RegisterConfiguration(register.text(),
                                    parseIsolation(propertyKey, propertyValue, List.of(
                                            Isolation.NONE, Isolation.COMBO_COMPLETING_KEY)),
                                    register.keepSettlesInRecording()));
                    case "keep-settles-in-recording" -> registerConfigurationByName.put(
                            registerName, new RegisterConfiguration(register.text(),
                                    register.isolation(), Boolean.parseBoolean(propertyValue)));
                    default -> throw new IllegalArgumentException(
                            "Invalid register property key " + propertyKey);
                }
                continue;
            }
            Matcher keyMatcher = modeKeyPattern.matcher(propertyKey);
            if (!keyMatcher.matches()) {
                if (!isNonModePropertyKey(propertyKey))
                    throw new IllegalArgumentException("Invalid property key " + propertyKey);
                continue;
            }
            String modeName = keyMatcher.group(1);
            if (!modeName.endsWith("-mode"))
                throw new IllegalArgumentException(
                        "Invalid mode name in property key " + propertyKey +
                        ": mode names should end with -mode");
            if (modeName.equals(Mode.PREVIOUS_MODE_FROM_HISTORY_STACK_IDENTIFIER))
                throw new IllegalArgumentException(
                        "Invalid mode name in property key " + propertyKey + ": " +
                        Mode.PREVIOUS_MODE_FROM_HISTORY_STACK_IDENTIFIER +
                        " is a reserved mode name");
            if (modeName.contains(".") || modeName.contains("="))
                throw new IllegalArgumentException(
                        "Invalid mode name in property key " + propertyKey +
                        ": mode names cannot contains . or =");
            ModeBuilder mode =
                    modeByName.computeIfAbsent(modeName,
                            modeName1 -> new ModeBuilder(modeName1, propertyByKey));
            String group2 = keyMatcher.group(3);
            ComboMoveDuration finalDefaultComboMoveDuration = defaultComboMoveDuration;
            try {
                parseLine(group2, mode, propertyKey, propertyValue,
                        parentModesByChildMode,
                        childPropertiesByParentProperty, nonRootPropertyKeys,
                        referencedModesByReferencerMode, modeName, keyMatcher, keyAliases,
                        configurationAliases.colorAliasByName, keyResolver,
                        modeReferences, defaultComboMoveDuration, appAliases,
                        finalDefaultComboMoveDuration,
                        allVariableNames, positionHistoryNames,
                        patternConfigurationByName.keySet(), animationConfigurationByName,
                        configurationAliases.screenFilterAliasByName);
            } catch (IllegalArgumentException e) {
                IllegalArgumentException e2 =
                        new IllegalArgumentException("[" + propertyKey + "] " + e.getMessage());
                e2.setStackTrace(e.getStackTrace());
                throw e2;
            }
        }
        checkModesDefined(modeReferences, modeByName.keySet());
        Map<Combo, List<Command>> idleModeStopCommandsByCombo =
                modeByName.get(Mode.IDLE_MODE_NAME).comboMap.commandPropertyByName.get("stop")
                          .builder;
        if (idleModeStopCommandsByCombo.values().stream().flatMap(Collection::stream)
                                       .noneMatch(StopCommands.class::isInstance))
            setCommand(idleModeStopCommandsByCombo, "+isenteringmode", new StopCommands(),
                    Mode.IDLE_MODE_NAME + ".stop.commands", defaultComboMoveDuration, keyAliases,
                    appAliases, keyResolver, allVariableNames);
        for (Map.Entry<PropertyKey, Set<PropertyKey>> entry :
                childPropertiesByParentProperty.entrySet())
            if (!propertyByKey.containsKey(entry.getKey()))
                throw new IllegalArgumentException(
                        entry.getValue() + " references " + entry.getKey() +
                        ", which is not defined");
        for (Map.Entry<String, List<String>> entry : parentModesByChildMode.entrySet())
            for (String parentMode : entry.getValue())
                if (!modeByName.containsKey(parentMode))
                    throw new IllegalArgumentException(
                            entry.getKey() + " extends mode " + parentMode +
                            ", which is not defined");
        // Each parent in turn fills what is still unset, and a parent is extended before its
        // children, so that what it inherits reaches them.
        Map<PropertyKey, List<PropertyKey>> parentPropertiesByChildProperty = new HashMap<>();
        for (Map.Entry<PropertyKey, Property<?>> entry : propertyByKey.entrySet()) {
            PropertyKey propertyKey = entry.getKey();
            List<PropertyKey> parentProperties =
                    nonRootPropertyKeys.contains(propertyKey) ?
                            List.of(entry.getValue().parentPropertyKey) :
                            parentModesByChildMode.getOrDefault(propertyKey.modeName(), List.of())
                                                  .stream()
                                                  .map(parentMode -> new PropertyKey(parentMode,
                                                          propertyKey.propertyName()))
                                                  .toList();
            if (!parentProperties.isEmpty())
                parentPropertiesByChildProperty.put(propertyKey, parentProperties);
        }
        for (Map.Entry<PropertyKey, List<PropertyKey>> entry :
                parentPropertiesByChildProperty.entrySet())
            for (PropertyKey parentPropertyKey : entry.getValue())
                childPropertiesByParentProperty.computeIfAbsent(parentPropertyKey,
                        parentProperty -> new HashSet<>()).add(entry.getKey());
        Deque<PropertyKey> extendablePropertyKeys = propertyByKey.keySet()
                                                                 .stream()
                                                                 .filter(Predicate.not(
                                                                         parentPropertiesByChildProperty::containsKey))
                                                                 .collect(Collectors.toCollection(
                                                                         ArrayDeque::new));
        Set<PropertyKey> extendedPropertyKeys = new HashSet<>();
        while (!extendablePropertyKeys.isEmpty()) {
            PropertyKey propertyKey = extendablePropertyKeys.poll();
            extendedPropertyKeys.add(propertyKey);
            for (PropertyKey parentPropertyKey :
                    parentPropertiesByChildProperty.getOrDefault(propertyKey, List.of()))
                extendProperty(propertyByKey.get(parentPropertyKey),
                        propertyByKey.get(propertyKey));
            for (PropertyKey childPropertyKey :
                    childPropertiesByParentProperty.getOrDefault(propertyKey, Set.of()))
                if (!extendedPropertyKeys.contains(childPropertyKey) &&
                    extendedPropertyKeys.containsAll(
                            parentPropertiesByChildProperty.get(childPropertyKey)))
                    extendablePropertyKeys.add(childPropertyKey);
        }
        for (PropertyKey propertyKey : propertyByKey.keySet())
            if (!extendedPropertyKeys.contains(propertyKey))
                throw new IllegalArgumentException(
                        "Found property dependency cycle involving property key " +
                        propertyKey);
        for (Map.Entry<PropertyKey, Property<?>> entry : propertyByKey.entrySet())
            extendProperty(defaultPropertyByName.get(entry.getKey().propertyName()),
                    entry.getValue());
        // A mode that uses the deprecated grid, and has no hint, shows the grid as its hint. Its
        // mouse does not follow the target.
        for (ModeBuilder mode : modeByName.values()) {
            if (mode.hintMesh.builder.enabled() ||
                !mode.grid.builder.enabled() && !usesGridCommands(mode))
                continue;
            mode.grid.builder.enabled(true);
            mode.hintMesh = mode.grid;
            if (!mode.mouse.setPropertyPaths.contains(
                    new ModePropertyPath(List.of("mouse", "follows"))))
                mode.mouse.builder.follows(Follows.NONE);
        }
        IndicatorLayerConfigurationBuilder defaultLayer =
                ((IndicatorConfigurationBuilder) defaultPropertyByName.get("indicator").builder)
                        .layer("indicator");
        for (ModeBuilder mode : modeByName.values())
            for (Map.Entry<String, IndicatorLayerConfigurationBuilder> entry : mode.indicator.builder.layerByName().entrySet()) {
                IndicatorLayerConfigurationBuilder layer = entry.getValue();
                if (layer.endPosition() != null &&
                    mode.indicator.setPropertyPaths.contains(new ModePropertyPath(
                            List.of("indicator", "layerByName", entry.getKey(), "aspectRatio"))))
                    throw new IllegalArgumentException(
                            "Invalid definition of " + entry.getKey() + " for " + mode.modeName +
                            ": a layer with an end position takes its aspect ratio from its positions");
                if (layer.area().source() != null &&
                    List.of("position", "endPosition", "size", "aspectRatio").stream().anyMatch(fieldName ->
                            mode.indicator.setPropertyPaths.contains(new ModePropertyPath(
                                    List.of("indicator", "layerByName", entry.getKey(),
                                            fieldName)))))
                    throw new IllegalArgumentException(
                            "Invalid definition of " + entry.getKey() + " for " + mode.modeName +
                            ": a layer with an area takes its position and size from it");
                layer.extend(defaultLayer);
            }
        // Cascades font-color mutations to the focused, selected and prefix variants that take
        // their value from it.
        for (ModeBuilder mode : modeByName.values())
            cascadeMutations(
                    propertyAndParents(mode.hintMesh, propertyByKey, parentPropertiesByChildProperty),
                    HINT_FONT_STYLE_CASCADE_RULES);
        // Aggregate mutateModeCommands from individual properties into
        // each mode's comboMap.mutateMode so they are included in the ComboMap.
        for (ModeBuilder mode : modeByName.values()) {
            for (Property<?> property : List.of(
                    mode.pushModeToHistoryStack,
                    mode.modeAfterUnhandledKeyPress,
                    mode.fieldRegister,
                    mode.fieldRangeEnabled,
                    mode.keepIdleWaitsInRecording,
                    mode.deadKeysEnabled,
                    mode.fieldSyntax,
                    mode.fieldCaretText,
                    mode.multiplierKeys,
                    mode.keyRepeat,
                    mode.mouse, mode.target, mode.hotspots, mode.wheel,
                    mode.hintMesh, mode.timeout, mode.indicator,
                    mode.hideCursor, mode.zoom)) {
                for (Map.Entry<Combo, List<Command>> entry :
                        property.mutateModeCommands.entrySet()) {
                    mode.comboMap.mutateMode.builder
                            .computeIfAbsent(entry.getKey(),
                                    c -> new ArrayList<>())
                            .addAll(entry.getValue());
                }
            }
        }
        for (ModeBuilder mode : modeByName.values()) {
            Set<String> referencedModes =
                    referencedModesByReferencerMode.computeIfAbsent(mode.modeName,
                            modeName_ -> new HashSet<>());
            mode.comboMap.commandPropertyByName.values()
                                               .stream()
                                               .flatMap(commandProperty ->
                                                       commandProperty.builder.values().stream())
                                               .flatMap(Collection::stream)
                                               .filter(SwitchMode.class::isInstance)
                                               .map(SwitchMode.class::cast)
                                               .map(SwitchMode::modeName)
                                               .forEach(referencedModes::add);
            for (List<Command> commands : mode.comboMap.macro.builder.values())
                for (Command command : commands)
                    for (MacroParallel parallel : ((MacroCommand) command).macro()
                                                                         .output()
                                                                         .parallels())
                        for (MacroMove move : parallel.moves())
                            if (move instanceof CommandMacroMove(var __, SwitchMode switchMode))
                                referencedModes.add(switchMode.modeName());
            if (mode.modeAfterUnhandledKeyPress.builder.get() != null)
                referencedModes.add(mode.modeAfterUnhandledKeyPress.builder.get());
            if (mode.hintMesh.builder.modeAfterSelection() != null)
                referencedModes.add(mode.hintMesh.builder.modeAfterSelection());
            if (mode.timeout.builder.modeName() != null)
                referencedModes.add(mode.timeout.builder.modeName());
        }

        Map<String, ModeNode> referenceNodeByName = new HashMap<>();
        ModeNode rootReferenceNode = recursivelyBuildReferenceNode(Mode.IDLE_MODE_NAME,
                referencedModesByReferencerMode, referenceNodeByName);
        modeByName.keySet().removeIf(modeName -> vimModeNames.contains(modeName) &&
                                                 !referenceNodeByName.containsKey(modeName));
        if (modeByName.size() != 1 || !modeByName.containsKey(Mode.IDLE_MODE_NAME)) {
            for (String modeName : modeByName.keySet()) {
                if (modeName.equals(Mode.IDLE_MODE_NAME))
                    continue;
                if (!referenceNodeByName.containsKey(modeName) && !modeName.startsWith("_"))
                    throw new IllegalArgumentException("Mode " + modeName +
                                                    " is not referenced anywhere, if this is an abstract mode then its name should start with _");

            }
        }
        Set<Key> allComboAndMacroKeys = new HashSet<>();
        for (ModeBuilder mode : modeByName.values()) {
            checkMissingProperties(mode);
            if (mode.hintMesh.builder.enabled() && hintSelectionKeys(mode).isEmpty() &&
                Stream.of("select", "deselect", "deselect-all")
                      .map(commandPropertyName ->
                              mode.comboMap.commandPropertyByName.get(commandPropertyName).builder)
                      .anyMatch(commandsByCombo -> commandsByCombo.keySet().stream()
                                                                  .anyMatch(Objects::nonNull)))
                throw new IllegalArgumentException(
                        "Invalid definition of overlay for " + mode.modeName +
                        ": select, deselect and deselect-all need overlay.selection-keys");
            Map<Combo, List<Command>> selectCommandsByCombo =
                    mode.comboMap.commandPropertyByName.get("select").builder;
            if (mode.hintMesh.builder.enabled() && selectCommandsByCombo.isEmpty()) {
                logger.trace(mode.modeName + ".select is missing, using selection keys");
                for (Combo combo : deriveSelectCombosFromHintSelectionKeys(mode,
                        defaultComboMoveDuration, mode.modeName))
                    selectCommandsByCombo.put(combo, List.of(new SelectHintKey()));
            }
            usedKeys(mode.comboMap, allComboAndMacroKeys);
        }
        List<Key> missingKeys = allComboAndMacroKeys.stream()
                                                        .filter(Predicate.not(
                                                                activeKeyboardLayout::containsKey))
                                                        .toList();
        if (!missingKeys.isEmpty())
            ;
        // The disable combo #/ only works for layouts that have the / key, but that's fine.
//            throw new IllegalStateException(
//                    "Unable to find the following keys in " + keyboardLayout + ": " +
//                    missingKeys);
        Set<Mode> modes = modeByName.values()
                                    .stream()
                                    .map(ModeBuilder::build)
                                    .collect(Collectors.toSet());
        modes.forEach(ConfigurationParser::checkModeSwitchCombos);
        modes.forEach(ConfigurationParser::checkGridOverlayArea);
        Set<Key> virtualKeys = new HashSet<>(BuiltInVirtualKey.STATIC_KEYS);
        declaredVirtualKeyNames.names()
                               .forEach(name -> virtualKeys.add(keyResolver.resolve(name)));
        // A screen filter key cannot be declared, so it is whichever one the combos name.
        allComboAndMacroKeys.stream()
                            .filter(key -> BuiltInVirtualKey.screenFilter(key) != null)
                            .forEach(virtualKeys::add);
        checkComboCompletingKeyRegisters(registerConfigurationByName, patternConfigurationByName,
                modes);
        checkComboCompletingKeyPositionHistories(positionHistoryConfigurationByName, modes,
                allComboAndMacroKeys);
        return new Configuration(positionHistoryConfigurationByName,
                fieldHistoryConfigurationByName, registerConfigurationByName,
                patternConfigurationByName, animationConfigurationByName,
                new ModeMap(modes), logLevel, keyRedaction, logLastKeyEventsOnExit,
                logToFile, hideConsole, activeKeyboardLayout,
                forcedActiveAndConfigurationKeyboardLayouts.forcedActiveKeyboardLayout,
                Set.copyOf(initiallySetVariables),
                virtualKeys,
                declaredVirtualKeyNames.initiallyPressed()
                                       .stream()
                                       .map(keyResolver::resolve)
                                       .collect(Collectors.toSet()),
                new MacroOutputParser(keyResolver, Set.copyOf(modeByName.keySet()),
                        animationConfigurationByName, patternConfigurationByName.keySet()));
    }

    static void checkModesDefined(Set<String> modeNames, Set<String> definedModeNames) {
        for (String modeName : modeNames) {
            if (modeName.equals(Mode.PREVIOUS_MODE_FROM_HISTORY_STACK_IDENTIFIER))
                continue;
            if (!definedModeNames.contains(modeName))
                throw new IllegalArgumentException(
                        "Definition of mode " + modeName + " is missing");
        }
    }

    /** A register with isolation=combo-completing-key has a text under each key: a pattern, a
     *  field, a copy destination and a paste source read the text of a register with no key. */
    private static void checkComboCompletingKeyRegisters(
            Map<String, RegisterConfiguration> registerConfigurationByName,
            Map<String, PatternConfiguration> patternConfigurationByName, Set<Mode> modes) {
        Set<String> comboCompletingKeyRegisterNames = new HashSet<>();
        registerConfigurationByName.forEach((registerName, register) -> {
            if (register.isolation() != Isolation.COMBO_COMPLETING_KEY)
                return;
            if (!register.text().isEmpty())
                throw new IllegalArgumentException("Invalid register property key " +
                        registerName + ".text: " + registerName +
                        " has isolation=combo-completing-key");
            comboCompletingKeyRegisterNames.add(registerName);
        });
        patternConfigurationByName.forEach((patternName, pattern) -> {
            if (comboCompletingKeyRegisterNames.contains(pattern.register()))
                throw new IllegalArgumentException("Invalid pattern property key " +
                        patternName + ".register: " + pattern.register() +
                        " has isolation=combo-completing-key");
        });
        for (Mode mode : modes) {
            if (comboCompletingKeyRegisterNames.contains(mode.fieldRegister()))
                throw new IllegalArgumentException("Invalid property key " + mode.name() +
                        ".field-register: " + mode.fieldRegister() +
                        " has isolation=combo-completing-key");
            for (List<Command> commands : mode.comboMap().commandsByCombo().values())
                for (Command command : commands) {
                    List<Command> registerCommands =
                            command instanceof MacroCommand macroCommand ?
                                    macroCommand.macro().moves()
                                                .filter(CommandMacroMove.class::isInstance)
                                                .map(move -> ((CommandMacroMove) move).command())
                                                .toList() : List.of(command);
                    for (Command registerCommand : registerCommands) {
                        String registerName = switch (registerCommand) {
                            case SetCopyDestinationTo setCopyDestinationTo ->
                                    setCopyDestinationTo.registerName();
                            case SetPasteSourceTo setPasteSourceTo ->
                                    setPasteSourceTo.registerName();
                            default -> null;
                        };
                        if (comboCompletingKeyRegisterNames.contains(registerName))
                            throw new IllegalArgumentException("Invalid command of mode " +
                                    mode.name() + ": " + registerName +
                                    " has isolation=combo-completing-key");
                    }
                }
        }
    }

    /** A position history with isolation=combo-completing-key has a list of positions under each
     *  key: the overlay, the indicator and the is<history>empty key read the list of a history with
     *  key. */
    private static void checkComboCompletingKeyPositionHistories(
            Map<String, HistoryConfiguration> positionHistoryConfigurationByName, Set<Mode> modes,
            Set<Key> comboAndMacroKeys) {
        positionHistoryConfigurationByName.forEach((historyName, history) -> {
            if (history.isolation() != Isolation.COMBO_COMPLETING_KEY)
                return;
            Key isEmptyKey = BuiltInVirtualKey.historyIsEmptyKey(historyName);
            if (comboAndMacroKeys.contains(isEmptyKey))
                throw new IllegalArgumentException("Invalid key " + isEmptyKey.name() + ": " +
                        historyName + " has isolation=combo-completing-key");
            for (Mode mode : modes) {
                HintMeshConfiguration hintMesh = mode.hintMesh();
                boolean shown = historyName.equals(hintMesh.type().positionHistoryName()) ||
                        historyName.equals(hintMesh.savedPositionHistory()) ||
                        mode.indicator().layerByName().values().stream()
                            .flatMap(layer -> layer.positions().stream())
                            .anyMatch(new IndicatorPosition.PositionHistoryIndicatorPosition(
                                    historyName)::equals);
                if (shown)
                    throw new IllegalArgumentException("Invalid definition of " + mode.name() +
                            ": its overlay or its indicator has the positions of " +
                            historyName + ", which has isolation=combo-completing-key");
            }
        });
    }

    private static List<Combo> deriveSelectCombosFromHintSelectionKeys(ModeBuilder mode,
                                                                       ComboMoveDuration defaultComboMoveDuration,
                                                                       String modeName) {
        ComboPrecondition emptyComboPrecondition = new ComboPrecondition(
                new ComboPrecondition.ComboKeyPrecondition(Set.of(),
                        new ComboPrecondition.PressedKeyPrecondition(List.of())),
                new ComboPrecondition.ComboAppPrecondition(Set.of(), Set.of()),
                new ComboPrecondition.ComboVariablePrecondition(List.of()));
        String label = modeName + ".select";
        return hintSelectionKeys(mode).stream()
                                .map(key -> new Combo(label, emptyComboPrecondition,
                                        ComboSequence.ofMoves(
                                                List.<KeyComboMove>of(new PressComboMove(
                                                        KeyOrAlias.ofKey(key), false, true,
                                                        defaultComboMoveDuration, null)))))
                                .toList();
    }

    /** The keys of every screen and of every mutation branch. */
    private static Set<Key> hintSelectionKeys(ModeBuilder mode) {
        Stream<List<Key>> screenKeys = mode.hintMesh.builder.keysByFilter()
                                                            .map()
                                                            .values()
                                                            .stream()
                                                            .map(HintMeshKeysBuilder::selectionKeys);
        Stream<List<Key>> branchKeys =
                mode.hintMesh.mutateModeCommands.values()
                                                .stream()
                                                .flatMap(Collection::stream)
                                                .map(command -> command instanceof MutateMode mutateMode &&
                                                                mutateMode.propertyPath()
                                                                          .equalsIgnoringScreenFilter(HINT_SELECTION_KEYS_PATH) ?
                                                        (List<Key>) mutateMode.newPropertyValue() : null);
        return Stream.concat(screenKeys, branchKeys)
                     .filter(Objects::nonNull)
                     .flatMap(Collection::stream)
                     .collect(Collectors.toSet());
    }

    private static final String IDLE_INDICATOR_STATE = "idle";

    /**
     * The deprecated indicator states and the built-in virtual key each became, in
     * ascending mutation priority: the old states were picked in the reverse order.
     */
    private static final List<Map.Entry<String, String>> INDICATOR_STATE_KEYS = List.of(
            Map.entry("move", "ismoving"),
            Map.entry("wheel", "iswheeling"),
            Map.entry("mouse-press", "ismousepressed"),
            Map.entry("right-mouse-press", "isrightmousepressed"),
            Map.entry("middle-mouse-press", "ismiddlemousepressed"),
            Map.entry("left-mouse-press", "isleftmousepressed"),
            Map.entry("unhandled-key-press", "isunhandledkeypressed"));

    /**
     * Rewrites the deprecated per-state indicator properties as mutation branches:
     * indicator.idle.color=A and indicator.wheel.color=B become
     * indicator.color=A | _{iswheeling} -> B.
     */
    private static List<String> desugarIndicatorStates(List<String> properties) {
        Map<String, Map<String, String>> valueByStateByProperty = new LinkedHashMap<>();
        Set<String> propertiesWithoutState = new HashSet<>();
        String[] statePropertyKeys = new String[properties.size()];
        for (int lineIndex = 0; lineIndex < properties.size(); lineIndex++) {
            Matcher lineMatcher = propertyLinePattern.matcher(properties.get(lineIndex));
            if (!lineMatcher.matches())
                continue;
            String propertyKey = lineMatcher.group(1).strip();
            int indicatorEndIndex = propertyKey.indexOf(".indicator.");
            if (indicatorEndIndex < 0)
                continue;
            indicatorEndIndex += ".indicator.".length();
            String afterIndicator = propertyKey.substring(indicatorEndIndex);
            int stateEndIndex = afterIndicator.indexOf('.');
            if (stateEndIndex < 0) {
                propertiesWithoutState.add(propertyKey);
                continue;
            }
            String state = afterIndicator.substring(0, stateEndIndex);
            if (!state.equals(IDLE_INDICATOR_STATE) && virtualKeyOfIndicatorState(state) == null)
                continue;
            statePropertyKeys[lineIndex] = propertyKey.substring(0, indicatorEndIndex) +
                                           afterIndicator.substring(stateEndIndex + 1);
            if (valueByStateByProperty.computeIfAbsent(statePropertyKeys[lineIndex],
                                              key -> new LinkedHashMap<>())
                                      .put(state, lineMatcher.group(2).strip()) != null)
                throw new IllegalArgumentException(
                        "Property " + propertyKey + " is defined twice");
        }
        if (valueByStateByProperty.isEmpty())
            return properties;
        for (String propertyKey : valueByStateByProperty.keySet())
            if (propertiesWithoutState.contains(propertyKey))
                throw new IllegalArgumentException("[" + propertyKey +
                                                   "] An indicator property cannot be given both with and without a state");
        List<String> desugared = new ArrayList<>(properties.size());
        Set<String> emittedProperties = new HashSet<>();
        for (int lineIndex = 0; lineIndex < properties.size(); lineIndex++) {
            String statePropertyKey = statePropertyKeys[lineIndex];
            if (statePropertyKey == null) {
                desugared.add(properties.get(lineIndex));
                continue;
            }
            if (!emittedProperties.add(statePropertyKey))
                continue;
            String property = statePropertyKey + "=" +
                              desugaredIndicatorValue(statePropertyKey,
                                      valueByStateByProperty.get(statePropertyKey));
            logger.warn("Indicator states are deprecated, use " + property + " instead");
            desugared.add(property);
        }
        return desugared;
    }

    private static String virtualKeyOfIndicatorState(String state) {
        for (Map.Entry<String, String> stateKey : INDICATOR_STATE_KEYS)
            if (stateKey.getKey().equals(state))
                return stateKey.getValue();
        return null;
    }

    private static String desugaredIndicatorValue(String propertyKey,
                                                  Map<String, String> valueByState) {
        String idleValue = valueByState.get(IDLE_INDICATOR_STATE);
        if (idleValue != null && valueByState.size() == 1)
            return idleValue;
        for (String value : valueByState.values())
            if (value.contains("->"))
                throw new IllegalArgumentException("[" + propertyKey +
                                                   "] An indicator state cannot carry branches of its own: " +
                                                   value);
        List<String> branches = new ArrayList<>();
        if (idleValue != null)
            branches.add(idleValue);
        for (Map.Entry<String, String> stateKey : INDICATOR_STATE_KEYS) {
            String value = valueByState.get(stateKey.getKey());
            if (value != null)
                branches.add("_{" + stateKey.getValue() + "} -> " + value);
        }
        return String.join(" | ", branches);
    }

    private static final Map<String, String> HINT_KEY_BY_GRID_KEY = Map.ofEntries(
            Map.entry("area", "area"),
            Map.entry("area-width-percent", "area-width-percent"),
            Map.entry("area-height-percent", "area-height-percent"),
            Map.entry("area-top-inset", "area-top-inset"),
            Map.entry("area-bottom-inset", "area-bottom-inset"),
            Map.entry("area-left-inset", "area-left-inset"),
            Map.entry("area-right-inset", "area-right-inset"),
            Map.entry("row-count", "grid-max-row-count"),
            Map.entry("column-count", "grid-max-column-count"),
            Map.entry("line-visible", "visible"),
            Map.entry("line-color", "box-border-color"),
            Map.entry("line-thickness", "box-border-thickness"),
            Map.entry("line-opacity", "box-border-opacity"),
            Map.entry("background-color", "box-color"),
            Map.entry("background-opacity", "box-opacity"),
            Map.entry("transition-animation-enabled", "transition-enabled"),
            Map.entry("transition-animation-duration-millis", "transition-duration-millis"),
            Map.entry("fade-animation-enabled", "fade-enabled"),
            Map.entry("fade-animation-duration-millis", "fade-duration-millis"));

    private static final Map<String, List<String>> MODE_PROPERTIES_BY_SYNCHRONIZATION = Map.of(
            "mouse-follows-grid-center",
            List.of("mouse.follows=target", "target.follows=overlay-center"),
            "mouse-and-grid-center-unsynchronized",
            List.of("mouse.follows=none", "target.follows=none"),
            "grid-center-follows-mouse", List.of("overlay.area-center=mouse"));

    private static boolean usesGridCommands(ModeBuilder mode) {
        Map<String, Property<Map<Combo, List<Command>>>> commandPropertyByName =
                mode.comboMap.commandPropertyByName;
        return !commandPropertyByName.get("shrink-overlay").builder.isEmpty() ||
               !commandPropertyByName.get("move-overlay-to").builder.isEmpty() ||
               Stream.of(commandPropertyByName.get("move-to").builder,
                         commandPropertyByName.get("move-target-to").builder)
                     .flatMap(commandsByCombo -> commandsByCombo.values().stream())
                     .flatMap(List::stream)
                     .anyMatch(command -> !(command instanceof MoveToTarget ||
                                            command instanceof MoveToLastSelectedHint ||
                                            command instanceof MoveTargetToMouse ||
                                            command instanceof MoveTargetToLastSelectedHint));
    }

    private static final Map<String, String> OVERLAY_KEY_BY_DEPRECATED_KEY = Map.ofEntries(
            Map.entry("grid-area", "area"),
            Map.entry("ui-area", "area"),
            Map.entry("grid-area-width-percent", "area-width-percent"),
            Map.entry("grid-area-height-percent", "area-height-percent"),
            Map.entry("grid-area-center", "area-center"),
            Map.entry("active-screen-grid-area-center", "area-center"),
            Map.entry("cell-horizontal-padding", "box-horizontal-padding"),
            Map.entry("cell-vertical-padding", "box-vertical-padding"),
            Map.entry("transition-animation-enabled", "transition-enabled"),
            Map.entry("transition-animation-duration-millis", "transition-duration-millis"),
            Map.entry("fade-animation-enabled", "fade-enabled"),
            Map.entry("fade-animation-duration-millis", "fade-duration-millis"),
            Map.entry("layout-row-count", "group-row-count"),
            Map.entry("layout-column-count", "group-column-count"),
            Map.entry("layout-row-oriented", "grid-order"));

    private static final Pattern booleanPattern =
            Pattern.compile("(?<![\\w-])(true|false)(?![\\w-])");

    private static final Map<String, String> GRADIENT_KEYWORD_BY_DEPRECATED_KEYWORD = Map.of(
            "across-hint", "across-box",
            "across-element", "across-box",
            "across-all-elements", "across-all-hints",
            "across-subgrid", "across-group",
            "per-element", "per-hint",
            "per-subgrid", "per-group");

    private static final Pattern deprecatedGradientKeywordPattern = Pattern.compile(
            "(?<![\\w-])(" + String.join("|", GRADIENT_KEYWORD_BY_DEPRECATED_KEYWORD.keySet()) +
            ")(?![\\w-])");

    /**
     * Rewrites the deprecated gradient keywords: a-mode.overlay.box-color=across-hint #FF0000
     * #0000FF becomes a-mode.overlay.box-color=across-box #FF0000 #0000FF.
     */
    private static List<String> desugarGradientKeywords(List<String> properties) {
        List<String> desugared = new ArrayList<>(properties.size());
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            if (!lineMatcher.matches()) {
                desugared.add(property);
                continue;
            }
            Matcher keywordMatcher =
                    deprecatedGradientKeywordPattern.matcher(lineMatcher.group(2));
            if (!keywordMatcher.find()) {
                desugared.add(property);
                continue;
            }
            String value = keywordMatcher.replaceAll(match -> {
                String keyword = GRADIENT_KEYWORD_BY_DEPRECATED_KEYWORD.get(match.group());
                logger.warn(match.group() + " in " + lineMatcher.group(1).strip() +
                            " has been deprecated: use " + keyword + " instead");
                return keyword;
            });
            desugared.add(lineMatcher.group(1).strip() + "=" + value.strip());
        }
        return desugared;
    }

    /**
     * isenteringmode and isleavingmode are never pressed: a combo is the press of one of them
     * alone. A mode that ends cannot switch, it is already switching.
     */
    private static void checkModeSwitchCombos(Mode mode) {
        mode.comboMap().commandsByCombo().forEach((combo, commands) -> {
            for (Key key : List.of(BuiltInVirtualKey.IS_ENTERING_MODE,
                    BuiltInVirtualKey.IS_LEAVING_MODE)) {
                boolean inPrecondition = combo.precondition()
                                              .keyPrecondition()
                                              .pressedKeyPrecondition()
                                              .allKeys()
                                              .contains(key) ||
                                         combo.precondition()
                                              .keyPrecondition()
                                              .unpressedKeySet()
                                              .contains(key);
                if (inPrecondition || combo.sequence().allKeys().contains(key) &&
                                      !combo.sequence().isPressOf(key))
                    throw new IllegalArgumentException("In " + mode.name() + ", a combo with " +
                            key.name() + " must be +" + key.name() + " alone: " + combo);
            }
            if (combo.sequence().isPressOf(BuiltInVirtualKey.IS_LEAVING_MODE) &&
                commands.stream().anyMatch(SwitchMode.class::isInstance))
                throw new IllegalArgumentException("In " + mode.name() +
                        ", +isleavingmode cannot switch to another mode: " + combo);
        });
    }

    /** A grid has no text of its own, and the cell of the target would be one of its cells. */
    private static void checkGridOverlayArea(Mode mode) {
        Set<Boolean> enabledValues = new HashSet<>(Set.of(mode.hintMesh().enabled()));
        Set<HintMeshType.HintMeshTypeType> types =
                new HashSet<>(Set.of(mode.hintMesh().type().type()));
        Set<AreaSizeSource> areaSizeSources =
                new HashSet<>(Set.of(mode.hintMesh().type().area().size().source()));
        for (List<Command> commands : mode.comboMap().commandsByCombo().values()) {
            for (Command command : commands) {
                if (!(command instanceof Command.MutateMode mutateMode) ||
                    !mutateMode.propertyPath().fieldNames().getFirst().equals("hintMesh"))
                    continue;
                if (mutateMode.newPropertyValue() instanceof HintMeshType.TypeChange typeChange)
                    types.add(typeChange.type());
                else if (mutateMode.newPropertyValue() instanceof AreaSizeSource areaSizeSource)
                    areaSizeSources.add(areaSizeSource);
                else if (mutateMode.propertyPath().fieldNames().equals(
                        List.of("hintMesh", "enabled")))
                    enabledValues.add((Boolean) mutateMode.newPropertyValue());
            }
        }
        if (!enabledValues.contains(true) ||
            !types.contains(HintMeshType.HintMeshTypeType.GRID))
            return;
        for (AreaSizeSource areaSizeSource : List.of(AreaSizeSource.TARGET_CELL,
                AreaSizeSource.TARGET_CHARACTER, AreaSizeSource.TARGET_WORD,
                AreaSizeSource.TARGET_LINE, AreaSizeSource.TARGET_PARAGRAPH,
                AreaSizeSource.TARGET_BLOCK)) {
            if (areaSizeSources.contains(areaSizeSource))
                throw new IllegalArgumentException("Invalid property value in " + mode.name() +
                        ".overlay.area=" + areaSizeSource.name().toLowerCase().replace('_', '-') +
                        ": a grid overlay does not have this area");
        }
    }

    private static final Map<String, String> builtInVirtualKeyNameByDeprecatedName = Map.of(
            "ishintmeshempty", "isoverlayempty",
            "ismousepressing", "ismousepressed",
            "isleftmousepressing", "isleftmousepressed",
            "ismiddlemousepressing", "ismiddlemousepressed",
            "isrightmousepressing", "isrightmousepressed",
            "isunhandledkeypressing", "isunhandledkeypressed");
    private static final Pattern deprecatedBuiltInVirtualKeyNamePattern = Pattern.compile(
            "(?<!\\w)(?<!\\w-)(" +
            String.join("|", builtInVirtualKeyNameByDeprecatedName.keySet()) +
            ")(?!\\w)(?!-[a-zA-Z])");

    /**
     * Rewrites the deprecated names of the built-in virtual keys:
     * a-mode.to.b-mode=_{ishintmeshempty} becomes a-mode.to.b-mode=_{isoverlayempty}.
     */
    private static List<String> desugarBuiltInVirtualKeyNames(List<String> properties) {
        List<String> desugared = new ArrayList<>(properties.size());
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            if (!lineMatcher.matches() ||
                !deprecatedBuiltInVirtualKeyNamePattern.matcher(lineMatcher.group(2)).find()) {
                desugared.add(property);
                continue;
            }
            String propertyKey = lineMatcher.group(1).strip();
            Set<String> warnedNames = new HashSet<>();
            String value = deprecatedBuiltInVirtualKeyNamePattern.matcher(
                    lineMatcher.group(2).strip()).replaceAll(match -> {
                String name = builtInVirtualKeyNameByDeprecatedName.get(match.group(1));
                if (warnedNames.add(match.group(1)))
                    logger.warn(match.group(1) + " in " + propertyKey +
                                " has been deprecated: use " + name + " instead");
                return name;
            });
            desugared.add(propertyKey + "=" + value);
        }
        return desugared;
    }

    private static final Pattern stopCommandsFromPreviousModeKeyPattern =
            Pattern.compile("([^.]+-mode)\\.stop-commands-from-previous-mode");

    /**
     * Rewrites a-mode.stop-commands-from-previous-mode=true into
     * a-mode.stop.commands=+isenteringmode, and false into a-mode.stop.commands=none.
     */
    private static List<String> desugarStopCommandsFromPreviousMode(
            List<String> properties) {
        List<String> desugared = new ArrayList<>(properties.size());
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            Matcher keyMatcher = lineMatcher.matches() ?
                    stopCommandsFromPreviousModeKeyPattern.matcher(lineMatcher.group(1).strip()) :
                    null;
            if (keyMatcher == null || !keyMatcher.matches()) {
                desugared.add(property);
                continue;
            }
            String propertyKey = keyMatcher.group();
            String stopKey = keyMatcher.group(1) + ".stop.commands";
            String value = lineMatcher.group(2).strip();
            if (value.equals("false")) {
                logger.warn(propertyKey + " has been deprecated: use " + stopKey +
                            "=none instead");
                desugared.add(stopKey + "=none");
                continue;
            }
            String message = propertyKey + " has been deprecated: use " + stopKey +
                             "=+isenteringmode instead";
            if (!value.equals("true"))
                throw new IllegalArgumentException(message);
            logger.warn(message);
            desugared.add(stopKey + "=+isenteringmode");
        }
        return desugared;
    }

    private static final Map<String, String> STOP_COMMAND_BY_DEPRECATED_COMMAND = Map.of(
            "break-macro", "stop.macros",
            "break-combo-preparation", "stop.combos");
    private static final Pattern deprecatedMacroBreakCommandPattern =
            Pattern.compile("(?<![\\w-])@(break-macro|break-combo-preparation)(?![\\w-])");

    /**
     * Rewrites the deprecated break commands as stop commands, in the key and the output of a
     * macro: a-mode.break-macro=+x becomes a-mode.stop.macros=+x. A reference to a break command
     * takes the combo of the line that it references: a reference copies all the stop commands.
     */
    private static List<String> desugarBreakCommands(List<String> properties) {
        Map<String, String> valueByKey = new HashMap<>();
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            if (lineMatcher.matches())
                valueByKey.put(lineMatcher.group(1).strip(), lineMatcher.group(2).strip());
        }
        List<String> desugared = new ArrayList<>(properties.size());
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            if (!lineMatcher.matches() || !property.contains("break-")) {
                desugared.add(property);
                continue;
            }
            String propertyKey = lineMatcher.group(1).strip();
            String key = propertyKey;
            String value = lineMatcher.group(2).strip();
            Matcher keyMatcher = modeKeyPattern.matcher(propertyKey);
            if (keyMatcher.matches() && keyMatcher.group(5) == null &&
                STOP_COMMAND_BY_DEPRECATED_COMMAND.containsKey(keyMatcher.group(3))) {
                String stopCommand = STOP_COMMAND_BY_DEPRECATED_COMMAND.get(keyMatcher.group(3));
                key = keyMatcher.group(1) + "." + stopCommand;
                logger.warn(propertyKey + " has been deprecated: use " + key + " instead");
                Set<String> referencedKeys = new HashSet<>();
                while (isReference(value, keyMatcher.group(3)) && referencedKeys.add(value)) {
                    if (!valueByKey.containsKey(value))
                        throw new IllegalArgumentException(
                                propertyKey + "=" + value + ": " + value + " is not set");
                    value = valueByKey.get(value);
                }
            }
            value = deprecatedMacroBreakCommandPattern.matcher(value).replaceAll(match -> {
                String stopCommand = "@" + STOP_COMMAND_BY_DEPRECATED_COMMAND.get(match.group(1));
                logger.warn(match.group() + " in " + propertyKey +
                            " has been deprecated: use " + stopCommand + " instead");
                return stopCommand;
            });
            desugared.add(key + "=" + value);
        }
        return desugared;
    }

    private static boolean isReference(String value, String commandName) {
        Matcher valueMatcher = modeKeyPattern.matcher(value);
        return valueMatcher.matches() && valueMatcher.group(5) == null &&
               commandName.equals(valueMatcher.group(3));
    }

    /** Rewrites the deprecated max-size: a-position-history.max-size=4 becomes max-count=4. */
    private static List<String> desugarHistoryMaxSize(List<String> properties) {
        List<String> desugared = new ArrayList<>(properties.size());
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            String propertyKey = lineMatcher.matches() ? lineMatcher.group(1).strip() : "";
            if (!propertyKey.endsWith(".max-size") || !isHistoryProperty(propertyKey)) {
                desugared.add(property);
                continue;
            }
            String key = propertyKey.replaceFirst("\\.max-size$", ".max-count");
            logger.warn(propertyKey + " has been deprecated: use " + key + " instead");
            desugared.add(key + "=" + lineMatcher.group(2).strip());
        }
        return desugared;
    }

    private static final Pattern screenCenterKeyPattern =
            Pattern.compile("[^.]+-mode\\.(.+\\.area-center|zoom\\.center|[^.]+\\.(end-)?position)");
    private static final Pattern screenCenterPattern =
            Pattern.compile("(?<![\\w-])screen-center(?![\\w-])");
    private static final Pattern overlayTypeKeyPattern =
            Pattern.compile("[^.]+-mode\\.overlay\\.type");
    private static final Pattern uiPattern = Pattern.compile("(?<![\\w-])ui(?![\\w-])");
    private static final Pattern animationOverlapKeyPattern =
            Pattern.compile("[^.]+-animation\\.overlap");
    private static final Pattern truePattern = Pattern.compile("(?<![\\w-])true(?![\\w-])");
    private static final Pattern falsePattern = Pattern.compile("(?<![\\w-])false(?![\\w-])");

    /**
     * Rewrites the deprecated values: a-mode.zoom.center=screen-center becomes
     * a-mode.zoom.center=active-screen-center, a-mode.overlay.type=ui becomes
     * a-mode.overlay.type=ui-accessibility, and a-animation.overlap=true and false become
     * a-animation.overlap=anywhere and nowhere.
     */
    private static List<String> desugarDeprecatedValues(List<String> properties) {
        List<String> desugared = new ArrayList<>(properties.size());
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            if (!lineMatcher.matches()) {
                desugared.add(property);
                continue;
            }
            String propertyKey = lineMatcher.group(1).strip();
            String value = lineMatcher.group(2).strip();
            String newValue = screenCenterKeyPattern.matcher(propertyKey).matches() ?
                    replaceDeprecatedValue(propertyKey, value, screenCenterPattern,
                            "active-screen-center") :
                    overlayTypeKeyPattern.matcher(propertyKey).matches() ?
                            replaceDeprecatedValue(propertyKey, value, uiPattern,
                                    "ui-accessibility") :
                    animationOverlapKeyPattern.matcher(propertyKey).matches() ?
                            replaceDeprecatedValue(propertyKey,
                                    replaceDeprecatedValue(propertyKey, value, truePattern,
                                            "anywhere"), falsePattern, "nowhere") : value;
            desugared.add(newValue.equals(value) ? property : propertyKey + "=" + newValue);
        }
        return desugared;
    }

    private static String replaceDeprecatedValue(String propertyKey, String value,
                                                 Pattern deprecatedValuePattern,
                                                 String newValue) {
        Matcher deprecatedValueMatcher = deprecatedValuePattern.matcher(value);
        if (!deprecatedValueMatcher.find())
            return value;
        logger.warn(deprecatedValueMatcher.group() + " in " + propertyKey +
                    " has been deprecated: use " + newValue + " instead");
        return deprecatedValueMatcher.replaceAll(newValue);
    }

    /**
     * Rewrites the deprecated overlay keys: a-mode.hint.grid-area=active-window becomes
     * a-mode.overlay.area=active-window, and a-mode.overlay.subgrid-closed=true becomes
     * a-mode.overlay.subdecoration-box-framed=true.
     */
    private static List<String> desugarOverlayKeys(List<String> properties) {
        List<String> desugared = new ArrayList<>(properties.size());
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            Matcher keyMatcher = modeKeyPattern.matcher(
                    lineMatcher.matches() ? lineMatcher.group(1).strip() : "");
            if (!keyMatcher.matches() || keyMatcher.group(3) == null ||
                !List.of("overlay", "hint").contains(keyMatcher.group(3))) {
                desugared.add(property);
                continue;
            }
            String key = keyMatcher.group(5);
            if (key != null && key.startsWith("subgrid-")) {
                String suffix = key.substring("subgrid-".length());
                key = "subdecoration-" + (suffix.startsWith("border-") ? "box-" + suffix :
                        suffix.equals("closed") ? "box-framed" :
                        suffix.equals("selection-keys") ? "label-keys" : suffix);
            }
            else if (key != null && key.startsWith("prefix-box-"))
                key = "group-box-" + key.substring("prefix-box-".length());
            else if (key != null)
                key = OVERLAY_KEY_BY_DEPRECATED_KEY.getOrDefault(key, key);
            String propertyKey = keyMatcher.group(1) + ".overlay" +
                                 (key == null ? "" : "." + key) +
                                 (keyMatcher.group(7) == null ? "" : "." + keyMatcher.group(7));
            String value = lineMatcher.group(2).strip();
            String overlayValue = key == null ? value.replaceFirst("\\.hint$", ".overlay") :
                    "layout-row-oriented".equals(keyMatcher.group(5)) ?
                            booleanPattern.matcher(value).replaceAll(
                                    match -> match.group().equals("true") ? "top-to-bottom" :
                                            "left-to-right") : value;
            if (!propertyKey.equals(lineMatcher.group(1).strip()))
                logger.warn(lineMatcher.group(1).strip() + " has been deprecated: use " +
                            propertyKey + " instead");
            else if (!overlayValue.equals(value))
                logger.warn(value + " has been deprecated: use " + overlayValue + " instead");
            else {
                desugared.add(property);
                continue;
            }
            desugared.add(propertyKey + "=" + overlayValue);
        }
        return desugared;
    }

    private static final Map<String, String> INDICATOR_KEY_BY_DEPRECATED_KEY =
            Map.of("follow-mouse", "follows", "follow", "follows");

    private static final Map<String, String> ZOOM_KEY_BY_DEPRECATED_KEY = Map.of(
            "animation-enabled", "transition-enabled",
            "animation-easing", "transition-easing",
            "animation-duration-millis", "transition-duration-millis");

    /**
     * Rewrites the deprecated indicator and zoom keys: a-mode.indicator.follow=false becomes
     * a-mode.indicator.follows=false, and a-mode.zoom.animation-enabled=true becomes
     * a-mode.zoom.transition-enabled=true.
     */
    private static List<String> desugarIndicatorAndZoomKeys(List<String> properties) {
        List<String> desugared = new ArrayList<>(properties.size());
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            Matcher keyMatcher = modeKeyPattern.matcher(
                    lineMatcher.matches() ? lineMatcher.group(1).strip() : "");
            Map<String, String> keyByDeprecatedKey =
                    !keyMatcher.matches() || keyMatcher.group(3) == null ? Map.of() :
                    isIndicatorName(keyMatcher.group(3)) ? INDICATOR_KEY_BY_DEPRECATED_KEY :
                    keyMatcher.group(3).equals("zoom") ? ZOOM_KEY_BY_DEPRECATED_KEY : Map.of();
            if (keyByDeprecatedKey.isEmpty() || keyMatcher.group(5) == null ||
                !keyByDeprecatedKey.containsKey(keyMatcher.group(5)) ||
                keyMatcher.group(7) != null) {
                desugared.add(property);
                continue;
            }
            String propertyKey = keyMatcher.group(1) + "." + keyMatcher.group(3) + "." +
                                 keyByDeprecatedKey.get(keyMatcher.group(5));
            logger.warn(lineMatcher.group(1).strip() + " has been deprecated: use " +
                        propertyKey + " instead");
            desugared.add(propertyKey + "=" + lineMatcher.group(2).strip());
        }
        return desugared;
    }

    /**
     * Rewrites the deprecated grid properties with the names of the hint properties:
     * a-mode.grid.row-count=1 becomes a-mode.grid.grid-max-row-count=1.
     */
    private static List<String> desugarGrid(List<String> properties) {
        List<String> desugared = new ArrayList<>(properties.size());
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            Matcher keyMatcher = modeKeyPattern.matcher(
                    lineMatcher.matches() ? lineMatcher.group(1).strip() : "");
            if (!keyMatcher.matches() || !"grid".equals(keyMatcher.group(3))) {
                desugared.add(property);
                continue;
            }
            String propertyKey = lineMatcher.group(1).strip();
            String gridKey = keyMatcher.group(1) + ".grid";
            String overlayKey = keyMatcher.group(1) + ".overlay";
            String key = keyMatcher.group(5);
            String value = lineMatcher.group(2).strip();
            if (key == null || keyMatcher.group(7) != null) {
                logger.warn(propertyKey + " has been deprecated: use " + overlayKey + " instead");
                desugared.add(property);
            }
            else if (key.equals("synchronization") &&
                     MODE_PROPERTIES_BY_SYNCHRONIZATION.containsKey(value)) {
                List<String> modeProperties = MODE_PROPERTIES_BY_SYNCHRONIZATION.get(value);
                logger.warn(propertyKey + " has been deprecated: use " +
                            modeProperties.stream()
                                          .map(modeProperty -> keyMatcher.group(1) + "." +
                                                               modeProperty)
                                          .collect(Collectors.joining(" and ")) + " instead");
                for (String modeProperty : modeProperties)
                    desugared.add(modeProperty.startsWith("overlay.") ?
                            gridKey + modeProperty.substring("overlay".length()) :
                            keyMatcher.group(1) + "." + modeProperty);
            }
            else if (HINT_KEY_BY_GRID_KEY.containsKey(key)) {
                logger.warn(propertyKey + " has been deprecated: use " + overlayKey + "." +
                            HINT_KEY_BY_GRID_KEY.get(key) + " instead");
                desugared.add(gridKey + "." + HINT_KEY_BY_GRID_KEY.get(key) + "=" + value);
            }
            else {
                logger.warn(propertyKey + " has been deprecated: use " + overlayKey + " instead");
                desugared.add(property);
            }
        }
        return desugared;
    }

    private static final Pattern mouseMovementPattern = Pattern.compile(
            "(?<![\\w-])(no-movement|mouse-follows-selected-hint|mouse-follows-overlay-center|" +
            "mouse-follows-hint-grid-center)(?![\\w-])");

    /**
     * Rewrites the deprecated mouse-movement as mouse.follows and target.follows, in each branch
     * of a mutation: a-mode.overlay.mouse-movement=no-movement becomes a-mode.mouse.follows=none
     * and a-mode.target.follows=none.
     */
    private static List<String> desugarMouseMovement(List<String> properties) {
        List<String> desugared = new ArrayList<>(properties.size());
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            Matcher keyMatcher = modeKeyPattern.matcher(
                    lineMatcher.matches() ? lineMatcher.group(1).strip() : "");
            if (!keyMatcher.matches() || !"mouse-movement".equals(keyMatcher.group(5)) ||
                keyMatcher.group(7) != null || !"overlay".equals(keyMatcher.group(3))) {
                desugared.add(property);
                continue;
            }
            String modeName = keyMatcher.group(1);
            logger.warn(lineMatcher.group(1).strip() + " has been deprecated: use " +
                        modeName + ".mouse.follows and " + modeName +
                        ".target.follows instead");
            String value = lineMatcher.group(2).strip();
            desugared.add(modeName + ".mouse.follows=" +
                          mouseMovementPattern.matcher(value).replaceAll(
                                  movement -> movement.group().equals("no-movement") ? "none" :
                                          "target"));
            desugared.add(modeName + ".target.follows=" +
                          mouseMovementPattern.matcher(value).replaceAll(
                                  movement -> movement.group().endsWith("-center") ?
                                          "overlay-center" : "none"));
        }
        return desugared;
    }

    private static final Map<String, String> FOLLOWS_KEY_BY_DEPRECATED_KEY = Map.of(
            "mouse-follows", "mouse.follows",
            "target-follows", "target.follows",
            "mouse-follows-target", "mouse.follows",
            "target-follows-overlay-center", "target.follows");

    /**
     * Rewrites the deprecated follows of the overlay, in each branch of a mutation:
     * a-mode.overlay.mouse-follows=none becomes a-mode.mouse.follows=none, and
     * a-mode.overlay.mouse-follows-target=false becomes a-mode.mouse.follows=none.
     */
    private static List<String> desugarOverlayFollows(List<String> properties) {
        List<String> desugared = new ArrayList<>(properties.size());
        Map<String, Map<String, String>> deprecatedFollowsByModeName = new HashMap<>();
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            Matcher keyMatcher = modeKeyPattern.matcher(
                    lineMatcher.matches() ? lineMatcher.group(1).strip() : "");
            if (!keyMatcher.matches() || keyMatcher.group(7) != null ||
                !"overlay".equals(keyMatcher.group(3)) && !"grid".equals(keyMatcher.group(3)) ||
                keyMatcher.group(5) == null ||
                !FOLLOWS_KEY_BY_DEPRECATED_KEY.containsKey(keyMatcher.group(5))) {
                desugared.add(property);
                continue;
            }
            String deprecatedKey = keyMatcher.group(5);
            String key = keyMatcher.group(1) + "." +
                         FOLLOWS_KEY_BY_DEPRECATED_KEY.get(deprecatedKey);
            String value;
            if (List.of("mouse-follows", "target-follows").contains(deprecatedKey)) {
                logger.warn(lineMatcher.group(1).strip() + " has been deprecated: use " + key +
                            " instead");
                value = lineMatcher.group(2).strip();
            }
            else {
                String followed = deprecatedKey.equals("mouse-follows-target") ? "target" :
                        "overlay-center";
                logger.warn(lineMatcher.group(1).strip() + " has been deprecated: use " + key +
                            "=" + followed + " or " + key + "=none instead");
                value = booleanPattern.matcher(lineMatcher.group(2).strip())
                                      .replaceAll(bool -> bool.group().equals("true") ?
                                              followed : "none");
            }
            desugared.add(key + "=" + value);
            deprecatedFollowsByModeName.computeIfAbsent(keyMatcher.group(1),
                                               modeName -> new LinkedHashMap<>())
                                       .put(FOLLOWS_KEY_BY_DEPRECATED_KEY.get(deprecatedKey), value);
        }
        return withFollowsOfReferencedOverlays(desugared, deprecatedFollowsByModeName);
    }

    private static final Pattern overlayReferencePattern =
            Pattern.compile("([^.\\s]+-mode)\\.(overlay|grid)");

    /**
     * A deprecated follows key is part of the overlay: b-mode.overlay=a-mode.overlay gives b-mode
     * the follows that a-mode.overlay.target-follows-overlay-center gives a-mode, through each
     * reference of a chain, unless b-mode has its own follows.
     */
    private static List<String> withFollowsOfReferencedOverlays(
            List<String> properties, Map<String, Map<String, String>> deprecatedFollowsByModeName) {
        if (deprecatedFollowsByModeName.isEmpty())
            return properties;
        Map<String, String> referencedModeNameByModeName = new LinkedHashMap<>();
        Map<String, String> referenceByModeName = new HashMap<>();
        Set<String> keys = new HashSet<>();
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            if (!lineMatcher.matches())
                continue;
            keys.add(lineMatcher.group(1).strip());
            Matcher keyMatcher = modeKeyPattern.matcher(lineMatcher.group(1).strip());
            Matcher valueMatcher = overlayReferencePattern.matcher(lineMatcher.group(2).strip());
            if (keyMatcher.matches() && keyMatcher.group(4) == null &&
                ("overlay".equals(keyMatcher.group(3)) || "grid".equals(keyMatcher.group(3))) &&
                valueMatcher.matches()) {
                referencedModeNameByModeName.put(keyMatcher.group(1), valueMatcher.group(1));
                referenceByModeName.put(keyMatcher.group(1), lineMatcher.group(1).strip() + "=" +
                                                             lineMatcher.group(2).strip());
            }
        }
        List<String> withFollows = new ArrayList<>(properties);
        boolean followsAdded = true;
        while (followsAdded) {
            followsAdded = false;
            for (Map.Entry<String, String> reference : referencedModeNameByModeName.entrySet()) {
                String modeName = reference.getKey();
                Map<String, String> follows =
                        deprecatedFollowsByModeName.get(reference.getValue());
                if (follows == null || modeName.equals(reference.getValue()))
                    continue;
                for (Map.Entry<String, String> followsKeyAndValue : List.copyOf(follows.entrySet())) {
                    String key = modeName + "." + followsKeyAndValue.getKey();
                    if (!keys.add(key))
                        continue;
                    logger.warn(referenceByModeName.get(modeName) +
                                " has been deprecated as a reference to " +
                                reference.getValue() + "." + followsKeyAndValue.getKey() +
                                ": use " + key + "=" + followsKeyAndValue.getValue() +
                                " instead");
                    withFollows.add(key + "=" + followsKeyAndValue.getValue());
                    deprecatedFollowsByModeName.computeIfAbsent(modeName,
                                                       name -> new LinkedHashMap<>())
                                               .put(followsKeyAndValue.getKey(),
                                                       followsKeyAndValue.getValue());
                    followsAdded = true;
                }
            }
        }
        return withFollows;
    }

    private static final Map<String, String> POSITION_HISTORY_COMMAND_BY_DEPRECATED_NAME = Map.of(
            "save-position", "save",
            "unsave-position", "unsave",
            "clear", "clear",
            "cycle-next", "cycle-next",
            "cycle-previous", "cycle-previous");

    /**
     * Rewrites the deprecated position history and animation commands with the command first:
     * a-mode.position-history.clear=+x becomes a-mode.clear.position-history=+x, and
     * a-mode.pop-in-animation.start=+x becomes a-mode.start.pop-in-animation=+x.
     */
    private static List<String> desugarPositionHistoryAndAnimationCommands(
            List<String> properties) {
        List<String> desugared = new ArrayList<>(properties.size());
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            Matcher keyMatcher = modeKeyPattern.matcher(
                    lineMatcher.matches() ? lineMatcher.group(1).strip() : "");
            if (!keyMatcher.matches() || keyMatcher.group(3) == null ||
                keyMatcher.group(7) != null) {
                desugared.add(property);
                continue;
            }
            String modeName = keyMatcher.group(1);
            String name = keyMatcher.group(3);
            String command = keyMatcher.group(5);
            String value = lineMatcher.group(2).strip();
            if (name.equals("position-history") && command == null) {
                logger.warn(lineMatcher.group(1).strip() + " has been deprecated: use " +
                            modeName + ".save, " + modeName + ".unsave, " + modeName +
                            ".clear, " + modeName + ".cycle-next and " + modeName +
                            ".cycle-previous instead");
                for (String positionHistoryCommand : POSITION_HISTORY_COMMAND_BY_DEPRECATED_NAME.values())
                    desugared.add(modeName + "." + positionHistoryCommand + "=" +
                                  value.replaceFirst("\\.position-history$",
                                          "." + positionHistoryCommand));
            }
            else if (command != null && isPositionHistoryName(name) &&
                     POSITION_HISTORY_COMMAND_BY_DEPRECATED_NAME.containsKey(command)) {
                String propertyKey = modeName + "." +
                                     POSITION_HISTORY_COMMAND_BY_DEPRECATED_NAME.get(command) +
                                     "." + name;
                logger.warn(lineMatcher.group(1).strip() + " has been deprecated: use " +
                            propertyKey + " instead");
                desugared.add(propertyKey + "=" + value);
            }
            else if (isAnimationName(name) && ("start".equals(command) || "stop".equals(command))) {
                String propertyKey = modeName + "." + command + "." + name;
                logger.warn(lineMatcher.group(1).strip() + " has been deprecated: use " +
                            propertyKey + " instead");
                desugared.add(propertyKey + "=" + value);
            }
            else
                desugared.add(property);
        }
        return desugared;
    }

    private static final Pattern overlaySelectKeyPattern =
            Pattern.compile("([^.]+-mode)\\.(?:overlay|grid)\\.(select|deselect|undo)");
    private static final Pattern overlayKeyPattern =
            Pattern.compile("([^.]+-mode)\\.(?:overlay|grid)");

    /**
     * Rewrites the deprecated overlay.select and overlay.deselect as select and deselect:
     * a-mode.overlay.select=+x becomes a-mode.select=+x. An overlay reference copied them, so
     * b-mode.overlay=a-mode.overlay also gets b-mode.select=a-mode.select.
     */
    private static List<String> desugarOverlaySelect(List<String> properties) {
        List<String> desugared = new ArrayList<>(properties.size());
        Set<String> propertyKeys = new HashSet<>();
        Set<String> commands = new HashSet<>();
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            if (!lineMatcher.matches()) {
                desugared.add(property);
                continue;
            }
            Matcher keyMatcher = overlaySelectKeyPattern.matcher(lineMatcher.group(1).strip());
            if (keyMatcher.matches()) {
                String command = keyMatcher.group(2).equals("undo") ? "deselect" :
                        keyMatcher.group(2);
                logger.warn(lineMatcher.group(1).strip() + " has been deprecated: use " +
                            keyMatcher.group(1) + "." + command + " instead");
                commands.add(command);
                propertyKeys.add(keyMatcher.group(1) + "." + command);
                desugared.add(keyMatcher.group(1) + "." + command + "=" +
                              lineMatcher.group(2).strip());
            }
            else {
                propertyKeys.add(lineMatcher.group(1).strip());
                desugared.add(property);
            }
        }
        List<String> referenced = new ArrayList<>(desugared.size());
        for (String property : desugared) {
            referenced.add(property);
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            if (!lineMatcher.matches())
                continue;
            Matcher keyMatcher = overlayKeyPattern.matcher(lineMatcher.group(1).strip());
            Matcher valueMatcher = overlayKeyPattern.matcher(lineMatcher.group(2).strip());
            if (!keyMatcher.matches() || !valueMatcher.matches())
                continue;
            for (String command : commands)
                if (!propertyKeys.contains(keyMatcher.group(1) + "." + command))
                    referenced.add(keyMatcher.group(1) + "." + command + "=" +
                                   valueMatcher.group(1) + "." + command);
        }
        return referenced;
    }

    /** A name prefixed with + is pressed from the start; - or no prefix is not pressed. */
    private record DeclaredVirtualKeyNames(Set<String> names, Set<String> initiallyPressed) {
    }

    /** The names of the virtual-keys line: a built-in one is never declared. */
    private static DeclaredVirtualKeyNames parseDeclaredVirtualKeyNames(
            List<String> properties, Set<String> animationNames,
            Set<String> historyAndRegisterKeyNames) {
        Set<String> names = new HashSet<>(animationNames);
        names.addAll(historyAndRegisterKeyNames);
        Set<String> initiallyPressed = new HashSet<>();
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            if (!lineMatcher.matches())
                continue;
            String propertyKey = lineMatcher.group(1).strip();
            if (propertyKey.startsWith("virtual-key.")) {
                String name = propertyKey.substring("virtual-key.".length());
                checkNameIsNoHeldTap("virtual key", name);
                String state = lineMatcher.group(2).strip();
                if (!state.equals("pressed") && !state.equals("released"))
                    throw new IllegalArgumentException(
                            "Invalid virtual key state " + propertyKey + "=" + state +
                            ": expected pressed or released");
                if (!names.add(name))
                    throw new IllegalArgumentException(
                            "Virtual key " + name + " is declared twice");
                if (state.equals("pressed"))
                    initiallyPressed.add(name);
                continue;
            }
            if (!propertyKey.equals("virtual-keys"))
                continue;
            logger.warn(
                    "virtual-keys has been deprecated: use virtual-key.<name>=pressed or released instead");
            for (String token : lineMatcher.group(2).strip().split("\\s+")) {
                if (token.isEmpty())
                    continue;
                boolean pressed = token.startsWith("+");
                String name = pressed || token.startsWith("-") ? token.substring(1) : token;
                checkNameIsNoHeldTap("virtual key", name);
                if (!names.add(name))
                    throw new IllegalArgumentException(
                            "Virtual key " + name + " is declared twice");
                if (pressed)
                    initiallyPressed.add(name);
            }
        }
        return new DeclaredVirtualKeyNames(names, initiallyPressed);
    }

    private static ForcedActiveAndConfigurationKeyboardLayouts parseForcedAndConfigurationLayouts(
            List<String> properties) {
        Set<String> visitedPropertyKeys = new HashSet<>();
        KeyboardLayout forcedActiveKeyboardLayout = null;
        KeyboardLayout configurationKeyboardLayout = null;
        for (String property : properties) {
            checkPropertyLineCorrectness(property, visitedPropertyKeys);
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            //noinspection ResultOfMethodCallIgnored
            lineMatcher.matches();
            String propertyKey = lineMatcher.group(1).strip();
            String propertyValue = lineMatcher.group(2).strip();
            if (propertyKey.equals("keyboard-layout")) {
                logger.warn(
                        "keyboard-layout has been deprecated: use forced-active-keyboard-layout instead");
                forcedActiveKeyboardLayout = parseKeyboardLayout(propertyValue);
            }
            if (propertyKey.equals("forced-active-keyboard-layout")) {
                forcedActiveKeyboardLayout = parseKeyboardLayout(propertyValue);
            }
            if (propertyKey.equals("configuration-keyboard-layout")) {
                configurationKeyboardLayout = parseKeyboardLayout(propertyValue);
            }
        }
        return new ForcedActiveAndConfigurationKeyboardLayouts(forcedActiveKeyboardLayout,
                configurationKeyboardLayout);
    }

    private static void usedKeys(ComboMapConfigurationBuilder comboMap,
                                 Set<Key> allComboAndMacroKeys) {
        for (Map.Entry<Combo, List<Command>> entry : comboMap.commandsByCombo().entrySet()) {
            Combo combo = entry.getKey();
            List<Command> commands = entry.getValue();
            allComboAndMacroKeys.addAll(combo.precondition()
                                             .keyPrecondition()
                                             .pressedKeyPrecondition()
                                             .allKeys());
            allComboAndMacroKeys.addAll(combo.precondition()
                                                 .keyPrecondition()
                                                 .unpressedKeySet());
            allComboAndMacroKeys.addAll(combo.sequence().allKeys());
            for (Command command : commands) {
                if (command instanceof Command.MacroCommand(Macro macro, var __)) {
                    for (MacroParallel parallel : macro.output().parallels()) {
                        for (MacroMove move : parallel.moves()) {
                            if (move instanceof KeyMacroMove keyMacroMove)
                                allComboAndMacroKeys.addAll(keyMacroMove.keyOrAlias().possibleKeys());
                        }
                    }
                }
            }
        }
    }

    private static void parseMacroMapping(
            String propertyType,
            String name,
            String label,
            String propertyValue,
            ComboMoveDuration defaultComboMoveDuration,
            Map<String, KeyAlias> keyAliases,
            Map<String, AppAlias> appAliases,
            Map<Combo, List<Command>> builder, KeyResolver keyResolver,
            Set<String> allVariableNames, Set<String> modeReferences,
            Map<String, AnimationConfiguration> animationConfigurationByName,
            Set<String> patternNames) {
        Function<String, Command> parseCommand = commandName ->
                command(commandName, modeReferences, animationConfigurationByName, patternNames);
        if (propertyValue.equals("none")) {
            Macro macro = Macro.of(name, "", keyAliases, keyResolver, Map.of(), Map.of(),
                    parseCommand);
            builder.computeIfAbsent(null, combo -> new ArrayList<>())
                   .add(new MacroCommand(macro, null));
            return;
        }
        String[] split = propertyValue.split("\\s*->\\s*");
        if (split.length < 2 || split.length > 3)
            throw new IllegalArgumentException(
                    "Invalid " + propertyType + ": " + propertyValue);
        String comboString = split[0];
        String remapString = split.length == 3 ? split[1] : null;
        String outputString = split.length == 3 ? split[2] : split[1];
        List<Combo> combos =
                Combo.multiCombo(label, comboString, defaultComboMoveDuration,
                        keyAliases,
                        appAliases, keyResolver, allVariableNames);
        Set<String> comboAliasNameIntersection = new HashSet<>(
                combos.getFirst().sequence().aliasNames());
        for (Combo combo : combos) {
            comboAliasNameIntersection.retainAll(combo.sequence().aliasNames());
        }
        Set<String> aliasNamesUsedInOutput =
                Macro.aliasNamesUsedInOutput(outputString, keyAliases.keySet());
        if (aliasNamesUsedInOutput.contains(KeyAlias.UNHANDLED_KEY) &&
            !comboAliasNameIntersection.contains(KeyAlias.UNHANDLED_KEY))
            throw new IllegalArgumentException(
                    KeyAlias.UNHANDLED_KEY + " cannot be used in the " + propertyType +
                    " output because it is not used in the combo sequence");
        // For each output alias, store all its keys so that at runtime
        // pressed keys can be resolved (from precondition pressed keys).
        Map<String, List<Key>> outputAliasAllKeys = new HashMap<>();
        for (String aliasName : aliasNamesUsedInOutput) {
            outputAliasAllKeys.put(aliasName, keyAliases.get(aliasName).keys());
        }
        // Negated names used in the macro output must be negated in all combos.
        Set<String> comboNegatedNameIntersection = new HashSet<>(
                combos.getFirst().sequence().negatedNames());
        for (Combo combo : combos) {
            comboNegatedNameIntersection.retainAll(combo.sequence().negatedNames());
        }
        Set<String> negatedNamesUsedInOutput =
                Macro.negatedNamesUsedInOutput(outputString);
        if (!comboNegatedNameIntersection.containsAll(negatedNamesUsedInOutput)) {
            Set<String> negatedNotInCombo =
                    new HashSet<>(negatedNamesUsedInOutput);
            negatedNotInCombo.removeAll(comboNegatedNameIntersection);
            throw new IllegalArgumentException(
                    "Negated names " + negatedNotInCombo +
                    " cannot be used in the " + propertyType + " output because they are not used as negated in the combo sequence");
        }
        Map<String, AliasRemap<Key>> aliasRemapByAliasName;
        if (remapString != null) {
            aliasRemapByAliasName = AliasRemap.keyValues(
                    remapString, keyAliases, keyResolver, propertyType);
            // Remap aliases must be used in the combo.
            for (String remapAliasName : aliasRemapByAliasName.keySet()) {
                if (!comboAliasNameIntersection.contains(remapAliasName))
                    throw new IllegalArgumentException(
                            "Remap alias " + remapAliasName +
                            " must be used in the " + propertyType +
                            " combo sequence");
            }
            // Remap aliases must be used in the output.
            for (String remapAliasName : aliasRemapByAliasName.keySet()) {
                if (!aliasNamesUsedInOutput.contains(remapAliasName))
                    throw new IllegalArgumentException(
                            "Remap alias " + remapAliasName +
                            " must be used in the " + propertyType + " output");
            }
        }
        else {
            aliasRemapByAliasName = Map.of();
        }
        Macro macro = Macro.of(name, outputString, keyAliases, keyResolver,
                aliasRemapByAliasName, outputAliasAllKeys, parseCommand);
        Command command = new MacroCommand(macro, null);
        for (Combo combo : combos)
            builder.computeIfAbsent(combo, combo1 -> new ArrayList<>())
                   .add(command);
    }

    private static void parseLine(String group2, ModeBuilder mode, String propertyKey,
                                  String propertyValue,
                                  Map<String, List<String>> parentModesByChildMode,
                                  Map<PropertyKey, Set<PropertyKey>> childPropertiesByParentProperty,
                                  Set<PropertyKey> nonRootPropertyKeys,
                                  Map<String, Set<String>> referencedModesByReferencerMode,
                                  String modeName, Matcher keyMatcher,
                                  Map<String, KeyAlias> keyAliases,
                                  Map<String, GradientColor> colorAliases,
                                  KeyResolver keyResolver, Set<String> modeReferences,
                                  ComboMoveDuration defaultComboMoveDuration,
                                  Map<String, AppAlias> appAliases,
                                  ComboMoveDuration finalDefaultComboMoveDuration,
                                  Set<String> allVariableNames,
                                  Set<String> positionHistoryNames,
                                  Set<String> patternNames,
                                  Map<String, AnimationConfiguration> animationConfigurationByName,
                                  Map<String, Set<ScreenFilter>> screenFilterAliases) {
        if (group2 == null) {
            // Mode reference.
            parseModeReference(propertyKey, propertyValue, parentModesByChildMode);
            return;
        }
        final int group3 = 4;
        final int group4 = 5;
        String commandName = keyMatcher.group(group4) == null ? group2 :
                group2 + "." + keyMatcher.group(group4);
        final int group5 = 7;
        boolean fieldHistoryCommand =
                keyMatcher.group(group4) != null && isFieldHistoryName(keyMatcher.group(group4));
        switch (group2) {
            case "push-mode-to-history-stack" ->
                    mode.pushModeToHistoryStack.parseReferenceOr(propertyKey,
                            propertyValue, builder -> {
                                if (!tryParseComboProperty(propertyValue, modeName,
                                        new ModePropertyPath(List.of("pushModeToHistoryStack")),
                                        v -> Boolean.parseBoolean(v),
                                        v -> builder.set(Boolean.parseBoolean(v)),
                                        mode.pushModeToHistoryStack.mutateModeCommands,
                                        mode.pushModeToHistoryStack.setPropertyPaths,
                                        defaultComboMoveDuration, keyAliases, appAliases,
                                        keyResolver, allVariableNames, null))
                                    builder.set(Boolean.parseBoolean(propertyValue));
                            },
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
            case "dead-keys-enabled" ->
                    mode.deadKeysEnabled.parseReferenceOr(propertyKey,
                            propertyValue, builder -> {
                                if (!tryParseComboProperty(propertyValue, modeName,
                                        new ModePropertyPath(List.of("deadKeysEnabled")),
                                        v -> Boolean.parseBoolean(v),
                                        v -> builder.set(Boolean.parseBoolean(v)),
                                        mode.deadKeysEnabled.mutateModeCommands,
                                        mode.deadKeysEnabled.setPropertyPaths,
                                        defaultComboMoveDuration, keyAliases, appAliases,
                                        keyResolver, allVariableNames, null))
                                    builder.set(Boolean.parseBoolean(propertyValue));
                            },
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
            case "keep-idle-waits-in-recording" ->
                    mode.keepIdleWaitsInRecording.parseReferenceOr(propertyKey,
                            propertyValue, builder -> {
                                if (!tryParseComboProperty(propertyValue, modeName,
                                        new ModePropertyPath(List.of("keepIdleWaitsInRecording")),
                                        v -> Boolean.parseBoolean(v),
                                        v -> builder.set(Boolean.parseBoolean(v)),
                                        mode.keepIdleWaitsInRecording.mutateModeCommands,
                                        mode.keepIdleWaitsInRecording.setPropertyPaths,
                                        defaultComboMoveDuration, keyAliases, appAliases,
                                        keyResolver, allVariableNames, null))
                                    builder.set(Boolean.parseBoolean(propertyValue));
                            },
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
            case "field-range-enabled" ->
                    mode.fieldRangeEnabled.parseReferenceOr(propertyKey,
                            propertyValue, builder -> {
                                if (!tryParseComboProperty(propertyValue, modeName,
                                        new ModePropertyPath(List.of("fieldRangeEnabled")),
                                        v -> Boolean.parseBoolean(v),
                                        v -> builder.set(Boolean.parseBoolean(v)),
                                        mode.fieldRangeEnabled.mutateModeCommands,
                                        mode.fieldRangeEnabled.setPropertyPaths,
                                        defaultComboMoveDuration, keyAliases, appAliases,
                                        keyResolver, allVariableNames, null))
                                    builder.set(Boolean.parseBoolean(propertyValue));
                            },
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
            case "field-syntax" ->
                    mode.fieldSyntax.parseReferenceOr(propertyKey,
                            propertyValue, builder -> {
                                if (!tryParseComboProperty(propertyValue, modeName,
                                        new ModePropertyPath(List.of("fieldSyntax")),
                                        FieldSyntax::fromString,
                                        v -> builder.set(FieldSyntax.fromString(v)),
                                        mode.fieldSyntax.mutateModeCommands,
                                        mode.fieldSyntax.setPropertyPaths,
                                        defaultComboMoveDuration, keyAliases, appAliases,
                                        keyResolver, allVariableNames, null))
                                    builder.set(FieldSyntax.fromString(propertyValue));
                            },
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
            case "field-caret-text" ->
                    mode.fieldCaretText.parseReferenceOr(propertyKey,
                            propertyValue, builder -> {
                                if (!tryParseComboProperty(propertyValue, modeName,
                                        new ModePropertyPath(List.of("fieldCaretText")),
                                        v -> v, v -> builder.set(v),
                                        mode.fieldCaretText.mutateModeCommands,
                                        mode.fieldCaretText.setPropertyPaths,
                                        defaultComboMoveDuration, keyAliases, appAliases,
                                        keyResolver, allVariableNames, null))
                                    builder.set(propertyValue);
                            },
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
            case "multiplier-keys" ->
                    mode.multiplierKeys.parseReferenceOr(propertyKey,
                            propertyValue, builder -> {
                                if (!tryParseComboProperty(propertyValue, modeName,
                                        new ModePropertyPath(List.of("multiplierKeys")),
                                        v -> parseMultiplierKeys(v, keyAliases, keyResolver),
                                        v -> builder.set(parseMultiplierKeys(v, keyAliases, keyResolver)),
                                        mode.multiplierKeys.mutateModeCommands,
                                        mode.multiplierKeys.setPropertyPaths,
                                        defaultComboMoveDuration, keyAliases, appAliases,
                                        keyResolver, allVariableNames, null))
                                    builder.set(parseMultiplierKeys(propertyValue, keyAliases,
                                            keyResolver));
                            },
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
            case "mode-after-unhandled-key-press" ->
                    mode.modeAfterUnhandledKeyPress.parseReferenceOr(propertyKey,
                            propertyValue, builder -> {
                                if (!tryParseComboProperty(propertyValue, modeName,
                                        new ModePropertyPath(List.of("modeAfterUnhandledKeyPress")),
                                        v -> { modeReferences.add(checkModeReference(v)); return v; },
                                        v -> { modeReferences.add(checkModeReference(v)); builder.set(v); },
                                        mode.modeAfterUnhandledKeyPress.mutateModeCommands,
                                        mode.modeAfterUnhandledKeyPress.setPropertyPaths,
                                        defaultComboMoveDuration, keyAliases, appAliases,
                                        keyResolver, allVariableNames, null)) {
                                    modeReferences.add(checkModeReference(propertyValue));
                                    builder.set(propertyValue);
                                }
                            },
                            childPropertiesByParentProperty, nonRootPropertyKeys);
            case "field-register" ->
                    mode.fieldRegister.parseReferenceOr(propertyKey,
                            propertyValue, builder -> {
                                if (!tryParseComboProperty(propertyValue, modeName,
                                        new ModePropertyPath(List.of("fieldRegister")),
                                        v -> registerName(propertyKey, v),
                                        v -> builder.set(registerName(propertyKey, v)),
                                        mode.fieldRegister.mutateModeCommands,
                                        mode.fieldRegister.setPropertyPaths,
                                        defaultComboMoveDuration, keyAliases, appAliases,
                                        keyResolver, allVariableNames, null))
                                    builder.set(registerName(propertyKey, propertyValue));
                            },
                            childPropertiesByParentProperty, nonRootPropertyKeys);
            case "mouse" -> {
                if (keyMatcher.group(group3) == null)
                    mode.mouse.parsePropertyReference(propertyKey, propertyValue,
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
                else if (keyMatcher.group(group4) == null)
                    throw new IllegalArgumentException(
                            "Invalid mouse property key");
                else {
                    ModePropertyHandler handler = mouseHandler(
                            new ModePropertyPath(List.of("mouse")),
                            mode.mouse.builder, keyMatcher.group(group4));
                    if (handler == null)
                        throw new IllegalArgumentException(
                                "Invalid mouse property key");
                    if (!tryParseComboProperty(propertyValue, modeName,
                            handler.propertyPath(), handler.valueParser(),
                            handler.modeBuilderSetter(),
                            mode.mouse.mutateModeCommands,
                            mode.mouse.setPropertyPaths,
                            defaultComboMoveDuration, keyAliases, appAliases,
                            keyResolver, allVariableNames, null))
                        handler.modeBuilderSetter().accept(propertyValue);
                }
            }
            case "target" -> {
                if (keyMatcher.group(group3) == null)
                    mode.target.parsePropertyReference(propertyKey, propertyValue,
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
                else if (keyMatcher.group(group4) == null)
                    throw new IllegalArgumentException(
                            "Invalid target property key");
                else {
                    ModePropertyHandler handler = targetHandler(
                            new ModePropertyPath(List.of("target")),
                            mode.target.builder, keyMatcher.group(group4));
                    if (handler == null)
                        throw new IllegalArgumentException(
                                "Invalid target property key");
                    if (!tryParseComboProperty(propertyValue, modeName,
                            handler.propertyPath(), handler.valueParser(),
                            handler.modeBuilderSetter(),
                            mode.target.mutateModeCommands,
                            mode.target.setPropertyPaths,
                            defaultComboMoveDuration, keyAliases, appAliases,
                            keyResolver, allVariableNames, null))
                        handler.modeBuilderSetter().accept(propertyValue);
                }
            }
            case "hotspots" -> {
                if (keyMatcher.group(group3) == null)
                    mode.hotspots.parsePropertyReference(propertyKey, propertyValue,
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
                else if (keyMatcher.group(group4) == null)
                    throw new IllegalArgumentException(
                            "Invalid hotspots property key");
                else {
                    ModePropertyHandler handler = hotspotHandler(
                            new ModePropertyPath(List.of("hotspots")),
                            mode.hotspots.builder, keyMatcher.group(group4));
                    if (handler == null)
                        throw new IllegalArgumentException(
                                "Invalid hotspots property key");
                    if (!tryParseComboProperty(propertyValue, modeName,
                            handler.propertyPath(), handler.valueParser(),
                            handler.modeBuilderSetter(),
                            mode.hotspots.mutateModeCommands,
                            mode.hotspots.setPropertyPaths,
                            defaultComboMoveDuration, keyAliases, appAliases,
                            keyResolver, allVariableNames, null))
                        handler.modeBuilderSetter().accept(propertyValue);
                }
            }
            case "wheel" -> {
                if (keyMatcher.group(group3) == null)
                    mode.wheel.parsePropertyReference(propertyKey, propertyValue,
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
                else if (keyMatcher.group(group4) == null)
                    throw new IllegalArgumentException(
                            "Invalid wheel property key");
                else {
                    ModePropertyHandler handler = wheelHandler(
                            new ModePropertyPath(List.of("wheel")), mode.wheel.builder,
                            keyMatcher.group(group4));
                    if (handler == null)
                        throw new IllegalArgumentException(
                                "Invalid wheel property key");
                    if (!tryParseComboProperty(propertyValue, modeName,
                            handler.propertyPath(), handler.valueParser(),
                            handler.modeBuilderSetter(),
                            mode.wheel.mutateModeCommands,
                            mode.wheel.setPropertyPaths,
                            defaultComboMoveDuration, keyAliases, appAliases,
                            keyResolver, allVariableNames, null))
                        handler.modeBuilderSetter().accept(propertyValue);
                }
            }
            case "overlay", "grid" -> {
                Property<HintMeshConfigurationBuilder> hintMesh =
                        group2.equals("grid") ? mode.grid : mode.hintMesh;
                if (keyMatcher.group(group3) == null)
                    hintMesh.parsePropertyReference(propertyKey, propertyValue,
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
                else if (keyMatcher.group(group4) == null)
                    throw new IllegalArgumentException(
                            "Invalid overlay property key");
                else {
                    if (hintMesh.builder.enabled() == null)
                        hintMesh.builder.enabled(true);
                    ScreenFilter screenFilter = keyMatcher.group(group5) == null ?
                            AnyScreenFilter.ANY_SCREEN_FILTER :
                            parseScreenFilter(keyMatcher.group(group5));
                    String hintKey = keyMatcher.group(group4);
                    Function<ScreenFilter, ModePropertyHandler> handlerByFilter =
                            filter -> hintHandler(
                                    new ModePropertyPath(List.of("hintMesh")),
                                    hintMesh.builder, filter, hintKey,
                                    keyAliases, keyResolver,
                                    positionHistoryNames, patternNames, colorAliases);
                    ModePropertyHandler handler = handlerByFilter.apply(screenFilter);
                    if (handler != null) {
                        boolean screenSpecific = handler.propertyPath()
                                                        .fieldNames()
                                                        .stream()
                                                        .anyMatch(fieldName -> fieldName.endsWith(
                                                                "ByFilter"));
                        if (!screenSpecific && !(screenFilter instanceof AnyScreenFilter))
                            throw new IllegalArgumentException(
                                    "Invalid screen filter: " + hintKey +
                                    " has one value for all screens");
                        if (!tryParseComboProperty(propertyValue, modeName,
                                handler.propertyPath(), handler.valueParser(),
                                handler.modeBuilderSetter(),
                                hintMesh.mutateModeCommands,
                                hintMesh.setPropertyPaths,
                                defaultComboMoveDuration, keyAliases, appAliases,
                                keyResolver, allVariableNames,
                                screenSpecific ?
                                        new ScreenFilterProperty(screenFilter,
                                                handlerByFilter, screenFilterAliases) :
                                        null))
                            handler.modeBuilderSetter().accept(propertyValue);
                        return;
                    }
                    switch (hintKey) {
                        case "move-mouse" -> {
                            boolean moveMouse = Boolean.parseBoolean(propertyValue);
                            logger.warn(
                                    propertyKey + " has been deprecated: use " +
                                    modeName + ".mouse.follows=" +
                                    (moveMouse ? "target" : "none") + " instead");
                            if (mode.mouse.builder.follows() == null)
                                mode.mouse.builder.follows(
                                        moveMouse ? Follows.TARGET : Follows.NONE);
                        }
                        case "mode-after-selection" -> {
                            String modeAfterSelection = propertyValue;
                            modeReferences.add(
                                    checkModeReference(modeAfterSelection));
                            hintMesh.builder.modeAfterSelection(modeAfterSelection);
                            logger.warn(
                                    propertyKey + " has been deprecated: use " +
                                    modeName + ".to." + modeAfterSelection +
                                    "=<combo> instead, along with " + modeName +
                                    ".stop.combos=<combo>");
                        }
                        case "swallow-hint-end-key-press" -> {
                            throw new IllegalArgumentException(
                                    "hint.swallow-hint-end-key-press has been deprecated and removed: use stop.combos instead");
                        }
                        case "save-position-after-selection" -> {
                            throw new IllegalArgumentException(
                                    "hint.save-position-after-selection has been deprecated and removed: use save.position-history instead");
                        }
                        default -> throw new IllegalArgumentException(
                                "Invalid overlay property key");
                    }
                }
            }
            case "remapping" -> {
                if (keyMatcher.group(group3) == null) {
                    mode.comboMap.macro.parsePropertyReference(propertyKey,
                            propertyValue,
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
                }
                else if (keyMatcher.group(group4) == null)
                    throw new IllegalArgumentException(
                            "Invalid remapping property key");
                else {
                    parseMacroMapping("remapping", keyMatcher.group(group4),
                            propertyKey, propertyValue, defaultComboMoveDuration,
                            keyAliases, appAliases,
                            mode.comboMap.macro.builder, keyResolver,
                            allVariableNames, modeReferences, animationConfigurationByName,
                            patternNames);
                }
            }
            case "macro" -> {
                if (keyMatcher.group(group3) == null)
                    mode.comboMap.macro.parsePropertyReference(propertyKey,
                            propertyValue,
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
                else if (keyMatcher.group(group4) == null)
                    throw new IllegalArgumentException(
                            "Invalid macro property key");
                else {
                    parseMacroMapping("macro", keyMatcher.group(group4),
                            propertyKey, propertyValue, defaultComboMoveDuration,
                            keyAliases, appAliases,
                            mode.comboMap.macro.builder, keyResolver,
                            allVariableNames, modeReferences, animationConfigurationByName,
                            patternNames);
                }
            }
            case "timeout" -> {
                if (keyMatcher.group(group3) == null)
                    mode.timeout.parsePropertyReference(propertyKey, propertyValue,
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
                else if (keyMatcher.group(group4) == null)
                    throw new IllegalArgumentException(
                            "Invalid timeout property key");
                else {
                    if (mode.timeout.builder.enabled() == null)
                        mode.timeout.builder.enabled(true);
                    ModePropertyHandler handler = timeoutHandler(
                            new ModePropertyPath(List.of("timeout")),
                            mode.timeout.builder, keyMatcher.group(group4),
                            modeReferences);
                    if (handler == null)
                        throw new IllegalArgumentException(
                                "Invalid timeout property key");
                    if (!tryParseComboProperty(propertyValue, modeName,
                            handler.propertyPath(), handler.valueParser(),
                            handler.modeBuilderSetter(),
                            mode.timeout.mutateModeCommands,
                            mode.timeout.setPropertyPaths,
                            defaultComboMoveDuration, keyAliases, appAliases,
                            keyResolver, allVariableNames, null))
                        handler.modeBuilderSetter().accept(propertyValue);
                }
            }
            case "key-repeat" -> {
                if (keyMatcher.group(group3) == null)
                    mode.keyRepeat.parsePropertyReference(propertyKey, propertyValue,
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
                else if (keyMatcher.group(group4) == null)
                    throw new IllegalArgumentException(
                            "Invalid key-repeat property key");
                else {
                    if (mode.keyRepeat.builder.enabled() == null)
                        mode.keyRepeat.builder.enabled(true);
                    ModePropertyHandler handler = keyRepeatHandler(
                            new ModePropertyPath(List.of("keyRepeat")),
                            mode.keyRepeat.builder, keyMatcher.group(group4));
                    if (handler == null)
                        throw new IllegalArgumentException(
                                "Invalid key-repeat property key");
                    if (!tryParseComboProperty(propertyValue, modeName,
                            handler.propertyPath(), handler.valueParser(),
                            handler.modeBuilderSetter(),
                            mode.keyRepeat.mutateModeCommands,
                            mode.keyRepeat.setPropertyPaths,
                            defaultComboMoveDuration, keyAliases, appAliases,
                            keyResolver, allVariableNames, null))
                        handler.modeBuilderSetter().accept(propertyValue);
                }
            }
            case "hide-cursor" -> {
                if (keyMatcher.group(group3) == null)
                    mode.hideCursor.parsePropertyReference(propertyKey, propertyValue,
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
                else if (keyMatcher.group(group4) == null)
                    throw new IllegalArgumentException(
                            "Invalid hide-cursor property key");
                else {
                    if (mode.hideCursor.builder.enabled() == null)
                        mode.hideCursor.builder.enabled(true);
                    ModePropertyHandler handler = hideCursorHandler(
                            new ModePropertyPath(List.of("hideCursor")),
                            mode.hideCursor.builder, keyMatcher.group(group4));
                    if (handler == null)
                        throw new IllegalArgumentException(
                                "Invalid hide-cursor property key");
                    if (!tryParseComboProperty(propertyValue, modeName,
                            handler.propertyPath(), handler.valueParser(),
                            handler.modeBuilderSetter(),
                            mode.hideCursor.mutateModeCommands,
                            mode.hideCursor.setPropertyPaths,
                            defaultComboMoveDuration, keyAliases, appAliases,
                            keyResolver, allVariableNames, null))
                        handler.modeBuilderSetter().accept(propertyValue);
                }
            }
            case "zoom" -> {
                if (keyMatcher.group(group3) == null)
                    mode.zoom.parsePropertyReference(propertyKey, propertyValue,
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
                else if (keyMatcher.group(group4) == null)
                    throw new IllegalArgumentException(
                            "Invalid zoom property key");
                else {
                    ModePropertyHandler handler = zoomHandler(
                            new ModePropertyPath(List.of("zoom")),
                            mode.zoom.builder, keyMatcher.group(group4));
                    if (handler == null)
                        throw new IllegalArgumentException(
                                "Invalid zoom property key");
                    if (!tryParseComboProperty(propertyValue, modeName,
                            handler.propertyPath(), handler.valueParser(),
                            handler.modeBuilderSetter(),
                            mode.zoom.mutateModeCommands,
                            mode.zoom.setPropertyPaths,
                            defaultComboMoveDuration, keyAliases, appAliases,
                            keyResolver, allVariableNames, null))
                        handler.modeBuilderSetter().accept(propertyValue);
                }
            }
            case "shrink-grid" -> {
                logger.warn(propertyKey + " has been deprecated: use " + modeName +
                            ".shrink-overlay" + (keyMatcher.group(group4) == null ? "" :
                        "." + keyMatcher.group(group4)) + " instead");
                Property<Map<Combo, List<Command>>> shrinkOverlay =
                        mode.comboMap.commandPropertyByName.get("shrink-overlay");
                if (keyMatcher.group(group3) == null)
                    shrinkOverlay.parsePropertyReference(
                            propertyKey.replaceFirst("\\.shrink-grid$", ".shrink-overlay"),
                            propertyValue.replaceFirst("\\.shrink-grid$", ".shrink-overlay"),
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
                else
                    setCommand(shrinkOverlay.builder, propertyValue,
                            command(commandName.replaceFirst("^shrink-grid", "shrink-overlay"),
                                    modeReferences, animationConfigurationByName, patternNames),
                            propertyKey, defaultComboMoveDuration, keyAliases, appAliases,
                            keyResolver, allVariableNames);
            }
            case "move-grid" -> {
                String direction = keyMatcher.group(group4);
                logger.warn(propertyKey + " has been deprecated: use " + modeName +
                            ".move-overlay-to" + (direction == null ? "" : ".area-" +
                        switch (direction) {
                            case "up" -> "above";
                            case "down" -> "below";
                            default -> direction;
                        }) + " instead");
                Property<Map<Combo, List<Command>>> moveOverlayTo =
                        mode.comboMap.commandPropertyByName.get("move-overlay-to");
                if (keyMatcher.group(group3) == null)
                    moveOverlayTo.parsePropertyReference(
                            propertyKey.replaceFirst("\\.move-grid$", ".move-overlay-to"),
                            propertyValue.replaceFirst("\\.move-grid$", ".move-overlay-to"),
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
                else if (keyMatcher.group(group4) == null)
                    throw new IllegalArgumentException(
                            "Invalid move-grid property key");
                else {
                    switch (keyMatcher.group(group4)) {
                        // @formatter:off
                        case "up" -> setCommand(moveOverlayTo.builder,  propertyValue, new MoveOverlayToAreaAbove(), propertyKey, defaultComboMoveDuration, keyAliases, appAliases, keyResolver, allVariableNames);
                        case "down" -> setCommand(moveOverlayTo.builder,  propertyValue, new MoveOverlayToAreaBelow(), propertyKey, defaultComboMoveDuration, keyAliases, appAliases, keyResolver, allVariableNames);
                        case "left" -> setCommand(moveOverlayTo.builder,  propertyValue, new MoveOverlayToAreaLeft(), propertyKey, defaultComboMoveDuration, keyAliases, appAliases, keyResolver, allVariableNames);
                        case "right" -> setCommand(moveOverlayTo.builder,  propertyValue, new MoveOverlayToAreaRight(), propertyKey, defaultComboMoveDuration, keyAliases, appAliases, keyResolver, allVariableNames);
                        default -> throw new IllegalArgumentException("Invalid move-grid property key");
                        // @formatter:on
                    }
                }
            }
            // @formatter:off
            case "move-to-grid-center" -> {
                logger.warn(propertyKey + " has been deprecated: use " + modeName + ".move-to" +
                            (propertyValue.endsWith(".move-to-grid-center") ? "" :
                                    ".overlay-center") + " instead");
                mode.comboMap.commandPropertyByName.get("move-to").parseReferenceOr(
                        propertyKey.replaceFirst("\\.move-to-grid-center$", ".move-to"),
                        propertyValue.replaceFirst("\\.move-to-grid-center$", ".move-to"),
                        commandsByCombo -> setCommand(commandsByCombo, propertyValue, new MoveToOverlayCenter(), propertyKey, finalDefaultComboMoveDuration, keyAliases, appAliases, keyResolver, allVariableNames),
                        childPropertiesByParentProperty, nonRootPropertyKeys);
            }
            case "move-to-last-selected-hint" -> {
                logger.warn(propertyKey + " has been deprecated: use " + modeName + ".move-to" +
                            (propertyValue.endsWith(".move-to-last-selected-hint") ? "" :
                                    ".last-selected-hint") + " instead");
                mode.comboMap.commandPropertyByName.get("move-to").parseReferenceOr(
                        propertyKey.replaceFirst("\\.move-to-last-selected-hint$", ".move-to"),
                        propertyValue.replaceFirst("\\.move-to-last-selected-hint$", ".move-to"),
                        commandsByCombo -> setCommand(commandsByCombo, propertyValue, new MoveToLastSelectedHint(), propertyKey, finalDefaultComboMoveDuration, keyAliases, appAliases, keyResolver, allVariableNames),
                        childPropertiesByParentProperty, nonRootPropertyKeys);
            }
            case "snap" -> {
                String direction = keyMatcher.group(group4);
                logger.warn(propertyKey + " has been deprecated: use " + modeName + ".move-to" +
                            (direction == null ? "" : ".cell-" +
                        switch (direction) {
                            case "up" -> "top";
                            case "down" -> "bottom";
                            default -> direction;
                        }) + " instead");
                Property<Map<Combo, List<Command>>> moveTo =
                        mode.comboMap.commandPropertyByName.get("move-to");
                if (keyMatcher.group(group3) == null)
                    moveTo.parsePropertyReference(
                            propertyKey.replaceFirst("\\.snap$", ".move-to"),
                            propertyValue.replaceFirst("\\.snap$", ".move-to"),
                            childPropertiesByParentProperty,
                            nonRootPropertyKeys);
                else if (keyMatcher.group(group4) == null)
                    throw new IllegalArgumentException(
                            "Invalid snap property key");
                else {
                    switch (keyMatcher.group(group4)) {
                        case "up" -> setCommand(moveTo.builder,  propertyValue, new MoveToCellTop(), propertyKey, defaultComboMoveDuration, keyAliases, appAliases, keyResolver, allVariableNames);
                        case "down" -> setCommand(moveTo.builder,  propertyValue, new MoveToCellBottom(), propertyKey, defaultComboMoveDuration, keyAliases, appAliases, keyResolver, allVariableNames);
                        case "left" -> setCommand(moveTo.builder,  propertyValue, new MoveToCellLeft(), propertyKey, defaultComboMoveDuration, keyAliases, appAliases, keyResolver, allVariableNames);
                        case "right" -> setCommand(moveTo.builder,  propertyValue, new MoveToCellRight(), propertyKey, defaultComboMoveDuration, keyAliases, appAliases, keyResolver, allVariableNames);
                        default -> throw new IllegalArgumentException("Invalid snap property key");
                    }
                }
            }
            // @formatter:on
            default -> {
                Property<Map<Combo, List<Command>>> commandProperty =
                        mode.comboMap.commandPropertyByName.get(group2);
                if (commandProperty != null) {
                    commandProperty.parseReferenceOr(propertyKey, propertyValue,
                            commandsByCombo -> setCommand(commandsByCombo, propertyValue,
                                    command(commandName, modeReferences,
                                            animationConfigurationByName, patternNames),
                                    propertyKey, defaultComboMoveDuration, keyAliases,
                                    appAliases, keyResolver, allVariableNames),
                            childPropertiesByParentProperty, nonRootPropertyKeys);
                    return;
                }
                if (isIndicatorName(group2)) {
                    if (keyMatcher.group(group3) == null) {
                        if (!group2.equals("indicator"))
                            throw new IllegalArgumentException(
                                    "An indicator reference copies every indicator layer: use indicator instead of " +
                                    group2);
                        mode.indicator.parsePropertyReference(propertyKey, propertyValue,
                                childPropertiesByParentProperty,
                                nonRootPropertyKeys);
                        return;
                    }
                    if (keyMatcher.group(group4) == null)
                        throw new IllegalArgumentException(
                                "Invalid indicator property key");
                    if (keyMatcher.group(group5) != null)
                        throw new IllegalArgumentException(
                                "Invalid indicator property key: " +
                                keyMatcher.group(group4));
                    String key = keyMatcher.group(group4);
                    parseIndicatorProperty(mode.indicator.builder, group2, key, propertyValue,
                            mode.indicator.mutateModeCommands,
                            mode.indicator.setPropertyPaths,
                            modeName, defaultComboMoveDuration,
                            keyAliases, appAliases, colorAliases, keyResolver,
                            allVariableNames, positionHistoryNames);
                    return;
                }
                throw new IllegalArgumentException("Invalid mode property key");
            }
        }
    }

    private static ScreenFilter parseScreenFilter(String string) {
        if (string == null)
            return AnyScreenFilter.ANY_SCREEN_FILTER;
        ScreenFilter screenFilter = ScreenFilter.of(string);
        if (screenFilter == null)
            throw new IllegalArgumentException("Invalid screen filter " + string +
                                               ": expected formats 1920x1080, 100%, or 1920x1080-100%");
        return screenFilter;
    }

    private static void parseModeReference(String propertyKey, String propertyValue,
                                           Map<String, List<String>> parentModesByChildMode) {
        String propertyKeyMode = propertyKey;
        // x-mode=normal-mode y-mode
        for (String propertyValueMode : propertyValue.split("\\s+")) {
            if (propertyValueMode.equals(propertyKeyMode))
                throw new IllegalArgumentException(
                        "Invalid mode reference " + propertyKey + "=" +
                        propertyValue + ": a mode cannot reference itself");
            if (!propertyValueMode.endsWith("-mode"))
                throw new IllegalArgumentException(
                        "Invalid parent mode name " + propertyValueMode +
                        ": mode names should end with -mode");
            parentModesByChildMode.computeIfAbsent(propertyKeyMode,
                    mode -> new ArrayList<>()).add(propertyValueMode);
        }
    }


    private record ResolvedAliasWithRefs(KeyAlias alias, List<String> referencedAliasNames) {
    }

    private static Map<String, KeyAlias> buildKeyAliasesForActiveKeyboardLayout(
            Map<String, LayoutKeyAlias> configurationLayoutKeyAliasByName,
            KeyboardLayout activeKeyboardLayout,
            KeyboardLayout configurationKeyboardLayout) {
        // First pass: resolve each alias's key tokens to concrete keys for the active layout
        // (without expanding alias references, those are collected as referencedAliasNames).
        Set<String> allAliasNames = configurationLayoutKeyAliasByName.keySet();
        Map<String, ResolvedAliasWithRefs> resolvedAliases = new HashMap<>();
        for (Map.Entry<String, LayoutKeyAlias> entry : configurationLayoutKeyAliasByName.entrySet()) {
            String aliasName = entry.getKey();
            LayoutKeyAlias layoutKeyAlias = entry.getValue();
            ResolvedAliasWithRefs resolved = resolveAliasForLayout(
                    activeKeyboardLayout, configurationKeyboardLayout,
                    layoutKeyAlias, aliasName, allAliasNames);
            resolvedAliases.put(aliasName, resolved);
        }
        // Second pass: recursively expand alias references with cycle detection.
        Map<String, KeyAlias> expandedAliases = new HashMap<>();
        Set<String> expanding = new LinkedHashSet<>(); // Tracks current DFS path for cycle detection.
        for (String aliasName : resolvedAliases.keySet()) {
            expandAlias(aliasName, resolvedAliases, expandedAliases, expanding);
        }
        return expandedAliases;
    }

    private static KeyAlias expandAlias(
            String aliasName,
            Map<String, ResolvedAliasWithRefs> resolvedAliases,
            Map<String, KeyAlias> expandedAliases,
            Set<String> expanding) {
        KeyAlias alreadyExpanded = expandedAliases.get(aliasName);
        if (alreadyExpanded != null)
            return alreadyExpanded;
        if (!expanding.add(aliasName))
            throw new IllegalArgumentException(
                    "Cycle detected in key alias references: " + expanding);
        ResolvedAliasWithRefs resolved = resolvedAliases.get(aliasName);
        if (resolved.referencedAliasNames.isEmpty()) {
            expandedAliases.put(aliasName, resolved.alias);
            expanding.remove(aliasName);
            return resolved.alias;
        }
        List<Key> expandedKeys = new ArrayList<>(resolved.alias.keys());
        for (String referencedAliasName : resolved.referencedAliasNames) {
            if (!resolvedAliases.containsKey(referencedAliasName))
                throw new IllegalArgumentException(
                        "Key alias " + aliasName + " references unknown alias " + referencedAliasName);
            KeyAlias expandedReferencedAlias = expandAlias(referencedAliasName,
                    resolvedAliases, expandedAliases, expanding);
            expandedKeys.addAll(expandedReferencedAlias.keys());
        }
        KeyAlias expanded = new KeyAlias(aliasName, List.copyOf(expandedKeys));
        expandedAliases.put(aliasName, expanded);
        expanding.remove(aliasName);
        return expanded;
    }

    private static ResolvedAliasWithRefs resolveAliasForLayout(
            KeyboardLayout activeKeyboardLayout,
            KeyboardLayout configurationKeyboardLayout,
            LayoutKeyAlias layoutKeyAlias, String aliasName,
            Set<String> allAliasNames) {
        List<String> tokens;
        // The layout the key tokens are named for.
        KeyboardLayout tokenLayout;
        if (layoutKeyAlias.tokensByLayout.containsKey(activeKeyboardLayout)) {
            tokens = layoutKeyAlias.tokensByLayout.get(activeKeyboardLayout);
            tokenLayout = activeKeyboardLayout;
        }
        else if (layoutKeyAlias.noLayoutTokens != null) {
            tokens = layoutKeyAlias.noLayoutTokens;
            tokenLayout = configurationKeyboardLayout;
        }
        else {
            // Cross-layout fallback: pick another layout's tokens.
            KeyboardLayout layoutForWhichAliasIsDefined =
                    layoutKeyAlias.tokensByLayout.keySet()
                                                 .stream()
                                                 .sorted(Comparator.comparing(
                                                         KeyboardLayout::displayName))
                                                 .findFirst()
                                                 .orElseThrow();
            tokens = layoutKeyAlias.tokensByLayout.get(layoutForWhichAliasIsDefined);
            tokenLayout = layoutForWhichAliasIsDefined;
        }
        List<Key> keys = new ArrayList<>();
        List<String> referencedAliasNames = new ArrayList<>();
        for (String token : tokens) {
            if (allAliasNames.contains(token)) {
                referencedAliasNames.add(token);
            }
            else {
                Key key = Key.ofName(token);
                if (!Key.keyboardLayoutIndependentKeys.contains(key) &&
                    !tokenLayout.equals(activeKeyboardLayout) && tokenLayout.containsKey(key)) {
                    int scanCode = tokenLayout.scanCode(key);
                    Key activeKey = activeKeyboardLayout.keyFromScanCode(scanCode);
                    if (activeKey == null)
                        // This key from the other layout does not have an equivalent in the active layout.
                        throw new IllegalArgumentException(
                                "Key " + key + " in alias " + aliasName +
                                " is not defined for the active keyboard layout " +
                                activeKeyboardLayout);
                    key = activeKey;
                }
                keys.add(key);
            }
        }
        return new ResolvedAliasWithRefs(new KeyAlias(aliasName, keys), referencedAliasNames);
    }

    /**
     * First pass: scan all property lines for set-variable.X= patterns
     * and collect variable names. Also checks for collisions with key names and aliases.
     */
    static Set<String> parseVariableNames(List<String> properties,
                                          Map<String, KeyAlias> keyAliases,
                                          KeyResolver keyResolver) {
        Set<String> variableNames = new HashSet<>();
        for (String line : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(line);
            if (!lineMatcher.matches())
                continue;
            String propertyKey = lineMatcher.group(1).strip();
            // Match: <mode-name>.set-variable.<variable-name>=...
            Pattern setVarPattern = Pattern.compile("[^.]+-mode\\.set-variable\\.([^.]+)");
            Matcher setVarMatcher = setVarPattern.matcher(propertyKey);
            if (setVarMatcher.matches())
                variableNames.add(checkedVariableName(setVarMatcher.group(1), keyAliases));
            // variable.<name>=true|false declares one too, so a variable no combo ever sets is still
            // a variable a precondition can test.
            else if (propertyKey.startsWith("variable."))
                variableNames.add(checkedVariableName(
                        propertyKey.substring("variable.".length()), keyAliases));
        }
        return variableNames;
    }

    private static final List<String> HISTORY_COMMAND_NAMES = List.of(
            "save", "save-hints", "save-range", "save-match-lines", "save-no-match-lines", "unsave",
            "toggle-save", "clear", "sort-in-reading-order", "cycle-next", "cycle-previous",
            "cycle-first", "cycle-last", "cycle-next-completion", "cycle-previous-completion");

    /**
     * First pass: a history exists as soon as a mode or a macro has a command for it.
     */
    static Set<String> parseHistoryNames(List<String> properties) {
        Pattern commandPattern = Pattern.compile("(?:^[^.=]+-mode\\.|@)(?:" +
                String.join("|", HISTORY_COMMAND_NAMES) + ")\\.([^.=\\s]+)(?=[=\\s]|$)");
        Set<String> historyNames = new HashSet<>();
        for (String line : properties) {
            Matcher commandMatcher = commandPattern.matcher(line);
            while (commandMatcher.find())
                if (isPositionHistoryName(commandMatcher.group(1)) ||
                    isFieldHistoryName(commandMatcher.group(1)))
                    historyNames.add(commandMatcher.group(1));
        }
        return historyNames;
    }

    /** The register of each commandName.<register> command, as start-recording.macro-register. */
    static Set<String> parseRegisterNames(List<String> properties, String commandName) {
        Pattern commandPattern = Pattern.compile(
                "(?:^[^.=]+-mode\\.|@)" + commandName + "\\.([^.=\\s]+)(?=[=\\s]|$)");
        Set<String> registerNames = new HashSet<>();
        for (String line : properties) {
            Matcher commandMatcher = commandPattern.matcher(line);
            while (commandMatcher.find())
                if (isRegisterName(commandMatcher.group(1)))
                    registerNames.add(commandMatcher.group(1));
        }
        return registerNames;
    }

    private static Map<String, AnimationConfiguration> parseAnimationConfigurations(
            List<String> properties) {
        Map<String, AnimationConfiguration> animationConfigurationByName = new HashMap<>();
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            if (!lineMatcher.matches())
                continue;
            String propertyKey = lineMatcher.group(1).strip();
            int dotIndex = propertyKey.indexOf('.');
            if (dotIndex == -1 || !isAnimationName(propertyKey.substring(0, dotIndex)))
                continue;
            String animationName = animationKeyName(propertyKey.substring(0, dotIndex));
            String propertyValue = lineMatcher.group(2).strip();
            AnimationConfiguration animation = animationConfigurationByName.getOrDefault(
                    animationName,
                    new AnimationConfiguration(null, 1, AnimationDirection.FORWARD,
                            AnimationOverlap.NOWHERE));
            animationConfigurationByName.put(animationName,
                    switch (propertyKey.substring(dotIndex + 1)) {
                        case "duration-millis" -> new AnimationConfiguration(
                                parseDuration(propertyValue), animation.repeatCount(),
                                animation.direction(), animation.overlap());
                        case "repeat" -> new AnimationConfiguration(animation.duration(),
                                propertyValue.equals("loop") ? null :
                                        parseUnsignedInteger(propertyValue, 1, 10000),
                                animation.direction(), animation.overlap());
                        case "direction" -> new AnimationConfiguration(animation.duration(),
                                animation.repeatCount(),
                                parseAnimationDirection(propertyKey, propertyValue),
                                animation.overlap());
                        case "overlap" -> new AnimationConfiguration(animation.duration(),
                                animation.repeatCount(), animation.direction(),
                                parseAnimationOverlap(propertyKey, propertyValue));
                        default -> throw new IllegalArgumentException(
                                "Invalid animation property key " + propertyKey);
                    });
        }
        for (Map.Entry<String, AnimationConfiguration> entry :
                animationConfigurationByName.entrySet()) {
            if (entry.getValue().duration() == null)
                throw new IllegalArgumentException(
                        "Undefined animation " + entry.getKey() + ": missing duration-millis");
            if (entry.getValue().overlap() != AnimationOverlap.NOWHERE &&
                entry.getValue().repeatCount() == null)
                throw new IllegalArgumentException(
                        "Invalid animation " + entry.getKey() + ": a loop cannot overlap");
        }
        return animationConfigurationByName;
    }

    private static Map<String, PatternConfiguration> parsePatternConfigurations(
            List<String> properties) {
        Map<String, String> propertyValueByKey = new HashMap<>();
        Map<String, String> parentPatternByPattern = new HashMap<>();
        Map<String, Map<String, String>> propertyKeyBySettingByPattern = new HashMap<>();
        for (String property : properties) {
            Matcher lineMatcher = propertyLinePattern.matcher(property);
            if (!lineMatcher.matches())
                continue;
            String propertyKey = lineMatcher.group(1).strip();
            String propertyValue = lineMatcher.group(2).strip();
            int dotIndex = propertyKey.indexOf('.');
            String patternName = dotIndex == -1 ? propertyKey : propertyKey.substring(0, dotIndex);
            if (!isPatternName(patternName))
                continue;
            Map<String, String> propertyKeyBySetting =
                    propertyKeyBySettingByPattern.computeIfAbsent(patternName,
                            name -> new HashMap<>());
            if (dotIndex == -1) {
                if (!isPatternName(propertyValue))
                    throw new IllegalArgumentException(
                            "Invalid property value in " + propertyKey + "=" + propertyValue +
                            ": a pattern name ends with -pattern");
                parentPatternByPattern.put(patternName, propertyValue);
                continue;
            }
            propertyValueByKey.put(propertyKey, propertyValue);
            propertyKeyBySetting.put(propertyKey.substring(dotIndex + 1), propertyKey);
        }
        Map<String, PatternConfiguration> patternConfigurationByName = new HashMap<>();
        for (String patternName : propertyKeyBySettingByPattern.keySet())
            patternConfigurationByName.put(patternName, patternConfiguration(
                    inheritedPropertyKeyBySetting(patternName, parentPatternByPattern,
                            propertyKeyBySettingByPattern, new HashSet<>()),
                    propertyValueByKey));
        return patternConfigurationByName;
    }

    private static Map<String, String> inheritedPropertyKeyBySetting(
            String patternName, Map<String, String> parentPatternByPattern,
            Map<String, Map<String, String>> propertyKeyBySettingByPattern,
            Set<String> childPatterns) {
        if (!childPatterns.add(patternName))
            throw new IllegalArgumentException(
                    "Invalid pattern " + patternName + ": a pattern cannot be its own parent");
        String parentPattern = parentPatternByPattern.get(patternName);
        Map<String, String> propertyKeyBySetting = new HashMap<>();
        if (parentPattern != null) {
            if (!propertyKeyBySettingByPattern.containsKey(parentPattern))
                throw new IllegalArgumentException(
                        "Invalid property value in " + patternName + "=" + parentPattern +
                        ": undefined pattern " + parentPattern);
            propertyKeyBySetting.putAll(inheritedPropertyKeyBySetting(parentPattern,
                    parentPatternByPattern, propertyKeyBySettingByPattern, childPatterns));
        }
        propertyKeyBySetting.putAll(propertyKeyBySettingByPattern.get(patternName));
        return propertyKeyBySetting;
    }

    private static PatternConfiguration patternConfiguration(
            Map<String, String> propertyKeyBySetting, Map<String, String> propertyValueByKey) {
        String register = null;
        MatchSyntax syntax = MatchSyntax.LITERAL;
        MatchCase matchCase = MatchCase.EXACT_IF_UPPERCASE;
        Area area = null;
        double cellXPercent = 0.5;
        double cellYPercent = 0.5;
        int cellCharacterOffset = 0;
        boolean cycleMoveRequired = true;
        boolean cycleWrapEnabled = false;
        for (Map.Entry<String, String> entry : propertyKeyBySetting.entrySet()) {
            String propertyKey = entry.getValue();
            String propertyValue = propertyValueByKey.get(propertyKey);
            switch (entry.getKey()) {
                case "register" -> register = registerName(propertyKey, propertyValue);
                case "syntax" -> syntax = MatchSyntax.fromString(propertyValue);
                case "case" -> matchCase = MatchCase.fromString(propertyValue);
                case "area" -> area = new Area(new AreaSize(
                        parseOverlayAreaSizeSource(propertyKey, propertyValue), 1, 1, 0, 0, 0,
                        0), null);
                case "cell-x-percent" -> cellXPercent = parseDouble(propertyValue, true, 0, 1);
                case "cell-y-percent" -> cellYPercent = parseDouble(propertyValue, true, 0, 1);
                case "cell-character-offset" -> cellCharacterOffset =
                        Integer.parseInt(propertyValue);
                case "cycle-move-required" ->
                        cycleMoveRequired = Boolean.parseBoolean(propertyValue);
                case "cycle-wrap-enabled" ->
                        cycleWrapEnabled = Boolean.parseBoolean(propertyValue);
                default -> throw new IllegalArgumentException(
                        "Invalid pattern property key " + propertyKey);
            }
        }
        return new PatternConfiguration(register, syntax, matchCase, area, cellXPercent,
                cellYPercent, cellCharacterOffset, cycleMoveRequired, cycleWrapEnabled);
    }

    private static String animationKeyName(String animationName) {
        return animationName.replace("-", "");
    }

    private static AnimationDirection parseAnimationDirection(String propertyKey,
                                                              String propertyValue) {
        return switch (propertyValue) {
            case "forward" -> AnimationDirection.FORWARD;
            case "alternate" -> AnimationDirection.ALTERNATE;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": expected one of " + List.of("forward", "alternate"));
        };
    }

    private static AnimationOverlap parseAnimationOverlap(String propertyKey,
                                                          String propertyValue) {
        return switch (propertyValue) {
            case "nowhere" -> AnimationOverlap.NOWHERE;
            case "anywhere" -> AnimationOverlap.ANYWHERE;
            case "elsewhere" -> AnimationOverlap.ELSEWHERE;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": expected one of " + List.of("nowhere", "anywhere", "elsewhere"));
        };
    }

    private static final Pattern keyframePattern =
            Pattern.compile("(\\d+(\\.\\d+)?%|\\d+ms)\\s+\\S+(\\s+\\S+)?");

    private static boolean isTimeline(String value) {
        return Arrays.stream(value.split(";"))
                     .allMatch(keyframe -> keyframePattern.matcher(keyframe.strip()).matches());
    }

    private static Timeline parseTimeline(String value, Combo combo,
                                          Function<String, Object> valueParser,
                                          KeyResolver keyResolver) {
        ComboPrecondition.PressedKeyPrecondition pressedKeyPrecondition =
                combo.precondition().keyPrecondition().pressedKeyPrecondition();
        List<String> animationNames = pressedKeyPrecondition.allKeys()
                                                            .stream()
                                                            .map(Key::name)
                                                            .filter(keyResolver::isAnimation)
                                                            .toList();
        if (animationNames.size() != 1 ||
            !pressedKeyPrecondition.groups().stream().allMatch(group -> group.keySets().contains(
                    Set.of(keyResolver.resolve(animationNames.getFirst())))))
            throw new IllegalArgumentException(
                    "Invalid keyframes " + value +
                    ": the branch should name exactly one animation, like _{clickburstanimation}," +
                    " and each of its | groups should need it");
        List<Timeline.Keyframe> keyframes = new ArrayList<>();
        for (String keyframeString : value.split("\\s*;\\s*")) {
            String[] tokens = keyframeString.split("\\s+");
            Timeline.Position position = tokens[0].endsWith("ms") ?
                    new Timeline.Position.DurationPosition(
                            parseDuration(tokens[0].replace("ms", ""))) :
                    new Timeline.Position.PercentPosition(
                            parseDouble(tokens[0].replace("%", ""), true, 0, 100) / 100);
            if (!keyframes.isEmpty() && isBefore(position, keyframes.getLast().position()))
                throw new IllegalArgumentException(
                        "Invalid keyframes " + value + ": " + tokens[0] +
                        " comes before the keyframe it follows");
            keyframes.add(new Timeline.Keyframe(position,
                    tokens[1].equals("current") ? new Timeline.Current() :
                            valueParser.apply(tokens[1]),
                    tokens.length == 3 ? parseEasing(tokens[2]) :
                            new Easing.Polynomial(1)));
        }
        return new Timeline(animationNames.getFirst(), keyframes);
    }

    private static boolean isBefore(Timeline.Position position,
                                    Timeline.Position previousPosition) {
        return switch (position) {
            case Timeline.Position.PercentPosition(double percent) ->
                    previousPosition instanceof
                            Timeline.Position.PercentPosition(double previousPercent) &&
                    percent < previousPercent;
            case Timeline.Position.DurationPosition(Duration duration) ->
                    previousPosition instanceof
                            Timeline.Position.DurationPosition(Duration previousDuration) &&
                    duration.compareTo(previousDuration) < 0;
        };
    }

    /** Replaces each {alias} with the keys of the alias, except the unresolved
     *  placeholders, which are replaced by the keys the combo matches, and the built-in
     *  placeholders, which the indicator fills in. */
    private static String parseText(String text, Map<String, KeyAlias> keyAliases,
                                    Set<String> unresolvedPlaceholders) {
        Matcher placeholders = UnresolvedAliasComboPropertyValue.placeholderPattern.matcher(text);
        return placeholders.replaceAll(match -> {
            if (match.group().equals("{" + HintManager.clipboardRegister + "}"))
                throw new IllegalArgumentException("Invalid text " + text + ": " +
                        match.group() + " cannot be shown, " +
                        IndicatorLayerConfiguration.copiedTextPlaceholder + " shows the last copy");
            if (unresolvedPlaceholders.contains(match.group()) ||
                IndicatorLayerConfiguration.isBuiltInPlaceholder(match.group()))
                return match.group();
            if (!match.group(1).isEmpty())
                throw new IllegalArgumentException("Invalid text " + text + ": " +
                                                   match.group(2) + " is not negated by the combo");
            KeyAlias keyAlias = keyAliases.get(match.group(2));
            if (keyAlias == null)
                throw new IllegalArgumentException(
                        "Invalid text " + text + ": " + match.group(2) + " is not a key alias");
            return Matcher.quoteReplacement(
                    keyAlias.keys().stream()
                            .map(key -> key.character() != null ? key.character() : key.name())
                            .collect(Collectors.joining(" ")));
        });
    }

    private static boolean isIndicatorName(String name) {
        return name.equals("indicator") || name.endsWith("-indicator");
    }

    private static boolean isAnimationName(String name) {
        return name.endsWith("-animation");
    }

    private static boolean isNonModePropertyKey(String propertyKey) {
        String name = propertyKey.split("\\.")[0];
        return List.of("key-alias", "app-alias", "screen-alias", "color-alias").contains(name) ||
               List.of("configuration-keyboard-layout", "forced-active-keyboard-layout",
                       "keyboard-layout").contains(propertyKey) ||
               isPositionHistoryName(name) || isFieldHistoryName(name) || isAnimationName(name) ||
               isRegisterName(name) || isPatternName(name);
    }

    private static String checkedPositionHistoryName(String propertyName,
                                                     String positionHistoryName) {
        if (positionHistoryName == null || !isPositionHistoryName(positionHistoryName))
            throw new IllegalArgumentException("Invalid " + propertyName + " property key");
        return positionHistoryName;
    }

    private static String checkedFieldHistoryName(String propertyName,
                                                  String fieldHistoryName) {
        if (fieldHistoryName == null || !isFieldHistoryName(fieldHistoryName))
            throw new IllegalArgumentException("Invalid " + propertyName + " property key");
        return fieldHistoryName;
    }

    private static String checkedRegisterName(String propertyName, String registerName) {
        if (registerName == null || !isRegisterName(registerName))
            throw new IllegalArgumentException("Invalid " + propertyName + " property key");
        return registerName;
    }

    private static Command cycleCommand(boolean next, String propertyName, String objectName,
                                        Set<String> patternNames) {
        if ("hint".equals(objectName))
            return next ? new CycleNextHint() : new CyclePreviousHint();
        if (objectName != null && isPatternName(objectName)) {
            String patternName = checkedPatternName(propertyName, objectName, patternNames);
            return next ? new CycleNextPattern(patternName) :
                    new CyclePreviousPattern(patternName);
        }
        if (objectName != null && isFieldHistoryName(objectName))
            return next ? new CycleNextFieldText(objectName) :
                    new CyclePreviousFieldText(objectName);
        String positionHistoryName = checkedPositionHistoryName(propertyName, objectName);
        return next ? new CycleNextPosition(positionHistoryName) :
                new CyclePreviousPosition(positionHistoryName);
    }

    private static String checkedPatternName(String propertyName, String patternName,
                                             Set<String> patternNames) {
        if (patternName == null || !isPatternName(patternName))
            throw new IllegalArgumentException("Invalid " + propertyName + " property key");
        if (!patternNames.contains(patternName))
            throw new IllegalArgumentException(
                    "Invalid " + propertyName + " property key: undefined pattern " +
                    patternName);
        return patternName;
    }

    private static Command namedCommand(Map<String, Command> commandByName,
                                             String propertyName, String pointName) {
        Command command = commandByName.get(pointName);
        if (command == null)
            throw new IllegalArgumentException("Invalid " + propertyName + " property key");
        return command;
    }

    private static String checkedAnimationName(String propertyName, String animationName,
                                               Map<String, AnimationConfiguration> animationConfigurationByName) {
        if (animationName == null || !isAnimationName(animationName))
            throw new IllegalArgumentException("Invalid " + propertyName + " property key");
        if (!animationConfigurationByName.containsKey(animationKeyName(animationName)))
            throw new IllegalArgumentException(
                    "Undefined animation " + animationName + ": missing " + animationName +
                    ".duration-millis");
        return animationKeyName(animationName);
    }

    private static boolean isPositionHistoryName(String name) {
        return name.equals("position-history") ||
               name.endsWith("-position-history");
    }

    private static boolean isFieldHistoryName(String name) {
        return name.equals("field-history") || name.endsWith("-field-history");
    }

    private static boolean isRegisterName(String name) {
        return name.endsWith("-register");
    }

    private static boolean isPatternName(String name) {
        return name.endsWith("-pattern");
    }

    private static boolean isRegisterProperty(String propertyKey) {
        int dotIndex = propertyKey.indexOf('.');
        return dotIndex != -1 && propertyKey.indexOf('.', dotIndex + 1) == -1 &&
               isRegisterName(propertyKey.substring(0, dotIndex));
    }

    private static String registerName(String propertyKey, String propertyValue) {
        if (!isRegisterName(propertyValue))
            throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": a register name ends with -register");
        if (propertyValue.equals(HintManager.clipboardRegister))
            throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": mousemaster does not keep the text of the clipboard");
        return propertyValue;
    }

    /**
     * Matches a root history property, e.g. browser-position-history.max-count.
     */
    private static boolean isHistoryProperty(String propertyKey) {
        int dotIndex = propertyKey.indexOf('.');
        return dotIndex != -1 && propertyKey.indexOf('.', dotIndex + 1) == -1 &&
               (isPositionHistoryName(propertyKey.substring(0, dotIndex)) ||
                isFieldHistoryName(propertyKey.substring(0, dotIndex)));
    }

    private static String checkedVariableName(String variableName,
                                              Map<String, KeyAlias> keyAliases) {
        if (BuiltInVirtualKey.STATIC_KEY_NAMES.contains(variableName))
            throw new IllegalArgumentException(
                    "Variable name '" + variableName +
                    "' is a built-in virtual key and cannot be set");
        if (keyAliases.containsKey(variableName))
            throw new IllegalArgumentException(
                    "Variable name '" + variableName +
                    "' collides with a key alias name");
        if (Key.tryOfName(variableName) != null)
            throw new IllegalArgumentException(
                    "Variable name '" + variableName +
                    "' collides with a key name");
        return variableName;
    }

    private static Aliases parseAliases(List<String> properties) {
        Map<String, LayoutKeyAlias> layoutKeyAliasByName = new HashMap<>();
        Map<String, AppAlias> appAliasByName = new HashMap<>();
        Map<String, List<String>> screenFilterAliasTokensByName = new HashMap<>();
        Map<String, GradientColor> colorAliasByName = new HashMap<>();
        Set<String> visitedPropertyKeys = new HashSet<>();
        for (String line : properties) {
            checkPropertyLineCorrectness(line, visitedPropertyKeys);
            Matcher lineMatcher = propertyLinePattern.matcher(line);
            //noinspection ResultOfMethodCallIgnored
            lineMatcher.matches();
            String propertyKey = lineMatcher.group(1).strip();
            String propertyValue = lineMatcher.group(2).strip();
            try {
                parseAlias(propertyKey, propertyValue, appAliasByName, layoutKeyAliasByName,
                        screenFilterAliasTokensByName, colorAliasByName);
            } catch (IllegalArgumentException e) {
                IllegalArgumentException e2 =
                        new IllegalArgumentException("[" + propertyKey + "] " + e.getMessage());
                e2.setStackTrace(e.getStackTrace());
                throw e2;
            }
        }
        Map<String, Set<ScreenFilter>> screenFilterAliasByName = new HashMap<>();
        for (String aliasName : screenFilterAliasTokensByName.keySet())
            resolveScreenFilterAlias(aliasName, screenFilterAliasTokensByName,
                    screenFilterAliasByName);
        return new Aliases(layoutKeyAliasByName, appAliasByName,
                screenFilterAliasByName, colorAliasByName);
    }

    /** A screen alias can name another one, like a key alias can. */
    private static Set<ScreenFilter> resolveScreenFilterAlias(String aliasName,
                                                              Map<String, List<String>> tokensByName,
                                                              Map<String, Set<ScreenFilter>> resolvedByName) {
        Set<ScreenFilter> resolved = resolvedByName.get(aliasName);
        if (resolved != null)
            return resolved;
        // Put it in before filling it, so an alias naming itself stops here.
        resolved = new LinkedHashSet<>();
        resolvedByName.put(aliasName, resolved);
        for (String token : tokensByName.get(aliasName)) {
            if (tokensByName.containsKey(token))
                resolved.addAll(resolveScreenFilterAlias(token, tokensByName,
                        resolvedByName));
            else
                resolved.add(parseScreenFilter(token));
        }
        return resolved;
    }

    private static void parseAlias(String propertyKey, String propertyValue,
                                   Map<String, AppAlias> appAliasByName,
                                   Map<String, LayoutKeyAlias> layoutKeyAliasByName,
                                   Map<String, List<String>> screenFilterAliasTokensByName,
                                   Map<String, GradientColor> colorAliasByName) {
        if (propertyKey.startsWith("color-alias.")) {
            colorAliasByName.put(propertyKey.substring("color-alias.".length()),
                    GradientColor.parse(propertyValue));
        }
        else if (propertyKey.startsWith("screen-alias.")) {
            // screen-alias.dense=3840x2160-100% 2560x1440-100%
            screenFilterAliasTokensByName.put(
                    propertyKey.substring("screen-alias.".length()),
                    List.of(propertyValue.split("\\s+")));
        }
        else if (propertyKey.startsWith("app-alias.")) {
            String aliasName = propertyKey.substring("app-alias.".length());
            // Quoted so that an executable name containing a space, which macOS is full of,
            // can be given.
            Set<App> apps = appAliasPattern.matcher(propertyValue)
                                           .results()
                                           .map(result -> result.group(1) != null ?
                                                   result.group(1) : result.group(2))
                                           .map(App::new)
                                           .collect(Collectors.toSet());
            appAliasByName.put(aliasName, new AppAlias(aliasName, apps));
        }
        else if (propertyKey.startsWith("key-alias.")) {
            // key-alias.left=a
            // key-alias.left.us-qwerty=a
            Pattern modeKeyPattern = Pattern.compile("key-alias\\.([^.]+)(\\.([^.]+))?");
            Matcher keyMatcher = modeKeyPattern.matcher(propertyKey);
            if (!keyMatcher.matches())
                throw new IllegalArgumentException(
                        "Invalid key-alias property key");
            List<String> tokens = propertyValue.equals("none") ? List.of() :
                    List.of(propertyValue.split("\\s+"));
            String aliasName = keyMatcher.group(1);
            checkNameIsNoHeldTap("key alias", aliasName);
            if (IndicatorLayerConfiguration.isBuiltInPlaceholder("{" + aliasName + "}"))
                throw new IllegalArgumentException("Invalid key alias " + aliasName + ": {" +
                                                   aliasName + "} is a placeholder of mousemaster");
            LayoutKeyAlias layoutKeyAlias = layoutKeyAliasByName.computeIfAbsent(
                    aliasName, name -> new LayoutKeyAlias());
            if (keyMatcher.group(2) == null) {
                layoutKeyAlias.noLayoutTokens = tokens;
            }
            else {
                String layoutName = keyMatcher.group(3);
                KeyboardLayout layout = parseKeyboardLayout(layoutName);
                layoutKeyAlias.tokensByLayout.put(layout, tokens);
            }
        }
    }

    /** In a macro, j-300 is a tap of j held 300 ms. */
    private static void checkNameIsNoHeldTap(String kind, String name) {
        if (name.matches(".*-\\d+"))
            throw new IllegalArgumentException("Invalid " + kind + " " + name + ": in a macro, " +
                                               name + " is a held tap");
    }

    private static KeyboardLayout parseKeyboardLayout(String layoutName) {
        KeyboardLayout layout = KeyboardLayout.keyboardLayoutFromName(layoutName);
        if (layout == null)
            throw new IllegalArgumentException(
                    "Invalid keyboard layout: " + layoutName +
                    ", available keyboard layouts: " +
                    KeyboardLayout.keyboardLayoutByShortName.keySet());
        return layout;
    }

    private static void checkPropertyLineCorrectness(String property, Set<String> visitedPropertyKeys) {
        Matcher lineMatcher = propertyLinePattern.matcher(property);
        if (!lineMatcher.matches())
            throw new IllegalArgumentException("Invalid property " + property +
                                               ": expected <property key>=<property value>");
        String propertyKey = lineMatcher.group(1).strip();
        String propertyValue = lineMatcher.group(2).strip();
        if (propertyKey.isEmpty())
            throw new IllegalArgumentException(
                    "Invalid property " + property + ": property key cannot be blank");
        if (propertyValue.isEmpty())
            throw new IllegalArgumentException(
                    "Invalid property " + property + ": property value cannot be blank");
        if (!visitedPropertyKeys.add(propertyKey))
            throw new IllegalArgumentException(
                    "Property " + propertyKey + " is defined twice");
    }

    private static final ModePropertyPath HINT_SELECTION_KEYS_PATH =
            new ModePropertyPath(List.of("hintMesh", "keysByFilter", "selectionKeys"));

    private static void checkMissingProperties(ModeBuilder mode) {
        if (mode.timeout.builder.enabled() != null && mode.timeout.builder.enabled() &&
            (mode.timeout.builder.duration() == null ||
             mode.timeout.builder.modeName() == null ||
             mode.timeout.builder.onlyIfIdle() == null))
            throw new IllegalArgumentException(
                    "Definition of timeout for " + mode.modeName +
                    " is incomplete: expected " +
                    List.of("enabled", "duration-millis", "mode", "only-if-idle"));
        if (mode.hideCursor.builder.enabled() != null && mode.hideCursor.builder.enabled() &&
            mode.hideCursor.builder.idleDuration() == null)
            throw new IllegalArgumentException(
                    "Definition of hide-cursor for " + mode.modeName +
                    " is incomplete: expected " + List.of("enabled", "duration"));
        HintMeshType.HintMeshTypeBuilder hintMeshType =
                mode.hintMesh.builder.type();
        if (hintMeshType.type() != null) {
            switch (hintMeshType.type()) {
                case GRID -> {
                    HintGridShapeBuilder defaultShape =
                            hintMeshType.gridShape(AnyScreenFilter.ANY_SCREEN_FILTER);
                    if (defaultShape.maxRowCount() == null ||
                        defaultShape.maxColumnCount() == null ||
                        defaultShape.cellWidth() == null ||
                        defaultShape.cellHeight() == null ||
                        defaultShape.groupRowCount() == null ||
                        defaultShape.groupColumnCount() == null ||
                        defaultShape.order() == null
                    )
                        throw new IllegalArgumentException(
                                "Definition of overlay for " + mode.modeName +
                                " is incomplete: expected " +
                                List.of("grid-max-row-count", "grid-max-column-count",
                                        "grid-cell-width", "grid-cell-height",
                                        "group-row-count", "group-column-count",
                                        "grid-order"));
                }
                case POSITION_HISTORY -> {
                    // No op.
                }
                case UI_ACCESSIBILITY -> {
                    // No op.
                }
            }
        }
    }

    /**
     * The sources of each hint font style, in the order of cascadeAllFontStyles.
     */
    private static final List<CascadeRule> HINT_FONT_STYLE_CASCADE_RULES = List.of(
            new CascadeRule(List.of("fontStyle", "focusedFontStyle"),
                    List.of(List.of("fontStyle", "defaultFontStyle"))),
            new CascadeRule(List.of("fontStyle", "selectedFontStyle"),
                    List.of(List.of("fontStyle", "defaultFontStyle"))),
            new CascadeRule(List.of("fontStyle", "savedFontStyle"),
                    List.of(List.of("fontStyle", "defaultFontStyle"))),
            new CascadeRule(List.of("prefixFontStyle", "defaultFontStyle"),
                    List.of(List.of("fontStyle", "defaultFontStyle"))),
            new CascadeRule(List.of("prefixFontStyle", "focusedFontStyle"),
                    List.of(List.of("prefixFontStyle", "defaultFontStyle"),
                            List.of("fontStyle", "focusedFontStyle"),
                            List.of("fontStyle", "defaultFontStyle"))),
            new CascadeRule(List.of("prefixFontStyle", "selectedFontStyle"),
                    List.of(List.of("prefixFontStyle", "defaultFontStyle"),
                            List.of("fontStyle", "selectedFontStyle"),
                            List.of("fontStyle", "defaultFontStyle"))),
            new CascadeRule(List.of("prefixFontStyle", "savedFontStyle"),
                    List.of(List.of("prefixFontStyle", "defaultFontStyle"),
                            List.of("fontStyle", "savedFontStyle"),
                            List.of("fontStyle", "defaultFontStyle")))
    );

    /**
     * Gives each MutateMode a twin on the fields that take their value from the field it
     * mutates, so that mutating font-color also mutates focused-font-color.
     * A field takes its value from the first of these that the configuration sets: the field
     * itself, then its sources in the order of its rule. The mode is searched first, then the
     * mode it extends, and so on. For example, prefix-focused-font-color takes its value from
     * prefix-font-color, else focused-font-color, else font-color.
     * A MutateMode inherited from an extended mode is dropped when the field it mutates takes
     * its value from another field: focused-font-color in a mode that sets font-color.
     */
    private static void cascadeMutations(List<Property<?>> properties, List<CascadeRule> rules) {
        Property<?> property = properties.getFirst();
        Map<Combo, List<Command>> newEntries = new HashMap<>();
        for (Map.Entry<Combo, List<Command>> entry : property.mutateModeCommands.entrySet()) {
            List<Command> commands = new ArrayList<>();
            for (Command command : entry.getValue()) {
                if (!(command instanceof Command.MutateMode mutateMode)) {
                    commands.add(command);
                    continue;
                }
                List<String> fields = mutateMode.propertyPath().fieldNames();
                boolean reached = true;
                for (CascadeRule rule : rules) {
                    List<List<String>> ruleFieldNames = new ArrayList<>();
                    ruleFieldNames.add(rule.targetFieldNames());
                    ruleFieldNames.addAll(rule.sourceFieldNames());
                    for (int fieldNamesIndex = 0; fieldNamesIndex < ruleFieldNames.size(); fieldNamesIndex++) {
                        List<String> fieldNames = ruleFieldNames.get(fieldNamesIndex);
                        int index = Collections.indexOfSubList(fields, fieldNames);
                        if (index < 0)
                            continue;
                        List<ModePropertyPath> paths = ruleFieldNames.stream()
                                .map(otherFieldNames -> replaceFieldNames(
                                        mutateMode.propertyPath(), index, fieldNames.size(),
                                        otherFieldNames))
                                .toList();
                        int setIndex = firstSetPathIndex(properties, paths);
                        if (fieldNamesIndex == 0)
                            reached &= setIndex == -1 || setIndex == 0;
                        else if (setIndex == fieldNamesIndex)
                            newEntries.computeIfAbsent(entry.getKey(), c -> new ArrayList<>())
                                      .add(new Command.MutateMode(mutateMode.modeName(),
                                              paths.getFirst(), mutateMode.newPropertyValue(),
                                              mutateMode.combo(), mutateMode.branchIndex()));
                    }
                }
                if (reached)
                    commands.add(command);
            }
            entry.setValue(commands);
        }
        for (Map.Entry<Combo, List<Command>> entry : newEntries.entrySet())
            property.mutateModeCommands.computeIfAbsent(entry.getKey(), c -> new ArrayList<>())
                                       .addAll(entry.getValue());
    }

    private static ModePropertyPath replaceFieldNames(ModePropertyPath path, int index,
                                                      int count, List<String> fieldNames) {
        List<String> newFieldNames = new ArrayList<>(path.fieldNames().subList(0, index));
        newFieldNames.addAll(fieldNames);
        newFieldNames.addAll(path.fieldNames().subList(index + count, path.fieldNames().size()));
        return new ModePropertyPath(List.copyOf(newFieldNames), path.screenFilter());
    }

    /**
     * The index of the first of the paths the properties set, nearest property first, or -1.
     */
    private static int firstSetPathIndex(List<Property<?>> properties,
                                         List<ModePropertyPath> paths) {
        for (Property<?> property : properties)
            for (int pathIndex = 0; pathIndex < paths.size(); pathIndex++) {
                ModePropertyPath path = paths.get(pathIndex);
                if (property.setPropertyPaths.stream().anyMatch(path::equalsIgnoringScreenFilter))
                    return pathIndex;
            }
        return -1;
    }

    /**
     * The property, then the ones it extends, nearest first.
     */
    private static List<Property<?>> propertyAndParents(Property<?> property,
                                                        Map<PropertyKey, Property<?>> propertyByKey,
                                                        Map<PropertyKey, List<PropertyKey>> parentPropertiesByChildProperty) {
        List<Property<?>> properties = new ArrayList<>(List.of(property));
        for (PropertyKey parentPropertyKey :
                parentPropertiesByChildProperty.getOrDefault(property.propertyKey, List.of()))
            properties.addAll(propertyAndParents(propertyByKey.get(parentPropertyKey),
                    propertyByKey, parentPropertiesByChildProperty));
        return properties;
    }

    private static String checkModeReference(String modeNameReference) {
        if (modeNameReference.startsWith("_"))
            throw new IllegalArgumentException(
                    "Referencing an abstract mode (a mode starting with _) is not allowed: " +
                    modeNameReference);
        return modeNameReference;
    }

    private static void extendProperty(Property<?> parentProperty, Property<?> property) {
        // I believe there are some valid use cases for inheritance chains:
        // hint2-2-then-click-mode.hint -> hint2-2-mode.hint -> hint1.mode.hint
/*
        if (parentProperty.parentPropertyKey != null) {
            throw new IllegalArgumentException(
                    "Referencing a mode's property that itself references another mode's property is not allowed: " +
                    Stream.of(property.propertyKey, parentProperty.propertyKey,
                                  parentProperty.parentPropertyKey)
                          .map(PropertyKey::toString)
                          .collect(Collectors.joining(" -> ")));
        }
*/
        property.extend(parentProperty.builder);
        // Copy MutateMode commands from the parent property to the child,
        // adjusting the modeName to the child mode.
        // Skip commands whose property path is already targeted by the
        // child's own commands (the child overrides that property).
        String childModeName = property.propertyKey.modeName();
        if (childModeName != null) {
            Set<ModePropertyPath> childPropertyPaths = new HashSet<>(property.setPropertyPaths);
            for (List<Command> commands : property.mutateModeCommands.values()) {
                for (Command command : commands) {
                    if (command instanceof Command.MutateMode mutateMode)
                        childPropertyPaths.add(mutateMode.propertyPath());
                }
            }
            for (Map.Entry<Combo, List<Command>> entry :
                    parentProperty.mutateModeCommands.entrySet()) {
                for (Command command : entry.getValue()) {
                    if (command instanceof Command.MutateMode mutateMode &&
                        childPropertyPaths.stream().anyMatch(
                                p -> p.equalsIgnoringScreenFilter(
                                        mutateMode.propertyPath())))
                        continue;
                    Command adjusted = command;
                    if (command instanceof Command.MutateMode mutateMode) {
                        adjusted = new Command.MutateMode(
                                childModeName, mutateMode.propertyPath(),
                                mutateMode.newPropertyValue(), mutateMode.combo(),
                                mutateMode.branchIndex());
                    }
                    property.mutateModeCommands
                            .computeIfAbsent(entry.getKey(),
                                    c -> new ArrayList<>())
                            .add(adjusted);
                }
            }
        }
    }

    private static ModeNode recursivelyBuildReferenceNode(String modeName,
                                                            Map<String, Set<String>> referencedModesByReferencerMode,
                                                            Map<String, ModeNode> nodeByName) {
        ModeNode modeNode = nodeByName.computeIfAbsent(modeName,
                modeName_ -> new ModeNode(modeName, new ArrayList<>()));
        List<ModeNode> referencedModes = modeNode.referencedModes;
        Set<String> referencedModeNames = referencedModesByReferencerMode.get(modeName);
        if (referencedModeNames != null) {
            for (String referencedModeName : referencedModeNames) {
                if (referencedModeName.equals(Mode.PREVIOUS_MODE_FROM_HISTORY_STACK_IDENTIFIER))
                    continue;
                ModeNode referencedNode = nodeByName.get(referencedModeName);
                if (referencedNode == null)
                    referencedNode = recursivelyBuildReferenceNode(referencedModeName,
                            referencedModesByReferencerMode, nodeByName);
                referencedModes.add(referencedNode);
            }
        }
        return new ModeNode(modeName, referencedModes);
    }

    private static void parseIndicatorProperty(IndicatorConfigurationBuilder indicator,
                                                String layerName,
                                                String key, String propertyValue,
                                                Map<Combo, List<Command>> mutateModeCommandMap,
                                                Set<ModePropertyPath> setPropertyPaths,
                                                String modeName,
                                                ComboMoveDuration defaultComboMoveDuration,
                                                Map<String, KeyAlias> keyAliases,
                                                Map<String, AppAlias> appAliases,
                                                Map<String, GradientColor> colorAliases,
                                                KeyResolver keyResolver,
                                                Set<String> allVariableNames,
                                                Set<String> positionHistoryNames) {
        ModePropertyHandler handler = layerName.equals("indicator") ?
                indicatorHandler(indicator, key, colorAliases) : null;
        if (handler == null) {
            handler = indicatorLayerHandler(indicator, layerName, key, colorAliases, keyAliases,
                    positionHistoryNames);
            IndicatorLayerConfigurationBuilder layer = indicator.layer(layerName);
            if (layer.enabled() == null)
                layer.enabled(true);
        }
        if (handler == null)
            throw new IllegalArgumentException("Invalid indicator property key: " + key);
        if (!tryParseComboProperty(propertyValue, modeName, handler.propertyPath(),
                handler.valueParser(), handler.modeBuilderSetter(), mutateModeCommandMap,
                setPropertyPaths,
                defaultComboMoveDuration, keyAliases, appAliases, keyResolver,
                allVariableNames, null))
            handler.modeBuilderSetter().accept(propertyValue);
    }

    private record ModePropertyHandler(
            ModePropertyPath propertyPath,
            Function<String, Object> valueParser,
            Consumer<String> modeBuilderSetter
    ) {
        static <T> ModePropertyHandler of(
                ModePropertyPath path,
                Function<String, T> parser,
                Consumer<T> setter) {
            return new ModePropertyHandler(
                    path,
                    parser::apply,
                    s -> setter.accept(parser.apply(s)));
        }
    }

    private static ModePropertyHandler mouseHandler(
            ModePropertyPath prefix, MovementConfigurationBuilder mouse, String key) {
        return switch (key) {
            case "smooth-jump-enabled" -> ModePropertyHandler.of(prefix.append("smoothJumpEnabled"), v -> Boolean.parseBoolean(v), v -> mouse.smoothJumpEnabled(v));
            case "smooth-jump-velocity" -> ModePropertyHandler.of(prefix.append("smoothJumpVelocity"), v -> parseDouble(v, false, 0, Double.MAX_VALUE), v -> mouse.smoothJumpVelocity(v));
            case "follows" -> ModePropertyHandler.of(prefix.append("follows"), v -> parseMouseFollows("mouse.follows", v), v -> mouse.follows(v));
            default -> movementHandler(prefix, mouse, key);
        };
    }

    private static ModePropertyHandler targetHandler(
            ModePropertyPath prefix, MovementConfigurationBuilder target, String key) {
        return switch (key) {
            case "follows" -> ModePropertyHandler.of(prefix.append("follows"), v -> parseTargetFollows("target.follows", v), v -> target.follows(v));
            default -> movementHandler(prefix, target, key);
        };
    }

    private static ModePropertyHandler movementHandler(
            ModePropertyPath prefix, MovementConfigurationBuilder movement, String key) {
        return switch (key) {
            case "nudge-distance" -> ModePropertyHandler.of(prefix.append("nudgeDistance"), v -> Double.parseDouble(v), v -> movement.nudgeDistance(v));
            case "nudge-unit" -> ModePropertyHandler.of(prefix.append("nudgeUnit"), v -> parseNudgeUnit("nudge-unit", v, List.of("pixel", "cell", "area")), v -> movement.nudgeUnit(v));
            case "nudge-scrolls-at-last-cell" -> ModePropertyHandler.of(prefix.append("nudgeScrollsAtLastCell"), v -> Boolean.parseBoolean(v), v -> movement.nudgeScrollsAtLastCell(v));
            case "nudge-leaves-block-at-last-cell" -> ModePropertyHandler.of(prefix.append("nudgeLeavesBlockAtLastCell"), v -> Boolean.parseBoolean(v), v -> movement.nudgeLeavesBlockAtLastCell(v));
            default -> velocityHandler(prefix.append("velocity"), movement.velocity(), key);
        };
    }

    private static ModePropertyHandler wheelHandler(
            ModePropertyPath prefix, WheelBuilder wheel, String key) {
        return switch (key) {
            case "nudge-distance" -> ModePropertyHandler.of(prefix.append("nudgeDistance"), v -> Double.parseDouble(v), v -> wheel.nudgeDistance(v));
            case "nudge-unit" -> ModePropertyHandler.of(prefix.append("nudgeUnit"), v -> parseNudgeUnit("nudge-unit", v, List.of("pixel", "cell", "area")), v -> wheel.nudgeUnit(v));
            default -> velocityHandler(prefix.append("velocity"), wheel.velocity(), key);
        };
    }

    private static NudgeUnit parseNudgeUnit(String propertyKey, String propertyValue,
                                            List<String> units) {
        if (!units.contains(propertyValue))
            throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": should be one of " + units);
        return switch (propertyValue) {
            case "cell" -> NudgeUnit.CELL;
            case "area" -> NudgeUnit.AREA;
            default -> NudgeUnit.PIXEL;
        };
    }

    private static ModePropertyHandler hotspotHandler(
            ModePropertyPath prefix, HotspotConfigurationBuilder hotspots, String key) {
        return switch (key) {
            case "cell-x-percent" -> ModePropertyHandler.of(prefix.append("cellXPercent"), v -> parseDouble(v, true, 0, 1), v -> hotspots.cellXPercent(v));
            case "cell-y-percent" -> ModePropertyHandler.of(prefix.append("cellYPercent"), v -> parseDouble(v, true, 0, 1), v -> hotspots.cellYPercent(v));
            case "nudge-unit" -> ModePropertyHandler.of(prefix.append("movement").append("nudgeUnit"), v -> parseNudgeUnit("hotspots.nudge-unit", v, List.of("pixel")), v -> hotspots.movement().nudgeUnit(v));
            case "nudge-scrolls-at-last-cell" -> null;
            default -> movementHandler(prefix.append("movement"), hotspots.movement(), key);
        };
    }

    private static ModePropertyHandler velocityHandler(
            ModePropertyPath prefix, VelocityConfigurationBuilder velocity, String key) {
        return switch (key) {
            case "initial-velocity" -> ModePropertyHandler.of(prefix.append("initialVelocity"), v -> Double.parseDouble(v), v -> velocity.initialVelocity(v));
            case "max-velocity" -> ModePropertyHandler.of(prefix.append("maxVelocity"), v -> Double.parseDouble(v), v -> velocity.maxVelocity(v));
            case "acceleration" -> ModePropertyHandler.of(prefix.append("acceleration"), v -> Double.parseDouble(v), v -> velocity.acceleration(v));
            case "acceleration-easing" -> ModePropertyHandler.of(prefix.append("accelerationEasing"), v -> parseEasing(v), v -> velocity.accelerationEasing(v));
            case "deceleration" -> ModePropertyHandler.of(prefix.append("deceleration"), v -> Double.parseDouble(v), v -> velocity.deceleration(v));
            default -> null;
        };
    }

    private static ModePropertyHandler timeoutHandler(
            ModePropertyPath prefix,
            ModeTimeout.ModeTimeoutBuilder timeout, String key,
            Set<String> modeReferences) {
        return switch (key) {
            // @formatter:off
            case "enabled" -> ModePropertyHandler.of(prefix.append("enabled"), v -> Boolean.parseBoolean(v), v -> timeout.enabled(v));
            case "duration-millis" -> ModePropertyHandler.of(prefix.append("duration"), v -> parseDuration(v), v -> timeout.duration(v));
            case "mode" -> ModePropertyHandler.of(prefix.append("modeName"), v -> { modeReferences.add(checkModeReference(v)); return v; }, v -> timeout.modeName(v));
            case "only-if-idle" -> ModePropertyHandler.of(prefix.append("onlyIfIdle"), v -> Boolean.parseBoolean(v), v -> timeout.onlyIfIdle(v));
            // @formatter:on
            default -> null;
        };
    }

    private static ModePropertyHandler hideCursorHandler(
            ModePropertyPath prefix,
            HideCursor.HideCursorBuilder hideCursor, String key) {
        return switch (key) {
            // @formatter:off
            case "enabled" -> ModePropertyHandler.of(prefix.append("enabled"), v -> Boolean.parseBoolean(v), v -> hideCursor.enabled(v));
            case "idle-duration-millis" -> ModePropertyHandler.of(prefix.append("idleDuration"), v -> parseDuration(v), v -> hideCursor.idleDuration(v));
            // @formatter:on
            default -> null;
        };
    }

    private static ModePropertyHandler keyRepeatHandler(
            ModePropertyPath prefix,
            KeyRepeatConfigurationBuilder keyRepeat, String key) {
        return switch (key) {
            // @formatter:off
            case "enabled" -> ModePropertyHandler.of(prefix.append("enabled"), v -> Boolean.parseBoolean(v), v -> keyRepeat.enabled(v));
            case "delay-millis" -> ModePropertyHandler.of(prefix.append("delay"), v -> parseDuration(v), v -> keyRepeat.delay(v));
            case "interval-millis" -> ModePropertyHandler.of(prefix.append("interval"), v -> parseDuration(v), v -> keyRepeat.interval(v));
            // @formatter:on
            default -> null;
        };
    }

    private static ModePropertyHandler zoomHandler(
            ModePropertyPath prefix,
            ZoomConfiguration.ZoomConfigurationBuilder zoom, String key) {
        return switch (key) {
            // @formatter:off
            case "percent" -> ModePropertyHandler.of(prefix.append("percent"), v -> parseDouble(v, true, 1, 100), v -> zoom.percent(v));
            case "area-size-source" -> ModePropertyHandler.of(prefix.append("areaSize", "source"), v -> parseZoomAreaSizeSource("zoom.area-size-source", v), v -> zoom.areaSizeSource(v));
            case "area-width-percent" -> ModePropertyHandler.of(prefix.append("areaSize", "widthPercent"), v -> parseNonZeroPercent(v, 100), v -> zoom.areaWidthPercent(v));
            case "area-height-percent" -> ModePropertyHandler.of(prefix.append("areaSize", "heightPercent"), v -> parseNonZeroPercent(v, 100), v -> zoom.areaHeightPercent(v));
            case "center" -> ModePropertyHandler.of(prefix.append("center"), v -> parseAreaCenter("zoom.center", v), v -> zoom.center(v));
            case "transition-enabled" -> ModePropertyHandler.of(prefix.append("transition", "enabled"), v -> Boolean.parseBoolean(v), v -> zoom.transition().enabled(v));
            case "transition-duration-millis" -> ModePropertyHandler.of(prefix.append("transition", "duration"), v -> parseDuration(v), v -> zoom.transition().duration(v));
            case "transition-easing" -> ModePropertyHandler.of(prefix.append("transition", "easing"), v -> parseEasing(v), v -> zoom.transition().easing(v));
            // @formatter:on
            default -> null;
        };
    }

    private static ModePropertyHandler indicatorHandler(
            IndicatorConfigurationBuilder indicator, String key,
            Map<String, GradientColor> colorAliases) {
        ModePropertyPath prefix = new ModePropertyPath(List.of("indicator"));
        return switch (key) {
            // @formatter:off
            case "render-as-cursor" -> ModePropertyHandler.of(prefix.append("renderAsCursor"), v -> Boolean.parseBoolean(v), v -> indicator.renderAsCursor(v));
            case "exclude-from-capture" -> ModePropertyHandler.of(prefix.append("excludeFromCapture"), v -> Boolean.parseBoolean(v), v -> indicator.excludeFromCapture(v));
            // @formatter:on
            default -> null;
        };
    }

    private static ModePropertyHandler indicatorLayerHandler(
            IndicatorConfigurationBuilder indicator, String layerName,
            String key, Map<String, GradientColor> colorAliases,
            Map<String, KeyAlias> keyAliases, Set<String> positionHistoryNames) {
        ModePropertyPath prefix =
                new ModePropertyPath(List.of("indicator", "layerByName", layerName));
        IndicatorLayerConfigurationBuilder layer = indicator.layer(layerName);
        return switch (key) {
            // @formatter:off
            case "enabled" -> ModePropertyHandler.of(prefix.append("enabled"), v -> Boolean.parseBoolean(v), v -> layer.enabled(v));
            case "fade-animation-enabled", "fade-animation-duration-millis", "transition-animation-duration-millis", "transition-animation-easing", "transition-animation-switch-at" -> throw new IllegalArgumentException(layerName + "." + key + " has been removed: animate the indicator with keyframes on an animation instead, like indicator.size=26 | _{clickburstanimation} -> 0% 1; 100% 78");
            case "z" -> ModePropertyHandler.of(prefix.append("z"), v -> Integer.parseInt(v), v -> layer.z(v));
            case "color", "opacity" -> throw new IllegalArgumentException(layerName + "." + key + " has been removed: use " + layerName + ".fill-" + key + " instead");
            case "outer-outline-thickness", "outer-outline-color", "outer-outline-opacity", "outer-outline-fill-percent", "outer-outline-fill-start-angle", "outer-outline-fill-direction", "outline-thickness", "outline-color", "outline-opacity", "outline-fill-percent", "outline-fill-start-angle", "outline-fill-direction", "inner-outline-thickness", "inner-outline-color", "inner-outline-opacity", "inner-outline-fill-percent", "inner-outline-fill-start-angle", "inner-outline-fill-direction" -> throw new IllegalArgumentException(layerName + "." + key + " has been removed: an outline is the stroke of the layer (stroke-thickness, stroke-color, stroke-opacity, stroke-start-angle, stroke-length-percent, stroke-anchor), drawn centered on its edge, and a second outline is a second layer");
            case "size" -> ModePropertyHandler.of(prefix.append("size"), v -> parseDouble(v, false, 0, Double.MAX_VALUE), v -> layer.size(v));
            case "edge-count" -> throw new IllegalArgumentException(layerName + ".edge-count has been removed: use " + layerName + ".shape=circle, triangle, rectangle, star or path instead");
            case "shape" -> ModePropertyHandler.of(prefix.append("shape"), v -> IndicatorShape.fromString(v), v -> layer.shape(v));
            case "aspect-ratio" -> ModePropertyHandler.of(prefix.append("aspectRatio"), v -> parseDouble(v, false, 0, 100), v -> layer.aspectRatio(v));
            case "border-radius" -> ModePropertyHandler.of(prefix.append("borderRadius"), v -> parseBorderRadius(v), v -> layer.borderRadius(v));
            case "points" -> ModePropertyHandler.of(prefix.append("points"), v -> parsePoints(v), v -> layer.points(v));
            case "x" -> ModePropertyHandler.of(prefix.append("x"), v -> parseDouble(v, true, -10_000, 10_000), v -> layer.x(v));
            case "y" -> ModePropertyHandler.of(prefix.append("y"), v -> parseDouble(v, true, -10_000, 10_000), v -> layer.y(v));
            case "distance" -> ModePropertyHandler.of(prefix.append("distance"), v -> parseDouble(v, true, -10_000, 10_000), v -> layer.distance(v));
            case "angle" -> ModePropertyHandler.of(prefix.append("angle"), v -> parseDouble(v, true, -100_000, 100_000), v -> layer.angle(v));
            case "rotation" -> ModePropertyHandler.of(prefix.append("rotation"), v -> parseDouble(v, true, -100_000, 100_000), v -> layer.rotation(v));
            case "fill-color" -> ModePropertyHandler.of(prefix.append("fillColor"), v -> parseIndicatorColor(v, colorAliases), v -> layer.fillColor(v));
            case "fill-opacity" -> ModePropertyHandler.of(prefix.append("fillOpacity"), v -> parseDouble(v, true, 0, 1), v -> layer.fillOpacity(v));
            case "stroke-thickness" -> ModePropertyHandler.of(prefix.append("stroke").append("thickness"), v -> parseDouble(v, true, 0, 1000), v -> layer.stroke().thickness(v));
            case "stroke-color" -> ModePropertyHandler.of(prefix.append("stroke").append("color"), v -> parseIndicatorColor(v, colorAliases), v -> layer.stroke().color(v));
            case "stroke-opacity" -> ModePropertyHandler.of(prefix.append("stroke").append("opacity"), v -> parseDouble(v, true, 0, 1), v -> layer.stroke().opacity(v));
            case "stroke-start-angle" -> ModePropertyHandler.of(prefix.append("stroke").append("startAngle"), v -> parseDouble(v, true, 0, 360), v -> layer.stroke().startAngle(v));
            case "stroke-length-percent" -> ModePropertyHandler.of(prefix.append("stroke").append("lengthPercent"), v -> parseDouble(v, true, -1, 1), v -> layer.stroke().lengthPercent(v));
            case "stroke-anchor" -> ModePropertyHandler.of(prefix.append("stroke").append("anchor"), v -> StrokeAnchor.fromString(v), v -> layer.stroke().anchor(v));
            case "stroke-dash-length" -> ModePropertyHandler.of(prefix.append("stroke").append("dashLength"), v -> parseDouble(v, true, 0, 10_000), v -> layer.stroke().dashLength(v));
            case "stroke-dash-gap" -> ModePropertyHandler.of(prefix.append("stroke").append("dashGap"), v -> parseDouble(v, true, 0, 10_000), v -> layer.stroke().dashGap(v));
            case "stroke-dash-offset" -> ModePropertyHandler.of(prefix.append("stroke").append("dashOffset"), v -> parseDouble(v, true, -1_000_000, 1_000_000), v -> layer.stroke().dashOffset(v));
            case "stroke-cap" -> ModePropertyHandler.of(prefix.append("stroke").append("cap"), v -> StrokeCap.fromString(v), v -> layer.stroke().cap(v));
            case "stroke-edges" -> ModePropertyHandler.of(prefix.append("stroke").append("edges"), v -> Arrays.stream(v.split("\\s+")).map(RectangleEdge::fromString).collect(Collectors.toUnmodifiableSet()), v -> layer.stroke().edges(v));
            case "shadow-blur-radius" -> ModePropertyHandler.of(prefix.append("shadow").append("blurRadius"), v -> parseDouble(v, true, 0, 1000), v -> layer.shadow().blurRadius(v));
            case "shadow-color" -> ModePropertyHandler.of(prefix.append("shadow").append("color"), v -> parseIndicatorColor(v, colorAliases), v -> layer.shadow().color(v));
            case "shadow-opacity" -> ModePropertyHandler.of(prefix.append("shadow").append("opacity"), v -> parseDouble(v, true, 0, 1), v -> layer.shadow().opacity(v));
            case "shadow-stack-count" -> ModePropertyHandler.of(prefix.append("shadow").append("stackCount"), v -> parseUnsignedInteger(v, 1, 100), v -> layer.shadow().stackCount(v));
            case "shadow-horizontal-offset" -> ModePropertyHandler.of(prefix.append("shadow").append("horizontalOffset"), v -> parseDouble(v, true, -100, 100), v -> layer.shadow().horizontalOffset(v));
            case "shadow-vertical-offset" -> ModePropertyHandler.of(prefix.append("shadow").append("verticalOffset"), v -> parseDouble(v, true, -100, 100), v -> layer.shadow().verticalOffset(v));
            case "label-enabled", "label-text", "label-font-name", "label-font-size", "label-font-color", "label-font-weight", "label-font-opacity", "label-font-outline-thickness", "label-font-outline-color", "label-font-outline-opacity", "label-font-shadow-blur-radius", "label-font-shadow-color", "label-font-shadow-opacity", "label-font-shadow-stack-count", "label-font-shadow-horizontal-offset", "label-font-shadow-vertical-offset" -> throw new IllegalArgumentException(layerName + "." + key + " has been removed: draw text with a layer of shape=text, set with text, font-name, font-size and font-weight, its fill coloring the letters and its stroke outlining them");
            case "text" -> ModePropertyHandler.of(prefix.append("text"), v -> parseText(v, keyAliases, Set.of()), v -> layer.text(v));
            case "font-name" -> ModePropertyHandler.of(prefix.append("fontName"), v -> v, v -> layer.fontName(v));
            case "font-size" -> ModePropertyHandler.of(prefix.append("fontSize"), v -> parseDouble(v, false, 0, 1000), v -> layer.fontSize(v));
            case "font-weight" -> ModePropertyHandler.of(prefix.append("fontWeight"), v -> FontWeight.of(v), v -> layer.fontWeight(v));
            case "font-vertical-alignment" -> ModePropertyHandler.of(prefix.append("fontVerticalAlignment"), v -> FontVerticalAlignment.of(v), v -> layer.fontVerticalAlignment(v));
            case "text-style-sheet" -> ModePropertyHandler.of(prefix.append("textStyleSheet"), v -> styleSheetWithColors(v, colorAliases), v -> layer.textStyleSheet(v));
            case "text-min-width" -> ModePropertyHandler.of(prefix.append("textMinWidth"), v -> parseDouble(v, true, 0, 100_000), v -> layer.textMinWidth(v));
            case "text-max-width" -> ModePropertyHandler.of(prefix.append("textMaxWidth"), v -> parseDouble(v, false, 0, 100_000), v -> layer.textMaxWidth(v));
            case "text-ellipsis" -> ModePropertyHandler.of(prefix.append("textEllipsis"), v -> TextEllipsis.fromString(v), v -> layer.textEllipsis(v));
            case "text-ellipsis-text" -> ModePropertyHandler.of(prefix.append("textEllipsisText"), v -> v, v -> layer.textEllipsisText(v));
            case "text-caret-width" -> ModePropertyHandler.of(prefix.append("textCaretWidth"), v -> parseUnsignedInteger(v, 0, 100), v -> layer.textCaretWidth(v));
            case "position" -> ModePropertyHandler.of(prefix.append("position"), v -> IndicatorPosition.fromString(v, positionHistoryNames), v -> layer.position(v));
            case "position-anchor" -> ModePropertyHandler.of(prefix.append("positionAnchor"), v -> PositionAnchor.fromString(v), v -> layer.positionAnchor(v));
            case "end-position" -> ModePropertyHandler.of(prefix.append("endPosition"), v -> IndicatorPosition.fromString(v, positionHistoryNames), v -> layer.endPosition(v));
            case "end-position-anchor" -> ModePropertyHandler.of(prefix.append("endPositionAnchor"), v -> PositionAnchor.fromString(v), v -> layer.endPositionAnchor(v));
            case "area" -> ModePropertyHandler.of(prefix.append("area", "size", "source"), v -> parseAreaSizeSource(layerName + ".area", v), v -> layer.area().source(v));
            case "area-width-percent" -> ModePropertyHandler.of(prefix.append("area", "size", "widthPercent"), v -> parseNonZeroPercent(v, 100), v -> layer.area().widthPercent(v));
            case "area-height-percent" -> ModePropertyHandler.of(prefix.append("area", "size", "heightPercent"), v -> parseNonZeroPercent(v, 100), v -> layer.area().heightPercent(v));
            case "area-top-inset" -> ModePropertyHandler.of(prefix.append("area", "size", "topInset"), v -> parseDouble(v, true, -10_000, 10_000), v -> layer.area().topInset(v));
            case "area-bottom-inset" -> ModePropertyHandler.of(prefix.append("area", "size", "bottomInset"), v -> parseDouble(v, true, -10_000, 10_000), v -> layer.area().bottomInset(v));
            case "area-left-inset" -> ModePropertyHandler.of(prefix.append("area", "size", "leftInset"), v -> parseDouble(v, true, -10_000, 10_000), v -> layer.area().leftInset(v));
            case "area-right-inset" -> ModePropertyHandler.of(prefix.append("area", "size", "rightInset"), v -> parseDouble(v, true, -10_000, 10_000), v -> layer.area().rightInset(v));
            case "area-center" -> ModePropertyHandler.of(prefix.append("area", "center"), v -> parseAreaCenter(layerName + ".area-center", v), v -> layer.area().center(v));
            case "follows" -> ModePropertyHandler.of(prefix.append("follows"), v -> Boolean.parseBoolean(v), v -> layer.follows(v));
            // @formatter:on
            default -> null;
        };
    }


    private static ModePropertyHandler decorationHandler(
            ModePropertyPath prefix,
            HintMeshConfigurationBuilder hintMeshBuilder,
            ScreenFilter screenFilter,
            String key,
            Map<String, KeyAlias> keyAliases, KeyResolver keyResolver,
            Map<String, GradientColor> colorAliases) {
        final int index;
        String suffix;
        if (key.startsWith("subsubdecoration-")) {
            index = 2;
            suffix = key.substring("subsubdecoration-".length());
        }
        else if (key.startsWith("subdecoration-")) {
            index = 1;
            suffix = key.substring("subdecoration-".length());
        }
        else if (key.startsWith("decoration-")) {
            index = 0;
            suffix = key.substring("decoration-".length());
        }
        else
            return null;
        ModePropertyPath p = prefix.append("styleByFilter", "decoration" + index);
        return switch (suffix) {
            // @formatter:off
            case "max-row-count" -> ModePropertyHandler.of(p.append("maxRowCount"), v -> parseUnsignedInteger(v, 1, 1_000), v -> hintMeshBuilder.style(screenFilter).decoration(index).maxRowCount(v));
            case "max-column-count" -> ModePropertyHandler.of(p.append("maxColumnCount"), v -> parseUnsignedInteger(v, 1, 1_000), v -> hintMeshBuilder.style(screenFilter).decoration(index).maxColumnCount(v));
            case "label-keys" -> ModePropertyHandler.of(p.append("labelKeys"), v -> parseHintKeys(v, keyAliases, keyResolver), v -> hintMeshBuilder.style(screenFilter).decoration(index).labelKeys(v));
            case "label-override" -> ModePropertyHandler.of(p.append("labelOverride"), v -> parseKeyList(v, keyAliases, keyResolver), v -> hintMeshBuilder.style(screenFilter).decoration(index).labelOverride(v));
            case "label-case" -> ModePropertyHandler.of(p.append("labelCase"), v -> parseLabelCase("overlay." + key, v), v -> hintMeshBuilder.style(screenFilter).decoration(index).labelCase(v));
            case "box-color" -> ModePropertyHandler.of(p.append("boxColor"), v -> GradientColor.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).decoration(index).boxColor(v));
            case "box-opacity" -> ModePropertyHandler.of(p.append("boxOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).decoration(index).boxOpacity(v));
            case "box-border-thickness" -> ModePropertyHandler.of(p.append("boxBorderThickness"), v -> parseDouble(v, true, 0, 10_000), v -> hintMeshBuilder.style(screenFilter).decoration(index).boxBorderThickness(v));
            case "box-border-length" -> ModePropertyHandler.of(p.append("boxBorderLength"), v -> parseDouble(v, true, 0, 10_000), v -> hintMeshBuilder.style(screenFilter).decoration(index).boxBorderLength(v));
            case "box-border-color" -> ModePropertyHandler.of(p.append("boxBorderColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).decoration(index).boxBorderColor(v));
            case "box-border-opacity" -> ModePropertyHandler.of(p.append("boxBorderOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).decoration(index).boxBorderOpacity(v));
            case "box-border-radius" -> ModePropertyHandler.of(p.append("boxBorderRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).decoration(index).boxBorderRadius(v));
            case "box-framed" -> ModePropertyHandler.of(p.append("boxFramed"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.style(screenFilter).decoration(index).boxFramed(v));
            case "box-horizontal-padding" -> ModePropertyHandler.of(p.append("boxHorizontalPadding"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).decoration(index).boxHorizontalPadding(v));
            case "box-vertical-padding" -> ModePropertyHandler.of(p.append("boxVerticalPadding"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).decoration(index).boxVerticalPadding(v));
            case "font-name" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "name"), v -> v, v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().name(v));
            case "font-weight" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "weight"), v -> FontWeight.of(v), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().weight(v));
            case "font-size" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "size"), v -> parseDouble(v, false, 0, 1000), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().size(v));
            case "font-color" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().color(v));
            case "font-opacity" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().opacity(v));
            case "font-spacing-percent" -> ModePropertyHandler.of(p.append("fontStyle", "spacingPercent"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().spacingPercent(v));
            case "font-vertical-alignment" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "verticalAlignment"), v -> FontVerticalAlignment.of(v), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().verticalAlignment(v));
            case "font-outline-thickness" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "outlineThickness"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().outlineThickness(v));
            case "font-outline-color" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "outlineColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().outlineColor(v));
            case "font-outline-opacity" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "outlineOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().outlineOpacity(v));
            case "font-shadow-blur-radius" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "shadow", "blurRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().shadow().blurRadius(v));
            case "font-shadow-color" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "shadow", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().shadow().color(v));
            case "font-shadow-opacity" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "shadow", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().shadow().opacity(v));
            case "font-shadow-stack-count" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "shadow", "stackCount"), v -> parseUnsignedInteger(v, 1, 100), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().shadow().stackCount(v));
            case "font-shadow-horizontal-offset" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "shadow", "horizontalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().shadow().horizontalOffset(v));
            case "font-shadow-vertical-offset" -> ModePropertyHandler.of(p.append("fontStyle", "defaultFontStyle", "shadow", "verticalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).decoration(index).fontStyle().defaultFontStyle().shadow().verticalOffset(v));
            // @formatter:on
            default -> null;
        };
    }

    private static ModePropertyHandler hintHandler(
            ModePropertyPath prefix,
            HintMeshConfigurationBuilder hintMeshBuilder,
            ScreenFilter screenFilter,
            String key,
            Map<String, KeyAlias> keyAliases, KeyResolver keyResolver,
            Set<String> positionHistoryNames, Set<String> patternNames,
            Map<String, GradientColor> colorAliases) {
        ModePropertyHandler decorationHandler = decorationHandler(prefix, hintMeshBuilder,
                screenFilter, key, keyAliases, keyResolver, colorAliases);
        if (decorationHandler != null)
            return decorationHandler;
        return switch (key) {
            // @formatter:off
            // Top-level properties
            case "enabled" -> ModePropertyHandler.of(prefix.append("enabled"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.enabled(v));
            case "visible" -> ModePropertyHandler.of(prefix.append("visible"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.visible(v));
            case "exclude-from-capture" -> ModePropertyHandler.of(prefix.append("excludeFromCapture"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.excludeFromCapture(v));
            case "saved-hints" -> ModePropertyHandler.of(prefix.append("savedPositionHistory"), v -> positionHistoryName("overlay.saved-hints", v, positionHistoryNames), v -> hintMeshBuilder.savedPositionHistory(v));
            case "eat-unused-selection-keys" -> ModePropertyHandler.of(prefix.append("eatUnusedSelectionKeys"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.eatUnusedSelectionKeys(v));
            case "match-pattern" -> ModePropertyHandler.of(prefix.append("matchPattern"), v -> patternName("overlay.match-pattern", v, patternNames), v -> hintMeshBuilder.matchPattern(v));
            case "filter" -> ModePropertyHandler.of(prefix.append("filter"), v -> HintFilter.fromString(v), v -> hintMeshBuilder.filter(v));
            case "cycle-wrap-enabled" -> ModePropertyHandler.of(prefix.append("cycleWrapEnabled"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.cycleWrapEnabled(v));
            case "buffer-key-events-until-scan" -> ModePropertyHandler.of(prefix.append("bufferKeyEventsUntilScan"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.bufferKeyEventsUntilScan(v));
            case "range-enabled" -> ModePropertyHandler.of(prefix.append("rangeEnabled"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.rangeEnabled(v));
            case "range-unit" -> ModePropertyHandler.of(prefix.append("rangeUnit"), v -> parseRangeUnit("overlay.range-unit", v), v -> hintMeshBuilder.rangeUnit(v));
            case "range-rectangle-enabled" -> ModePropertyHandler.of(prefix.append("rangeRectangleEnabled"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.rangeRectangleEnabled(v));
            case "range-end-included" -> ModePropertyHandler.of(prefix.append("rangeEndIncluded"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.rangeEndIncluded(v));
            case "indent-character" -> ModePropertyHandler.of(prefix.append("indent", "character"), v -> IndentCharacter.fromString(v), v -> hintMeshBuilder.indent().character(v));
            case "indent-length" -> ModePropertyHandler.of(prefix.append("indent", "length"), v -> parseUnsignedInteger(v, 1, 100), v -> hintMeshBuilder.indent().length(v));
            case "text-width" -> ModePropertyHandler.of(prefix.append("textWidth"), v -> parseUnsignedInteger(v, 1, 1000), v -> hintMeshBuilder.textWidth(v));
            case "sort-key" -> ModePropertyHandler.of(prefix.append("sort", "key"), v -> SortKey.fromString(v), v -> hintMeshBuilder.sort().key(v));
            case "sort-case" -> ModePropertyHandler.of(prefix.append("sort", "matchCase"), v -> parseSortCase(v), v -> hintMeshBuilder.sort().matchCase(v));
            case "sort-unique" -> ModePropertyHandler.of(prefix.append("sort", "unique"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.sort().unique(v));
            case "sort-order" -> ModePropertyHandler.of(prefix.append("sort", "order"), v -> SortOrder.fromString(v), v -> hintMeshBuilder.sort().order(v));
            case "z" -> ModePropertyHandler.of(prefix.append("z"), v -> Integer.parseInt(v), v -> hintMeshBuilder.z(v));
            case "type" -> ModePropertyHandler.of(prefix.append("type"), v -> {
                HintMeshType.HintMeshTypeType typeType =
                        parseHintMeshTypeType("overlay.type", v, positionHistoryNames);
                return new HintMeshType.TypeChange(typeType,
                        typeType == HintMeshType.HintMeshTypeType.POSITION_HISTORY ? v : null);
            }, typeChange -> {
                hintMeshBuilder.type().type(typeChange.type());
                if (typeChange.positionHistoryName() != null)
                    hintMeshBuilder.type().positionHistoryName(typeChange.positionHistoryName());
            });
            case "ui-order" -> ModePropertyHandler.of(prefix.append("type", "order"), v -> parseUiHintOrder("overlay.ui-order", v), v -> hintMeshBuilder.type().uiOrder(v));
            case "label-length" -> ModePropertyHandler.of(prefix.append("type", "labelLength"), v -> parseLabelLength("overlay.label-length", v), v -> hintMeshBuilder.type().labelLength(v));
            case "same-key-labels-first" -> ModePropertyHandler.of(prefix.append("type", "sameKeyLabelsFirst"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.type().sameKeyLabelsFirst(v));
            case "vision-density" -> ModePropertyHandler.of(prefix.append("type", "density"), v -> parseUnsignedInteger(v, 1, Vision.densities), v -> hintMeshBuilder.type().visionDensity(v));
            case "vision-min-size" -> ModePropertyHandler.of(prefix.append("type", "minSize"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.type().visionMinSize(v));
            case "ocr-unit" -> ModePropertyHandler.of(prefix.append("type", "unit"), v -> parseOcrUnit("overlay.ocr-unit", v), v -> hintMeshBuilder.type().ocrUnit(v));
            case "box-center" -> ModePropertyHandler.of(prefix.append("type", "boxCenter"), v -> parseBoxCenter("overlay.box-center", v), v -> hintMeshBuilder.type().boxCenter(v));
            case "ocr-language" -> ModePropertyHandler.of(prefix.append("type", "language"), v -> parseOcrLanguage("overlay.ocr-language", v), v -> hintMeshBuilder.type().ocrLanguage(v));
            case "ocr-engine" -> ModePropertyHandler.of(prefix.append("type", "engine"), v -> parseOcrEngine("overlay.ocr-engine", v), v -> hintMeshBuilder.type().ocrEngine(v));
            // Area = size + center. Mutations set the record component directly
            // (the mutator keeps the sibling component), so no Function is needed.
            case "area" -> ModePropertyHandler.of(prefix.append("type", "area", "size", "source"), v -> parseOverlayAreaSizeSource("overlay.area", v), v -> hintMeshBuilder.type().area().source(v));
            case "area-width-percent" -> ModePropertyHandler.of(prefix.append("type", "area", "size", "widthPercent"), v -> parseNonZeroPercent(v, 100), v -> hintMeshBuilder.type().area().widthPercent(v));
            case "area-height-percent" -> ModePropertyHandler.of(prefix.append("type", "area", "size", "heightPercent"), v -> parseNonZeroPercent(v, 100), v -> hintMeshBuilder.type().area().heightPercent(v));
            case "area-top-inset" -> ModePropertyHandler.of(prefix.append("type", "area", "size", "topInset"), v -> parseDouble(v, true, -10_000, 10_000), v -> hintMeshBuilder.type().area().topInset(v));
            case "area-bottom-inset" -> ModePropertyHandler.of(prefix.append("type", "area", "size", "bottomInset"), v -> parseDouble(v, true, -10_000, 10_000), v -> hintMeshBuilder.type().area().bottomInset(v));
            case "area-left-inset" -> ModePropertyHandler.of(prefix.append("type", "area", "size", "leftInset"), v -> parseDouble(v, true, -10_000, 10_000), v -> hintMeshBuilder.type().area().leftInset(v));
            case "area-right-inset" -> ModePropertyHandler.of(prefix.append("type", "area", "size", "rightInset"), v -> parseDouble(v, true, -10_000, 10_000), v -> hintMeshBuilder.type().area().rightInset(v));
            case "area-center" -> ModePropertyHandler.of(prefix.append("type", "area", "center"), v -> parseAreaCenter("overlay.area-center", v), v -> hintMeshBuilder.type().area().center(v));
            // Grid layout properties (screen-filtered)
            case "grid-max-row-count" -> ModePropertyHandler.of(prefix.append("type", "gridShapeByFilter", "maxRowCount"), v -> parseUnsignedInteger(v, 1, 200), v -> hintMeshBuilder.type().gridShape(screenFilter).maxRowCount(v));
            case "grid-max-column-count" -> ModePropertyHandler.of(prefix.append("type", "gridShapeByFilter", "maxColumnCount"), v -> parseUnsignedInteger(v, 1, 200), v -> hintMeshBuilder.type().gridShape(screenFilter).maxColumnCount(v));
            case "grid-cell-width" -> ModePropertyHandler.of(prefix.append("type", "gridShapeByFilter", "cellSizing", "cellWidth"), v -> parseDouble(v, false, 0, 10_000), v -> hintMeshBuilder.type().gridShape(screenFilter).cellWidth(v));
            case "grid-cell-height" -> ModePropertyHandler.of(prefix.append("type", "gridShapeByFilter", "cellSizing", "cellHeight"), v -> parseDouble(v, false, 0, 10_000), v -> hintMeshBuilder.type().gridShape(screenFilter).cellHeight(v));
            case "grid-cell-sizing" -> ModePropertyHandler.of(prefix.append("type", "gridShapeByFilter", "cellSizing", "type"), v -> parseHintCellSizingType("overlay.grid-cell-sizing", v), v -> hintMeshBuilder.type().gridShape(screenFilter).cellSizingType(v));
            case "group-row-count" -> ModePropertyHandler.of(prefix.append("type", "gridShapeByFilter", "groupRowCount"), v -> parseUnsignedInteger(v, 1, 1_000_000_000), v -> hintMeshBuilder.type().gridShape(screenFilter).groupRowCount(v));
            case "group-column-count" -> ModePropertyHandler.of(prefix.append("type", "gridShapeByFilter", "groupColumnCount"), v -> parseUnsignedInteger(v, 1, 1_000_000_000), v -> hintMeshBuilder.type().gridShape(screenFilter).groupColumnCount(v));
            case "grid-order" -> ModePropertyHandler.of(prefix.append("type", "gridShapeByFilter", "order"), v -> parseHintGridOrder("overlay.grid-order", v), v -> hintMeshBuilder.type().gridShape(screenFilter).order(v));
            // Key properties (screen-filtered)
            case "selection-keys" -> ModePropertyHandler.of(prefix.append("keysByFilter", "selectionKeys"), v -> parseHintKeys(v, keyAliases, keyResolver), v -> hintMeshBuilder.keys(screenFilter).selectionKeys(v));
            case "row-key-offset" -> ModePropertyHandler.of(prefix.append("keysByFilter", "rowKeyOffset"), v -> parseUnsignedInteger(v, 0, 1_000), v -> hintMeshBuilder.keys(screenFilter).rowKeyOffset(v));
            // Style: main font
            case "font-name" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "name"), v -> v, v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().name(v));
            case "font-weight" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "weight"), v -> FontWeight.of(v), v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().weight(v));
            case "font-size" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "size"), v -> parseDouble(v, false, 0, 1000), v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().size(v));
            case "font-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().color(v));
            case "font-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().opacity(v));
            case "font-spacing-percent" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "spacingPercent"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).fontStyle().spacingPercent(v));
            case "font-vertical-alignment" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "verticalAlignment"), v -> FontVerticalAlignment.of(v), v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().verticalAlignment(v));
            case "font-outline-thickness" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "outlineThickness"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().outlineThickness(v));
            case "font-outline-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "outlineColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().outlineColor(v));
            case "font-outline-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "outlineOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().outlineOpacity(v));
            case "font-shadow-blur-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "shadow", "blurRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().shadow().blurRadius(v));
            case "font-shadow-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "shadow", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().shadow().color(v));
            case "font-shadow-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "shadow", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().shadow().opacity(v));
            case "font-shadow-stack-count" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "shadow", "stackCount"), v -> parseUnsignedInteger(v, 1, 100), v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().shadow().stackCount(v));
            case "font-shadow-horizontal-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "shadow", "horizontalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().shadow().horizontalOffset(v));
            case "font-shadow-vertical-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "defaultFontStyle", "shadow", "verticalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).fontStyle().defaultFontStyle().shadow().verticalOffset(v));
            // Style: selected font
            case "selected-font-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "selectedFontStyle", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).fontStyle().selectedFontStyle().color(v));
            case "selected-font-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "selectedFontStyle", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).fontStyle().selectedFontStyle().opacity(v));
            case "selected-font-name" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "selectedFontStyle", "name"), v -> v, v -> hintMeshBuilder.style(screenFilter).fontStyle().selectedFontStyle().name(v));
            case "selected-font-weight" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "selectedFontStyle", "weight"), v -> FontWeight.of(v), v -> hintMeshBuilder.style(screenFilter).fontStyle().selectedFontStyle().weight(v));
            case "selected-font-size" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "selectedFontStyle", "size"), v -> parseDouble(v, false, 0, 1000), v -> hintMeshBuilder.style(screenFilter).fontStyle().selectedFontStyle().size(v));
            case "selected-font-outline-thickness" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "selectedFontStyle", "outlineThickness"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).fontStyle().selectedFontStyle().outlineThickness(v));
            case "selected-font-outline-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "selectedFontStyle", "outlineColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).fontStyle().selectedFontStyle().outlineColor(v));
            case "selected-font-outline-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "selectedFontStyle", "outlineOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).fontStyle().selectedFontStyle().outlineOpacity(v));
            case "selected-font-shadow-blur-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "selectedFontStyle", "shadow", "blurRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).fontStyle().selectedFontStyle().shadow().blurRadius(v));
            case "selected-font-shadow-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "selectedFontStyle", "shadow", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).fontStyle().selectedFontStyle().shadow().color(v));
            case "selected-font-shadow-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "selectedFontStyle", "shadow", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).fontStyle().selectedFontStyle().shadow().opacity(v));
            case "selected-font-shadow-stack-count" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "selectedFontStyle", "shadow", "stackCount"), v -> parseUnsignedInteger(v, 1, 100), v -> hintMeshBuilder.style(screenFilter).fontStyle().selectedFontStyle().shadow().stackCount(v));
            case "selected-font-shadow-horizontal-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "selectedFontStyle", "shadow", "horizontalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).fontStyle().selectedFontStyle().shadow().horizontalOffset(v));
            case "selected-font-shadow-vertical-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "selectedFontStyle", "shadow", "verticalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).fontStyle().selectedFontStyle().shadow().verticalOffset(v));
            // Style: focused font
            case "focused-font-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "focusedFontStyle", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).fontStyle().focusedFontStyle().color(v));
            case "focused-font-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "focusedFontStyle", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).fontStyle().focusedFontStyle().opacity(v));
            case "focused-font-name" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "focusedFontStyle", "name"), v -> v, v -> hintMeshBuilder.style(screenFilter).fontStyle().focusedFontStyle().name(v));
            case "focused-font-weight" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "focusedFontStyle", "weight"), v -> FontWeight.of(v), v -> hintMeshBuilder.style(screenFilter).fontStyle().focusedFontStyle().weight(v));
            case "focused-font-size" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "focusedFontStyle", "size"), v -> parseDouble(v, false, 0, 1000), v -> hintMeshBuilder.style(screenFilter).fontStyle().focusedFontStyle().size(v));
            case "focused-font-outline-thickness" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "focusedFontStyle", "outlineThickness"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).fontStyle().focusedFontStyle().outlineThickness(v));
            case "focused-font-outline-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "focusedFontStyle", "outlineColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).fontStyle().focusedFontStyle().outlineColor(v));
            case "focused-font-outline-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "focusedFontStyle", "outlineOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).fontStyle().focusedFontStyle().outlineOpacity(v));
            case "focused-font-shadow-blur-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "focusedFontStyle", "shadow", "blurRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).fontStyle().focusedFontStyle().shadow().blurRadius(v));
            case "focused-font-shadow-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "focusedFontStyle", "shadow", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).fontStyle().focusedFontStyle().shadow().color(v));
            case "focused-font-shadow-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "focusedFontStyle", "shadow", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).fontStyle().focusedFontStyle().shadow().opacity(v));
            case "focused-font-shadow-stack-count" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "focusedFontStyle", "shadow", "stackCount"), v -> parseUnsignedInteger(v, 1, 100), v -> hintMeshBuilder.style(screenFilter).fontStyle().focusedFontStyle().shadow().stackCount(v));
            case "focused-font-shadow-horizontal-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "focusedFontStyle", "shadow", "horizontalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).fontStyle().focusedFontStyle().shadow().horizontalOffset(v));
            case "focused-font-shadow-vertical-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "focusedFontStyle", "shadow", "verticalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).fontStyle().focusedFontStyle().shadow().verticalOffset(v));
            // Style: saved font
            case "saved-font-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "savedFontStyle", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).fontStyle().savedFontStyle().color(v));
            case "saved-font-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "savedFontStyle", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).fontStyle().savedFontStyle().opacity(v));
            case "saved-font-name" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "savedFontStyle", "name"), v -> v, v -> hintMeshBuilder.style(screenFilter).fontStyle().savedFontStyle().name(v));
            case "saved-font-weight" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "savedFontStyle", "weight"), v -> FontWeight.of(v), v -> hintMeshBuilder.style(screenFilter).fontStyle().savedFontStyle().weight(v));
            case "saved-font-size" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "savedFontStyle", "size"), v -> parseDouble(v, false, 0, 1000), v -> hintMeshBuilder.style(screenFilter).fontStyle().savedFontStyle().size(v));
            case "saved-font-outline-thickness" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "savedFontStyle", "outlineThickness"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).fontStyle().savedFontStyle().outlineThickness(v));
            case "saved-font-outline-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "savedFontStyle", "outlineColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).fontStyle().savedFontStyle().outlineColor(v));
            case "saved-font-outline-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "savedFontStyle", "outlineOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).fontStyle().savedFontStyle().outlineOpacity(v));
            case "saved-font-shadow-blur-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "savedFontStyle", "shadow", "blurRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).fontStyle().savedFontStyle().shadow().blurRadius(v));
            case "saved-font-shadow-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "savedFontStyle", "shadow", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).fontStyle().savedFontStyle().shadow().color(v));
            case "saved-font-shadow-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "savedFontStyle", "shadow", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).fontStyle().savedFontStyle().shadow().opacity(v));
            case "saved-font-shadow-stack-count" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "savedFontStyle", "shadow", "stackCount"), v -> parseUnsignedInteger(v, 1, 100), v -> hintMeshBuilder.style(screenFilter).fontStyle().savedFontStyle().shadow().stackCount(v));
            case "saved-font-shadow-horizontal-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "savedFontStyle", "shadow", "horizontalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).fontStyle().savedFontStyle().shadow().horizontalOffset(v));
            case "saved-font-shadow-vertical-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fontStyle", "savedFontStyle", "shadow", "verticalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).fontStyle().savedFontStyle().shadow().verticalOffset(v));
            // Style: prefix font
            case "prefix-in-background" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixInBackground"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.style(screenFilter).prefixInBackground(v));
            case "prefix-font-name" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "name"), v -> v, v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().name(v));
            case "prefix-font-weight" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "weight"), v -> FontWeight.of(v), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().weight(v));
            case "prefix-font-size" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "size"), v -> parseDouble(v, false, 0, 1000), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().size(v));
            case "prefix-font-spacing-percent" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "spacingPercent"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().spacingPercent(v));
            case "prefix-font-vertical-alignment" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "verticalAlignment"), v -> FontVerticalAlignment.of(v), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().verticalAlignment(v));
            case "prefix-font-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().color(v));
            case "prefix-font-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().opacity(v));
            case "prefix-font-outline-thickness" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "outlineThickness"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().outlineThickness(v));
            case "prefix-font-outline-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "outlineColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().outlineColor(v));
            case "prefix-font-outline-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "outlineOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().outlineOpacity(v));
            case "prefix-font-shadow-blur-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "shadow", "blurRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().shadow().blurRadius(v));
            case "prefix-font-shadow-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "shadow", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().shadow().color(v));
            case "prefix-font-shadow-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "shadow", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().shadow().opacity(v));
            case "prefix-font-shadow-stack-count" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "shadow", "stackCount"), v -> parseUnsignedInteger(v, 1, 100), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().shadow().stackCount(v));
            case "prefix-font-shadow-horizontal-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "shadow", "horizontalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().shadow().horizontalOffset(v));
            case "prefix-font-shadow-vertical-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "defaultFontStyle", "shadow", "verticalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().defaultFontStyle().shadow().verticalOffset(v));
            // Style: prefix selected font
            case "prefix-selected-font-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "selectedFontStyle", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().selectedFontStyle().color(v));
            case "prefix-selected-font-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "selectedFontStyle", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().selectedFontStyle().opacity(v));
            case "prefix-selected-font-name" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "selectedFontStyle", "name"), v -> v, v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().selectedFontStyle().name(v));
            case "prefix-selected-font-weight" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "selectedFontStyle", "weight"), v -> FontWeight.of(v), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().selectedFontStyle().weight(v));
            case "prefix-selected-font-size" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "selectedFontStyle", "size"), v -> parseDouble(v, false, 0, 1000), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().selectedFontStyle().size(v));
            case "prefix-selected-font-outline-thickness" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "selectedFontStyle", "outlineThickness"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().selectedFontStyle().outlineThickness(v));
            case "prefix-selected-font-outline-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "selectedFontStyle", "outlineColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().selectedFontStyle().outlineColor(v));
            case "prefix-selected-font-outline-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "selectedFontStyle", "outlineOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().selectedFontStyle().outlineOpacity(v));
            case "prefix-selected-font-shadow-blur-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "selectedFontStyle", "shadow", "blurRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().selectedFontStyle().shadow().blurRadius(v));
            case "prefix-selected-font-shadow-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "selectedFontStyle", "shadow", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().selectedFontStyle().shadow().color(v));
            case "prefix-selected-font-shadow-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "selectedFontStyle", "shadow", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().selectedFontStyle().shadow().opacity(v));
            case "prefix-selected-font-shadow-stack-count" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "selectedFontStyle", "shadow", "stackCount"), v -> parseUnsignedInteger(v, 1, 100), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().selectedFontStyle().shadow().stackCount(v));
            case "prefix-selected-font-shadow-horizontal-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "selectedFontStyle", "shadow", "horizontalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().selectedFontStyle().shadow().horizontalOffset(v));
            case "prefix-selected-font-shadow-vertical-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "selectedFontStyle", "shadow", "verticalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().selectedFontStyle().shadow().verticalOffset(v));
            // Style: prefix focused font
            case "prefix-focused-font-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "focusedFontStyle", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().focusedFontStyle().color(v));
            case "prefix-focused-font-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "focusedFontStyle", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().focusedFontStyle().opacity(v));
            case "prefix-focused-font-name" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "focusedFontStyle", "name"), v -> v, v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().focusedFontStyle().name(v));
            case "prefix-focused-font-weight" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "focusedFontStyle", "weight"), v -> FontWeight.of(v), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().focusedFontStyle().weight(v));
            case "prefix-focused-font-size" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "focusedFontStyle", "size"), v -> parseDouble(v, false, 0, 1000), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().focusedFontStyle().size(v));
            case "prefix-focused-font-outline-thickness" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "focusedFontStyle", "outlineThickness"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().focusedFontStyle().outlineThickness(v));
            case "prefix-focused-font-outline-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "focusedFontStyle", "outlineColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().focusedFontStyle().outlineColor(v));
            case "prefix-focused-font-outline-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "focusedFontStyle", "outlineOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().focusedFontStyle().outlineOpacity(v));
            case "prefix-focused-font-shadow-blur-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "focusedFontStyle", "shadow", "blurRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().focusedFontStyle().shadow().blurRadius(v));
            case "prefix-focused-font-shadow-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "focusedFontStyle", "shadow", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().focusedFontStyle().shadow().color(v));
            case "prefix-focused-font-shadow-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "focusedFontStyle", "shadow", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().focusedFontStyle().shadow().opacity(v));
            case "prefix-focused-font-shadow-stack-count" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "focusedFontStyle", "shadow", "stackCount"), v -> parseUnsignedInteger(v, 1, 100), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().focusedFontStyle().shadow().stackCount(v));
            case "prefix-focused-font-shadow-horizontal-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "focusedFontStyle", "shadow", "horizontalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().focusedFontStyle().shadow().horizontalOffset(v));
            case "prefix-focused-font-shadow-vertical-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "prefixFontStyle", "focusedFontStyle", "shadow", "verticalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).prefixFontStyle().focusedFontStyle().shadow().verticalOffset(v));
            // Style: box
            case "box-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxColor"), v -> GradientColor.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).boxColor(v));
            case "box-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).boxOpacity(v));
            case "box-border-thickness" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxBorderThickness"), v -> parseDouble(v, true, 0, 10_000), v -> hintMeshBuilder.style(screenFilter).boxBorderThickness(v));
            case "box-border-length" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxBorderLength"), v -> parseDouble(v, true, 0, 10_000), v -> hintMeshBuilder.style(screenFilter).boxBorderLength(v));
            case "box-border-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxBorderColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).boxBorderColor(v));
            case "box-border-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxBorderOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).boxBorderOpacity(v));
            case "box-border-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxBorderRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).boxBorderRadius(v));
            case "box-framed" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxFramed"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.style(screenFilter).boxFramed(v));
            case "box-shadow-blur-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxShadow", "blurRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).boxShadow().blurRadius(v));
            case "box-shadow-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxShadow", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).boxShadow().color(v));
            case "box-shadow-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxShadow", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).boxShadow().opacity(v));
            case "box-shadow-stack-count" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxShadow", "stackCount"), v -> parseUnsignedInteger(v, 1, 100), v -> hintMeshBuilder.style(screenFilter).boxShadow().stackCount(v));
            case "box-shadow-horizontal-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxShadow", "horizontalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).boxShadow().horizontalOffset(v));
            case "box-shadow-vertical-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxShadow", "verticalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).boxShadow().verticalOffset(v));
            // Style: group box
            case "group-box-enabled" -> ModePropertyHandler.of(prefix.append("styleByFilter", "groupBoxEnabled"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.style(screenFilter).groupBoxEnabled(v));
            case "group-box-border-thickness" -> ModePropertyHandler.of(prefix.append("styleByFilter", "groupBoxBorderThickness"), v -> parseDouble(v, true, 0, 10_000), v -> { if (hintMeshBuilder.style(screenFilter).groupBoxEnabled() == null) hintMeshBuilder.style(screenFilter).groupBoxEnabled(true); hintMeshBuilder.style(screenFilter).groupBoxBorderThickness(v); });
            case "group-box-border-length" -> ModePropertyHandler.of(prefix.append("styleByFilter", "groupBoxBorderLength"), v -> parseDouble(v, true, 0, 10_000), v -> { if (hintMeshBuilder.style(screenFilter).groupBoxEnabled() == null) hintMeshBuilder.style(screenFilter).groupBoxEnabled(true); hintMeshBuilder.style(screenFilter).groupBoxBorderLength(v); });
            case "group-box-border-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "groupBoxBorderColor"), v -> Color.parse(v, colorAliases), v -> { if (hintMeshBuilder.style(screenFilter).groupBoxEnabled() == null) hintMeshBuilder.style(screenFilter).groupBoxEnabled(true); hintMeshBuilder.style(screenFilter).groupBoxBorderColor(v); });
            case "group-box-border-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "groupBoxBorderOpacity"), v -> parseDouble(v, true, 0, 1), v -> { if (hintMeshBuilder.style(screenFilter).groupBoxEnabled() == null) hintMeshBuilder.style(screenFilter).groupBoxEnabled(true); hintMeshBuilder.style(screenFilter).groupBoxBorderOpacity(v); });
            case "group-box-framed" -> ModePropertyHandler.of(prefix.append("styleByFilter", "groupBoxFramed"), v -> Boolean.parseBoolean(v), v -> { if (hintMeshBuilder.style(screenFilter).groupBoxEnabled() == null) hintMeshBuilder.style(screenFilter).groupBoxEnabled(true); hintMeshBuilder.style(screenFilter).groupBoxFramed(v); });
            // Style: element box
            case "ui-element-box-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "color"), v -> GradientColor.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).uiElementBox().color(v));
            case "ui-element-box-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).uiElementBox().opacity(v));
            case "ui-element-box-border-thickness" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "borderThickness"), v -> parseDouble(v, true, 0, 10_000), v -> hintMeshBuilder.style(screenFilter).uiElementBox().borderThickness(v));
            case "ui-element-box-border-length" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "borderLength"), v -> parseDouble(v, true, 0, 10_000), v -> hintMeshBuilder.style(screenFilter).uiElementBox().borderLength(v));
            case "ui-element-box-border-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "borderColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).uiElementBox().borderColor(v));
            case "ui-element-box-border-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "borderOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).uiElementBox().borderOpacity(v));
            case "saved-box-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "savedBoxColor"), v -> GradientColor.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).savedBoxColor(v));
            case "saved-box-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "savedBoxOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).savedBoxOpacity(v));
            case "saved-box-border-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "savedBoxBorderColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).savedBoxBorderColor(v));
            case "saved-box-border-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "savedBoxBorderOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).savedBoxBorderOpacity(v));
            case "saved-ui-element-box-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "savedUiElementBoxColor"), v -> GradientColor.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).savedUiElementBoxColor(v));
            case "saved-ui-element-box-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "savedUiElementBoxOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).savedUiElementBoxOpacity(v));
            case "saved-ui-element-box-border-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "savedUiElementBoxBorderColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).savedUiElementBoxBorderColor(v));
            case "saved-ui-element-box-border-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "savedUiElementBoxBorderOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).savedUiElementBoxBorderOpacity(v));
            case "ui-element-box-border-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "borderRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).uiElementBox().borderRadius(v));
            case "ui-element-box-horizontal-padding" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "horizontalPadding"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).uiElementBox().horizontalPadding(v));
            case "ui-element-box-vertical-padding" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "verticalPadding"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).uiElementBox().verticalPadding(v));
            case "ui-element-box-shadow-blur-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "shadow", "blurRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).uiElementBox().shadow().blurRadius(v));
            case "ui-element-box-shadow-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "shadow", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).uiElementBox().shadow().color(v));
            case "ui-element-box-shadow-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "shadow", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).uiElementBox().shadow().opacity(v));
            case "ui-element-box-shadow-stack-count" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "shadow", "stackCount"), v -> parseUnsignedInteger(v, 1, 100), v -> hintMeshBuilder.style(screenFilter).uiElementBox().shadow().stackCount(v));
            case "ui-element-box-shadow-horizontal-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "shadow", "horizontalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).uiElementBox().shadow().horizontalOffset(v));
            case "ui-element-box-shadow-vertical-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "uiElementBox", "shadow", "verticalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).uiElementBox().shadow().verticalOffset(v));
            // Style: hotspot box and hotspot line
            case "hotspot-box-width" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotBoxWidth"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).hotspotBoxWidth(v));
            case "hotspot-box-height" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotBoxHeight"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).hotspotBoxHeight(v));
            case "hotspot-box-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotBoxColor"), v -> GradientColor.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).hotspotBoxColor(v));
            case "hotspot-box-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotBoxOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).hotspotBoxOpacity(v));
            case "hotspot-box-border-thickness" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotBoxBorderThickness"), v -> parseDouble(v, true, 0, 10_000), v -> hintMeshBuilder.style(screenFilter).hotspotBoxBorderThickness(v));
            case "hotspot-box-border-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotBoxBorderColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).hotspotBoxBorderColor(v));
            case "hotspot-box-border-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotBoxBorderOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).hotspotBoxBorderOpacity(v));
            case "hotspot-box-border-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotBoxBorderRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).hotspotBoxBorderRadius(v));
            case "hotspot-box-shadow-blur-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotBoxShadow", "blurRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).hotspotBoxShadow().blurRadius(v));
            case "hotspot-box-shadow-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotBoxShadow", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).hotspotBoxShadow().color(v));
            case "hotspot-box-shadow-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotBoxShadow", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).hotspotBoxShadow().opacity(v));
            case "hotspot-box-shadow-stack-count" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotBoxShadow", "stackCount"), v -> parseUnsignedInteger(v, 1, 100), v -> hintMeshBuilder.style(screenFilter).hotspotBoxShadow().stackCount(v));
            case "hotspot-box-shadow-horizontal-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotBoxShadow", "horizontalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).hotspotBoxShadow().horizontalOffset(v));
            case "hotspot-box-shadow-vertical-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotBoxShadow", "verticalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).hotspotBoxShadow().verticalOffset(v));
            case "hotspot-line-thickness" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotLineThickness"), v -> parseDouble(v, true, 0, 10_000), v -> hintMeshBuilder.style(screenFilter).hotspotLineThickness(v));
            case "hotspot-line-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotLineColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).hotspotLineColor(v));
            case "hotspot-line-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotLineOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).hotspotLineOpacity(v));
            case "hotspot-line-shadow-blur-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotLineShadow", "blurRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).hotspotLineShadow().blurRadius(v));
            case "hotspot-line-shadow-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotLineShadow", "color"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).hotspotLineShadow().color(v));
            case "hotspot-line-shadow-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotLineShadow", "opacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).hotspotLineShadow().opacity(v));
            case "hotspot-line-shadow-stack-count" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotLineShadow", "stackCount"), v -> parseUnsignedInteger(v, 1, 100), v -> hintMeshBuilder.style(screenFilter).hotspotLineShadow().stackCount(v));
            case "hotspot-line-shadow-horizontal-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotLineShadow", "horizontalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).hotspotLineShadow().horizontalOffset(v));
            case "hotspot-line-shadow-vertical-offset" -> ModePropertyHandler.of(prefix.append("styleByFilter", "hotspotLineShadow", "verticalOffset"), v -> parseDouble(v, true, -100, 100), v -> hintMeshBuilder.style(screenFilter).hotspotLineShadow().verticalOffset(v));
            case "saved-hotspot-box-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "savedHotspotBoxColor"), v -> GradientColor.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).savedHotspotBoxColor(v));
            case "saved-hotspot-box-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "savedHotspotBoxOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).savedHotspotBoxOpacity(v));
            case "saved-hotspot-box-border-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "savedHotspotBoxBorderColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).savedHotspotBoxBorderColor(v));
            case "saved-hotspot-box-border-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "savedHotspotBoxBorderOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).savedHotspotBoxBorderOpacity(v));
            // Style: box dimensions
            case "box-width-percent" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxWidthPercent"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).boxWidthPercent(v));
            case "box-height-percent" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxHeightPercent"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).boxHeightPercent(v));
            case "box-horizontal-padding" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxHorizontalPadding"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).boxHorizontalPadding(v));
            case "box-vertical-padding" -> ModePropertyHandler.of(prefix.append("styleByFilter", "boxVerticalPadding"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).boxVerticalPadding(v));
            case "label-override" -> ModePropertyHandler.of(prefix.append("styleByFilter", "labelOverride"), v -> parseKeyList(v, keyAliases, keyResolver), v -> hintMeshBuilder.style(screenFilter).labelOverride(v));
            case "label-case" -> ModePropertyHandler.of(prefix.append("styleByFilter", "labelCase"), v -> parseLabelCase("overlay.label-case", v), v -> hintMeshBuilder.style(screenFilter).labelCase(v));
            // Style: transitions & background
            case "transition-enabled" -> ModePropertyHandler.of(prefix.append("styleByFilter", "transition", "enabled"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.style(screenFilter).transition().enabled(v));
            case "transition-duration-millis" -> ModePropertyHandler.of(prefix.append("styleByFilter", "transition", "duration"), v -> parseDuration(v), v -> hintMeshBuilder.style(screenFilter).transition().duration(v));
            case "transition-easing" -> ModePropertyHandler.of(prefix.append("styleByFilter", "transition", "easing"), v -> parseEasing(v), v -> hintMeshBuilder.style(screenFilter).transition().easing(v));
            case "fade-enabled" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fade", "enabled"), v -> Boolean.parseBoolean(v), v -> hintMeshBuilder.style(screenFilter).fade().enabled(v));
            case "fade-duration-millis" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fade", "duration"), v -> parseDuration(v), v -> hintMeshBuilder.style(screenFilter).fade().duration(v));
            case "fade-easing" -> ModePropertyHandler.of(prefix.append("styleByFilter", "fade", "easing"), v -> parseEasing(v), v -> hintMeshBuilder.style(screenFilter).fade().easing(v));
            case "background-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "backgroundColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).backgroundColor(v));
            case "background-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "backgroundOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).backgroundOpacity(v));
            case "background-border-thickness" -> ModePropertyHandler.of(prefix.append("styleByFilter", "backgroundBorderThickness"), v -> parseDouble(v, true, 0, 10_000), v -> hintMeshBuilder.style(screenFilter).backgroundBorderThickness(v));
            case "background-border-color" -> ModePropertyHandler.of(prefix.append("styleByFilter", "backgroundBorderColor"), v -> Color.parse(v, colorAliases), v -> hintMeshBuilder.style(screenFilter).backgroundBorderColor(v));
            case "background-border-opacity" -> ModePropertyHandler.of(prefix.append("styleByFilter", "backgroundBorderOpacity"), v -> parseDouble(v, true, 0, 1), v -> hintMeshBuilder.style(screenFilter).backgroundBorderOpacity(v));
            case "background-border-radius" -> ModePropertyHandler.of(prefix.append("styleByFilter", "backgroundBorderRadius"), v -> parseDouble(v, true, 0, 1000), v -> hintMeshBuilder.style(screenFilter).backgroundBorderRadius(v));
            // @formatter:on
            default -> null;
        };
    }


    private record SplitComboProperty(String defaultValue,
                                         List<ComboPropertyValue> comboValues) {
        record ComboPropertyValue(String comboString, String remapString,
                                  String valueString) {}
    }

    /** A property whose value is resolved per screen: one value per screen filter. */
    private record ScreenFilterProperty(ScreenFilter screenFilter,
                                        Function<ScreenFilter, ModePropertyHandler> handlerByFilter,
                                        Map<String, Set<ScreenFilter>> aliasByName) {

        Consumer<String> setter(ScreenFilter screenFilter) {
            return handlerByFilter.apply(screenFilter).modeBuilderSetter();
        }
    }

    private record ScreenFiltersAndRemainingCombo(Set<ScreenFilter> screenFilters,
                                                  String remainingCombo) {
    }

    private static final Pattern comboPreconditionPattern =
            Pattern.compile("_\\{([^{}]+)\\}");

    /**
     * Takes the screen filters out of a combo's preconditions: they pick the screens the
     * value applies to, they are not conditions. A space means AND as it does between keys,
     * so two filters have to be alternatives ({@code |}): a screen is never both.
     */
    private static ScreenFiltersAndRemainingCombo extractScreenFilters(
            String comboString, String label,
            Map<String, Set<ScreenFilter>> aliasByName) {
        Set<ScreenFilter> screenFilters = new LinkedHashSet<>();
        StringBuilder remainingCombo = new StringBuilder();
        int appendBeginIndex = 0;
        Matcher matcher = comboPreconditionPattern.matcher(comboString);
        while (matcher.find()) {
            List<String> remainingTokens = new ArrayList<>();
            List<Set<ScreenFilter>> preconditionScreenFilters = new ArrayList<>();
            for (String token : matcher.group(1).strip().split("\\s+")) {
                Set<ScreenFilter> tokenScreenFilters =
                        screenFilters(token, aliasByName);
                if (tokenScreenFilters == null)
                    remainingTokens.add(token);
                else
                    preconditionScreenFilters.add(tokenScreenFilters);
            }
            if (preconditionScreenFilters.isEmpty())
                continue;
            long separatorCount = remainingTokens.stream().filter("|"::equals).count();
            boolean filtersOnly = separatorCount == remainingTokens.size();
            if (filtersOnly) {
                if (separatorCount != preconditionScreenFilters.size() - 1)
                    throw screenFiltersCannotBeSatisfied(label, comboString);
                remainingTokens.clear();
            }
            else if (preconditionScreenFilters.size() > 1 || separatorCount != 0)
                throw screenFiltersCannotBeSatisfied(label, comboString);
            preconditionScreenFilters.forEach(screenFilters::addAll);
            remainingCombo.append(comboString, appendBeginIndex, matcher.start());
            if (!remainingTokens.isEmpty())
                remainingCombo.append("_{")
                              .append(String.join(" ", remainingTokens))
                              .append('}');
            appendBeginIndex = matcher.end();
        }
        remainingCombo.append(comboString, appendBeginIndex, comboString.length());
        return new ScreenFiltersAndRemainingCombo(screenFilters,
                remainingCombo.toString().strip());
    }

    private static IllegalArgumentException screenFiltersCannotBeSatisfied(String label,
                                                                           String comboString) {
        return new IllegalArgumentException("[" + label + "] " + comboString +
                                           " can never be satisfied: a screen matches a single screen filter, so separate filters with | or give each of them its own branch");
    }

    /** Gives each filter's entry the property's default, unless a branch already valued it. */
    private static void writeDefaultToUnvaluedFilters(ScreenFilterProperty property,
                                                      Set<ScreenFilter> screenFilters,
                                                      Set<ScreenFilter> valuedScreenFilters,
                                                      String defaultValue) {
        for (ScreenFilter screenFilter : screenFilters)
            if (valuedScreenFilters.add(screenFilter))
                property.setter(screenFilter).accept(defaultValue);
    }

    /**
     * The filters one token of a {@code _{}} precondition stands for: a filter, an alias, or a
     * {@code *}-list of either. Null if the token is none of those.
     */
    private static Set<ScreenFilter> screenFilters(String token,
                                                   Map<String, Set<ScreenFilter>> aliasByName) {
        Set<ScreenFilter> screenFilters = new LinkedHashSet<>();
        for (String orToken : token.split("\\*")) {
            Set<ScreenFilter> aliasScreenFilters = aliasByName.get(orToken);
            if (aliasScreenFilters != null) {
                screenFilters.addAll(aliasScreenFilters);
                continue;
            }
            ScreenFilter screenFilter = ScreenFilter.of(orToken);
            if (screenFilter == null)
                return null;
            screenFilters.add(screenFilter);
        }
        return screenFilters;
    }

    /**
     * Splits a property value on top-level {@code |} (brace-depth-aware), then
     * classifies each segment as either a default value or a combo-triggered
     * value (contains {@code ->}).
     *
     * @return {@code null} if the value has no combo syntax.
     */
    private static SplitComboProperty splitComboProperties(String value) {
        int segmentBeginIndex = 0;
        int braceDepth = 0;
        List<String> segments = new ArrayList<>();
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '{')
                braceDepth++;
            else if (c == '}')
                braceDepth--;
            else if (c == '|' && braceDepth == 0) {
                segments.add(value.substring(segmentBeginIndex, i).strip());
                segmentBeginIndex = i + 1;
            }
        }
        segments.add(value.substring(segmentBeginIndex).strip());
        boolean hasComboProperty = segments.stream().anyMatch(s -> s.contains("->"));
        if (!hasComboProperty)
            return null;
        String defaultValue = null;
        List<SplitComboProperty.ComboPropertyValue> comboValues = new ArrayList<>();
        for (String segment : segments) {
            if (segment.contains("->")) {
                String[] parts = segment.split("\\s*->\\s*", 3);
                if (parts.length == 3)
                    comboValues.add(new SplitComboProperty.ComboPropertyValue(
                            parts[0].strip(), parts[1].strip(), parts[2].strip()));
                else
                    comboValues.add(new SplitComboProperty.ComboPropertyValue(
                            parts[0].strip(), null, parts[1].strip()));
            }
            else {
                if (defaultValue != null)
                    throw new IllegalArgumentException(
                            "Multiple default values in combo property: " + value);
                defaultValue = segment;
            }
        }
        return new SplitComboProperty(defaultValue, comboValues);
    }

    /**
     * Tries to parse {@code propertyValue} as a combo-triggered property.
     * If it contains {@code | ... -> ...} syntax, the default
     * value is passed to {@code modeBuilderSetter}, each combo produces
     * a {@link Command.MutateMode} in {@code mutateModeCommandMap}, and
     * {@code true} is returned. Otherwise returns {@code false} and the
     * caller should parse normally.
     */
    private static boolean tryParseComboProperty(
            String propertyValue,
            String modeName,
            ModePropertyPath propertyPath,
            Function<String, Object> valueParser,
            Consumer<String> modeBuilderSetter,
            Map<Combo, List<Command>> mutateModeCommandMap,
            Set<ModePropertyPath> setPropertyPaths,
            ComboMoveDuration defaultComboMoveDuration,
            Map<String, KeyAlias> keyAliases,
            Map<String, AppAlias> appAliases,
            KeyResolver keyResolver,
            Set<String> allVariableNames,
            ScreenFilterProperty screenFilterProperty) {
        setPropertyPaths.add(propertyPath);
        SplitComboProperty splitComboProperty = splitComboProperties(propertyValue);
        if (splitComboProperty == null)
            return false;
        String defaultValue = splitComboProperty.defaultValue();
        if (defaultValue != null && isTimeline(defaultValue))
            throw new IllegalArgumentException(
                    "Invalid default value " + defaultValue +
                    ": keyframes belong in a branch on an animation, like _{clickburstanimation} -> " +
                    defaultValue);
        if (defaultValue != null)
            modeBuilderSetter.accept(defaultValue);
        ScreenFilter screenFilter = screenFilterProperty == null ? null :
                screenFilterProperty.screenFilter();
        ModePropertyPath mutationPath =
                screenFilter != null &&
                !(screenFilter instanceof AnyScreenFilter) ?
                        propertyPath.withScreenFilter(screenFilter) :
                        propertyPath;
        String label = modeName + "." + String.join(".", propertyPath.fieldNames());
        Set<ScreenFilter> valuedScreenFilters = new HashSet<>();
        List<SplitComboProperty.ComboPropertyValue> comboValues = splitComboProperty.comboValues();
        for (int branchIndex = 0; branchIndex < comboValues.size(); branchIndex++) {
            SplitComboProperty.ComboPropertyValue comboPropertyValue = comboValues.get(branchIndex);
            String comboString = comboPropertyValue.comboString();
            List<ModePropertyPath> comboMutationPaths = List.of(mutationPath);
            // A hint mesh spans screens, so a filter picks the entries the value applies to.
            // Elsewhere, it stays in the combo string as the screen filter key it names.
            if (screenFilterProperty != null) {
                ScreenFiltersAndRemainingCombo screenFiltersAndRemainingCombo =
                        extractScreenFilters(comboString, label,
                                screenFilterProperty.aliasByName());
                Set<ScreenFilter> comboScreenFilters =
                        screenFiltersAndRemainingCombo.screenFilters();
                if (!comboScreenFilters.isEmpty()) {
                    comboString = screenFiltersAndRemainingCombo.remainingCombo();
                    if (comboString.isEmpty()) {
                        // The filters are the whole precondition: same as the property key suffix.
                        for (ScreenFilter comboScreenFilter : comboScreenFilters)
                            screenFilterProperty.setter(comboScreenFilter)
                                                .accept(comboPropertyValue.valueString());
                        valuedScreenFilters.addAll(comboScreenFilters);
                        continue;
                    }
                    // The entries have to exist for the mutation to find them, without
                    // overwriting what an earlier branch gave them.
                    if (defaultValue != null)
                        writeDefaultToUnvaluedFilters(screenFilterProperty,
                                comboScreenFilters, valuedScreenFilters, defaultValue);
                    comboMutationPaths = comboScreenFilters.stream()
                                                           .map(propertyPath::withScreenFilter)
                                                           .toList();
                }
            }
            List<Combo> combos = parseCombos(comboString, label,
                    defaultComboMoveDuration, keyAliases, appAliases, keyResolver,
                    allVariableNames);
            for (Combo combo : combos) {
                Object parsedValue;
                Set<String> aliasNames = combo.sequence().aliasNames();
                Set<String> negatedNames = combo.sequence().negatedNames();
                Set<String> unresolvedPlaceholders = new HashSet<>();
                Matcher placeholders = UnresolvedAliasComboPropertyValue.placeholderPattern
                        .matcher(comboPropertyValue.valueString());
                while (placeholders.find())
                    if (placeholders.group(1).isEmpty() ?
                            aliasNames.contains(placeholders.group(2)) :
                            negatedNames.contains(placeholders.group(2)))
                        unresolvedPlaceholders.add(placeholders.group());
                if (!unresolvedPlaceholders.isEmpty()) {
                    Map<String, AliasRemap<String>> remap =
                            comboPropertyValue.remapString() != null ?
                                    AliasRemap.stringValues(
                                            comboPropertyValue.remapString(),
                                            keyAliases, keyResolver,
                                            "mutation") :
                                    Map.of();
                    parsedValue = new UnresolvedAliasComboPropertyValue(
                            parseText(comboPropertyValue.valueString(), keyAliases,
                                    unresolvedPlaceholders), unresolvedPlaceholders, remap);
                }
                else if (isTimeline(comboPropertyValue.valueString())) {
                    for (ModePropertyPath comboMutationPath : comboMutationPaths)
                        if (!List.of("indicator", "hideCursor")
                                 .contains(comboMutationPath.fieldNames().getFirst()))
                            throw new IllegalArgumentException(
                                    "Invalid keyframes " + comboPropertyValue.valueString() +
                                    ": only indicator and hide-cursor properties have keyframes");
                    parsedValue = parseTimeline(comboPropertyValue.valueString(), combo,
                            valueParser, keyResolver);
                }
                else {
                    parsedValue = valueParser.apply(comboPropertyValue.valueString());
                }
                for (ModePropertyPath comboMutationPath : comboMutationPaths) {
                    Command command = new Command.MutateMode(modeName, comboMutationPath,
                            parsedValue, combo, branchIndex);
                    mutateModeCommandMap
                            .computeIfAbsent(combo, c -> new ArrayList<>())
                            .add(command);
                }
            }
        }
        return true;
    }


    private static int parseUnsignedInteger(String propertyValue, int min, int max) {
        int integer = Integer.parseUnsignedInt(propertyValue);
        if (integer < min)
            throw new IllegalArgumentException(
                    "Invalid property value " + integer + ": " +
                    " must be greater than or equal to " + min);
        if (integer > max)
            throw new IllegalArgumentException(
                    "Invalid property value in " + integer + ": " +
                    " must be less than or equal to " + max);
        return integer;
    }

    private static List<Point> parsePoints(String propertyValue) {
        List<Point> points = new ArrayList<>();
        for (String point : propertyValue.strip().split("\\s+")) {
            String[] coordinates = point.split(",");
            if (coordinates.length != 2)
                throw new IllegalArgumentException(
                        "Invalid point " + point + ": must be x,y, like 0,-10");
            points.add(new Point(Double.parseDouble(coordinates[0]),
                    Double.parseDouble(coordinates[1])));
        }
        if (points.size() < 3)
            throw new IllegalArgumentException(
                    "Invalid points " + propertyValue + ": a path needs at least 3 points");
        if (points.stream().map(Point::x).distinct().count() == 1 ||
            points.stream().map(Point::y).distinct().count() == 1)
            throw new IllegalArgumentException(
                    "Invalid points " + propertyValue + ": a path needs a width and a height");
        return List.copyOf(points);
    }

    private static double parseNonZeroPercent(String propertyValue,
                                              double max) {
        return parseDouble(propertyValue, false, 0, max);
    }

    private static double parseDouble(String propertyValue, boolean minIncluded,
                                      double min, double max) {
        double percent = Double.parseDouble(propertyValue);
        if (percent < min || percent == min && !minIncluded)
            throw new IllegalArgumentException(
                    "Invalid property value " + percent +
                    ": must be greater than " + min);
        if (percent > max)
            throw new IllegalArgumentException(
                    "Invalid property value " + percent +
                    ": must be less than or equal to " + max);
        return percent;
    }

    private static BorderRadius parseBorderRadius(String propertyValue) {
        List<CornerRadius> radii = Arrays.stream(propertyValue.split("\\s+"))
                                         .map(value -> value.equals(BorderRadius.activeWindow) ?
                                                 new CornerRadius(0, true) :
                                                 new CornerRadius(parseDouble(value, true, 0, 1000),
                                                         false))
                                         .toList();
        if (radii.size() > 4)
            throw new IllegalArgumentException(
                    "Invalid property value " + propertyValue + ": expected one to four radii");
        return BorderRadius.of(radii);
    }

    private static List<Key> parseKeyList(String propertyValue,
                                          Map<String, KeyAlias> keyAliases,
                                          KeyResolver keyResolver) {
        KeyAlias alias = keyAliases.get(propertyValue);
        if (alias != null)
            return List.copyOf(alias.keys());
        String[] split = propertyValue.split("\\s+");
        return Arrays.stream(split).map(keyResolver::resolve).toList();
    }

    private static List<Key> parseHintKeys(String propertyValue,
                                           Map<String, KeyAlias> keyAliases,
                                           KeyResolver keyResolver) {
        if (propertyValue.equals("none"))
            return List.of();
        List<Key> hintKeys = parseKeyList(propertyValue, keyAliases, keyResolver);
        if (hintKeys.size() <= 1)
            // Even 1 key is not enough because we use fixed-length hints.
            throw new IllegalArgumentException(
                    "Invalid hint keys " + propertyValue +
                    ": at least two keys are required");
        return hintKeys;
    }

    /** The digit of a key is its index in the list modulo 10. */
    private static List<Key> parseMultiplierKeys(String propertyValue,
                                                 Map<String, KeyAlias> keyAliases,
                                                 KeyResolver keyResolver) {
        List<Key> multiplierKeys = parseKeyList(propertyValue, keyAliases, keyResolver);
        if (multiplierKeys.isEmpty() || multiplierKeys.size() % 10 != 0)
            throw new IllegalArgumentException("Invalid multiplier keys " + propertyValue +
                                               ": the number of keys must be a multiple of 10");
        return multiplierKeys;
    }

    private static String patternName(String propertyKey, String propertyValue,
                                      Set<String> patternNames) {
        if (!patternNames.contains(propertyValue))
            throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": undefined pattern " + propertyValue);
        return propertyValue;
    }

    private static String positionHistoryName(String propertyKey, String propertyValue,
                                              Set<String> positionHistoryNames) {
        if (!positionHistoryNames.contains(propertyValue))
            throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": undefined position history " + propertyValue);
        return propertyValue;
    }

    private static HintMeshType.HintMeshTypeType parseHintMeshTypeType(String propertyKey,
                                                                       String propertyValue,
                                                                       Set<String> positionHistoryNames) {
        if (isPositionHistoryName(propertyValue)) {
            if (!positionHistoryNames.contains(propertyValue))
                throw new IllegalArgumentException(
                        "Invalid property value in " + propertyKey + "=" + propertyValue +
                        ": undefined position history " + propertyValue);
            return HintMeshType.HintMeshTypeType.POSITION_HISTORY;
        }
        return switch (propertyValue) {
            case "grid" -> HintMeshType.HintMeshTypeType.GRID;
            case "ui-accessibility" -> HintMeshType.HintMeshTypeType.UI_ACCESSIBILITY;
            case "ui-vision" -> HintMeshType.HintMeshTypeType.UI_VISION;
            case "ui-ocr" -> HintMeshType.HintMeshTypeType.UI_OCR;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": type should be one of " +
                    List.of("grid", "position-history", "ui-accessibility",
                            "ui-vision", "ui-ocr"));
        };
    }

    private static Locale parseOcrLanguage(String propertyKey, String propertyValue) {
        try {
            return new Locale.Builder().setLanguageTag(propertyValue).build();
        }
        catch (IllformedLocaleException e) {
            throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": should be a language tag such as fr-FR", e);
        }
    }

    private static Map<String, Command> textPointCommandByName() {
        List<TextObject> textObjects = List.of(TextObject.values());
        Map<String, Command> commandByName = new HashMap<>(startAndEndPointCommandByName(
                textObjects, MoveTargetToNextObjectStart::new,
                MoveTargetToPreviousObjectStart::new, MoveTargetToNextObjectEnd::new,
                MoveTargetToPreviousObjectEnd::new, MoveTargetToObjectStart::new,
                MoveTargetToObjectEnd::new));
        for (TextObject textObject : textObjects) {
            String objectName = textObjectName(textObject);
            commandByName.put("first-" + objectName, new MoveTargetToFirstObject(textObject));
            commandByName.put("middle-" + objectName, new MoveTargetToMiddleObject(textObject));
            commandByName.put("last-" + objectName, new MoveTargetToLastObject(textObject));
            if (textObject == TextObject.CHARACTER)
                continue;
            commandByName.put(objectName + "-middle", new MoveTargetToObjectMiddle(textObject));
            commandByName.put(objectName + "-column", new MoveTargetToObjectColumn(textObject));
        }
        return commandByName;
    }

    private static Map<String, Command> copyCommandByName() {
        Map<String, Command> commandByName = new HashMap<>();
        commandByName.put("field", new CopyField());
        commandByName.put("range", new CopyRange());
        for (TextObject textObject : TextObject.values())
            commandByName.put(textObjectName(textObject), new CopyObject(textObject));
        return commandByName;
    }

    private static Map<String, Command> rangeObjectCommandByName() {
        Map<String, Command> commandByName = new HashMap<>();
        for (TextObject textObject : TextObject.values()) {
            commandByName.put(textObjectName(textObject),
                    new MoveRangeToObject(textObject, false));
            commandByName.put(textObjectName(textObject) + "-outer",
                    new MoveRangeToObject(textObject, true));
        }
        Map.of("parentheses", RecognizedText.BracketPair.PARENTHESES,
                "square-brackets", RecognizedText.BracketPair.SQUARE_BRACKETS,
                "braces", RecognizedText.BracketPair.BRACES,
                "angle-brackets", RecognizedText.BracketPair.ANGLE_BRACKETS
        ).forEach((name, bracketPair) -> {
            commandByName.put(name, new MoveRangeToBracketPair(bracketPair, false));
            commandByName.put(name + "-outer", new MoveRangeToBracketPair(bracketPair, true));
        });
        Map.of("double-quotes", "\"", "single-quotes", "'", "backticks", "`")
           .forEach((name, quote) -> {
               commandByName.put(name, new MoveRangeToQuotes(quote, false));
               commandByName.put(name + "-outer", new MoveRangeToQuotes(quote, true));
           });
        commandByName.put("tag", new MoveRangeToTag(false));
        commandByName.put("tag-outer", new MoveRangeToTag(true));
        commandByName.put("match", new MoveRangeToMatch(true));
        commandByName.put("previous-match", new MoveRangeToMatch(false));
        return commandByName;
    }

    private static Map<String, Command> startAndEndPointCommandByName(
            List<TextObject> textObjects, Function<TextObject, Command> nextStartCommand,
            Function<TextObject, Command> previousStartCommand,
            Function<TextObject, Command> nextEndCommand,
            Function<TextObject, Command> previousEndCommand,
            Function<TextObject, Command> startCommand, Function<TextObject, Command> endCommand) {
        Map<String, Command> commandByName = new HashMap<>();
        for (TextObject textObject : textObjects) {
            if (textObject == TextObject.CHARACTER) {
                commandByName.put("next-character", nextStartCommand.apply(textObject));
                commandByName.put("previous-character", previousStartCommand.apply(textObject));
                continue;
            }
            String objectName = textObjectName(textObject);
            commandByName.put("next-" + objectName + "-start", nextStartCommand.apply(textObject));
            commandByName.put("previous-" + objectName + "-start",
                    previousStartCommand.apply(textObject));
            commandByName.put("next-" + objectName + "-end", nextEndCommand.apply(textObject));
            commandByName.put("previous-" + objectName + "-end",
                    previousEndCommand.apply(textObject));
            commandByName.put(objectName + "-start", startCommand.apply(textObject));
            commandByName.put(objectName + "-end", endCommand.apply(textObject));
        }
        return commandByName;
    }

    private static String textObjectName(TextObject textObject) {
        return switch (textObject) {
            case CHARACTER -> "character";
            case WORD -> "word";
            case LONG_WORD -> "long-word";
            case LINE -> "line";
            case SENTENCE -> "sentence";
            case PARAGRAPH -> "paragraph";
            case GAP -> "gap";
            case BLOCK -> "block";
        };
    }

    private static TextObject parseRangeUnit(String propertyKey, String propertyValue) {
        for (TextObject textObject : TextObject.values())
            if (textObjectName(textObject).equals(propertyValue))
                return textObject;
        throw new IllegalArgumentException(
                "Invalid property value in " + propertyKey + "=" + propertyValue +
                ": should be one of " + Arrays.stream(TextObject.values())
                                              .map(ConfigurationParser::textObjectName)
                                              .toList());
    }

    private static OcrUnit parseOcrUnit(String propertyKey,
                                        String propertyValue) {
        return switch (propertyValue) {
            case "character" -> OcrUnit.CHARACTER;
            case "word" -> OcrUnit.WORD;
            case "long-word" -> OcrUnit.LONG_WORD;
            case "line" -> OcrUnit.LINE;
            case "block" -> OcrUnit.BLOCK;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": should be one of " +
                    List.of("character", "word", "long-word", "line", "block"));
        };
    }

    private static HintMeshType.BoxCenter parseBoxCenter(String propertyKey,
                                                         String propertyValue) {
        return switch (propertyValue) {
            case "cell-center" -> HintMeshType.BoxCenter.CELL_CENTER;
            case "next-character" -> HintMeshType.BoxCenter.NEXT_CHARACTER;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": should be one of " + List.of("cell-center", "next-character"));
        };
    }

    private static OcrEngine parseOcrEngine(String propertyKey,
                                            String propertyValue) {
        return switch (propertyValue) {
            case "accurate" -> OcrEngine.ACCURATE;
            case "fast" -> OcrEngine.FAST;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": should be one of " + List.of("accurate", "fast"));
        };
    }

    private static AreaSizeSource parseAreaSizeSource(String propertyKey, String propertyValue) {
        return switch (propertyValue) {
            case "active-screen" -> AreaSizeSource.ACTIVE_SCREEN;
            case "active-window" -> AreaSizeSource.ACTIVE_WINDOW;
            case "all-screens" -> AreaSizeSource.ALL_SCREENS;
            case "last-selected-hint-cell" -> AreaSizeSource.LAST_SELECTED_HINT_CELL;
            case "last-overlay-area" -> AreaSizeSource.LAST_OVERLAY_AREA;
            case "target-cell" -> AreaSizeSource.TARGET_CELL;
            case "target-character" -> AreaSizeSource.TARGET_CHARACTER;
            case "target-word" -> AreaSizeSource.TARGET_WORD;
            case "target-line" -> AreaSizeSource.TARGET_LINE;
            case "target-paragraph" -> AreaSizeSource.TARGET_PARAGRAPH;
            case "target-block" -> AreaSizeSource.TARGET_BLOCK;
            case "target-match" -> AreaSizeSource.TARGET_MATCH;
            case "target-match-fragments" -> AreaSizeSource.TARGET_MATCH_FRAGMENTS;
            case "matches" -> AreaSizeSource.MATCHES;
            case "match-fragments" -> AreaSizeSource.MATCH_FRAGMENTS;
            case "match-gaps" -> AreaSizeSource.MATCH_GAPS;
            case "range" -> AreaSizeSource.RANGE;
            case "last-copy" -> AreaSizeSource.LAST_COPY;
            case "saved-positions" -> AreaSizeSource.SAVED_POSITIONS;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": should be one of " +
                    List.of("active-screen", "active-window", "all-screens",
                            "last-selected-hint-cell", "last-overlay-area", "target-cell",
                            "target-character", "target-word", "target-line",
                            "target-paragraph", "target-block",
                            "target-match", "target-match-fragments", "matches",
                            "match-fragments", "match-gaps", "range", "last-copy",
                            "saved-positions"));
        };
    }

    private static AreaSizeSource parseOverlayAreaSizeSource(String propertyKey,
                                                             String propertyValue) {
        AreaSizeSource source = parseAreaSizeSource(propertyKey, propertyValue);
        if (source == AreaSizeSource.TARGET_MATCH ||
            source == AreaSizeSource.TARGET_MATCH_FRAGMENTS ||
            source == AreaSizeSource.MATCHES || source == AreaSizeSource.MATCH_FRAGMENTS ||
            source == AreaSizeSource.MATCH_GAPS || source == AreaSizeSource.RANGE ||
            source == AreaSizeSource.LAST_COPY || source == AreaSizeSource.SAVED_POSITIONS)
            throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": only an indicator layer has this area");
        return source;
    }

    private static Follows parseMouseFollows(String propertyKey, String propertyValue) {
        return switch (propertyValue) {
            case "target" -> Follows.TARGET;
            case "none" -> Follows.NONE;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": should be one of " + List.of("target", "none"));
        };
    }

    private static Follows parseTargetFollows(String propertyKey, String propertyValue) {
        return switch (propertyValue) {
            case "none" -> Follows.NONE;
            case "overlay-center" -> Follows.OVERLAY_CENTER;
            case "next-match" -> Follows.NEXT_MATCH;
            case "previous-match" -> Follows.PREVIOUS_MATCH;
            case "text" -> Follows.TEXT;
            case "wheel" -> Follows.WHEEL;
            case "page" -> Follows.PAGE;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": should be one of " + List.of("none", "overlay-center", "next-match",
                            "previous-match", "text", "wheel", "page"));
        };
    }

    private static UiHintOrder parseUiHintOrder(String propertyKey, String propertyValue) {
        return switch (propertyValue) {
            case "top-to-bottom" -> UiHintOrder.TOP_TO_BOTTOM;
            case "bottom-to-top" -> UiHintOrder.BOTTOM_TO_TOP;
            case "left-to-right" -> UiHintOrder.LEFT_TO_RIGHT;
            case "right-to-left" -> UiHintOrder.RIGHT_TO_LEFT;
            case "random" -> UiHintOrder.RANDOM;
            case "reading" -> UiHintOrder.READING;
            case "active-screen-center" -> UiHintOrder.ACTIVE_SCREEN_CENTER;
            case "mouse" -> UiHintOrder.MOUSE;
            case "target" -> UiHintOrder.TARGET;
            case "last-selected-hint" -> UiHintOrder.LAST_SELECTED_HINT;
            case "active-window-center" -> UiHintOrder.ACTIVE_WINDOW_CENTER;
            case "last-overlay-area-center" -> UiHintOrder.LAST_OVERLAY_AREA_CENTER;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": should be one of " +
                    List.of("top-to-bottom", "bottom-to-top", "left-to-right",
                            "right-to-left", "random", "reading", "active-screen-center", "mouse",
                            "target",
                            "last-selected-hint", "active-window-center",
                            "last-overlay-area-center"));
        };
    }

    /** The style sheet, with the color of each color alias that it names in place of the name. */
    private static String styleSheetWithColors(String styleSheet,
                                               Map<String, GradientColor> colorAliases) {
        return styleSheetColorAliasPattern.matcher(styleSheet).replaceAll(word -> {
            GradientColor color = colorAliases.get(word.group(2));
            if (color == null)
                return Matcher.quoteReplacement(word.group());
            if (color.gradient())
                throw new IllegalArgumentException("Invalid color " + word.group(2) +
                                                   " in a style sheet: CSS takes one color");
            return word.group(1) + Color.hexColor(Color.rgb(color.hexColor()));
        });
    }

    private static Color parseIndicatorColor(String propertyValue,
                                             Map<String, GradientColor> colorAliases) {
        Color color = Color.parse(propertyValue, colorAliases);
        if (color instanceof GradientColor gradientColor &&
            gradientColor.direction() == GradientColor.GradientDirection.IN_TURN)
            throw new IllegalArgumentException("Invalid color " + propertyValue +
                                               ": an indicator cannot take the colors in-turn");
        if (color instanceof GradientColor gradientColor &&
            (gradientColor.step() == GradientColor.GradientStep.GROUP ||
             gradientColor.span() == GradientColor.GradientSpan.GROUP ||
             gradientColor.span() == GradientColor.GradientSpan.ALL_HINTS))
            throw new IllegalArgumentException("Invalid color " + propertyValue +
                                               ": an indicator has no hints, so it cannot" +
                                               " take per-group, across-group or" +
                                               " across-all-hints");
        return color;
    }

    private static HintGridOrder parseHintGridOrder(String propertyKey, String propertyValue) {
        return switch (propertyValue) {
            case "top-to-bottom" -> HintGridOrder.TOP_TO_BOTTOM;
            case "left-to-right" -> HintGridOrder.LEFT_TO_RIGHT;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": should be one of " + List.of("top-to-bottom", "left-to-right"));
        };
    }

    private static LabelLength parseLabelLength(String propertyKey, String propertyValue) {
        return switch (propertyValue) {
            case "shortest" -> LabelLength.SHORTEST;
            case "equal" -> LabelLength.EQUAL;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": should be one of " + List.of("shortest", "equal"));
        };
    }

    private static LabelCase parseLabelCase(String propertyKey, String propertyValue) {
        return switch (propertyValue) {
            case "uppercase" -> LabelCase.UPPERCASE;
            case "exact" -> LabelCase.EXACT;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": should be one of " + List.of("uppercase", "exact"));
        };
    }

    private static HintCellSizing.HintCellSizingType parseHintCellSizingType(
            String propertyKey, String propertyValue) {
        return switch (propertyValue) {
            case "fixed" -> HintCellSizing.HintCellSizingType.FIXED;
            case "fit" -> HintCellSizing.HintCellSizingType.FIT;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": should be one of " + List.of("fixed", "fit"));
        };
    }

    private static AreaCenter parseAreaCenter(String propertyKey, String propertyValue) {
        return switch (propertyValue) {
            case "active-screen-center" -> AreaCenter.ACTIVE_SCREEN_CENTER;
            case "mouse" -> AreaCenter.MOUSE;
            case "target" -> AreaCenter.TARGET;
            case "last-selected-hint" -> AreaCenter.LAST_SELECTED_HINT;
            case "active-window-center" -> AreaCenter.ACTIVE_WINDOW_CENTER;
            case "last-overlay-area-center" -> AreaCenter.LAST_OVERLAY_AREA_CENTER;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": expected one of " + List.of("active-screen-center", "mouse", "target",
                            "last-selected-hint", "active-window-center",
                            "last-overlay-area-center"));
        };
    }

    private static HistoryConfiguration parseHistoryProperty(String propertyKey,
                                                             String propertyValue,
                                                             String propertyName,
                                                             boolean fieldHistory,
                                                             HistoryConfiguration history) {
        int maxCount = history.maxCount();
        Isolation isolation = history.isolation();
        boolean followsText = history.followsText();
        boolean cycleWrapEnabled = history.cycleWrapEnabled();
        boolean cycleUnsaveEnabled = history.cycleUnsaveEnabled();
        if (propertyName.equals("max-count"))
            maxCount = parseUnsignedInteger(propertyValue, 1, 100);
        else if (propertyName.equals("isolation"))
            isolation = parseIsolation(propertyKey, propertyValue, fieldHistory ?
                    List.of(Isolation.NONE, Isolation.ACTIVE_APP) : List.of(Isolation.values()));
        else if (propertyName.equals("follows") && !fieldHistory)
            followsText = switch (propertyValue) {
                case "text" -> true;
                case "none" -> false;
                default -> throw new IllegalArgumentException(
                        "Invalid property value in " + propertyKey + "=" + propertyValue +
                        ": should be one of [text, none]");
            };
        else if (propertyName.equals("cycle-wrap-enabled") && !fieldHistory)
            cycleWrapEnabled = Boolean.parseBoolean(propertyValue);
        else if (propertyName.equals("cycle-unsave-enabled") && !fieldHistory)
            cycleUnsaveEnabled = Boolean.parseBoolean(propertyValue);
        else
            throw new IllegalArgumentException(
                    "Invalid " + (fieldHistory ? "field" : "position") +
                    " history property key " + propertyKey);
        return new HistoryConfiguration(maxCount, isolation, followsText, cycleWrapEnabled,
                cycleUnsaveEnabled);
    }

    private static MatchCase parseSortCase(String propertyValue) {
        return switch (propertyValue) {
            case "exact" -> MatchCase.EXACT;
            case "ignore" -> MatchCase.IGNORE;
            default -> throw new IllegalArgumentException(
                    "Invalid sort case: " + propertyValue + ", must be 'exact' or 'ignore'");
        };
    }

    private static Isolation parseIsolation(String propertyKey, String propertyValue,
                                            List<Isolation> isolations) {
        List<String> isolationNames = isolations.stream()
                .map(isolation -> isolation.name().toLowerCase().replace('_', '-'))
                .toList();
        int isolationIndex = isolationNames.indexOf(propertyValue);
        if (isolationIndex == -1)
            throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": expected one of " + isolationNames);
        return isolations.get(isolationIndex);
    }

    private static KeyRedaction parseKeyRedaction(String propertyKey,
                                                  String propertyValue) {
        return switch (propertyValue) {
            case "none" -> KeyRedaction.NONE;
            case "pseudonymize" -> KeyRedaction.PSEUDONYMIZE;
            case "anonymize" -> KeyRedaction.ANONYMIZE;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": expected one of " +
                    List.of("none", "pseudonymize", "anonymize"));
        };
    }

    private static ZoomAreaSizeSource parseZoomAreaSizeSource(String propertyKey, String propertyValue) {
        return switch (propertyValue) {
            case "percent" -> ZoomAreaSizeSource.PERCENT;
            case "last-selected-hint-cell" -> ZoomAreaSizeSource.LAST_SELECTED_HINT_CELL;
            default -> throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": expected one of " +
                    List.of("percent", "last-selected-hint-cell"));
        };
    }

    private static void extendMovement(MovementConfigurationBuilder builder,
                                       MovementConfigurationBuilder parent) {
        extendVelocity(builder.velocity(), parent.velocity());
        if (builder.smoothJumpEnabled() == null)
            builder.smoothJumpEnabled(parent.smoothJumpEnabled());
        if (builder.smoothJumpVelocity() == null)
            builder.smoothJumpVelocity(parent.smoothJumpVelocity());
        if (builder.nudgeDistance() == null)
            builder.nudgeDistance(parent.nudgeDistance());
        if (builder.nudgeUnit() == null)
            builder.nudgeUnit(parent.nudgeUnit());
        if (builder.nudgeScrollsAtLastCell() == null)
            builder.nudgeScrollsAtLastCell(parent.nudgeScrollsAtLastCell());
        if (builder.nudgeLeavesBlockAtLastCell() == null)
            builder.nudgeLeavesBlockAtLastCell(parent.nudgeLeavesBlockAtLastCell());
        if (builder.follows() == null)
            builder.follows(parent.follows());
    }

    private static void extendVelocity(
            VelocityConfiguration.VelocityConfigurationBuilder builder,
            VelocityConfiguration.VelocityConfigurationBuilder parent) {
        if (builder.initialVelocity() == null)
            builder.initialVelocity(parent.initialVelocity());
        if (builder.maxVelocity() == null)
            builder.maxVelocity(parent.maxVelocity());
        if (builder.acceleration() == null)
            builder.acceleration(parent.acceleration());
        if (builder.accelerationEasing() == null)
            builder.accelerationEasing(parent.accelerationEasing());
        if (builder.deceleration() == null)
            builder.deceleration(parent.deceleration());
    }

    private static Easing parseEasing(String propertyValue) {
        return switch (propertyValue.trim()) {
            case "smoothstep" -> new Easing.Smoothstep();
            case "smootherstep" -> new Easing.Smootherstep();
            case "logarithmic" -> new Easing.Logarithmic();
            case "exponential" -> new Easing.Exponential();
            case "step" -> new Easing.Step();
            default -> propertyValue.startsWith("exponential-out-") ?
                    new Easing.ExponentialOut(Double.parseDouble(
                            propertyValue.substring("exponential-out-".length()))) :
                    new Easing.Polynomial(Double.parseDouble(propertyValue));
        };
    }

    private static ComboMoveDuration parseComboMoveDuration(String propertyKey, String propertyValue) {
        String[] split = propertyValue.split("-");
        if (split.length != 2)
            throw new IllegalArgumentException(
                    "Invalid property value in " + propertyKey + "=" + propertyValue +
                    ": expected <min millis>-<max millis>");
        return new ComboMoveDuration(
                Duration.ofMillis(Integer.parseUnsignedInt(split[0])),
                Duration.ofMillis(Integer.parseUnsignedInt(split[1])));
    }

    private static Duration parseDuration(String string) {
        return Duration.ofMillis(Integer.parseUnsignedInt(string));
    }

    private static void setCommand(Map<Combo, List<Command>> commandsByCombo,
                                   String multiComboString, Command command,
                                   String label,
                                   ComboMoveDuration defaultComboMoveDuration,
                                   Map<String, KeyAlias> keyAliases,
                                   Map<String, AppAlias> appAliases,
                                   KeyResolver keyResolver,
                                   Set<String> allVariableNames) {
        List<Combo> combos =
                parseCombos(multiComboString, label, defaultComboMoveDuration,
                        keyAliases, appAliases, keyResolver, allVariableNames);
        if (combos.isEmpty())
            commandsByCombo.computeIfAbsent(null, combo -> new ArrayList<>()).add(command);
        for (Combo combo : combos)
            commandsByCombo.computeIfAbsent(combo, combo1 -> new ArrayList<>())
                           .add(command);
    }

    /**
     * The command of a name, written as in a property after the mode name: nudge.up, exit.
     */
    static Command command(
            String commandName, Set<String> modeReferences,
            Map<String, AnimationConfiguration> animationConfigurationByName,
            Set<String> patternNames) {
        int dotIndex = commandName.indexOf('.');
        String propertyName = dotIndex < 0 ? commandName : commandName.substring(0, dotIndex);
        String argument = dotIndex < 0 ? null : commandName.substring(dotIndex + 1);
        boolean fieldHistoryCommand = argument != null && isFieldHistoryName(argument);
        return switch (propertyName) {
            case "to" -> {
                if (argument == null)
                    throw new IllegalArgumentException("Invalid to (mode switch) property key");
                modeReferences.add(checkModeReference(argument));
                yield new SwitchMode(argument);
            }
            case "start-move" -> switch (argument) {
                case "up" -> new StartMoveUp();
                case "down" -> new StartMoveDown();
                case "left" -> new StartMoveLeft();
                case "right" -> new StartMoveRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid start-move property key");
            };
            case "stop-move" -> switch (argument) {
                case "up" -> new StopMoveUp();
                case "down" -> new StopMoveDown();
                case "left" -> new StopMoveLeft();
                case "right" -> new StopMoveRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid stop-move property key");
            };
            case "start-move-target" -> switch (argument) {
                case "up" -> new StartMoveTargetUp();
                case "down" -> new StartMoveTargetDown();
                case "left" -> new StartMoveTargetLeft();
                case "right" -> new StartMoveTargetRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid start-move-target property key");
            };
            case "stop-move-target" -> switch (argument) {
                case "up" -> new StopMoveTargetUp();
                case "down" -> new StopMoveTargetDown();
                case "left" -> new StopMoveTargetLeft();
                case "right" -> new StopMoveTargetRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid stop-move-target property key");
            };
            case "start-move-hotspots" -> switch (argument) {
                case "up" -> new StartMoveHotspotsUp();
                case "down" -> new StartMoveHotspotsDown();
                case "left" -> new StartMoveHotspotsLeft();
                case "right" -> new StartMoveHotspotsRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid start-move-hotspots property key");
            };
            case "stop-move-hotspots" -> switch (argument) {
                case "up" -> new StopMoveHotspotsUp();
                case "down" -> new StopMoveHotspotsDown();
                case "left" -> new StopMoveHotspotsLeft();
                case "right" -> new StopMoveHotspotsRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid stop-move-hotspots property key");
            };
            case "nudge" -> switch (argument) {
                case "up" -> new NudgeUp();
                case "down" -> new NudgeDown();
                case "left" -> new NudgeLeft();
                case "right" -> new NudgeRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid nudge property key");
            };
            case "nudge-target" -> switch (argument) {
                case "up" -> new NudgeTargetUp();
                case "down" -> new NudgeTargetDown();
                case "left" -> new NudgeTargetLeft();
                case "right" -> new NudgeTargetRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid nudge-target property key");
            };
            case "nudge-wheel" -> switch (argument) {
                case "up" -> new NudgeWheelUp();
                case "down" -> new NudgeWheelDown();
                case "left" -> new NudgeWheelLeft();
                case "right" -> new NudgeWheelRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid nudge-wheel property key");
            };
            case "nudge-hotspots" -> switch (argument) {
                case "up" -> new NudgeHotspotsUp();
                case "down" -> new NudgeHotspotsDown();
                case "left" -> new NudgeHotspotsLeft();
                case "right" -> new NudgeHotspotsRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid nudge-hotspots property key");
            };
            case "press" -> switch (argument) {
                case "left" -> new PressLeft();
                case "middle" -> new PressMiddle();
                case "right" -> new PressRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid press property key");
            };
            case "release" -> switch (argument) {
                case "left" -> new ReleaseLeft();
                case "middle" -> new ReleaseMiddle();
                case "right" -> new ReleaseRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid release property key");
            };
            case "toggle" -> switch (argument) {
                case "left" -> new ToggleLeft();
                case "middle" -> new ToggleMiddle();
                case "right" -> new ToggleRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid toggle property key");
            };
            case "start-wheel" -> switch (argument) {
                case "up" -> new StartWheelUp();
                case "down" -> new StartWheelDown();
                case "left" -> new StartWheelLeft();
                case "right" -> new StartWheelRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid start-wheel property key");
            };
            case "stop-wheel" -> switch (argument) {
                case "up" -> new StopWheelUp();
                case "down" -> new StopWheelDown();
                case "left" -> new StopWheelLeft();
                case "right" -> new StopWheelRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid stop-wheel property key");
            };
            case "shrink-overlay" -> switch (argument) {
                case "up" -> new ShrinkOverlayUp();
                case "down" -> new ShrinkOverlayDown();
                case "left" -> new ShrinkOverlayLeft();
                case "right" -> new ShrinkOverlayRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid shrink-overlay property key");
            };
            case "move-overlay-to" -> switch (argument) {
                case "area-above" -> new MoveOverlayToAreaAbove();
                case "area-below" -> new MoveOverlayToAreaBelow();
                case "area-left" -> new MoveOverlayToAreaLeft();
                case "area-right" -> new MoveOverlayToAreaRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid move-overlay-to property key");
            };
            case "move-target-to" -> switch (argument) {
                case "mouse" -> new MoveTargetToMouse();
                case "change-start" -> new MoveTargetToChangeStart();
                case "change-end" -> new MoveTargetToChangeEnd();
                case "last-selected-hint" -> new MoveTargetToLastSelectedHint();
                case "overlay-center" -> new MoveTargetToOverlayCenter();
                case "cell-center" -> new MoveTargetToCellCenter();
                case "cell-top" -> new MoveTargetToCellTop();
                case "cell-bottom" -> new MoveTargetToCellBottom();
                case "cell-left" -> new MoveTargetToCellLeft();
                case "cell-right" -> new MoveTargetToCellRight();
                case "matching-bracket" -> new MoveTargetToMatchingBracket();
                case "parentheses-outer-start" ->
                        new MoveTargetToBracketOuterStart(RecognizedText.BracketPair.PARENTHESES);
                case "square-brackets-outer-start" ->
                        new MoveTargetToBracketOuterStart(
                                RecognizedText.BracketPair.SQUARE_BRACKETS);
                case "braces-outer-start" ->
                        new MoveTargetToBracketOuterStart(RecognizedText.BracketPair.BRACES);
                case "parentheses-outer-end" ->
                        new MoveTargetToBracketOuterEnd(RecognizedText.BracketPair.PARENTHESES);
                case "square-brackets-outer-end" ->
                        new MoveTargetToBracketOuterEnd(RecognizedText.BracketPair.SQUARE_BRACKETS);
                case "braces-outer-end" ->
                        new MoveTargetToBracketOuterEnd(RecognizedText.BracketPair.BRACES);
                case "first-hint" -> new MoveTargetToFirstHint();
                case "next-saved-position" -> new MoveTargetToSavedPosition(true);
                case "previous-saved-position" -> new MoveTargetToSavedPosition(false);
                case "range-start" -> new MoveTargetToRangeStart();
                case "range-end" -> new MoveTargetToRangeEnd();
                case null, default -> {
                    Command textPointCommand = textPointCommandByName.get(argument);
                    if (textPointCommand == null)
                        throw new IllegalArgumentException("Invalid move-target-to property key");
                    yield textPointCommand;
                }
            };
            case "move-to" -> switch (argument) {
                case "target" -> new MoveToTarget();
                case "last-selected-hint" -> new MoveToLastSelectedHint();
                case "overlay-center" -> new MoveToOverlayCenter();
                case "cell-center" -> new MoveToCellCenter();
                case "cell-top" -> new MoveToCellTop();
                case "cell-bottom" -> new MoveToCellBottom();
                case "cell-left" -> new MoveToCellLeft();
                case "cell-right" -> new MoveToCellRight();
                case "first-hint" -> new MoveToFirstHint();
                case "range-start" -> new MoveToRangeStart();
                case "range-end" -> new MoveToRangeEnd();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid move-to property key");
            };
            case "swap" -> switch (argument) {
                case "range" -> new SwapRange();
                case "range-columns" -> new SwapRangeColumns();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid swap property key");
            };
            case "wheel-to" -> switch (argument) {
                case "viewport-center" -> new WheelToViewportCenter();
                case "viewport-top" -> new WheelToViewportTop();
                case "viewport-bottom" -> new WheelToViewportBottom();
                case "viewport-left" -> new WheelToViewportLeft();
                case "viewport-right" -> new WheelToViewportRight();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid wheel-to property key");
            };
            case "save" -> fieldHistoryCommand ? new SaveFieldText(argument) :
                    argument != null && isRegisterName(argument) ? new SaveRegister(argument) :
                    new SavePosition(checkedPositionHistoryName(propertyName, argument));
            case "open" -> new OpenRegister(checkedRegisterName(propertyName, argument));
            case "uppercase" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument), TextConversion.UPPERCASE);
            case "lowercase" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument), TextConversion.LOWERCASE);
            case "toggle-case" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument), TextConversion.TOGGLE_CASE);
            case "rot13" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument), TextConversion.ROT13);
            case "increment-number" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument), TextConversion.INCREMENT_NUMBER);
            case "decrement-number" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument), TextConversion.DECREMENT_NUMBER);
            case "increment-number-sequence" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument),
                    TextConversion.INCREMENT_NUMBER_SEQUENCE);
            case "decrement-number-sequence" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument),
                    TextConversion.DECREMENT_NUMBER_SEQUENCE);
            case "replace-matches" -> new ReplaceRegisterMatches(
                    checkedRegisterName(propertyName, argument), ReplacedMatches.ALL);
            case "replace-first-match-of-each-line" -> new ReplaceRegisterMatches(
                    checkedRegisterName(propertyName, argument), ReplacedMatches.FIRST_OF_EACH_LINE);
            case "replace-characters" -> new ReplaceRegisterCharacters(
                    checkedRegisterName(propertyName, argument));
            case "format" -> new FormatRegisterText(checkedRegisterName(propertyName, argument));
            case "match-indent" ->
                    new MatchRegisterIndent(checkedRegisterName(propertyName, argument));
            case "sort-lines" ->
                    new SortRegisterLines(checkedRegisterName(propertyName, argument));
            case "join" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument), TextConversion.JOIN);
            case "join-without-space" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument), TextConversion.JOIN_WITHOUT_SPACE);
            case "indent" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument), TextConversion.INDENT);
            case "unindent" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument), TextConversion.UNINDENT);
            case "retab" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument), TextConversion.RETAB);
            case "retab-all-blanks" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument), TextConversion.RETAB_ALL_BLANKS);
            case "end-with-line-break" -> new ConvertRegisterText(
                    checkedRegisterName(propertyName, argument),
                    TextConversion.END_WITH_LINE_BREAK);
            case "save-hints" -> new SaveHints(checkedPositionHistoryName(propertyName, argument));
            case "save-range" -> new SaveRange(checkedPositionHistoryName(propertyName, argument));
            case "save-match-lines" ->
                    new SaveMatchLines(checkedPositionHistoryName(propertyName, argument));
            case "save-no-match-lines" ->
                    new SaveNoMatchLines(checkedPositionHistoryName(propertyName, argument));
            case "unsave" -> fieldHistoryCommand ? new UnsaveFieldText(argument) :
                    new UnsavePosition(checkedPositionHistoryName(propertyName, argument));
            case "toggle-save" -> fieldHistoryCommand ? new ToggleSaveFieldText(argument) :
                    new ToggleSavePosition(checkedPositionHistoryName(propertyName, argument));
            case "clear" -> switch (argument) {
                case "multiplier" -> new ClearMultiplier();
                case "field" -> new ClearField();
                case null, default -> fieldHistoryCommand ? new ClearFieldHistory(argument) :
                        new ClearPositionHistory(
                                checkedPositionHistoryName(propertyName, argument));
            };
            case "sort-in-reading-order" -> new SortPositionsInReadingOrder(
                    checkedPositionHistoryName(propertyName, argument));
            case "cycle-next" -> cycleCommand(true, propertyName, argument, patternNames);
            case "cycle-previous" -> cycleCommand(false, propertyName, argument, patternNames);
            case "cycle-first" -> argument != null && isPatternName(argument) ?
                    new CycleFirstPattern(
                            checkedPatternName(propertyName, argument, patternNames)) :
                    new CycleFirstPosition(checkedPositionHistoryName(propertyName, argument));
            case "cycle-last" -> argument != null && isPatternName(argument) ?
                    new CycleLastPattern(
                            checkedPatternName(propertyName, argument, patternNames)) :
                    new CycleLastPosition(checkedPositionHistoryName(propertyName, argument));
            case "cycle-next-completion" ->
                    new CycleNextCompletion(checkedFieldHistoryName(propertyName, argument));
            case "cycle-previous-completion" ->
                    new CyclePreviousCompletion(checkedFieldHistoryName(propertyName, argument));
            case "start" -> new StartAnimation(
                    checkedAnimationName(propertyName, argument, animationConfigurationByName));
            case "stop" -> switch (argument) {
                case "commands" -> new StopCommands();
                case "macros" -> new StopMacros();
                case "combos" -> new StopCombos();
                case null, default -> new StopAnimation(
                        checkedAnimationName(propertyName, argument, animationConfigurationByName));
            };
            case "select" -> new SelectHintKey();
            case "deselect" -> new DeselectHintKey();
            case "deselect-all" -> new DeselectAllHintKeys();
            case "scan" -> new Scan();
            case "write" -> switch (argument) {
                case "multiplier" -> new WriteMultiplier();
                case "field" -> new WriteField();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid write property key");
            };
            case "move-caret-to" ->
                    namedCommand(caretPointCommandByName, propertyName, argument);
            case "move-range-to" ->
                    namedCommand(rangeObjectCommandByName, propertyName, argument);
            case "move-field-range-to" -> switch (argument) {
                case "all" -> new MoveFieldRangeToAll();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid move-field-range-to property key");
            };
            case "delete-field-to" ->
                    namedCommand(deleteFieldPointCommandByName, propertyName, argument);
            case "undo" -> switch (argument) {
                case "field" -> new UndoField();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid undo property key");
            };
            case "redo" -> switch (argument) {
                case "field" -> new RedoField();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid redo property key");
            };
            case "copy" -> argument != null && isRegisterName(argument) ?
                    new CopyRegister(argument) :
                    namedCommand(copyCommandByName, propertyName, argument);
            case "copy-pattern" -> switch (argument) {
                case "range" -> new CopyRangePattern(false);
                case null, default -> throw new IllegalArgumentException(
                        "Invalid copy-pattern property key");
            };
            case "copy-word-pattern" -> switch (argument) {
                case "range" -> new CopyRangePattern(true);
                case null, default -> throw new IllegalArgumentException(
                        "Invalid copy-word-pattern property key");
            };
            case "cut" -> switch (argument) {
                case "field" -> new CutField();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid cut property key");
            };
            case "paste" -> switch (argument) {
                case "field" -> new PasteField();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid paste property key");
            };
            case "complete" -> switch (argument) {
                case "field" -> new CompleteField();
                case null, default -> throw new IllegalArgumentException(
                        "Invalid complete property key");
            };
            case "set-copy-destination-to" ->
                    new SetCopyDestinationTo(checkedRegisterName(propertyName, argument));
            case "set-paste-source-to" ->
                    new SetPasteSourceTo(checkedRegisterName(propertyName, argument));
            case "start-recording" ->
                    new StartRecording(checkedRegisterName(propertyName, argument));
            case "stop-recording" ->
                    new StopRecording(checkedRegisterName(propertyName, argument));
            case "cancel-recording" ->
                    new CancelRecording(checkedRegisterName(propertyName, argument));
            case "play" ->
                    new PlayRegister(checkedRegisterName(propertyName, argument));
            case "replay" ->
                    new ReplayRegister(checkedRegisterName(propertyName, argument));
            case "type" ->
                    new TypeRegister(checkedRegisterName(propertyName, argument));
            case "exit" -> new Exit();
            case "restart" -> new Restart();
            case "noop" -> new Noop(argument == null ? "" : argument);
            case "set-variable" -> {
                if (argument == null)
                    throw new IllegalArgumentException(
                            "set-variable requires a variable name: set-variable.<name>");
                yield new SetVariable(argument);
            }
            case "unset-variable" -> {
                if (argument == null)
                    throw new IllegalArgumentException(
                            "unset-variable requires a variable name: unset-variable.<name>");
                if (BuiltInVirtualKey.STATIC_KEY_NAMES.contains(argument))
                    throw new IllegalArgumentException(
                            "Variable name '" + argument +
                            "' is a built-in virtual key and cannot be unset");
                yield new UnsetVariable(argument);
            }
            case "reset-variables" -> new ResetVariables();
            default -> throw new IllegalArgumentException("Invalid command " + commandName);
        };
    }

    private static List<Combo> parseCombos(String multiComboString,
                                           String label,
                                           ComboMoveDuration defaultComboMoveDuration,
                                           Map<String, KeyAlias> keyAliases,
                                           Map<String, AppAlias> appAliases,
                                           KeyResolver keyResolver,
                                           Set<String> allVariableNames) {
        if (multiComboString.equals("none"))
            return List.of();
        return Combo.multiCombo(label, multiComboString, defaultComboMoveDuration,
                keyAliases, appAliases, keyResolver, allVariableNames);
    }

    /**
     * Dependency tree.
     */
    private record ModeNode(String modeName, List<ModeNode> referencedModes) {
    }


    @SuppressWarnings("unchecked")
    private static final class ModeBuilder {
        final String modeName;
        Property<AtomicReference<Boolean>> pushModeToHistoryStack;
        Property<AtomicReference<String>> modeAfterUnhandledKeyPress;
        Property<AtomicReference<String>> fieldRegister;
        Property<AtomicReference<Boolean>> fieldRangeEnabled;
        Property<AtomicReference<Boolean>> keepIdleWaitsInRecording;
        Property<AtomicReference<Boolean>> deadKeysEnabled;
        Property<AtomicReference<FieldSyntax>> fieldSyntax;
        Property<AtomicReference<String>> fieldCaretText;
        Property<AtomicReference<List<Key>>> multiplierKeys;
        Property<KeyRepeatConfigurationBuilder> keyRepeat;
        ComboMapConfigurationBuilder comboMap;
        Property<MovementConfigurationBuilder> mouse;
        Property<MovementConfigurationBuilder> target;
        Property<HotspotConfigurationBuilder> hotspots;
        Property<WheelBuilder> wheel;
        Property<HintMeshConfigurationBuilder> hintMesh;
        Property<HintMeshConfigurationBuilder> grid;
        Property<ModeTimeoutBuilder> timeout;
        Property<IndicatorConfigurationBuilder> indicator;
        Property<HideCursorBuilder> hideCursor;
        Property<ZoomConfigurationBuilder> zoom;

        private ModeBuilder(String modeName,
                            Map<PropertyKey, Property<?>> propertyByKey) {
            this.modeName = modeName;
            comboMap = new ComboMapConfigurationBuilder(modeName, propertyByKey);
            multiplierKeys = new Property<>("multiplier-keys", modeName,
                    propertyByKey, new AtomicReference<>()) {
                @Override
                void extend(Object parent_) {
                    AtomicReference<List<Key>> parent = (AtomicReference<List<Key>>) parent_;
                    if (builder.get() == null)
                        builder.set(parent.get());
                }
            };
            keyRepeat = new Property<>("key-repeat", modeName, propertyByKey,
                    new KeyRepeatConfigurationBuilder()) {
                @Override
                void extend(Object parent_) {
                    KeyRepeatConfigurationBuilder parent = (KeyRepeatConfigurationBuilder) parent_;
                    if (builder.enabled() == null)
                        builder.enabled(parent.enabled());
                    if (builder.delay() == null)
                        builder.delay(parent.delay());
                    if (builder.interval() == null)
                        builder.interval(parent.interval());
                }
            };
            pushModeToHistoryStack = new Property<>("push-mode-to-history-stack", modeName,
                    propertyByKey, new AtomicReference<>()) {
                @Override
                void extend(Object parent_) {
                    AtomicReference<Boolean> parent = (AtomicReference<Boolean>) parent_;
                    if (builder.get() == null)
                        builder.set(parent.get());
                }
            };
            modeAfterUnhandledKeyPress = new Property<>("mode-after-unhandled-key-press", modeName,
                    propertyByKey, new AtomicReference<>()) {
                @Override
                void extend(Object parent_) {
                    AtomicReference<String> parent = (AtomicReference<String>) parent_;
                    if (builder.get() == null)
                        builder.set(parent.get());
                }
            };
            fieldRegister = new Property<>("field-register", modeName,
                    propertyByKey, new AtomicReference<>()) {
                @Override
                void extend(Object parent_) {
                    AtomicReference<String> parent = (AtomicReference<String>) parent_;
                    if (builder.get() == null)
                        builder.set(parent.get());
                }
            };
            fieldRangeEnabled = new Property<>("field-range-enabled", modeName,
                    propertyByKey, new AtomicReference<>()) {
                @Override
                void extend(Object parent_) {
                    AtomicReference<Boolean> parent = (AtomicReference<Boolean>) parent_;
                    if (builder.get() == null)
                        builder.set(parent.get());
                }
            };
            keepIdleWaitsInRecording = new Property<>("keep-idle-waits-in-recording", modeName,
                    propertyByKey, new AtomicReference<>()) {
                @Override
                void extend(Object parent_) {
                    AtomicReference<Boolean> parent = (AtomicReference<Boolean>) parent_;
                    if (builder.get() == null)
                        builder.set(parent.get());
                }
            };
            deadKeysEnabled = new Property<>("dead-keys-enabled", modeName,
                    propertyByKey, new AtomicReference<>()) {
                @Override
                void extend(Object parent_) {
                    AtomicReference<Boolean> parent = (AtomicReference<Boolean>) parent_;
                    if (builder.get() == null)
                        builder.set(parent.get());
                }
            };
            fieldSyntax = new Property<>("field-syntax", modeName,
                    propertyByKey, new AtomicReference<>()) {
                @Override
                void extend(Object parent_) {
                    AtomicReference<FieldSyntax> parent = (AtomicReference<FieldSyntax>) parent_;
                    if (builder.get() == null)
                        builder.set(parent.get());
                }
            };
            fieldCaretText = new Property<>("field-caret-text", modeName,
                    propertyByKey, new AtomicReference<>()) {
                @Override
                void extend(Object parent_) {
                    AtomicReference<String> parent = (AtomicReference<String>) parent_;
                    if (builder.get() == null)
                        builder.set(parent.get());
                }
            };
            mouse = new Property<>("mouse", modeName, propertyByKey, new MovementConfigurationBuilder()) {
                @Override
                void extend(Object parent_) {
                    extendMovement(builder, (MovementConfigurationBuilder) parent_);
                }
            };
            target = new Property<>("target", modeName, propertyByKey, new MovementConfigurationBuilder()) {
                @Override
                void extend(Object parent_) {
                    extendMovement(builder, (MovementConfigurationBuilder) parent_);
                }
            };
            hotspots = new Property<>("hotspots", modeName, propertyByKey,
                    new HotspotConfigurationBuilder()) {
                @Override
                void extend(Object parent_) {
                    HotspotConfigurationBuilder parent = (HotspotConfigurationBuilder) parent_;
                    if (builder.cellXPercent() == null)
                        builder.cellXPercent(parent.cellXPercent());
                    if (builder.cellYPercent() == null)
                        builder.cellYPercent(parent.cellYPercent());
                    extendMovement(builder.movement(), parent.movement());
                }
            };
            wheel = new Property<>("wheel", modeName, propertyByKey, new WheelBuilder()) {
                @Override
                void extend(Object parent_) {
                    WheelBuilder parent = (WheelBuilder) parent_;
                    extendVelocity(builder.velocity(), parent.velocity());
                    if (builder.nudgeDistance() == null)
                        builder.nudgeDistance(parent.nudgeDistance());
                    if (builder.nudgeUnit() == null)
                        builder.nudgeUnit(parent.nudgeUnit());
                }
            };
            hintMesh = new HintMeshProperty("overlay", modeName, propertyByKey);
            grid = new HintMeshProperty("grid", modeName, propertyByKey);
            timeout = new Property<>("timeout", modeName, propertyByKey,
                    new ModeTimeoutBuilder()) {
                @Override
                void extend(Object parent_) {
                    ModeTimeoutBuilder parent = (ModeTimeoutBuilder) parent_;
                    if (builder.enabled() == null)
                        builder.enabled(parent.enabled());
                    if (builder.duration() == null)
                        builder.duration(parent.duration());
                    if (builder.modeName() == null)
                        builder.modeName(parent.modeName());
                    if (builder.onlyIfIdle() == null)
                        builder.onlyIfIdle(parent.onlyIfIdle());
                }
            };
            indicator = new Property<>("indicator", modeName, propertyByKey,
                    new IndicatorConfigurationBuilder()) {
                @Override
                void extend(Object parent_) {
                    IndicatorConfigurationBuilder parent =
                            (IndicatorConfigurationBuilder) parent_;
                    builder.extend(parent);
                }
            };
            hideCursor = new Property<>("hide-cursor", modeName, propertyByKey,
                    new HideCursorBuilder()) {
                @Override
                void extend(Object parent_) {
                    HideCursorBuilder parent = (HideCursorBuilder) parent_;
                    if (builder.enabled() == null)
                        builder.enabled(parent.enabled());
                    if (builder.idleDuration() == null)
                        builder.idleDuration(parent.idleDuration());
                }
            };
            zoom = new Property<>("zoom", modeName, propertyByKey,
                    new ZoomConfigurationBuilder()) {
                @Override
                void extend(Object parent_) {
                    ZoomConfigurationBuilder parent = (ZoomConfigurationBuilder) parent_;
                    if (builder.percent() == null)
                        builder.percent(parent.percent());
                    if (builder.areaSizeSource() == null)
                        builder.areaSizeSource(parent.areaSizeSource());
                    if (builder.areaWidthPercent() == null)
                        builder.areaWidthPercent(parent.areaWidthPercent());
                    if (builder.areaHeightPercent() == null)
                        builder.areaHeightPercent(parent.areaHeightPercent());
                    if (builder.center() == null)
                        builder.center(parent.center());
                    builder.transition().extend(parent.transition());
                }
            };
        }

        public Mode build() {
            return new Mode(modeName, pushModeToHistoryStack.builder.get(),
                    modeAfterUnhandledKeyPress.builder.get(), fieldRegister.builder.get(),
                    fieldRangeEnabled.builder.get(), fieldSyntax.builder.get(),
                    fieldCaretText.builder.get(), multiplierKeys.builder.get(),
                    keepIdleWaitsInRecording.builder.get(), deadKeysEnabled.builder.get(),
                    keyRepeat.builder.build(),
                    comboMap.build(),
                    mouse.builder.build(), target.builder.build(),
                    hotspots.builder.build(), wheel.builder.build(),
                    hintMesh.builder.build(), timeout.builder.build(),
                    indicator.builder.build(), hideCursor.builder.build(),
                    zoom.builder.build(), Map.of());
        }

        private static class HintMeshProperty
                extends Property<HintMeshConfigurationBuilder> {

            public HintMeshProperty(String name, String modeName,
                                    Map<PropertyKey, Property<?>> propertyByKey) {
                super(name, modeName, propertyByKey,
                        new HintMeshConfigurationBuilder());
            }

            @Override
            void extend(Object parent_) {
                HintMeshConfigurationBuilder parent =
                        (HintMeshConfigurationBuilder) parent_;
                if (builder.enabled() == null)
                    builder.enabled(parent.enabled());
                if (builder.visible() == null)
                    builder.visible(parent.visible());
                if (builder.excludeFromCapture() == null)
                    builder.excludeFromCapture(parent.excludeFromCapture());
                if (builder.type().type() == null)
                    builder.type().type(parent.type().type());
                builder.type().area().extend(parent.type().area());
                if (builder.type().uiOrder() == null)
                    builder.type().uiOrder(parent.type().uiOrder());
                if (builder.type().labelLength() == null)
                    builder.type().labelLength(parent.type().labelLength());
                if (builder.type().sameKeyLabelsFirst() == null)
                    builder.type().sameKeyLabelsFirst(parent.type().sameKeyLabelsFirst());
                if (builder.type().visionDensity() == null)
                    builder.type().visionDensity(parent.type().visionDensity());
                if (builder.type().visionMinSize() == null)
                    builder.type().visionMinSize(parent.type().visionMinSize());
                if (builder.type().ocrUnit() == null)
                    builder.type().ocrUnit(parent.type().ocrUnit());
                if (builder.type().boxCenter() == null)
                    builder.type().boxCenter(parent.type().boxCenter());
                if (builder.type().ocrLanguage() == null)
                    builder.type().ocrLanguage(parent.type().ocrLanguage());
                if (builder.type().ocrEngine() == null)
                    builder.type().ocrEngine(parent.type().ocrEngine());
                if (builder.type().positionHistoryName() == null)
                    builder.type().positionHistoryName(parent.type().positionHistoryName());
                for (var parentEntry : parent.type()
                                             .gridShapeByFilter()
                                             .map()
                                             .entrySet()
                                             .stream()
                                             .sorted(defaultFilterLastComparator())
                                             .toList()) {
                    HintGridShapeBuilder parentShape =
                            parentEntry.getValue();
                    ScreenFilter filter = parentEntry.getKey();
                    HintGridShapeBuilder childShape =
                            builder.type().gridShape(filter);
                    ScreenFilterMapBuilder<HintGridShapeBuilder, HintGridShape>
                            childShapeByFilter = builder.type().gridShapeByFilter();
                    if (!childDoesNotNeedParentProperty(
                            HintGridShapeBuilder::maxRowCount, childShapeByFilter,
                            filter))
                        childShape.maxRowCount(parentShape.maxRowCount());
                    if (!childDoesNotNeedParentProperty(
                            HintGridShapeBuilder::maxColumnCount,
                            childShapeByFilter, filter))
                        childShape.maxColumnCount(parentShape.maxColumnCount());
                    if (!childDoesNotNeedParentProperty(
                            HintGridShapeBuilder::cellSizingType, childShapeByFilter,
                            filter))
                        childShape.cellSizingType(parentShape.cellSizingType());
                    if (!childDoesNotNeedParentProperty(
                            HintGridShapeBuilder::cellWidth, childShapeByFilter,
                            filter))
                        childShape.cellWidth(parentShape.cellWidth());
                    if (!childDoesNotNeedParentProperty(
                            HintGridShapeBuilder::cellHeight, childShapeByFilter,
                            filter))
                        childShape.cellHeight(parentShape.cellHeight());
                    if (!childDoesNotNeedParentProperty(
                            HintGridShapeBuilder::groupRowCount,
                            childShapeByFilter, filter))
                        childShape.groupRowCount(parentShape.groupRowCount());
                    if (!childDoesNotNeedParentProperty(
                            HintGridShapeBuilder::groupColumnCount,
                            childShapeByFilter, filter))
                        childShape.groupColumnCount(
                                parentShape.groupColumnCount());
                    if (!childDoesNotNeedParentProperty(
                            HintGridShapeBuilder::order,
                            childShapeByFilter, filter))
                        childShape.order(
                                parentShape.order());
                }
                for (var parentEntry : parent.keysByFilter()
                                             .map()
                                             .entrySet().stream()
                                             .sorted(defaultFilterLastComparator())
                                             .toList()) {
                    HintMeshKeysBuilder parentKeys = parentEntry.getValue();
                    ScreenFilter filter = parentEntry.getKey();
                    HintMeshKeysBuilder childKeys = builder.keys(filter);
                    ScreenFilterMapBuilder<HintMeshKeysBuilder, HintMeshKeys>
                            childKeysByFilter = builder.keysByFilter();
                    if (!childDoesNotNeedParentProperty(
                            HintMeshKeysBuilder::selectionKeys, childKeysByFilter,
                            filter))
                        childKeys.selectionKeys(parentKeys.selectionKeys());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshKeysBuilder::rowKeyOffset, childKeysByFilter,
                            filter))
                        childKeys.rowKeyOffset(parentKeys.rowKeyOffset());
                }
                for (var parentEntry : parent.styleByFilter().map()
                                             .entrySet().stream()
                                             .sorted(defaultFilterLastComparator())
                                             .toList()) {
                    HintMeshStyleBuilder parentStyle =
                            parentEntry.getValue();
                    ScreenFilter filter = parentEntry.getKey();
                    HintMeshStyleBuilder childStyle = builder.style(filter);
                    ScreenFilterMapBuilder<HintMeshStyleBuilder, HintMeshStyle>
                            childStyleByFilter = builder.styleByFilter();
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::prefixInBackground,
                            childStyleByFilter, filter))
                        childStyle.prefixInBackground(
                                parentStyle.prefixInBackground());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::boxColor, childStyleByFilter,
                            filter))
                        childStyle.boxColor(parentStyle.boxColor());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::boxOpacity, childStyleByFilter,
                            filter))
                        childStyle.boxOpacity(parentStyle.boxOpacity());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::boxBorderThickness,
                            childStyleByFilter, filter))
                        childStyle.boxBorderThickness(
                                parentStyle.boxBorderThickness());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::boxBorderLength, childStyleByFilter,
                            filter))
                        childStyle.boxBorderLength(parentStyle.boxBorderLength());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::boxBorderColor,
                            childStyleByFilter, filter))
                        childStyle.boxBorderColor(parentStyle.boxBorderColor());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::boxBorderOpacity,
                            childStyleByFilter, filter))
                        childStyle.boxBorderOpacity(parentStyle.boxBorderOpacity());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::boxBorderRadius,
                            childStyleByFilter, filter))
                        childStyle.boxBorderRadius(parentStyle.boxBorderRadius());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::boxFramed,
                            childStyleByFilter, filter))
                        childStyle.boxFramed(parentStyle.boxFramed());
                    childStyle.boxShadow().extend(parentStyle.boxShadow());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::groupBoxEnabled,
                            childStyleByFilter, filter))
                        childStyle.groupBoxEnabled(
                                parentStyle.groupBoxEnabled());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::groupBoxBorderThickness,
                            childStyleByFilter, filter))
                        childStyle.groupBoxBorderThickness(
                                parentStyle.groupBoxBorderThickness());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::groupBoxBorderLength, childStyleByFilter,
                            filter))
                        childStyle.groupBoxBorderLength(parentStyle.groupBoxBorderLength());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::groupBoxBorderColor,
                            childStyleByFilter, filter))
                        childStyle.groupBoxBorderColor(parentStyle.groupBoxBorderColor());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::groupBoxBorderOpacity,
                            childStyleByFilter, filter))
                        childStyle.groupBoxBorderOpacity(parentStyle.groupBoxBorderOpacity());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::groupBoxFramed,
                            childStyleByFilter, filter))
                        childStyle.groupBoxFramed(parentStyle.groupBoxFramed());
                    if (!childDoesNotNeedParentProperty(
                            style -> style.uiElementBox().color(),
                            childStyleByFilter, filter))
                        childStyle.uiElementBox().color(parentStyle.uiElementBox().color());
                    if (!childDoesNotNeedParentProperty(
                            style -> style.uiElementBox().opacity(),
                            childStyleByFilter, filter))
                        childStyle.uiElementBox().opacity(parentStyle.uiElementBox().opacity());
                    if (!childDoesNotNeedParentProperty(
                            style -> style.uiElementBox().borderThickness(),
                            childStyleByFilter, filter))
                        childStyle.uiElementBox().borderThickness(
                                parentStyle.uiElementBox().borderThickness());
                    if (!childDoesNotNeedParentProperty(
                            style -> style.uiElementBox().borderLength(),
                            childStyleByFilter, filter))
                        childStyle.uiElementBox().borderLength(
                                parentStyle.uiElementBox().borderLength());
                    if (!childDoesNotNeedParentProperty(
                            style -> style.uiElementBox().borderColor(),
                            childStyleByFilter, filter))
                        childStyle.uiElementBox().borderColor(
                                parentStyle.uiElementBox().borderColor());
                    if (!childDoesNotNeedParentProperty(
                            style -> style.uiElementBox().borderOpacity(),
                            childStyleByFilter, filter))
                        childStyle.uiElementBox().borderOpacity(
                                parentStyle.uiElementBox().borderOpacity());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::savedBoxColor,
                            childStyleByFilter, filter))
                        childStyle.savedBoxColor(parentStyle.savedBoxColor());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::savedBoxOpacity,
                            childStyleByFilter, filter))
                        childStyle.savedBoxOpacity(parentStyle.savedBoxOpacity());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::savedBoxBorderColor,
                            childStyleByFilter, filter))
                        childStyle.savedBoxBorderColor(parentStyle.savedBoxBorderColor());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::savedBoxBorderOpacity,
                            childStyleByFilter, filter))
                        childStyle.savedBoxBorderOpacity(parentStyle.savedBoxBorderOpacity());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::savedUiElementBoxColor,
                            childStyleByFilter, filter))
                        childStyle.savedUiElementBoxColor(parentStyle.savedUiElementBoxColor());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::savedUiElementBoxOpacity,
                            childStyleByFilter, filter))
                        childStyle.savedUiElementBoxOpacity(parentStyle.savedUiElementBoxOpacity());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::savedUiElementBoxBorderColor,
                            childStyleByFilter, filter))
                        childStyle.savedUiElementBoxBorderColor(parentStyle.savedUiElementBoxBorderColor());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::savedUiElementBoxBorderOpacity,
                            childStyleByFilter, filter))
                        childStyle.savedUiElementBoxBorderOpacity(parentStyle.savedUiElementBoxBorderOpacity());
                    if (!childDoesNotNeedParentProperty(
                            style -> style.uiElementBox().borderRadius(),
                            childStyleByFilter, filter))
                        childStyle.uiElementBox().borderRadius(
                                parentStyle.uiElementBox().borderRadius());
                    if (!childDoesNotNeedParentProperty(
                            style -> style.uiElementBox().horizontalPadding(),
                            childStyleByFilter, filter))
                        childStyle.uiElementBox().horizontalPadding(
                                parentStyle.uiElementBox().horizontalPadding());
                    if (!childDoesNotNeedParentProperty(
                            style -> style.uiElementBox().verticalPadding(),
                            childStyleByFilter, filter))
                        childStyle.uiElementBox().verticalPadding(
                                parentStyle.uiElementBox().verticalPadding());
                    childStyle.uiElementBox().shadow().extend(parentStyle.uiElementBox().shadow());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::hotspotBoxWidth,
                            childStyleByFilter, filter))
                        childStyle.hotspotBoxWidth(parentStyle.hotspotBoxWidth());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::hotspotBoxHeight,
                            childStyleByFilter, filter))
                        childStyle.hotspotBoxHeight(parentStyle.hotspotBoxHeight());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::hotspotBoxColor,
                            childStyleByFilter, filter))
                        childStyle.hotspotBoxColor(parentStyle.hotspotBoxColor());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::hotspotBoxOpacity,
                            childStyleByFilter, filter))
                        childStyle.hotspotBoxOpacity(parentStyle.hotspotBoxOpacity());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::hotspotBoxBorderThickness,
                            childStyleByFilter, filter))
                        childStyle.hotspotBoxBorderThickness(parentStyle.hotspotBoxBorderThickness());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::hotspotBoxBorderColor,
                            childStyleByFilter, filter))
                        childStyle.hotspotBoxBorderColor(parentStyle.hotspotBoxBorderColor());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::hotspotBoxBorderOpacity,
                            childStyleByFilter, filter))
                        childStyle.hotspotBoxBorderOpacity(parentStyle.hotspotBoxBorderOpacity());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::hotspotBoxBorderRadius,
                            childStyleByFilter, filter))
                        childStyle.hotspotBoxBorderRadius(parentStyle.hotspotBoxBorderRadius());
                    childStyle.hotspotBoxShadow().extend(parentStyle.hotspotBoxShadow());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::hotspotLineThickness,
                            childStyleByFilter, filter))
                        childStyle.hotspotLineThickness(parentStyle.hotspotLineThickness());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::hotspotLineColor,
                            childStyleByFilter, filter))
                        childStyle.hotspotLineColor(parentStyle.hotspotLineColor());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::hotspotLineOpacity,
                            childStyleByFilter, filter))
                        childStyle.hotspotLineOpacity(parentStyle.hotspotLineOpacity());
                    childStyle.hotspotLineShadow().extend(parentStyle.hotspotLineShadow());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::savedHotspotBoxColor,
                            childStyleByFilter, filter))
                        childStyle.savedHotspotBoxColor(parentStyle.savedHotspotBoxColor());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::savedHotspotBoxOpacity,
                            childStyleByFilter, filter))
                        childStyle.savedHotspotBoxOpacity(parentStyle.savedHotspotBoxOpacity());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::savedHotspotBoxBorderColor,
                            childStyleByFilter, filter))
                        childStyle.savedHotspotBoxBorderColor(parentStyle.savedHotspotBoxBorderColor());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::savedHotspotBoxBorderOpacity,
                            childStyleByFilter, filter))
                        childStyle.savedHotspotBoxBorderOpacity(parentStyle.savedHotspotBoxBorderOpacity());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::boxWidthPercent, childStyleByFilter,
                            filter))
                        childStyle.boxWidthPercent(parentStyle.boxWidthPercent());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::boxHeightPercent,
                            childStyleByFilter, filter))
                        childStyle.boxHeightPercent(parentStyle.boxHeightPercent());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::boxHorizontalPadding,
                            childStyleByFilter, filter))
                        childStyle.boxHorizontalPadding(parentStyle.boxHorizontalPadding());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::boxVerticalPadding,
                            childStyleByFilter, filter))
                        childStyle.boxVerticalPadding(parentStyle.boxVerticalPadding());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::labelOverride,
                            childStyleByFilter, filter))
                        childStyle.labelOverride(
                                parentStyle.labelOverride());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::labelCase,
                            childStyleByFilter, filter))
                        childStyle.labelCase(parentStyle.labelCase());
                    for (int decorationIndex = 0;
                         decorationIndex < childStyle.decorations().size();
                         decorationIndex++) {
                        final int i = decorationIndex;
                        Decoration.DecorationBuilder cd = childStyle.decoration(i);
                        Decoration.DecorationBuilder pd = parentStyle.decoration(i);
                        if (!childDoesNotNeedParentProperty(b -> b.decoration(i).maxRowCount(), childStyleByFilter, filter))
                            cd.maxRowCount(pd.maxRowCount());
                        if (!childDoesNotNeedParentProperty(b -> b.decoration(i).maxColumnCount(), childStyleByFilter, filter))
                            cd.maxColumnCount(pd.maxColumnCount());
                        if (!childDoesNotNeedParentProperty(b -> b.decoration(i).labelKeys(), childStyleByFilter, filter))
                            cd.labelKeys(pd.labelKeys());
                        if (!childDoesNotNeedParentProperty(b -> b.decoration(i).labelOverride(), childStyleByFilter, filter))
                            cd.labelOverride(pd.labelOverride());
                        if (!childDoesNotNeedParentProperty(
                                b -> b.decoration(i).labelCase(), childStyleByFilter, filter))
                            cd.labelCase(pd.labelCase());
                        if (!childDoesNotNeedParentProperty(b -> b.decoration(i).boxColor(), childStyleByFilter, filter))
                            cd.boxColor(pd.boxColor());
                        if (!childDoesNotNeedParentProperty(b -> b.decoration(i).boxOpacity(), childStyleByFilter, filter))
                            cd.boxOpacity(pd.boxOpacity());
                        if (!childDoesNotNeedParentProperty(b -> b.decoration(i).boxBorderThickness(), childStyleByFilter, filter))
                            cd.boxBorderThickness(pd.boxBorderThickness());
                        if (!childDoesNotNeedParentProperty(b -> b.decoration(i).boxBorderLength(), childStyleByFilter, filter))
                            cd.boxBorderLength(pd.boxBorderLength());
                        if (!childDoesNotNeedParentProperty(b -> b.decoration(i).boxBorderColor(), childStyleByFilter, filter))
                            cd.boxBorderColor(pd.boxBorderColor());
                        if (!childDoesNotNeedParentProperty(b -> b.decoration(i).boxBorderOpacity(), childStyleByFilter, filter))
                            cd.boxBorderOpacity(pd.boxBorderOpacity());
                        if (!childDoesNotNeedParentProperty(b -> b.decoration(i).boxBorderRadius(), childStyleByFilter, filter))
                            cd.boxBorderRadius(pd.boxBorderRadius());
                        if (!childDoesNotNeedParentProperty(b -> b.decoration(i).boxFramed(), childStyleByFilter, filter))
                            cd.boxFramed(pd.boxFramed());
                        if (!childDoesNotNeedParentProperty(b -> b.decoration(i).boxHorizontalPadding(), childStyleByFilter, filter))
                            cd.boxHorizontalPadding(pd.boxHorizontalPadding());
                        if (!childDoesNotNeedParentProperty(b -> b.decoration(i).boxVerticalPadding(), childStyleByFilter, filter))
                            cd.boxVerticalPadding(pd.boxVerticalPadding());
                    }
                    childStyle.transition().extend(parentStyle.transition());
                    childStyle.fade().extend(parentStyle.fade());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::backgroundColor,
                            childStyleByFilter, filter))
                        childStyle.backgroundColor(
                                parentStyle.backgroundColor());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::backgroundOpacity,
                            childStyleByFilter, filter))
                        childStyle.backgroundOpacity(
                                parentStyle.backgroundOpacity());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::backgroundBorderThickness,
                            childStyleByFilter, filter))
                        childStyle.backgroundBorderThickness(
                                parentStyle.backgroundBorderThickness());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::backgroundBorderColor,
                            childStyleByFilter, filter))
                        childStyle.backgroundBorderColor(
                                parentStyle.backgroundBorderColor());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::backgroundBorderOpacity,
                            childStyleByFilter, filter))
                        childStyle.backgroundBorderOpacity(
                                parentStyle.backgroundBorderOpacity());
                    if (!childDoesNotNeedParentProperty(
                            HintMeshStyleBuilder::backgroundBorderRadius,
                            childStyleByFilter, filter))
                        childStyle.backgroundBorderRadius(
                                parentStyle.backgroundBorderRadius());
                }
                // Font-style cascade: for each screen filter, resolve all font
                // properties (child.X, child.any, parent.X, parent.any).
                for (ScreenFilter filter : builder.styleByFilter().map().keySet()
                 .stream()
                 .sorted(Comparator.comparing(
                                f -> f instanceof AnyScreenFilter ? 1 : 0))
                 .toList()) {
                    HintMeshStyleBuilder childX = builder.styleByFilter().map().get(filter);
                    HintMeshStyleBuilder childAny = builder.styleByFilter().map()
                            .get(AnyScreenFilter.ANY_SCREEN_FILTER);
                    HintMeshStyleBuilder parentX = parent == null ? null :
                            parent.styleByFilter().map().get(filter);
                    HintMeshStyleBuilder parentAny = parent == null ? null :
                            parent.styleByFilter().map()
                                    .get(AnyScreenFilter.ANY_SCREEN_FILTER);
                    cascadeAllFontStyles(childX, childAny, parentX, parentAny);
                }
                if (builder.modeAfterSelection() == null)
                    builder.modeAfterSelection(parent.modeAfterSelection());
                if (builder.savedPositionHistory() == null)
                    builder.savedPositionHistory(parent.savedPositionHistory());
                if (builder.eatUnusedSelectionKeys() == null)
                    builder.eatUnusedSelectionKeys(parent.eatUnusedSelectionKeys());
                if (builder.matchPattern() == null)
                    builder.matchPattern(parent.matchPattern());
                if (builder.filter() == null)
                    builder.filter(parent.filter());
                if (builder.cycleWrapEnabled() == null)
                    builder.cycleWrapEnabled(parent.cycleWrapEnabled());
                if (builder.bufferKeyEventsUntilScan() == null)
                    builder.bufferKeyEventsUntilScan(parent.bufferKeyEventsUntilScan());
                if (builder.rangeEnabled() == null)
                    builder.rangeEnabled(parent.rangeEnabled());
                if (builder.rangeUnit() == null)
                    builder.rangeUnit(parent.rangeUnit());
                if (builder.rangeRectangleEnabled() == null)
                    builder.rangeRectangleEnabled(parent.rangeRectangleEnabled());
                if (builder.rangeEndIncluded() == null)
                    builder.rangeEndIncluded(parent.rangeEndIncluded());
                builder.indent().extend(parent.indent());
                if (builder.textWidth() == null)
                    builder.textWidth(parent.textWidth());
                builder.sort().extend(parent.sort());
                if (builder.z() == null)
                    builder.z(parent.z());
            }

        }
    }

    /**
     * We populate the child using the parent's default only after other filters have been
     * populated into the child, because childDoesNotNeedParentProperty() needs the child's
     * default to be unchanged.
     */
    private static <B> Comparator<Map.Entry<ScreenFilter, B>> defaultFilterLastComparator() {
        return Map.Entry.comparingByKey(
                Comparator.comparing(Object::getClass,
                        Comparator.comparingInt(
                                c -> c == AnyScreenFilter.class ? 1 : 0)));
    }

    private static <B, V> boolean childDoesNotNeedParentProperty(
            Function<B, Object> fieldFunction,
            ScreenFilterMapBuilder<B, V> childMapBuilder, ScreenFilter filter) {
        // Don't inherit parent property if child is defining the default.
        // For example:
        // position-history-mode.hint=hint1-mode.hint
        // position-history-mode.hint.font-size=20
        // If hint1-mode defines font-size.3840x2160-300%, we don't want to have it
        // in position-history-mode because we want position-history-mode.hint.font-size
        // to be used instead.
        Map<ScreenFilter, B> childMap = childMapBuilder.map();
        B defaultElement = childMap.get(AnyScreenFilter.ANY_SCREEN_FILTER);
        B filterElement = childMap.get(filter);
        return defaultElement != null && fieldFunction.apply(defaultElement) != null
               || filterElement != null && fieldFunction.apply(filterElement) != null;
    }

    private static void cascadeFontStyle(FontStyle.FontStyleBuilder target,
            FontStyle.FontStyleBuilder... sources) {
        String name = null;
        Color color = null, outlineColor = null;
        FontWeight weight = null;
        Double size = null, opacity = null, outlineThickness = null, outlineOpacity = null;
        Double shadowBlur = null, shadowOpacity = null, shadowHOff = null, shadowVOff = null;
        Color shadowColor = null;
        Integer shadowStackCount = null;
        FontVerticalAlignment verticalAlignment = null;
        for (FontStyle.FontStyleBuilder source : sources) {
            if (source == null) continue;
            if (name == null) name = source.name();
            if (weight == null) weight = source.weight();
            if (size == null) size = source.size();
            if (color == null) color = source.color();
            if (opacity == null) opacity = source.opacity();
            if (outlineThickness == null) outlineThickness = source.outlineThickness();
            if (outlineColor == null) outlineColor = source.outlineColor();
            if (outlineOpacity == null) outlineOpacity = source.outlineOpacity();
            if (verticalAlignment == null) verticalAlignment = source.verticalAlignment();
            Shadow.ShadowBuilder sh = source.shadow();
            if (shadowBlur == null) shadowBlur = sh.blurRadius();
            if (shadowColor == null) shadowColor = sh.color();
            if (shadowOpacity == null) shadowOpacity = sh.opacity();
            if (shadowHOff == null) shadowHOff = sh.horizontalOffset();
            if (shadowVOff == null) shadowVOff = sh.verticalOffset();
            if (shadowStackCount == null) shadowStackCount = sh.stackCount();
        }
        target.name(name); target.weight(weight); target.size(size);
        target.color(color); target.opacity(opacity);
        target.outlineThickness(outlineThickness); target.outlineColor(outlineColor);
        target.outlineOpacity(outlineOpacity); target.verticalAlignment(verticalAlignment);
        target.shadow().blurRadius(shadowBlur); target.shadow().color(shadowColor);
        target.shadow().opacity(shadowOpacity); target.shadow().horizontalOffset(shadowHOff);
        target.shadow().verticalOffset(shadowVOff); target.shadow().stackCount(shadowStackCount);
    }

    private static void cascadeAllFontStyles(
            HintMeshStyleBuilder childX, HintMeshStyleBuilder childAny,
            HintMeshStyleBuilder parentX, HintMeshStyleBuilder parentAny) {
        // fontStyle sources
        FontStyle.FontStyleBuilder cxSel = childX.fontStyle().selectedFontStyle();
        FontStyle.FontStyleBuilder caSel = childAny == null ? null : childAny.fontStyle().selectedFontStyle();
        FontStyle.FontStyleBuilder pxSel = parentX == null ? null : parentX.fontStyle().selectedFontStyle();
        FontStyle.FontStyleBuilder paSel = parentAny == null ? null : parentAny.fontStyle().selectedFontStyle();
        FontStyle.FontStyleBuilder cxDef = childX.fontStyle().defaultFontStyle();
        FontStyle.FontStyleBuilder caDef = childAny == null ? null : childAny.fontStyle().defaultFontStyle();
        FontStyle.FontStyleBuilder pxDef = parentX == null ? null : parentX.fontStyle().defaultFontStyle();
        FontStyle.FontStyleBuilder paDef = parentAny == null ? null : parentAny.fontStyle().defaultFontStyle();
        FontStyle.FontStyleBuilder cxFoc = childX.fontStyle().focusedFontStyle();
        FontStyle.FontStyleBuilder caFoc = childAny == null ? null : childAny.fontStyle().focusedFontStyle();
        FontStyle.FontStyleBuilder pxFoc = parentX == null ? null : parentX.fontStyle().focusedFontStyle();
        FontStyle.FontStyleBuilder paFoc = parentAny == null ? null : parentAny.fontStyle().focusedFontStyle();
        FontStyle.FontStyleBuilder cxSav = childX.fontStyle().savedFontStyle();
        FontStyle.FontStyleBuilder caSav = childAny == null ? null : childAny.fontStyle().savedFontStyle();
        FontStyle.FontStyleBuilder pxSav = parentX == null ? null : parentX.fontStyle().savedFontStyle();
        FontStyle.FontStyleBuilder paSav = parentAny == null ? null : parentAny.fontStyle().savedFontStyle();
        // prefixFontStyle sources
        FontStyle.FontStyleBuilder cxPSel = childX.prefixFontStyle().selectedFontStyle();
        FontStyle.FontStyleBuilder caPSel = childAny == null ? null : childAny.prefixFontStyle().selectedFontStyle();
        FontStyle.FontStyleBuilder pxPSel = parentX == null ? null : parentX.prefixFontStyle().selectedFontStyle();
        FontStyle.FontStyleBuilder paPSel = parentAny == null ? null : parentAny.prefixFontStyle().selectedFontStyle();
        FontStyle.FontStyleBuilder cxPDef = childX.prefixFontStyle().defaultFontStyle();
        FontStyle.FontStyleBuilder caPDef = childAny == null ? null : childAny.prefixFontStyle().defaultFontStyle();
        FontStyle.FontStyleBuilder pxPDef = parentX == null ? null : parentX.prefixFontStyle().defaultFontStyle();
        FontStyle.FontStyleBuilder paPDef = parentAny == null ? null : parentAny.prefixFontStyle().defaultFontStyle();
        FontStyle.FontStyleBuilder cxPFoc = childX.prefixFontStyle().focusedFontStyle();
        FontStyle.FontStyleBuilder caPFoc = childAny == null ? null : childAny.prefixFontStyle().focusedFontStyle();
        FontStyle.FontStyleBuilder pxPFoc = parentX == null ? null : parentX.prefixFontStyle().focusedFontStyle();
        FontStyle.FontStyleBuilder paPFoc = parentAny == null ? null : parentAny.prefixFontStyle().focusedFontStyle();
        FontStyle.FontStyleBuilder cxPSav = childX.prefixFontStyle().savedFontStyle();
        FontStyle.FontStyleBuilder caPSav = childAny == null ? null : childAny.prefixFontStyle().savedFontStyle();
        FontStyle.FontStyleBuilder pxPSav = parentX == null ? null : parentX.prefixFontStyle().savedFontStyle();
        FontStyle.FontStyleBuilder paPSav = parentAny == null ? null : parentAny.prefixFontStyle().savedFontStyle();
        // Cascade prefix font styles, then font styles.
        // Child sources are exhausted before parent sources.
        // prefix-selected: child(prefix-selected, prefix-default, selected, default),
        //                   parent(prefix-selected, prefix-default, selected, default)
        cascadeFontStyle(cxPSel,
                cxPSel, caPSel, cxPDef, caPDef, cxSel, caSel, cxDef, caDef,
                pxPSel, paPSel, pxPDef, paPDef, pxSel, paSel, pxDef, paDef);
        // prefix-focused: child(prefix-focused, prefix-default, focused, default),
        //                  parent(prefix-focused, prefix-default, focused, default)
        cascadeFontStyle(cxPFoc,
                cxPFoc, caPFoc, cxPDef, caPDef, cxFoc, caFoc, cxDef, caDef,
                pxPFoc, paPFoc, pxPDef, paPDef, pxFoc, paFoc, pxDef, paDef);
        // prefix-saved: child(prefix-saved, prefix-default, saved, default),
        //                parent(prefix-saved, prefix-default, saved, default)
        cascadeFontStyle(cxPSav,
                cxPSav, caPSav, cxPDef, caPDef, cxSav, caSav, cxDef, caDef,
                pxPSav, paPSav, pxPDef, paPDef, pxSav, paSav, pxDef, paDef);
        // prefix-default: child(prefix-default, default), parent(prefix-default, default)
        cascadeFontStyle(cxPDef,
                cxPDef, caPDef, cxDef, caDef,
                pxPDef, paPDef, pxDef, paDef);
        // prefix spacingPercent: child(prefix, font), parent(prefix, font)
        Double prefixSpacing = childX.prefixFontStyle().spacingPercent();
        if (prefixSpacing == null && childAny != null) prefixSpacing = childAny.prefixFontStyle().spacingPercent();
        if (prefixSpacing == null) prefixSpacing = childX.fontStyle().spacingPercent();
        if (prefixSpacing == null && childAny != null) prefixSpacing = childAny.fontStyle().spacingPercent();
        if (prefixSpacing == null && parentX != null) prefixSpacing = parentX.prefixFontStyle().spacingPercent();
        if (prefixSpacing == null && parentAny != null) prefixSpacing = parentAny.prefixFontStyle().spacingPercent();
        if (prefixSpacing == null && parentX != null) prefixSpacing = parentX.fontStyle().spacingPercent();
        if (prefixSpacing == null && parentAny != null) prefixSpacing = parentAny.fontStyle().spacingPercent();
        childX.prefixFontStyle().spacingPercent(prefixSpacing);
        // fontStyle selected: child(selected, default), parent(selected, default)
        cascadeFontStyle(cxSel,
                cxSel, caSel, cxDef, caDef,
                pxSel, paSel, pxDef, paDef);
        // fontStyle focused: child(focused, default), parent(focused, default)
        cascadeFontStyle(cxFoc,
                cxFoc, caFoc, cxDef, caDef,
                pxFoc, paFoc, pxDef, paDef);
        // fontStyle saved: child(saved, default), parent(saved, default)
        cascadeFontStyle(cxSav,
                cxSav, caSav, cxDef, caDef,
                pxSav, paSav, pxDef, paDef);
        // fontStyle default: child, parent
        cascadeFontStyle(cxDef, cxDef, caDef, pxDef, paDef);
        // fontStyle spacingPercent: child, parent
        Double fontSpacing = childX.fontStyle().spacingPercent();
        if (fontSpacing == null && childAny != null) fontSpacing = childAny.fontStyle().spacingPercent();
        if (fontSpacing == null && parentX != null) fontSpacing = parentX.fontStyle().spacingPercent();
        if (fontSpacing == null && parentAny != null) fontSpacing = parentAny.fontStyle().spacingPercent();
        childX.fontStyle().spacingPercent(fontSpacing);
        // Decoration fonts (independent of the main font). Selected/focused/saved fall back to
        // the decoration's own default (decorations are non-interactive, but the shared
        // HintFontStyle builds all four, so they must be non-null).
        for (int i = 0; i < childX.decorations().size(); i++) {
            HintFontStyle.HintFontStyleBuilder cxF = childX.decoration(i).fontStyle();
            HintFontStyle.HintFontStyleBuilder caF = childAny == null ? null : childAny.decoration(i).fontStyle();
            HintFontStyle.HintFontStyleBuilder pxF = parentX == null ? null : parentX.decoration(i).fontStyle();
            HintFontStyle.HintFontStyleBuilder paF = parentAny == null ? null : parentAny.decoration(i).fontStyle();
            FontStyle.FontStyleBuilder cxDDef = cxF.defaultFontStyle();
            FontStyle.FontStyleBuilder caDDef = caF == null ? null : caF.defaultFontStyle();
            FontStyle.FontStyleBuilder pxDDef = pxF == null ? null : pxF.defaultFontStyle();
            FontStyle.FontStyleBuilder paDDef = paF == null ? null : paF.defaultFontStyle();
            cascadeFontStyle(cxF.selectedFontStyle(), cxF.selectedFontStyle(),
                    caF == null ? null : caF.selectedFontStyle(), cxDDef, caDDef,
                    pxF == null ? null : pxF.selectedFontStyle(),
                    paF == null ? null : paF.selectedFontStyle(), pxDDef, paDDef);
            cascadeFontStyle(cxF.focusedFontStyle(), cxF.focusedFontStyle(),
                    caF == null ? null : caF.focusedFontStyle(), cxDDef, caDDef,
                    pxF == null ? null : pxF.focusedFontStyle(),
                    paF == null ? null : paF.focusedFontStyle(), pxDDef, paDDef);
            cascadeFontStyle(cxF.savedFontStyle(), cxF.savedFontStyle(),
                    caF == null ? null : caF.savedFontStyle(), cxDDef, caDDef,
                    pxF == null ? null : pxF.savedFontStyle(),
                    paF == null ? null : paF.savedFontStyle(), pxDDef, paDDef);
            cascadeFontStyle(cxDDef, cxDDef, caDDef, pxDDef, paDDef);
            Double spacing = cxF.spacingPercent();
            if (spacing == null && caF != null) spacing = caF.spacingPercent();
            if (spacing == null && pxF != null) spacing = pxF.spacingPercent();
            if (spacing == null && paF != null) spacing = paF.spacingPercent();
            cxF.spacingPercent(spacing);
        }
    }

      @SuppressWarnings("unchecked")
    private static class ComboMapConfigurationBuilder {
        /** A combo gets the commands of these properties in this order. */
        static final List<String> commandPropertyNames = List.of("select", "deselect",
                "deselect-all", "to", "start-move", "stop-move", "start-move-target",
                "stop-move-target", "start-move-hotspots", "stop-move-hotspots", "nudge",
                "nudge-target", "nudge-wheel", "nudge-hotspots", "shrink-overlay",
                "move-overlay-to", "move-target-to", "move-to", "move-range-to", "swap",
                "wheel-to", "press",
                "release",
                "toggle", "start-wheel", "stop-wheel", "save", "save-hints", "save-range",
                "save-match-lines", "save-no-match-lines", "unsave", "toggle-save", "clear",
                "sort-in-reading-order", "cycle-next", "cycle-previous", "cycle-first",
                "cycle-last", "cycle-next-completion",
                "cycle-previous-completion", "start", "stop", "scan",
                "write", "move-caret-to", "move-field-range-to", "delete-field-to",
                "undo", "redo", "copy", "copy-pattern", "copy-word-pattern", "cut", "paste",
                "complete", "open", "uppercase", "lowercase", "toggle-case", "rot13",
                "increment-number", "decrement-number", "increment-number-sequence",
                "decrement-number-sequence", "join", "join-without-space", "indent",
                "unindent", "replace-matches", "replace-first-match-of-each-line",
                "replace-characters", "format", "match-indent", "sort-lines", "retab",
                "retab-all-blanks", "end-with-line-break",
                "set-copy-destination-to",
                "set-paste-source-to", "start-recording", "stop-recording",
                "cancel-recording", "play",
                "replay", "type", "exit", "restart", "noop", "set-variable", "unset-variable",
                "reset-variables");
        final Map<String, Property<Map<Combo, List<Command>>>> commandPropertyByName =
                new LinkedHashMap<>();
        Property<Map<Combo, List<Command>>> macro;
        Property<Map<Combo, List<Command>>> mutateMode;

        public ComboMapConfigurationBuilder(String modeName,
                                            Map<PropertyKey, Property<?>> propertyByKey) {
            for (String commandPropertyName : commandPropertyNames)
                commandPropertyByName.put(commandPropertyName,
                        new ComboMapProperty(commandPropertyName, modeName, propertyByKey));
            macro = new ComboMapProperty("macro", modeName, propertyByKey);
            mutateMode = new ComboMapProperty("mutate-mode", modeName, propertyByKey);
        }

          private static class ComboMapProperty extends Property<Map<Combo, List<Command>>> {

            private ComboMapProperty(String name, String mode,
                                     Map<PropertyKey, Property<?>> propertyByKey) {
                super(name, mode, propertyByKey, new LinkedHashMap<>());
            }

            @Override
            void extend(Object parent_) {
                Map<Combo, List<Command>> parent =
                        (Map<Combo, List<Command>>) parent_;
                Set<Command> childCommands = new HashSet<>();
                Set<String> childCommandNames = new HashSet<>();
                for (List<Command> commands : builder.values()) {
                    childCommands.addAll(commands);
                    for (Command command : commands) {
                        String name = commandName(command);
                        if (name != null)
                            childCommandNames.add(name);
                    }
                }
                for (Map.Entry<Combo, List<Command>> parentEntry : parent.entrySet()) {
                    List<Command> existingBuilderCommands = builder.get(parentEntry.getKey());
                    for (Command parentCommand : parentEntry.getValue()) {
                        if (childCommands.contains(parentCommand))
                            continue;
                        String name = commandName(parentCommand);
                        if (name != null && childCommandNames.contains(name))
                            continue;
                        if (existingBuilderCommands == null) {
                            existingBuilderCommands = new ArrayList<>();
                            builder.put(parentEntry.getKey(), existingBuilderCommands);
                        }
                        existingBuilderCommands.add(parentCommand);
                    }
                }
            }

            private static String commandName(Command cmd) {
                if (cmd instanceof Command.Noop noop)
                    return noop.name();
                if (cmd instanceof Command.MacroCommand macroCommand)
                    return macroCommand.macro().name();
                return null;
            }
        }

        public Map<Combo, List<Command>> commandsByCombo() {
            Map<Combo, List<Command>> commandsByCombo = new LinkedHashMap<>();
            for (Property<Map<Combo, List<Command>>> commandProperty :
                    commandPropertyByName.values())
                add(commandsByCombo, commandProperty.builder);
            add(commandsByCombo, macro.builder);
            add(commandsByCombo, mutateMode.builder);
            return commandsByCombo;
        }

          private static void add(Map<Combo, List<Command>> commandsByCombo,
                                  Map<Combo, List<Command>> otherCommandsByCombo) {
              for (Map.Entry<Combo, List<Command>> entry : otherCommandsByCombo.entrySet()) {
                  Combo combo = entry.getKey();
                  if (combo == null)
                      continue;
                  List<Command> commands = entry.getValue();
                  commandsByCombo.computeIfAbsent(combo, combo1 -> new ArrayList<>())
                                 .addAll(commands);
              }
          }

        public ComboMap build() {
            return new ComboMap(commandsByCombo());
        }

    }

    private record PropertyKey(String modeName, String propertyName) {
        @Override
        public String toString() {
            return modeName + "." + propertyName;
        }
    }

    private static class Property<T> {
        final PropertyKey propertyKey;
        final T builder;
        final Map<Combo, List<Command>> mutateModeCommands = new LinkedHashMap<>();
        final Set<ModePropertyPath> setPropertyPaths = new HashSet<>();
        PropertyKey parentPropertyKey;

        private Property(String name, String mode,
                         Map<PropertyKey, Property<?>> propertyByKey, T builder) {
            this.propertyKey = new PropertyKey(mode, name);
            this.builder = builder;
            propertyByKey.put(propertyKey, this);
        }

        /**
         * For default properties only.
         */
        private Property(String name, T builder) {
            this.propertyKey = new PropertyKey(null, name);
            this.builder = builder;
        }

        void parsePropertyReference(String propertyKey, String propertyValue,
                                    Map<PropertyKey, Set<PropertyKey>> childPropertiesByParentProperty,
                                    Set<PropertyKey> nonRootPropertyKeys) {
            String[] propertyKeySplit = propertyKey.split("\\.");
            String propertyKeyMode = propertyKeySplit[0];
            String property = propertyKeySplit[1]; // "indicator"
            if (propertyValue.endsWith(property)) {
                // snap-mode.indicator=normal-mode.indicator
                String propertyValueMode =
                        propertyValue.substring(0, propertyValue.indexOf('.'));
                if (propertyValueMode.equals(propertyKeyMode))
                    throw new IllegalArgumentException(
                            "Invalid property reference " + propertyKey + "=" +
                            propertyValue + ": a property cannot reference itself");
                if (parentPropertyKey != null &&
                    !parentPropertyKey.modeName().equals(propertyValueMode))
                    throw new IllegalArgumentException(
                            "Invalid property reference " + propertyKey + "=" +
                            propertyValue + ": " + this.propertyKey +
                            " already references " + parentPropertyKey);
                parentPropertyKey =
                        new PropertyKey(propertyValueMode, this.propertyKey.propertyName);
                childPropertiesByParentProperty.computeIfAbsent(
                                                                parentPropertyKey, propertyReference -> new HashSet<>())
                                                        .add(this.propertyKey);
                nonRootPropertyKeys.add(this.propertyKey);
            }
            else
                throw new IllegalArgumentException(
                        "Invalid property reference " + propertyKey + "=" +
                        propertyValue + ": expected " + propertyKey +
                        "=<reference mode>." + property);
        }

        void parseReferenceOr(String propertyKey, String propertyValue,
                              Consumer<T> parser,
                              Map<PropertyKey, Set<PropertyKey>> childPropertiesByParentProperty,
                              Set<PropertyKey> nonRootPropertyKeys) {
            if (propertyValue.endsWith(propertyKey.substring(propertyKey.indexOf('.'))))
                // grid-mode.position-history.save=hint-mode.position-history.save
                parsePropertyReference(propertyKey, propertyValue,
                        childPropertiesByParentProperty, nonRootPropertyKeys);
            else
                parser.accept(builder);
        }

        void extend(Object parent_) {
            throw new IllegalStateException();
        };

    }

}
