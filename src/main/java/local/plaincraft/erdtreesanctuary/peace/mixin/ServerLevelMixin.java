package local.plaincraft.erdtreesanctuary.peace.mixin;

import java.util.stream.Stream;
import local.plaincraft.erdtreesanctuary.peace.SanctuaryPeacefulZone;
import local.plaincraft.erdtreesanctuary.peace.HostileSpawnGuard;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerLevel.class)
public abstract class ServerLevelMixin {
    @Inject(
        method = "addEntity(Lnet/minecraft/world/entity/Entity;)Z",
        at = @At("HEAD"),
        cancellable = true
    )
    private void plaincraft$blockHostileEntityBeforeAdd(Entity entity, CallbackInfoReturnable<Boolean> callback) {
        ServerLevel level = (ServerLevel) (Object) this;
        if (HostileSpawnGuard.shouldBlock(level, entity)) {
            SanctuaryPeacefulZone.recordPreAddBlocked();
            callback.setReturnValue(false);
        }
    }

    @ModifyVariable(
        method = "addLegacyChunkEntities(Ljava/util/stream/Stream;)V",
        at = @At("HEAD"),
        argsOnly = true
    )
    private Stream<Entity> plaincraft$filterLegacyChunkEntities(Stream<Entity> entities) {
        return plaincraft$filterSanctuaryHostiles(entities);
    }

    @ModifyVariable(
        method = "addWorldGenChunkEntities(Ljava/util/stream/Stream;)V",
        at = @At("HEAD"),
        argsOnly = true
    )
    private Stream<Entity> plaincraft$filterWorldGenChunkEntities(Stream<Entity> entities) {
        return plaincraft$filterSanctuaryHostiles(entities);
    }

    private Stream<Entity> plaincraft$filterSanctuaryHostiles(Stream<Entity> entities) {
        ServerLevel level = (ServerLevel) (Object) this;
        // 关闭后直接使用原始流，避免遍历时逐实体检查。
        if (!SanctuaryPeacefulZone.isEnabled()) {
            return entities;
        }
        return entities.filter(entity -> {
            if (!HostileSpawnGuard.shouldBlock(level, entity)) {
                return true;
            }
            SanctuaryPeacefulZone.recordStreamBlocked();
            return false;
        });
    }
}
