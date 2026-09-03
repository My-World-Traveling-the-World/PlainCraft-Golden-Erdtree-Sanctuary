package local.plaincraft.erdtreesanctuary.mixin;

import local.plaincraft.erdtreesanctuary.SanctuaryRuntime;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = MultiNoiseBiomeSource.class, priority = 500)
public abstract class MultiNoiseBiomeSourceMixin {
    @Inject(method = "getNoiseBiome", at = @At("HEAD"), cancellable = true)
    private void plaincraft$useSanctuaryBiome(int quartX, int quartY, int quartZ, Climate.Sampler sampler,
                                               CallbackInfoReturnable<Holder<Biome>> callback) {
        Holder<Biome> biome = SanctuaryRuntime.biomeAt(sampler, quartX * 4, quartZ * 4);
        if (biome != null) {
            callback.setReturnValue(biome);
        }
    }
}
