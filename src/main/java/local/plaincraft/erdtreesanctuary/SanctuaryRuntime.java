package local.plaincraft.erdtreesanctuary;

import java.util.IdentityHashMap;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;

public final class SanctuaryRuntime {
    private static final Map<Climate.Sampler, Context> CONTEXTS = new IdentityHashMap<>();
    private static volatile SamplerContext[] contextSnapshot = new SamplerContext[0];
    private static volatile SamplerContext lastLookup;

    private SanctuaryRuntime() {
    }

    private static final Set<Holder<Biome>> SANCTUARY_BIOMES = Collections.synchronizedSet(new LinkedHashSet<>());

    public static synchronized void register(Climate.Sampler sampler, SanctuaryLayout layout,
                                             Holder<Biome> coreBiome, Holder<Biome> middleBiome,
                                             Holder<Biome> outerBiome, Holder<Biome> transitionBiome,
                                             SanctuaryExternalHydrology externalHydrology) {
        CONTEXTS.put(sampler, new Context(
            layout, coreBiome, middleBiome, outerBiome, transitionBiome, externalHydrology
        ));
        rebuildSnapshot();
        SANCTUARY_BIOMES.add(coreBiome);
        SANCTUARY_BIOMES.add(middleBiome);
        SANCTUARY_BIOMES.add(outerBiome);
        SANCTUARY_BIOMES.add(transitionBiome);
    }

    public static synchronized void unregister(Climate.Sampler sampler) {
        CONTEXTS.remove(sampler);
        rebuildSnapshot();
    }

    public static Context get(Climate.Sampler sampler) {
        SamplerContext cached = lastLookup;
        if (cached != null && cached.sampler() == sampler) {
            return cached.context();
        }
        for (SamplerContext entry : contextSnapshot) {
            if (entry.sampler() == sampler) {
                lastLookup = entry;
                return entry.context();
            }
        }
        return null;
    }

    public static Holder<Biome> biomeAt(Climate.Sampler sampler, int blockX, int blockZ) {
        Context context = get(sampler);
        if (context == null || !context.layout().contains(blockX, blockZ)) {
            return null;
        }
        return context.biomeAt(blockX, blockZ);
    }

    public static Set<Holder<Biome>> biomes() {
        synchronized (SANCTUARY_BIOMES) {
            return Set.copyOf(SANCTUARY_BIOMES);
        }
    }

    private static void rebuildSnapshot() {
        contextSnapshot = CONTEXTS.entrySet().stream()
                .map(entry -> new SamplerContext(entry.getKey(), entry.getValue()))
                .toArray(SamplerContext[]::new);
        lastLookup = null;
    }

    private record SamplerContext(Climate.Sampler sampler, Context context) {
    }

    public record Context(SanctuaryLayout layout, Holder<Biome> coreBiome, Holder<Biome> middleBiome,
                          Holder<Biome> outerBiome, Holder<Biome> transitionBiome,
                          SanctuaryExternalHydrology externalHydrology) {
        public boolean intersectsTerrainChunk(int minBlockX, int minBlockZ) {
            return layout.intersectsChunk(minBlockX, minBlockZ)
                || externalHydrology.intersectsChunk(minBlockX, minBlockZ);
        }

        public boolean affectsTerrain(int blockX, int blockZ) {
            return layout.contains(blockX, blockZ) || externalHydrology.strength(blockX, blockZ) > 0.0;
        }

        public boolean externalHydrologyAt(int blockX, int blockZ) {
            return !layout.contains(blockX, blockZ) && externalHydrology.strength(blockX, blockZ) > 0.0;
        }

        public double riverStrength(int blockX, int blockZ) {
            return Math.max(layout.riverStrength(blockX, blockZ), externalHydrology.strength(blockX, blockZ));
        }

        public int riverWaterLevel(int blockX, int blockZ, int seaLevel) {
            double sanctuaryStrength = layout.riverStrength(blockX, blockZ);
            double externalStrength = externalHydrology.strength(blockX, blockZ);
            if (sanctuaryStrength >= externalStrength && sanctuaryStrength > 0.0) {
                return layout.riverWaterLevel(blockX, blockZ, seaLevel);
            }
            return externalHydrology.waterLevel(blockX, blockZ, seaLevel);
        }

        public int targetSurfaceTop(int blockX, int blockZ, int seaLevel, int originalTop) {
            if (layout.contains(blockX, blockZ)) {
                return layout.targetSurfaceTop(blockX, blockZ, seaLevel, originalTop);
            }
            return externalHydrology.targetSurfaceTop(blockX, blockZ, seaLevel, originalTop);
        }

        public int solidFoundationY(int blockX, int blockZ, int seaLevel, int targetTop, int minimumY) {
            if (layout.contains(blockX, blockZ)) {
                return layout.solidFoundationY(blockX, blockZ, seaLevel, targetTop, minimumY);
            }
            return externalHydrology.foundationY(blockX, blockZ, targetTop, minimumY);
        }

        public Holder<Biome> biomeAt(int blockX, int blockZ) {
            if (!layout.contains(blockX, blockZ)) return null;
            long dx = (long) blockX - layout.centerX();
            long dz = (long) blockZ - layout.centerZ();
            long distanceSquared = dx * dx + dz * dz;
            if (distanceSquared >= 2000L * 2000L) return transitionBiome;
            if (distanceSquared < 560L * 560L
                || layout.fieldKind(blockX, blockZ) != SanctuaryLayout.FieldKind.NONE
                || layout.riverStrength(blockX, blockZ) > 0.04
                || layout.flowerFieldStrength(blockX, blockZ) > 0.34) {
                return coreBiome;
            }
            double forest = layout.forestStrength(blockX, blockZ);
            if (distanceSquared > 1450L * 1450L || forest > 0.45) return outerBiome;
            if (forest > -0.18) return middleBiome;
            return coreBiome;
        }
    }
}
