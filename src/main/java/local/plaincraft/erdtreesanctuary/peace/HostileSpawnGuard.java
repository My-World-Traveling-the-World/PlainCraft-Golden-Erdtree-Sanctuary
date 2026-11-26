package local.plaincraft.erdtreesanctuary.peace;

import local.plaincraft.erdtreesanctuary.GoldenErdtreeSanctuaryMod;
import local.plaincraft.erdtreesanctuary.SanctuarySavedData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.Level;

public final class HostileSpawnGuard {
    private HostileSpawnGuard() {
    }

    public static boolean shouldBlock(ServerLevel level, Entity entity) {
        // 按主世界和圣域边界拦截，城市及其他维度照常生成。
        if (!SanctuaryPeacefulZone.isEnabled() || level.dimension() != Level.OVERWORLD || !isHostile(entity)) {
            return false;
        }
        SanctuarySavedData data = GoldenErdtreeSanctuaryMod.data(level);
        if (!data.initialized()) {
            return false;
        }
        return data.layout().contains(entity.getBlockX(), entity.getBlockZ());
    }

    private static boolean isHostile(Entity entity) {
        return entity instanceof Enemy || entity.getType().getCategory() == MobCategory.MONSTER;
    }
}
