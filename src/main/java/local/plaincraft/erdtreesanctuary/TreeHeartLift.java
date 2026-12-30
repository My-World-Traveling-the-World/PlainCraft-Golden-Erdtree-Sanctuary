package local.plaincraft.erdtreesanctuary;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BubbleColumnBlock;
import net.minecraft.world.level.block.state.BlockState;

/** 相邻升降井交替位于平台南、北两侧。所有坐标相对已安装的圣域中心。 */
final class TreeHeartLift {
    private static final int CROWN = 1253;
    private static final int SHAFT_X = 20;
    private static final int SHAFT_Z = -39;

    static boolean allowDamage(LivingEntity living, DamageSource source, float amount) {
        if (!(living instanceof ServerPlayer player) || !source.is(DamageTypes.HOT_FLOOR)
                || player.level().dimension() != Level.OVERWORLD) return true;
        var level = player.serverLevel();
        var data = GoldenErdtreeSanctuaryMod.data(level);
        if (!data.snapshotInjected()) return true;
        // 与原版 stepOn 取同一支撑方块。拆掉岩浆块或气泡柱后恢复普通地面规则。
        BlockPos floor = player.getOnPosLegacy();
        if (!isLanding(data.layout(), floor)) return true;
        return !downwardColumn(level.getBlockState(floor), level.getBlockState(floor.above()));
    }

    static boolean isLanding(SanctuaryLayout layout, BlockPos floor) {
        for (int i = 0; i < TreeHeartMarket.STALLS.size(); i++) {
            if (TreeHeartMarket.STALLS.get(i).floor() == floor.getY()) {
                int shift = i % 2 == 0 ? 2 : -2;
                return floor.getX() == layout.centerX() + SHAFT_X + shift
                    && floor.getZ() == layout.centerZ() + SHAFT_Z + shift;
            }
        }
        return false;
    }

    static boolean downwardColumn(BlockState base, BlockState water) {
        return base.is(Blocks.MAGMA_BLOCK) && water.is(Blocks.BUBBLE_COLUMN)
            && water.getValue(BubbleColumnBlock.DRAG_DOWN);
    }

    static Component entry(SanctuaryLayout layout) {
        return Component.literal("抱枝门外  X=" + (layout.centerX() + 20) + "  Y=74  Z=" + (layout.centerZ() + 170)
            + "\n向北沿地灯进城，西南角白金灯亭有第一封信。树心城内输入 /erdtree sanctuary guide 查看换乘。");
    }

    static Component directions(SanctuaryLayout layout, int y) {
        if (y >= CROWN) {
            return Component.literal("树冠平台 · 向东进入日轮殿，沿右手边的书廊找灯下的木桶。"
                + "\n下行走北侧青色水梯，返回云间书院。");
        }
        var stalls = TreeHeartMarket.STALLS;
        int index = 0;
        while (index + 1 < stalls.size() && stalls.get(index + 1).floor() <= y) index++;
        var stall = stalls.get(index);
        BlockPos counter = stall.position(layout).east(2);
        int next = index + 1 < stalls.size() ? stalls.get(index + 1).floor() : CROWN;
        String up = index % 2 == 0 ? "南" : "北";
        String down = index % 2 == 0 ? "北" : "南";
        return Component.literal("第 " + (index + 1) + " 封信 · " + stall.name()
            + "的灯亭  X=" + counter.getX() + "  Y=" + counter.getY() + "  Z=" + counter.getZ()
            + "\n沿西南斜桥去读信。上行走" + up + "侧浅蓝水梯，到 Y=" + next
            + (index == 0 ? "。" : "。下行走" + down + "侧青色水梯。"));
    }

    private TreeHeartLift() {}
}
