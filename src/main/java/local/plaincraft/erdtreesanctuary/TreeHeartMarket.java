package local.plaincraft.erdtreesanctuary;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.LongSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerData;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.npc.VillagerType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 树心城西南灯亭。八层共用同一根竖轴，只在玩家走到这一层时安置摊主。 */
final class TreeHeartMarket {
    private static final Logger LOGGER = LoggerFactory.getLogger(GoldenErdtreeSanctuaryMod.MOD_ID);
    static final int CHECK_INTERVAL = 40;
    static final String READ_FAILURE = "树心城存档读取失败，请稍后重试。";

    record Stall(int floor, String name, VillagerProfession trade, Item product, int quantity, Item souvenir) {
        BlockPos position(SanctuaryLayout layout) {
            return new BlockPos(layout.centerX() - 8, floor + 1, layout.centerZ() - 10);
        }

        UUID identity(long seed) {
            String key = "plaincraft:tree_market/" + seed + "/" + floor;
            return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
        }

        MerchantOffers stock() {
            MerchantOffers offers = new MerchantOffers();
            // 常驻摊主不参与村庄寻路和职业轮换，货量独立于村民的工作站补货。
            offers.add(new MerchantOffer(new ItemCost(Items.EMERALD), new ItemStack(product, quantity), 65535, 0, 0));
            offers.add(new MerchantOffer(new ItemCost(Items.EMERALD, 2), new ItemStack(souvenir), 65535, 0, 0));
            return offers;
        }
    }

    static final List<Stall> STALLS = List.of(
        new Stall(83, "阿穗", VillagerProfession.FARMER, Items.BREAD, 4, Items.HONEY_BOTTLE),
        new Stall(203, "珀生", VillagerProfession.MASON, Items.YELLOW_STAINED_GLASS, 8, Items.SPYGLASS),
        new Stall(363, "织秋", VillagerProfession.SHEPHERD, Items.LIGHT_BLUE_WOOL, 4, Items.CYAN_BANNER),
        new Stall(523, "青芷", VillagerProfession.FARMER, Items.CORNFLOWER, 6, Items.FLOWERING_AZALEA),
        new Stall(723, "阿铎", VillagerProfession.TOOLSMITH, Items.CHAIN, 3, Items.NOTE_BLOCK),
        new Stall(883, "白翎", VillagerProfession.FLETCHER, Items.ARROW, 12, Items.WHITE_BANNER),
        new Stall(1003, "怀曜", VillagerProfession.CARTOGRAPHER, Items.LANTERN, 2, Items.COMPASS),
        new Stall(1123, "叶书", VillagerProfession.LIBRARIAN, Items.PAPER, 12, Items.WRITABLE_BOOK)
    );

    // 旧档只记录了快照格式。只读本世界已保存的一个区块，不申请区块票，也不依赖当前整合包的地形版本。
    static final class SaveCheck {
        static final long RETRY_NANOS = TimeUnit.SECONDS.toNanos(5);
        final CompletableFuture<Boolean> result;
        private volatile long failedAt;

        SaveCheck(SanctuaryLayout layout, Function<ChunkPos, CompletableFuture<Optional<CompoundTag>>> reader,
                  LongSupplier clock) {
            ChunkPos column = new ChunkPos(STALLS.getFirst().position(layout));
            CompletableFuture<Boolean> read;
            try {
                read = reader.apply(column).thenApply(chunk -> chunk.isPresent() && hasCounter(chunk.get(), layout));
            } catch (RuntimeException error) {
                read = CompletableFuture.failedFuture(error);
            }
            // 从本次失败结束时开始计时。迟到的回调只接触本次检查，不影响后续读档。
            result = read.whenComplete((present, error) -> {
                if (error != null) {
                    failedAt = clock.getAsLong();
                    LOGGER.warn("读取树心城摊位记录失败 {}", column, error);
                }
            });
        }

        boolean retryDue(long now) {
            return result.isCompletedExceptionally() && now - failedAt >= RETRY_NANOS;
        }
    }

    static String guideError(CompletableFuture<Boolean> status) {
        return switch (status.state()) {
            case RUNNING -> "正在核对树心城地形，请稍后重试。";
            case FAILED, CANCELLED -> READ_FAILURE;
            case SUCCESS -> status.resultNow() ? null : "本世界未找到树心城灯亭。";
        };
    }

    static boolean hasCounter(CompoundTag chunk, SanctuaryLayout layout) {
        var entities = chunk.getList("block_entities", Tag.TAG_COMPOUND);
        var counters = new HashMap<BlockPos, String>();
        for (int i = 0; i < entities.size(); i++) {
            var entity = entities.getCompound(i);
            String id = entity.getString("id");
            if (id.equals("minecraft:barrel") || id.equals("minecraft:lectern")) {
                counters.put(new BlockPos(entity.getInt("x"), entity.getInt("y"), entity.getInt("z")), id);
            }
        }
        for (Stall stall : STALLS) {
            BlockPos barrel = stall.position(layout).east();
            if ("minecraft:barrel".equals(counters.get(barrel))
                    && "minecraft:lectern".equals(counters.get(barrel.north()))) return true;
        }
        return false;
    }

    static void welcomeVisitors(ServerLevel level, SanctuarySavedData data) {
        if (level.players().isEmpty()) return;
        SanctuaryLayout layout = data.layout();
        // 八座摊亭在同一个竖向区块内。区块开始模拟和实体读回是两件事。
        BlockPos column = STALLS.getFirst().position(layout);
        if (!level.isPositionEntityTicking(column) || !level.areEntitiesLoaded(ChunkPos.asLong(column))) return;
        for (Stall stall : STALLS) {
            BlockPos feet = stall.position(layout);
            if (level.players().stream().noneMatch(player -> !player.isSpectator()
                    && feet.closerToCenterThan(player.position(), 32))) continue;
            UUID uuid = stall.identity(level.getSeed());
            if (level.getEntity(uuid) != null) {
                data.markMarketOccupied(stall.floor());
                continue;
            }
            // 铜地板、货桶和讲台都在摊主所在区块。旧地形和拆过的摊位没有这组标志。
            if (!level.getBlockState(feet.below()).is(Blocks.WAXED_CUT_COPPER)
                    || !level.getBlockState(feet.east()).is(Blocks.BARREL)
                    || !level.getBlockState(feet.east().north()).is(Blocks.LECTERN)) continue;
            if (!level.isEmptyBlock(feet) || !level.isEmptyBlock(feet.above())
                    || !level.getEntitiesOfClass(LivingEntity.class, new AABB(feet).expandTowards(0, 1, 0)).isEmpty()) continue;
            if (!data.marketReadyForArrival(stall.floor(), level.getGameTime())) continue;
            Villager vendor = new Villager(EntityType.VILLAGER, level);
            vendor.setUUID(uuid);
            vendor.moveTo(feet, -90, 0);
            vendor.setYHeadRot(-90);
            vendor.setNoAi(true);
            vendor.setPersistenceRequired();
            vendor.setCustomName(Component.literal(stall.name()));
            vendor.setVillagerData(new VillagerData(VillagerType.PLAINS, stall.trade(), 1));
            vendor.setOffers(stall.stock());
            if (level.addFreshEntity(vendor)) {
                data.markMarketOccupied(stall.floor());
                LOGGER.info("树心城摊主 {} 已入驻 {}", stall.name(), feet);
            }
        }
    }

    private TreeHeartMarket() {}
}
