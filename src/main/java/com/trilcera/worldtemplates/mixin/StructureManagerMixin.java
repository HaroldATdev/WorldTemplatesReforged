package com.trilcera.worldtemplates.mixin;

import com.trilcera.worldtemplates.common.TemplateStructureGuard;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.StructureAccess;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Toda estructura nueva (de Minecraft o de cualquier mod) se confirma aqui al generar un chunk. Si se mete en la
 * zona de la plantilla no se empieza: sus piezas dentro de la plantilla nunca se generarian y quedaria cortada.
 */
@Mixin(StructureManager.class)
public abstract class StructureManagerMixin {
    @Shadow
    @Final
    private LevelAccessor level;

    @Inject(method = "setStartForStructure", at = @At("HEAD"), cancellable = true)
    private void worldtemplates$keepOutOfTemplate(SectionPos pos, Structure structure, StructureStart start,
                                                  StructureAccess access, CallbackInfo ci) {
        if (TemplateStructureGuard.overlapsTemplate(this.level, start)) {
            ci.cancel();
        }
    }
}
