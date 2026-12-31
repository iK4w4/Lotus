package io.github.ik4w4.lotus.common;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.core.level.LevelCurve;
/** Platform-neutral Lotus Core proof: pure logic shared by Paper/Fabric/NeoForge. */
public final class LotusCommon {
    private LotusCommon() {}
    public static String bootLine(String platform) {
        return "LotusCore common proof on " + platform
            + " | maxBalance=" + CoinMath.formatCompact(CoinMath.DEFAULT_MAX_BALANCE)
            + " | milestones=" + LevelCurve.defaultMilestoneBonus().size();
    }
}
