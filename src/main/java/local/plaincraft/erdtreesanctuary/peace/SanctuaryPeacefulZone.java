package local.plaincraft.erdtreesanctuary.peace;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;
import local.plaincraft.erdtreesanctuary.GoldenErdtreeSanctuaryMod;
import local.plaincraft.erdtreesanctuary.SanctuaryLayout;
import local.plaincraft.erdtreesanctuary.SanctuarySavedData;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.fabricmc.fabric.api.biome.v1.ModificationPhase;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SanctuaryPeacefulZone {
    private static final String MOD_ID = GoldenErdtreeSanctuaryMod.MOD_ID;
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID + "/peaceful_zone");
    private static volatile boolean enabled;

    private SanctuaryPeacefulZone() {
    }

    public static boolean isEnabled() {
        return enabled;
    }
    private static final AtomicLong PRE_ADD_BLOCKED = new AtomicLong();
    private static final AtomicLong STREAM_BLOCKED = new AtomicLong();
    private static final AtomicLong FALLBACK_REMOVED = new AtomicLong();
    private static final AtomicLong BOUNDARY_REMOVED = new AtomicLong();
    private static final AtomicLong LAST_REPORTED = new AtomicLong();

    public static void register() {
        enabled = readEnabled();
        // 关闭时同时保留群系刷怪表，并让实体 Mixin 跳过和平区检查。
        if (!enabled) {
            LOGGER.info("黄金树圣域和平区已关闭。");
            return;
        }
        BiomeModifications.create(ResourceLocation.fromNamespaceAndPath(MOD_ID, "remove_hostile_spawns"))
            .add(
                ModificationPhase.POST_PROCESSING,
                BiomeSelectors.includeByKey(
                    GoldenErdtreeSanctuaryMod.SANCTUARY_CORE_BIOME,
                    GoldenErdtreeSanctuaryMod.SANCTUARY_BIOME,
                    GoldenErdtreeSanctuaryMod.SANCTUARY_OUTER_BIOME,
                    GoldenErdtreeSanctuaryMod.SANCTUARY_TRANSITION_BIOME
                ),
                context -> context.getSpawnSettings().clearSpawns(MobCategory.MONSTER)
            );

        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (HostileSpawnGuard.shouldBlock(level, entity)) {
                entity.discard();
                FALLBACK_REMOVED.incrementAndGet();
            }
        });

        ServerWorldEvents.LOAD.register((server, level) -> {
            if (level.dimension() != Level.OVERWORLD) {
                return;
            }
            SanctuarySavedData data = GoldenErdtreeSanctuaryMod.data(level);
            if (!data.initialized()) {
                return;
            }
            SanctuaryLayout layout = data.layout();
            LOGGER.info(
                "黄金树圣域和平区已开启，中心=({}, {})，半径={}，包括过渡带。",
                layout.centerX(), layout.centerZ(), SanctuaryLayout.MAX_RADIUS
            );
        });

        ServerTickEvents.END_WORLD_TICK.register(level -> {
            if (level.dimension() != Level.OVERWORLD || level.getGameTime() % 1200L != 0L) {
                return;
            }
            long total = blockedCount();
            long previous = LAST_REPORTED.getAndSet(total);
            if (total > previous) {
                LOGGER.info(
                    "黄金树圣域和平区最近一分钟拦截 {} 个敌对生物，累计 {} 个。",
                    total - previous, total
                );
            }
        });
    }

    private static boolean readEnabled() {
        Path path = FabricLoader.getInstance().getConfigDir().resolve("plaincraft_erdtree_sanctuary.properties");
        try {
            if (Files.notExists(path)) {
                Files.writeString(path, "# Restart the game or server after editing.\npeacefulZoneEnabled=true\n");
                return true;
            }
            Properties properties = new Properties();
            try (BufferedReader reader = Files.newBufferedReader(path)) {
                properties.load(reader);
            }
            String value = properties.getProperty("peacefulZoneEnabled", "true").trim();
            if ("false".equalsIgnoreCase(value)) {
                return false;
            }
            if (!"true".equalsIgnoreCase(value)) {
                LOGGER.warn("和平区配置 peacefulZoneEnabled 应为 true 或 false，当前值为 {}，使用默认值 true。", value);
            }
        } catch (IOException | IllegalArgumentException exception) {
            LOGGER.warn("无法读取或创建黄金树圣域配置 {}，和平区保持开启。", path, exception);
        }
        return true;
    }

    public static void recordPreAddBlocked() {
        PRE_ADD_BLOCKED.incrementAndGet();
    }

    public static void recordStreamBlocked() {
        STREAM_BLOCKED.incrementAndGet();
    }

    public static void recordBoundaryRemoved() {
        BOUNDARY_REMOVED.incrementAndGet();
    }

    private static long blockedCount() {
        return PRE_ADD_BLOCKED.get() + STREAM_BLOCKED.get() + FALLBACK_REMOVED.get()
            + BOUNDARY_REMOVED.get();
    }
}
