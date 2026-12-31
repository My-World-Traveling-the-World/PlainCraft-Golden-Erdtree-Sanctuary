package local.plaincraft.erdtreesanctuary;

import com.mojang.brigadier.Command;
import local.plaincraft.erdtreesapling.ErdtreeGenerationManager;
import local.plaincraft.erdtreesanctuary.peace.SanctuaryPeacefulZone;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerWorldEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.Registry;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.util.datafix.DataFixTypes;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public final class GoldenErdtreeSanctuaryMod implements ModInitializer {
    public static final String MOD_ID = "plaincraft_erdtree_sanctuary";
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    public static final ResourceKey<Biome> SANCTUARY_BIOME = ResourceKey.create(
        Registries.BIOME, ResourceLocation.fromNamespaceAndPath(MOD_ID, "erdtree_sanctuary")
    );
    public static final ResourceKey<Biome> SANCTUARY_CORE_BIOME = ResourceKey.create(
        Registries.BIOME, ResourceLocation.fromNamespaceAndPath(MOD_ID, "erdtree_sanctuary_core")
    );
    public static final ResourceKey<Biome> SANCTUARY_OUTER_BIOME = ResourceKey.create(
        Registries.BIOME, ResourceLocation.fromNamespaceAndPath(MOD_ID, "erdtree_sanctuary_outer")
    );
    public static final ResourceKey<Biome> SANCTUARY_TRANSITION_BIOME = ResourceKey.create(
        Registries.BIOME, ResourceLocation.fromNamespaceAndPath(MOD_ID, "erdtree_sanctuary_transition")
    );
    public static final SimpleParticleType GOLD_LEAF = particle("gold_leaf");
    public static final SimpleParticleType WHITE_GOLD_MOTE = particle("white_gold_mote");
    public static final SimpleParticleType GOLD_SPARK = particle("gold_spark");
    public static final SimpleParticleType GOLD_WISP = particle("gold_wisp");
    private static final SavedData.Factory<SanctuarySavedData> DATA_FACTORY =
        new SavedData.Factory<>(SanctuarySavedData::create, SanctuarySavedData::load, DataFixTypes.LEVEL);

    @Override
    public void onInitialize() {
        SnapshotProgress.register();
        Function<ServerLevel, int[]> center = world -> {
            SanctuarySavedData saved = data(world);
            SanctuaryLayout layout = saved.initialized() ? saved.layout() : ErdtreeSnapshotInstaller.selectLayout(world);
            return new int[]{layout.centerX(), layout.centerZ()};
        };
        FabricLoader.getInstance().getObjectShare().put(MOD_ID + ":center_v1", center);
        // 跨模组规划只读取已注册的主世界布局。后台线程无需访问 SavedData、重选位置或加载区块。
        Function<ServerLevel, int[]> bounds = level -> {
            if (level == null || level.dimension() != Level.OVERWORLD) return null;
            var context = SanctuaryRuntime.get(level.getChunkSource().randomState().sampler());
            if (context == null) return null;
            SanctuaryLayout layout = context.layout();
            if (context.snapshotInjected()) {
                // MCA 由区块中心选入。圆外的区块边角也属于已发布的地形。
                return new int[]{layout.centerX(), layout.centerZ(), SanctuaryLayout.MAX_RADIUS, 16};
            }
            return new int[]{layout.centerX(), layout.centerZ(), SanctuaryLayout.MAX_RADIUS};
        };
        FabricLoader.getInstance().getObjectShare().put(MOD_ID + ":bounds_v1", bounds);
        PayloadTypeRegistry.playS2C().register(SanctuarySnapshotPayload.TYPE, SanctuarySnapshotPayload.CODEC);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerLevel overworld = server.overworld();
            SanctuarySavedData data = data(overworld);
            SanctuaryLayout layout = data.layout();
            VoxyLodSnapshotInstaller.SnapshotMetadata metadata = VoxyLodSnapshotInstaller.snapshotMetadata();
            SanctuarySnapshotPayload payload = new SanctuarySnapshotPayload(
                SanctuarySnapshotPayload.PROTOCOL,
                data.snapshotInjected() && metadata.available(),
                Level.OVERWORLD.location().toString(),
                layout.centerX(),
                layout.centerZ(),
                metadata.format(),
                metadata.identityHash()
            );
            if (ServerPlayNetworking.canSend(handler.player, SanctuarySnapshotPayload.TYPE)) {
                ServerPlayNetworking.send(handler.player, payload);
                LOGGER.info(
                    "Sent Golden Erdtree snapshot metadata to {}: injected={}, center=({}, {}), hash={}.",
                    handler.player.getGameProfile().getName(), payload.snapshotInjected(),
                    payload.centerX(), payload.centerZ(), abbreviated(payload.snapshotHash())
                );
            }
        });
        ServerWorldEvents.LOAD.register((server, level) -> {
            if (level.dimension() != Level.OVERWORLD) return;
            // 0.7.13：登记主世界 BiomeSource，供 BiomeSourceMixin#possibleBiomes 做维度隔离。
            // 必须在任何区块生成之前完成，因此放在本回调最前面。
            SanctuaryRuntime.markOverworldSource(
                level.getChunkSource().getGenerator().getBiomeSource());
            SanctuarySavedData data = data(level);
            boolean newWorld = !data.initialized();
            SnapshotProgress.stage(newWorld ? "选择位置" : "检查存档");
            var sampler = level.getChunkSource().randomState().sampler();
            SanctuaryLayout selected = newWorld ? ErdtreeSnapshotInstaller.selectLayout(level) : null;
            SanctuaryLayout layout = selected == null
                ? data.initialize(level.getSeed(), sampler)
                : data.initializeSelected(level.getSeed(), selected);
            SnapshotProgress.stage("核对地形快照");
            ErdtreeSnapshotInstaller.Result snapshot = ErdtreeSnapshotInstaller.install(level, data, layout, newWorld);
            SnapshotProgress.terrainResult(snapshot);
            data.checkTreeHeart(level.getChunkSource().chunkMap);
            if (snapshot == ErdtreeSnapshotInstaller.Result.INJECTED) SnapshotProgress.stage("衔接外围河道");
            SanctuaryExternalHydrology externalHydrology = data.externalHydrology(level, layout);
            if (snapshot == ErdtreeSnapshotInstaller.Result.INJECTED) SnapshotProgress.finishVoxy();
            var biomes = level.registryAccess().registryOrThrow(Registries.BIOME);
            SanctuaryRuntime.register(sampler, layout,
                biomes.getHolderOrThrow(SANCTUARY_CORE_BIOME),
                biomes.getHolderOrThrow(SANCTUARY_BIOME),
                biomes.getHolderOrThrow(SANCTUARY_OUTER_BIOME),
                biomes.getHolderOrThrow(SANCTUARY_TRANSITION_BIOME),
                externalHydrology, snapshot.injected());
            invalidateBiomeCache();
            if (!snapshot.injected() && data.lazyTreeMode()) {
                activateLazyTree(level, data, layout);
            }
        });
        ServerWorldEvents.UNLOAD.register((server, level) -> {
            if (level.dimension() == Level.OVERWORLD) {
                data(level).releaseTreeHeartCheck();
                SanctuaryRuntime.unmarkOverworldSource(
                    level.getChunkSource().getGenerator().getBiomeSource());
                SanctuaryRuntime.unregister(level.getChunkSource().randomState().sampler());
                invalidateBiomeCache();
            }
        });
        ServerChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
            if (level.dimension() == Level.OVERWORLD) {
                SanctuaryBiomeWriter.apply(chunk, level.getChunkSource().randomState().sampler());
            }
        });
        // 和平区的世界加载监听需要在圣域布局初始化之后执行。
        SanctuaryPeacefulZone.register();
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(TreeHeartLift::allowDamage);
        ServerTickEvents.END_WORLD_TICK.register(this::tickWorld);
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
            Commands.literal("erdtree").then(Commands.literal("sanctuary")
                .then(Commands.literal("locate")
                    .requires(source -> source.hasPermission(2))
                    .executes(context -> {
                        try {
                            ServerLevel level = context.getSource().getServer().overworld();
                            SanctuarySavedData saved = data(level);
                            SanctuaryLayout layout = saved.initialize(level.getSeed());
                            context.getSource().sendSuccess(() -> Component.literal(
                                "黄金树圣域中心: X=" + layout.centerX() + " Z=" + layout.centerZ()
                            ), false);
                            var check = saved.checkTreeHeart(level.getChunkSource().chunkMap);
                            check.whenCompleteAsync((present, error) -> {
                                if (check.isCancelled() || level.getServer().overworld() != level) return;
                                if (error != null) {
                                    context.getSource().sendFailure(Component.literal(TreeHeartMarket.READ_FAILURE));
                                } else if (present) {
                                    context.getSource().sendSuccess(() -> TreeHeartLift.entry(layout), false);
                                }
                            }, level.getServer());
                            return Command.SINGLE_SUCCESS;
                        } catch (RuntimeException exception) {
                            LOGGER.error("Failed to locate the Golden Erdtree sanctuary", exception);
                            context.getSource().sendFailure(Component.literal("黄金树圣域定位失败，请查看日志。"));
                            return 0;
                        }
                    }))
                .then(Commands.literal("guide").executes(context -> {
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    ServerLevel level = player.serverLevel();
                    if (level.dimension() != Level.OVERWORLD) {
                        context.getSource().sendFailure(Component.literal("请在主世界查询树心城路线。"));
                        return 0;
                    }
                    SanctuarySavedData saved = data(level);
                    String error = TreeHeartMarket.guideError(saved.checkTreeHeart(level.getChunkSource().chunkMap));
                    if (error != null) {
                        context.getSource().sendFailure(Component.literal(error));
                        return 0;
                    }
                    SanctuaryLayout layout = saved.layout();
                    if (Math.abs(player.getX() - layout.centerX()) > 360
                            || Math.abs(player.getZ() - layout.centerZ()) > 360) {
                        context.getSource().sendFailure(Component.literal("靠近黄金树后可查询树心城路线。"));
                        return 0;
                    }
                    int floor = player.getBlockY() - 1;
                    context.getSource().sendSuccess(() -> floor < TreeHeartMarket.STALLS.getFirst().floor()
                        ? TreeHeartLift.entry(layout) : TreeHeartLift.directions(layout, floor), false);
                    return Command.SINGLE_SUCCESS;
                }))
                .then(Commands.literal("particles")
                    .executes(context -> {
                        ServerPlayer player = context.getSource().getPlayerOrException();
                        ParticleQuality quality = data(context.getSource().getLevel()).particleQuality(player.getUUID());
                        context.getSource().sendSuccess(() -> Component.literal("圣域粒子画质: " + quality.name()), false);
                        return Command.SINGLE_SUCCESS;
                    })
                    .then(qualityCommand("off", ParticleQuality.OFF))
                    .then(qualityCommand("low", ParticleQuality.LOW))
                    .then(qualityCommand("medium", ParticleQuality.MEDIUM))
                    .then(qualityCommand("high", ParticleQuality.HIGH))
                    .then(qualityCommand("cinematic", ParticleQuality.CINEMATIC))))
        ));
    }

    private static void invalidateBiomeCache() {
        Object hook = FabricLoader.getInstance().getObjectShare().get(
                "plaincraft-lithostitched-biome-optimizer:invalidate_layout_v1");
        if (hook instanceof Runnable invalidate) invalidate.run();
    }

    private static String abbreviated(String value) {
        return value == null || value.length() <= 12 ? String.valueOf(value) : value.substring(0, 12);
    }

    private void tickWorld(ServerLevel level) {
        if (level.dimension() != Level.OVERWORLD) return;
        SanctuarySavedData worldData = data(level);
        if (worldData.snapshotInjected() && level.getGameTime() % TreeHeartMarket.CHECK_INTERVAL == 0) {
            TreeHeartMarket.welcomeVisitors(level, worldData);
        }
        spawnSanctuaryParticles(level, worldData);
        if (level.getGameTime() % 160 == 0) {
            playSanctuaryAmbience(level);
        }
        if (worldData.lazyTreeMode()) {
            if (!worldData.treeStarted() && level.getGameTime() % 1200 == 0) {
                activateLazyTree(level, worldData, worldData.initialize(level.getSeed()));
            }
            return;
        }
        if (level.getGameTime() % 100 != 0) return;
        if (worldData.treeStarted()) return;
        SanctuaryLayout layout = worldData.initialize(level.getSeed());
        BlockPos center = new BlockPos(layout.centerX(), 0, layout.centerZ());
        if (!level.hasChunkAt(center)) return;
        int surfaceY = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, layout.centerX(), layout.centerZ());
        BlockPos origin = new BlockPos(layout.centerX(), surfaceY, layout.centerZ());
        UUID automaticOwner = UUID.nameUUIDFromBytes((MOD_ID + ":" + level.getSeed()).getBytes(StandardCharsets.UTF_8));
        if (ErdtreeGenerationManager.start(level, origin, automaticOwner) == ErdtreeGenerationManager.StartResult.STARTED) {
            worldData.markTreeStarted();
        }
    }

    private void activateLazyTree(ServerLevel level, SanctuarySavedData worldData, SanctuaryLayout layout) {
        int originalSurfaceY = level.getChunkSource().getGenerator().getBaseHeight(
            layout.centerX(), layout.centerZ(), Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            level, level.getChunkSource().randomState()
        );
        int surfaceY = layout.targetSurfaceTop(
            layout.centerX(), layout.centerZ(), level.getSeaLevel(), originalSurfaceY - 1
        ) + 1;
        BlockPos origin = new BlockPos(layout.centerX(), surfaceY, layout.centerZ());
        UUID automaticOwner = UUID.nameUUIDFromBytes((MOD_ID + ":" + level.getSeed()).getBytes(StandardCharsets.UTF_8));
        ErdtreeGenerationManager.LazyStartResult result = ErdtreeGenerationManager.activateLazy(level, origin, automaticOwner);
        if (result == ErdtreeGenerationManager.LazyStartResult.STARTED
            || result == ErdtreeGenerationManager.LazyStartResult.RESUMED
            || result == ErdtreeGenerationManager.LazyStartResult.ALREADY_ACTIVE) {
            worldData.markTreeStarted();
            LOGGER.info("Golden Erdtree lazy chunk generation active at {}, {}, {} ({})",
                origin.getX(), origin.getY(), origin.getZ(), result);
        } else {
            LOGGER.warn("Unable to activate Golden Erdtree lazy chunk generation at {}, {}, {}: {}",
                origin.getX(), origin.getY(), origin.getZ(), result);
        }
    }

    private void spawnSanctuaryParticles(ServerLevel level, SanctuarySavedData worldData) {
        SanctuaryLayout layout = data(level).initialize(level.getSeed());
        RandomSource random = level.random;
        for (ServerPlayer player : level.players()) {
            ParticleQuality quality = worldData.particleQuality(player.getUUID());
            if (quality == ParticleQuality.OFF || level.getGameTime() % quality.interval() != 0) continue;
            BlockPos playerPos = player.blockPosition();
            if (!layout.contains(playerPos.getX(), playerPos.getZ())) {
                continue;
            }
            double dx = player.getX() - layout.centerX();
            double dz = player.getZ() - layout.centerZ();
            double centerDistance = Math.sqrt(dx * dx + dz * dz);
            double guideX = centerDistance > 1.0 ? -dx / centerDistance * 0.018 : 0.0;
            double guideZ = centerDistance > 1.0 ? -dz / centerDistance * 0.018 : 0.0;
            int budget = quality.budget() + (centerDistance < 1300.0 ? quality.budget() / 2 : 0);
            for (int index = 0; index < budget; index++) {
                double x = player.getX() + random.nextDouble() * 52.0 - 26.0;
                double z = player.getZ() + random.nextDouble() * 52.0 - 26.0;
                double y = player.getY() + 4.0 + random.nextDouble() * 28.0;
                double curlX = guideX + (random.nextDouble() - 0.5) * 0.018;
                double curlZ = guideZ + (random.nextDouble() - 0.5) * 0.018;
                if (index % 4 == 0) {
                    sendParticle(level, player, GOLD_LEAF, x, y + 12.0, z, curlX, -0.018, curlZ);
                } else if (index % 4 == 1) {
                    sendParticle(level, player, WHITE_GOLD_MOTE, x, y, z, curlX * 0.45, 0.002, curlZ * 0.45);
                } else if (index % 4 == 2 && centerDistance < 2000.0) {
                    sendParticle(level, player, GOLD_SPARK, x, y - 2.0, z, curlX * 0.35, 0.024, curlZ * 0.35);
                } else {
                    sendParticle(level, player, GOLD_WISP, x, y + 5.0, z, curlX * 1.3, 0.004, curlZ * 1.3);
                }
            }
            if (centerDistance < 1000.0 && random.nextInt(4) == 0) {
                level.sendParticles(player, ParticleTypes.TOTEM_OF_UNDYING, true,
                    player.getX(), player.getY() + 14.0, player.getZ(), 5, 16.0, 18.0, 16.0, 0.02);
            }
        }
    }

    private void playSanctuaryAmbience(ServerLevel level) {
        SanctuaryLayout layout = data(level).initialize(level.getSeed());
        for (ServerPlayer player : level.players()) {
            BlockPos position = player.blockPosition();
            if (!layout.contains(position.getX(), position.getZ())) continue;
            level.playSound(null, position, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.AMBIENT, 0.22F,
                0.65F + level.random.nextFloat() * 0.3F);
            if (level.random.nextInt(5) == 0) {
                level.playSound(null, position.above(12), SoundEvents.BEACON_AMBIENT, SoundSource.AMBIENT, 0.12F, 0.72F);
            }
        }
    }

    private static void sendParticle(ServerLevel level, ServerPlayer player, SimpleParticleType type,
                                     double x, double y, double z, double velocityX, double velocityY, double velocityZ) {
        level.sendParticles(player, type, true, x, y, z, 0, velocityX, velocityY, velocityZ, 1.0);
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<net.minecraft.commands.CommandSourceStack>
    qualityCommand(String name, ParticleQuality quality) {
        return Commands.literal(name).executes(context -> {
            ServerPlayer player = context.getSource().getPlayerOrException();
            SanctuarySavedData data = data(context.getSource().getLevel());
            data.setParticleQuality(player.getUUID(), quality);
            context.getSource().sendSuccess(() -> Component.literal("你的圣域粒子画质已设为: " + quality.name()), false);
            return Command.SINGLE_SUCCESS;
        });
    }

    public static SanctuarySavedData data(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(DATA_FACTORY, SanctuarySavedData.ID);
    }

    private static SimpleParticleType particle(String path) {
        return Registry.register(BuiltInRegistries.PARTICLE_TYPE,
            ResourceLocation.fromNamespaceAndPath(MOD_ID, path), FabricParticleTypes.simple());
    }
}
