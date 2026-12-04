package com.trilcera.worldtemplates.client;

import com.mojang.logging.LogUtils;
import com.trilcera.worldtemplates.client.gui.TrilceraConfigScreen;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.fml.ModLoadingContext;
import org.slf4j.Logger;

/** Client-only setup, kept out of the mod class so a dedicated server never loads these classes. */
public final class WorldTemplatesClientSetup {
    private static final Logger LOGGER = LogUtils.getLogger();

    private WorldTemplatesClientSetup() {
    }

    /** In-game config screen (Mod List -> select mod -> Config button). */
    public static void registerConfigScreen() {
        try {
            ModLoadingContext.get().registerExtensionPoint(
                    ConfigScreenHandler.ConfigScreenFactory.class,
                    () -> new ConfigScreenHandler.ConfigScreenFactory(
                            (minecraft, parent) -> new TrilceraConfigScreen(parent)));
            LOGGER.info("Registered Trilcera config screen");
        } catch (Exception e) {
            LOGGER.warn("Could not register config screen: {}", e.getMessage());
        }
    }
}
