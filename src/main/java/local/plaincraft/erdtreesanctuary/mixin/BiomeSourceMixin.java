package local.plaincraft.erdtreesanctuary.mixin;

import java.util.LinkedHashSet;
import java.util.Set;
import local.plaincraft.erdtreesanctuary.SanctuaryRuntime;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BiomeSource.class)
public abstract class BiomeSourceMixin {
    @Inject(method = "possibleBiomes", at = @At("RETURN"), cancellable = true)
    private void plaincraft$includeSanctuaryBiomes(CallbackInfoReturnable<Set<Holder<Biome>>> callback) {
        if (!((Object)this instanceof MultiNoiseBiomeSource) || SanctuaryRuntime.biomes().isEmpty()) return;
        Set<Holder<Biome>> biomes = new LinkedHashSet<>(callback.getReturnValue());
        biomes.addAll(SanctuaryRuntime.biomes());
        callback.setReturnValue(Set.copyOf(biomes));
    }
}
