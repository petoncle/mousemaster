package mousemaster.pattern;

import mousemaster.screen.Area;

/**
 * @param area null for the whole text of the last scan.
 */
public record PatternConfiguration(String register, MatchSyntax syntax, MatchCase matchCase,
                                   Area area, double cellXPercent, double cellYPercent,
                                   int cellCharacterOffset, boolean cycleMoveRequired,
                                   boolean cycleWrapEnabled) {
}
