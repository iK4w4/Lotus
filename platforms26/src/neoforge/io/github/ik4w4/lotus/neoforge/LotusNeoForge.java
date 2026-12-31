package io.github.ik4w4.lotus.neoforge;
import io.github.ik4w4.lotus.common.LotusCommon;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
@Mod("lotuscore")
public final class LotusNeoForge {
    private static final Logger LOGGER = LoggerFactory.getLogger("lotuscore");
    public LotusNeoForge() { LOGGER.info(LotusCommon.bootLine("NeoForge 26.3")); }
}
