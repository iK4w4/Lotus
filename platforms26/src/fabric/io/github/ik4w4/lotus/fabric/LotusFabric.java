package io.github.ik4w4.lotus.fabric;
import io.github.ik4w4.lotus.common.LotusCommon;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
public final class LotusFabric implements ModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("lotuscore");
    @Override public void onInitialize() { LOGGER.info(LotusCommon.bootLine("Fabric 26.3")); }
}
