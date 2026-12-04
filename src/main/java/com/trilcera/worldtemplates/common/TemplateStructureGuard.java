package com.trilcera.worldtemplates.common;

import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

import java.nio.file.Path;

/** Decide si una estructura nueva se mete en la zona de la plantilla (solo Overworld). */
public final class TemplateStructureGuard {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static MinecraftServer cachedServer;
    private static TemplateBounds cachedBounds;
    private static int logged;

    private TemplateStructureGuard() {
    }

    public static boolean overlapsTemplate(LevelAccessor accessor, StructureStart start) {
        if (start == null || !start.isValid()) {
            return false;
        }
        ServerLevel level = accessor instanceof WorldGenRegion region ? region.getLevel()
                : accessor instanceof ServerLevel server ? server : null;
        if (level == null || level.dimension() != Level.OVERWORLD) {
            return false;
        }
        TemplateBounds bounds = boundsFor(level.getServer());
        if (bounds == null) {
            return false;
        }
        BoundingBox box = start.getBoundingBox();
        if (!bounds.intersects(box.minX(), box.minZ(), box.maxX(), box.maxZ())) {
            return false;
        }
        if (logged < 20) {
            logged++;
            LOGGER.info("[Trilcera Templates] Skipped a structure at {} {}: it overlaps the template area", box.getCenter(),
                    logged == 20 ? "(no more of these messages this session)" : "");
        }
        return true;
    }

    private static synchronized TemplateBounds boundsFor(MinecraftServer server) {
        if (server != cachedServer) {
            cachedServer = server;
            logged = 0;
            Path templateRoot = null;
            try {
                templateRoot = TemplateInstaller.resolveTemplateRoot(net.minecraftforge.fml.loading.FMLPaths.GAMEDIR.get());
            } catch (Exception ignored) {
                // sin plantilla instalada: solo cuentan los limites del propio mundo
            }
            cachedBounds = TemplateBounds.forWorld(server.getWorldPath(LevelResource.ROOT).normalize(), templateRoot);
        }
        return cachedBounds;
    }
}
