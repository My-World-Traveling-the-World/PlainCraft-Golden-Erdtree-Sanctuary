package local.plaincraft.erdtreesanctuary;

import java.io.IOException;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.IntStream;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BubbleColumnBlock;

/** 用原版注册表往返交易数据和摊位台账，不创建世界。 */
public final class TreeHeartMarketCheck {
    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
        var ops = registries.createSerializationContext(NbtOps.INSTANCE);
        var layout = new SanctuaryLayout(57, -8192, 4096);
        var data = SanctuarySavedData.create();
        data.initializeSelected(57, layout);
        data.markSnapshotInjected("erdtree_snapshot_v1");
        if (data.treeHeartStatus().join()) throw new AssertionError("旧地形误报树心城");
        checkSavedCounters(layout);
        Set<UUID> identities = new HashSet<>();
        Set<Integer> floors = new HashSet<>();
        for (var stall : TreeHeartMarket.STALLS) {
            var feet = stall.position(layout);
            if (!feet.equals(new BlockPos(-8200, stall.floor() + 1, 4086))
                    || !identities.add(stall.identity(57)) || !floors.add(stall.floor())
                    || stall.identity(57).equals(stall.identity(58))) {
                throw new AssertionError("摊位坐标或身份异常 " + stall);
            }
            var offers = stall.stock();
            var encoded = MerchantOffers.CODEC.encodeStart(ops, offers).getOrThrow();
            var decoded = MerchantOffers.CODEC.parse(ops, encoded).getOrThrow();
            if (decoded.size() != 2 || !decoded.getFirst().getBaseCostA().is(Items.EMERALD)
                    || !decoded.getFirst().getResult().is(stall.product())
                    || decoded.getFirst().getResult().getCount() != stall.quantity()
                    || !decoded.getLast().getResult().is(stall.souvenir())) {
                throw new AssertionError("交易往返异常 " + stall);
            }
            if (data.marketOccupied(stall.floor()) || !data.marketReadyForArrival(stall.floor(), 40)) {
                throw new AssertionError("新摊首轮入驻异常");
            }
            data.markMarketOccupied(stall.floor());
            data = SanctuarySavedData.load(data.save(new CompoundTag(), registries), registries);
            if (!data.snapshotInjected() || !data.treeHeartStatus().join() || !data.layout().equals(layout)
                    || !floors.stream().allMatch(data::marketOccupied)) throw new AssertionError("摊位记录丢失");
        }
        if (floors.size() != 8) throw new AssertionError(floors);
        checkRecovery(data);
        checkLifts(layout);
        System.out.println("TreeHeartMarketCheck PASS stalls=8 offers=16 recovery=PASS lifts=8 savedCounters=PASS"
                + " retry=PASS concurrent=PASS reload=PASS");
    }

    private static void checkSavedCounters(SanctuaryLayout layout) {
        var chunk = new CompoundTag();
        var entities = new ListTag();
        chunk.put("block_entities", entities);
        BlockPos barrel = TreeHeartMarket.STALLS.getLast().position(layout).east();
        entities.add(counterBlock("minecraft:barrel", barrel));
        entities.add(counterBlock("minecraft:lectern", TreeHeartMarket.STALLS.getFirst().position(layout).east().north()));
        if (TreeHeartMarket.hasCounter(chunk, layout)) throw new AssertionError("跨层柜台误报");
        entities.add(counterBlock("minecraft:lectern", barrel.north()));
        if (!TreeHeartMarket.hasCounter(chunk, layout)
                || TreeHeartMarket.hasCounter(chunk, new SanctuaryLayout(57, 0, 0))) {
            throw new AssertionError("未到访摊位的地形识别错误");
        }
        checkReadFailures(layout, chunk);
        checkWorldSwitch(layout, chunk);
    }

    private static void checkReadFailures(SanctuaryLayout layout, CompoundTag chunk) {
        var saved = SanctuarySavedData.create();
        saved.initializeSelected(57, layout);
        var clock = new AtomicLong();
        var calls = new AtomicInteger();
        var first = new CompletableFuture<Optional<CompoundTag>>();
        var last = new CompletableFuture<Optional<CompoundTag>>();
        Function<ChunkPos, CompletableFuture<Optional<CompoundTag>>> read = pos -> {
            if (!pos.equals(new ChunkPos(-513, 255))) throw new AssertionError("读取了其他区块 " + pos);
            return switch (calls.incrementAndGet()) {
                case 1 -> first;
                case 2 -> throw new IllegalStateException("模拟存储层同步拒绝");
                case 3 -> last;
                default -> throw new AssertionError("重复读取摊位区块");
            };
        };
        if (saved.checkTreeHeart(read, clock::get).join() || calls.get() != 0) {
            throw new AssertionError("无快照时触发了存档查询");
        }
        saved.markSnapshotInjected("erdtree_snapshot_v1");
        long delay = TreeHeartMarket.SaveCheck.RETRY_NANOS;
        var pending = saved.checkTreeHeart(read, clock::get);
        clock.addAndGet(2 * delay);
        if (saved.checkTreeHeart(read, clock::get) != pending
                || !"正在核对树心城地形，请稍后重试。".equals(TreeHeartMarket.guideError(pending))) {
            throw new AssertionError("慢读取被重复发起或误判为缺席");
        }
        first.completeExceptionally(new IOException("模拟首次异步读取失败"));
        clock.addAndGet(delay - 1);
        if (saved.checkTreeHeart(read, clock::get) != pending || !pending.isCompletedExceptionally()
                || !TreeHeartMarket.READ_FAILURE.equals(TreeHeartMarket.guideError(pending))) {
            throw new AssertionError("异步失败被缓存为缺席或冷却时间过短");
        }
        clock.incrementAndGet();
        var refused = saved.checkTreeHeart(read, clock::get);
        if (calls.get() != 2 || !TreeHeartMarket.READ_FAILURE.equals(TreeHeartMarket.guideError(refused))
                || saved.checkTreeHeart(read, clock::get) != refused) {
            throw new AssertionError("同步失败未限频");
        }
        clock.addAndGet(delay);
        var concurrent = IntStream.range(0, 32).parallel()
                .mapToObj(i -> saved.checkTreeHeart(read, clock::get)).toList();
        var retry = concurrent.getFirst();
        if (calls.get() != 3 || retry.isDone() || concurrent.stream().anyMatch(query -> query != retry)) {
            throw new AssertionError("并发命令未共享重试");
        }
        last.complete(Optional.of(chunk));
        clock.addAndGet(delay);
        if (TreeHeartMarket.guideError(retry) != null || !retry.join()
                || saved.checkTreeHeart(read, clock::get) != retry) {
            throw new AssertionError("读取恢复后没有保留定位结果");
        }
    }

    private static void checkWorldSwitch(SanctuaryLayout layout, CompoundTag chunk) {
        var saved = SanctuarySavedData.create();
        saved.initializeSelected(57, layout);
        saved.markSnapshotInjected("erdtree_snapshot_v1");
        var oldRead = new CompletableFuture<Optional<CompoundTag>>();
        var old = saved.checkTreeHeart(pos -> oldRead, System::nanoTime);
        saved.releaseTreeHeartCheck();
        var absent = saved.checkTreeHeart(pos -> CompletableFuture.completedFuture(Optional.empty()), () -> 0);
        oldRead.complete(Optional.of(chunk));
        if (!old.isCancelled() || oldRead.isCancelled() || absent.join()
                || !"本世界未找到树心城灯亭。".equals(TreeHeartMarket.guideError(absent))
                || saved.checkTreeHeart(pos -> { throw new AssertionError("重读已确认的空区块"); }, () -> Long.MAX_VALUE) != absent) {
            throw new AssertionError("前档的延迟回调干扰了新档结果");
        }
        saved.releaseTreeHeartCheck();
        var slowRead = new CompletableFuture<Optional<CompoundTag>>();
        var pending = saved.checkTreeHeart(pos -> slowRead, System::nanoTime);
        saved.markMarketOccupied(83);
        slowRead.complete(Optional.empty());
        if (!pending.join() || !saved.treeHeartStatus().join()) throw new AssertionError("迟到的空记录覆盖摊主台账");
    }

    private static CompoundTag counterBlock(String id, BlockPos pos) {
        var entity = new CompoundTag();
        entity.putString("id", id);
        entity.putInt("x", pos.getX());
        entity.putInt("y", pos.getY());
        entity.putInt("z", pos.getZ());
        return entity;
    }

    private static void checkRecovery(SanctuarySavedData saved) {
        if (saved.marketReadyForArrival(83, 40) || saved.marketReadyForArrival(203, 80)
                || saved.marketReadyForArrival(83, 120) || !saved.marketReadyForArrival(83, 160)) {
            throw new AssertionError("跨层、间断或连续缺员判断有误");
        }
        saved.markMarketOccupied(83);
        if (saved.marketReadyForArrival(83, 200)) throw new AssertionError("误补已经出现的摊主");
        saved.markMarketOccupied(83);
        if (saved.marketReadyForArrival(83, 240)) throw new AssertionError("实体加载后缺员记录未清空");
    }

    private static void checkLifts(SanctuaryLayout layout) {
        int[] floors = {83, 203, 363, 523, 723, 883, 1003, 1123, 1253};
        for (int i = 0; i < floors.length - 1; i++) {
            boolean south = i % 2 == 0;
            BlockPos outlet = new BlockPos(layout.centerX() + (south ? 22 : 18), floors[i],
                layout.centerZ() - (south ? 37 : 41));
            if (!TreeHeartLift.isLanding(layout, outlet)
                    || TreeHeartLift.isLanding(layout, outlet.above())
                    || TreeHeartLift.isLanding(layout, outlet.east())
                    || TreeHeartLift.isLanding(layout, outlet.offset(south ? -4 : 4, 0, 0))) {
                throw new AssertionError("下行落脚范围异常 " + outlet);
            }
            var hint = TreeHeartLift.directions(layout, floors[i]).getString();
            if (!hint.contains("上行走" + (south ? "南" : "北")) || !hint.contains("到 Y=" + floors[i + 1])
                    || hint.contains("下行走") != (i > 0) || !hint.contains("X=-8198") || !hint.contains("Z=4086")) {
                throw new AssertionError(hint);
            }
        }
        var magma = Blocks.MAGMA_BLOCK.defaultBlockState();
        var bubbles = Blocks.BUBBLE_COLUMN.defaultBlockState();
        if (!TreeHeartLift.downwardColumn(magma, bubbles.setValue(BubbleColumnBlock.DRAG_DOWN, true))
                || TreeHeartLift.downwardColumn(magma, bubbles.setValue(BubbleColumnBlock.DRAG_DOWN, false))
                || TreeHeartLift.downwardColumn(magma, Blocks.WATER.defaultBlockState())
                || TreeHeartLift.downwardColumn(Blocks.STONE.defaultBlockState(), bubbles)
                || !TreeHeartLift.directions(layout, 1253).getString().contains("日轮殿")) {
            throw new AssertionError("气泡柱或冠顶引导误判");
        }
    }
}
