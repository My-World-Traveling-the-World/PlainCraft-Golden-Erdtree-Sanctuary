package local.plaincraft.erdtreesanctuary.peace.mixin;

import local.plaincraft.erdtreesanctuary.peace.SanctuaryPeacefulZone;
import local.plaincraft.erdtreesanctuary.peace.HostileSpawnGuard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mob.class)
public abstract class MobMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void plaincraft$removeHostileEnteringSanctuary(CallbackInfo callback) {
        Mob mob = (Mob) (Object) this;
        // 每 16 tick 检查一次，处理从外部走进圣域的敌对生物。
        if ((mob.tickCount & 15) != 0 || !(mob.level() instanceof ServerLevel level)) {
            return;
        }
        if (HostileSpawnGuard.shouldBlock(level, mob)) {
            SanctuaryPeacefulZone.recordBoundaryRemoved();
            mob.discard();
            callback.cancel();
        }
    }
}
