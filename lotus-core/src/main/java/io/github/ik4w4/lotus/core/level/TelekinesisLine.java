package io.github.ik4w4.lotus.core.level;

/**
 * Pure Telekinesis status-line logic, shared by every surface that
 * prints the toggle state (Core level info today; the toggle command
 * itself lives in LotusSkills and should use this too).
 *
 * Rule: below the unlock level the line says locked and NEVER shows
 * ON/OFF - the stored toggle defaults to on, so printing it produced
 * the contradictory "ON (unlocks at Level 6)" at Level 5. ON/OFF is
 * shown only once unlocked (level &gt;= unlock level).
 */
public final class TelekinesisLine {

    private TelekinesisLine() { }

    /** True once {@code level} reaches the unlock level. */
    public static boolean unlocked(int level, int unlockLevel) {
        return level >= unlockLevel;
    }

    /**
     * State text only: "locked (unlocks at Level 6)" below the unlock
     * level (whatever the stored toggle says), else "ON" / "OFF".
     */
    public static String state(int level, int unlockLevel, boolean on) {
        if (!unlocked(level, unlockLevel)) {
            return "locked (unlocks at Level " + unlockLevel + ")";
        }
        return on ? "ON" : "OFF";
    }

    /** Full line: "Telekinesis: locked (unlocks at Level 6)" / ": ON". */
    public static String line(int level, int unlockLevel, boolean on) {
        return "Telekinesis: " + state(level, unlockLevel, on);
    }
}
