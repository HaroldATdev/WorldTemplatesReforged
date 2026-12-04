package com.trilcera.worldtemplates;

import com.mojang.logging.LogUtils;
import com.trilcera.worldtemplates.server.DedicatedBootstrap;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.loading.FMLPaths;
import org.slf4j.Logger;

@Mod(WorldTemplates.MODID)
public class WorldTemplates {
    public static final String MODID = "worldtemplates";
    private static final Logger LOGGER = LogUtils.getLogger();

    public WorldTemplates() {
        if (FMLEnvironment.dist == Dist.DEDICATED_SERVER) {
            // The mod constructor runs before the dedicated server opens its world.
            try {
                DedicatedBootstrap.createWorldIfMissing(FMLPaths.GAMEDIR.get());
            } catch (Exception e) {
                LOGGER.error("[Trilcera Templates] Could not create the world from the template", e);
            }
            return;
        }

        Config.register();
        try {
            // A world recreation cut off by a crash or power loss is finished or undone before any world loads.
            com.trilcera.worldtemplates.api.WorldTemplatesApi.recoverInterrupted(FMLPaths.GAMEDIR.get().resolve("saves"));
        } catch (Exception e) {
            LOGGER.error("[Trilcera Templates] Could not repair an interrupted world recreation", e);
        }
        LOGGER.info("World Templates Reforged initialized!");
        LOGGER.info("Button text: {}", Config.INSTANCE.buttonText.get());
        // Client-only classes live in WorldTemplatesClientSetup so a dedicated server never loads them.
        com.trilcera.worldtemplates.client.WorldTemplatesClientSetup.registerConfigScreen();
    }
}
