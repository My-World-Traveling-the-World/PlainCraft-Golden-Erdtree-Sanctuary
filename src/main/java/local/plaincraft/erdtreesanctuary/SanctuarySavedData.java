package local.plaincraft.erdtreesanctuary;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.ChunkStorage;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.biome.Climate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import java.util.function.LongSupplier;

public final class SanctuarySavedData extends SavedData {
    public static final String ID = "plaincraft_erdtree_sanctuary";
    private static final int EXTERNAL_HYDROLOGY_VERSION = 1;
    private long seed;
    private int centerX;
    private int centerZ;
    private boolean initialized;
    private boolean treeStarted;
    private boolean lazyTreeMode;
    private boolean snapshotInjected;
    private final Set<Integer> occupiedMarkets = new HashSet<>();
    private TreeHeartMarket.SaveCheck treeHeartCheck;
    // 实体区块重载时重新观察。缺员记录仅在本次运行、连续两轮都看见空摊时有效。
    private final Map<Integer, Long> missingMarkets = new HashMap<>();
    private String snapshotFormat = "";
    private boolean externalHydrologyInitialized;
    private SanctuaryExternalHydrology externalHydrology = SanctuaryExternalHydrology.empty();
    private final Map<UUID, ParticleQuality> playerParticleQuality = new HashMap<>();

    public static SanctuarySavedData create() {
        return new SanctuarySavedData();
    }

    public static SanctuarySavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        SanctuarySavedData data = new SanctuarySavedData();
        data.seed = tag.getLong("Seed");
        data.centerX = tag.getInt("CenterX");
        data.centerZ = tag.getInt("CenterZ");
        data.initialized = tag.getBoolean("Initialized");
        data.treeStarted = tag.getBoolean("TreeStarted");
        data.lazyTreeMode = tag.contains("LazyTreeMode") ? tag.getBoolean("LazyTreeMode") : !data.treeStarted;
        data.snapshotInjected = tag.getBoolean("SnapshotInjected");
        for (int floor : tag.getIntArray("TreeHeartMarkets")) {
            data.occupiedMarkets.add(floor);
        }
        data.snapshotFormat = tag.getString("SnapshotFormat");
        data.externalHydrologyInitialized = tag.getInt("ExternalHydrologyVersion") == EXTERNAL_HYDROLOGY_VERSION;
        if (data.externalHydrologyInitialized && tag.contains("ExternalHydrology")) {
            data.externalHydrology = SanctuaryExternalHydrology.load(tag.getCompound("ExternalHydrology"));
        }
        CompoundTag qualities = tag.getCompound("PlayerParticleQuality");
        for (String key : qualities.getAllKeys()) {
            try {
                data.playerParticleQuality.put(UUID.fromString(key), ParticleQuality.byName(qualities.getString(key)));
            } catch (IllegalArgumentException ignored) {
            }
        }
        return data;
    }

    public SanctuaryLayout initialize(long worldSeed) {
        return initialize(worldSeed, (Climate.Sampler) null);
    }

    public SanctuaryLayout initialize(long worldSeed, Climate.Sampler sampler) {
        if (!initialized) {
            SanctuaryLayout layout = sampler == null ? SanctuaryLayout.select(worldSeed) : SanctuaryLayout.select(worldSeed, sampler);
            seed = worldSeed;
            centerX = layout.centerX();
            centerZ = layout.centerZ();
            initialized = true;
            lazyTreeMode = true;
            setDirty();
        }
        return layout();
    }

    public SanctuaryLayout initializeSelected(long worldSeed, SanctuaryLayout selected) {
        if (!initialized) {
            seed = worldSeed;
            centerX = selected.centerX();
            centerZ = selected.centerZ();
            initialized = true;
            lazyTreeMode = true;
            setDirty();
        }
        return layout();
    }

    public SanctuaryLayout layout() {
        return new SanctuaryLayout(seed, centerX, centerZ);
    }

    public boolean initialized() {
        return initialized;
    }

    public boolean treeStarted() {
        return treeStarted;
    }

    public void markTreeStarted() {
        treeStarted = true;
        setDirty();
    }

    public boolean lazyTreeMode() {
        return lazyTreeMode;
    }

    public boolean snapshotInjected() {
        return snapshotInjected;
    }

    CompletableFuture<Boolean> checkTreeHeart(ChunkStorage storage) {
        return checkTreeHeart(storage::read, System::nanoTime);
    }

    synchronized CompletableFuture<Boolean> checkTreeHeart(
            Function<ChunkPos, CompletableFuture<Optional<CompoundTag>>> reader, LongSupplier clock) {
        if (snapshotInjected && occupiedMarkets.isEmpty()
                && (treeHeartCheck == null || treeHeartCheck.retryDue(clock.getAsLong()))) {
            treeHeartCheck = new TreeHeartMarket.SaveCheck(layout(), reader, clock);
        }
        return treeHeartStatus();
    }

    synchronized CompletableFuture<Boolean> treeHeartStatus() {
        if (snapshotInjected && !occupiedMarkets.isEmpty()) return CompletableFuture.completedFuture(true);
        return treeHeartCheck == null ? CompletableFuture.completedFuture(false) : treeHeartCheck.result;
    }

    synchronized void releaseTreeHeartCheck() {
        // 只取消本世界等待命令反馈的派生任务，存储层自行管理原始读请求。
        if (treeHeartCheck != null) treeHeartCheck.result.cancel(false);
        treeHeartCheck = null;
    }

    boolean marketOccupied(int floor) {
        return occupiedMarkets.contains(floor);
    }

    synchronized void markMarketOccupied(int floor) {
        missingMarkets.remove(floor);
        if (occupiedMarkets.add(floor)) {
            if (treeHeartCheck != null) treeHeartCheck.result.complete(true);
            setDirty();
        }
    }

    boolean marketReadyForArrival(int floor, long tick) {
        if (!marketOccupied(floor)) return true;
        Long previous = missingMarkets.put(floor, tick);
        return previous != null && tick - previous == TreeHeartMarket.CHECK_INTERVAL;
    }

    public String snapshotFormat() {
        return snapshotFormat;
    }

    public synchronized SanctuaryExternalHydrology externalHydrology(ServerLevel level, SanctuaryLayout layout) {
        if (!externalHydrologyInitialized) {
            externalHydrology = SanctuaryExternalHydrology.plan(level, layout, snapshotInjected);
            externalHydrologyInitialized = true;
            setDirty();
        }
        return externalHydrology;
    }

    public void markSnapshotInjected(String format) {
        // 首次安装中断时保存的兜底河网没有快照河口。续装成功后按实际出口重算一次。
        if (!snapshotInjected) externalHydrologyInitialized = false;
        snapshotInjected = true;
        snapshotFormat = format;
        treeStarted = true;
        lazyTreeMode = false;
        setDirty();
    }

    public ParticleQuality particleQuality(UUID playerId) {
        return playerParticleQuality.getOrDefault(playerId, ParticleQuality.HIGH);
    }

    public void setParticleQuality(UUID playerId, ParticleQuality quality) {
        playerParticleQuality.put(playerId, quality);
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putLong("Seed", seed);
        tag.putInt("CenterX", centerX);
        tag.putInt("CenterZ", centerZ);
        tag.putBoolean("Initialized", initialized);
        tag.putBoolean("TreeStarted", treeStarted);
        tag.putBoolean("LazyTreeMode", lazyTreeMode);
        tag.putBoolean("SnapshotInjected", snapshotInjected);
        tag.putIntArray("TreeHeartMarkets", occupiedMarkets.stream().mapToInt(Integer::intValue).sorted().toArray());
        tag.putString("SnapshotFormat", snapshotFormat);
        tag.putInt("ExternalHydrologyVersion", EXTERNAL_HYDROLOGY_VERSION);
        tag.put("ExternalHydrology", externalHydrology.save());
        CompoundTag qualities = new CompoundTag();
        playerParticleQuality.forEach((playerId, quality) -> qualities.putString(playerId.toString(), quality.name()));
        tag.put("PlayerParticleQuality", qualities);
        return tag;
    }
}
