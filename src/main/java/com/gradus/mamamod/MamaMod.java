package com.gradus.mamamod;

import com.mojang.logging.LogUtils;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import org.slf4j.Logger;

@Mod(MamaMod.MODID)
public class MamaMod {
    public static final String MODID = "mamamod";
    public static final Logger LOGGER = LogUtils.getLogger();

    public MamaMod() {
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, MamaConfig.SPEC, "mamamod-common.toml");
        MinecraftForge.EVENT_BUS.register(new MamaEvents());
        LOGGER.info("Мод на маму загружен. Мама уже набирает номер...");
    }
}
