package local.plaincraft.erdtreesanctuary.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.Arrays;
import local.plaincraft.erdtreesanctuary.GoldenErdtreeSanctuaryMod;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector4f;

/** Client-only sky occlusion for shaders. Each texel covers a world-aligned 2 × 2 column. */
public final class LocalSkyField {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(
        GoldenErdtreeSanctuaryMod.MOD_ID, "dynamic/sky_field");
    private static final int SIZE = 128;
    private static final int TILE = 8; // texels per chunk
    private static final int TILE_PIXELS = TILE * TILE;
    private static final int SIDE = SIZE / TILE;
    private static final int COUNT = SIDE * SIDE;
    private static final int ROOF_RADIUS = 20;
    private static final int HEIGHT_BIAS = 64;

    // NativeImage packs RGBA as 0xAABBGGRR. Zero alpha is reserved for unknown chunks.
    private static final int OPEN = 0xff000000;
    private static final int LEAVES = 0xff800000;
    private static final int ROOF = 0xffe00000;
    private static final int SOLID = 0xffff0000;

    private static LocalSkyField active;
    private static int requestedTicks;

    private final ClientLevel level;
    private final TextureManager textures;
    private final HorizonField horizon = new HorizonField();
    private final DynamicTexture texture = new DynamicTexture(HorizonField.SIZE, SIZE + HorizonField.SIZE, true);
    private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
    // Cache by world chunk modulo SIDE. Only the uploaded image is linear in camera space.
    private final LevelChunk[] chunks = new LevelChunk[COUNT];
    private final int[] colors = new int[SIZE * SIZE];
    private final long[] roofBits = new long[COUNT];
    private final long[] sampled = new long[COUNT];
    private final long[] pending = new long[COUNT];
    private int west, north, eyeY;
    private long tick, lastUpload;
    private boolean dirty, uploadedRoofs;

    private LocalSkyField(Minecraft client) {
        level = client.level;
        textures = client.getTextureManager();
        textures.register(ID, texture);
    }

    /** Iris per-frame supplier. Subtract the integer origin before converting to float. */
    public static Vector4f camera() {
        if (!RenderSystem.isOnRenderThread()) return new Vector4f(0f);
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null || !client.level.dimensionType().hasSkyLight()) {
            return new Vector4f(0f);
        }
        Camera camera = client.gameRenderer.getMainCamera();
        if (!camera.isInitialized()) return new Vector4f(0f);
        requestedTicks = 40;
        LocalSkyField field = active;
        if (field == null || field.level != client.level || !field.registered()) return new Vector4f(0f);
        Vec3 view = camera.getPosition();
        double x = view.x - field.west * 16;
        double z = view.z - field.north * 16;
        if (x < 0 || z < 0 || x >= SIZE * 2 || z >= SIZE * 2
                || field.texture.getPixels().getPixelRGBA((int) x / 2, (int) z / 2) == 0) {
            return new Vector4f(0f);
        }
        return new Vector4f((float) x, (float) view.y, (float) z, 1f);
    }

    public static Vector4f horizonCamera() {
        LocalSkyField field = active;
        if (field == null || !RenderSystem.isOnRenderThread()) return new Vector4f(0f);
        Minecraft client = Minecraft.getInstance();
        if (client.level != field.level || !field.registered()) return new Vector4f(0f);
        return field.horizon.camera(client.gameRenderer.getMainCamera().getPosition());
    }

    public static void tick(Minecraft client) {
        if (!RenderSystem.isOnRenderThread()) return;
        if (active != null && (requestedTicks == 0 || active.level != client.level || !active.registered())) {
            reset();
        }
        if (requestedTicks == 0) return;
        requestedTicks--;
        Camera camera = client.gameRenderer.getMainCamera();
        if (client.level == null || client.player == null || !camera.isInitialized()) return;
        if (active == null) active = new LocalSkyField(client);
        active.update(camera.getPosition());
    }

    public static void reset() {
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.recordRenderCall(LocalSkyField::reset);
            return;
        }
        requestedTicks = 0;
        if (active != null && active.textures.getTexture(ID, null) == active.texture) {
            active.textures.release(ID);
        }
        active = null;
    }

    private boolean registered() {
        return textures.getTexture(ID, null) == texture && texture.getPixels() != null;
    }

    private void update(Vec3 view) {
        long start = System.nanoTime();
        int pressure = Mth.clamp(Math.max(Integer.getInteger("plaincraft.autotune.framePressure", 0),
            Integer.getInteger("plaincraft.autotune.heapPressure", 0)), 0, 3);
        int x = Mth.floor(view.x);
        int z = Mth.floor(view.z);
        int nextWest = ((x + 8) >> 4) - SIDE / 2;
        int nextNorth = ((z + 8) >> 4) - SIDE / 2;
        boolean force = lastUpload == 0 || west != nextWest || north != nextNorth;
        west = nextWest;
        north = nextNorth;
        boolean changedLayer = eyeY != Mth.floor(view.y);
        if (changedLayer) {
            eyeY = Mth.floor(view.y);
            Arrays.fill(roofBits, 0);
            force |= uploadedRoofs;
        }

        tick++;
        int count = 0;
        for (int cz = north; cz < north + SIDE; cz++) {
            for (int cx = west; cx < west + SIDE; cx++) {
                int slot = slot(cx, cz);
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                // getHeight would prime a missing map by scanning the chunk. Only use client-synced maps.
                if (chunk != null && (!chunk.hasPrimedHeightmap(Heightmap.Types.WORLD_SURFACE)
                        || !chunk.hasPrimedHeightmap(Heightmap.Types.MOTION_BLOCKING))) chunk = null;
                if (chunks[slot] != chunk) {
                    // Invalidate evicted or replaced chunks even if the sampling budget is exhausted.
                    if (chunks[slot] != null) {
                        Arrays.fill(colors, slot * TILE_PIXELS, (slot + 1) * TILE_PIXELS, 0);
                        roofBits[slot] = 0;
                        force = true;
                    }
                    chunks[slot] = chunk;
                    sampled[slot] = tick - COUNT;
                }
                if (chunk == null) continue;
                int distance = Math.max(Math.abs(cx - (x >> 4)), Math.abs(cz - (z >> 4)));
                int period = 2 + distance * distance;
                long age = tick - sampled[slot];
                if (changedLayer && distance == 0) age = COUNT;
                if (age >= period) {
                    // Most overdue first, with short refresh intervals close to the camera.
                    pending[count++] = -(age * COUNT / period) * COUNT + slot;
                }
            }
        }
        Arrays.sort(pending, 0, count);
        int limit = Math.min(count, Math.max(2, 12 >> pressure));
        long budget = 400_000L - 90_000L * pressure;
        for (int i = 0; i < limit; i++) {
            if (i > 0 && System.nanoTime() - start >= budget) break;
            int slot = (int) pending[i] & (COUNT - 1);
            sample(slot, x, z);
            sampled[slot] = tick;
        }
        boolean horizonChanged = horizon.update(level, texture.getPixels(), SIZE, x, z, tick, pressure);
        if (force || dirty && tick - lastUpload >= 3 + pressure) {
            upload(x, z);
        } else if (horizonChanged) {
            texture.upload();
        }
    }

    private void sample(int slot, int cameraX, int cameraZ) {
        LevelChunk chunk = chunks[slot];
        int minX = chunk.getPos().getMinBlockX();
        int minZ = chunk.getPos().getMinBlockZ();
        long roofs = 0;
        for (int i = 0; i < TILE_PIXELS; i++) {
            int x = minX + (i % TILE) * 2;
            int z = minZ + (i / TILE) * 2;
            int best = OPEN;
            for (int dz = 0; dz < 2; dz++) {
                for (int dx = 0; dx < 2; dx++) {
                    int column = column(chunk, x + dx, z + dz);
                    int delta = (column & 0xffff) - (best & 0xffff);
                    if (delta > 0 || delta == 0 && column > best) best = column;
                }
            }
            int index = slot * TILE_PIXELS + i;
            if (colors[index] != best) {
                colors[index] = best;
                dirty = true;
            }
            if ((best & 0xffff) - HEIGHT_BIAS > eyeY + 8
                    && Math.abs(x - cameraX) <= ROOF_RADIUS && Math.abs(z - cameraZ) <= ROOF_RADIUS
                    && hasRoof(chunk, Mth.clamp(cameraX, x, x + 1), Mth.clamp(cameraZ, z, z + 1))) {
                roofs |= 1L << i;
            }
        }
        dirty |= roofBits[slot] != roofs;
        roofBits[slot] = roofs;
    }

    private int column(LevelChunk chunk, int x, int z) {
        int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        if (top < chunk.getMinBuildHeight()) return OPEN;
        int kind = material(chunk, x, top, z);
        if (kind != OPEN) return kind | Mth.clamp(top + 1 + HEIGHT_BIAS, 0, 65535);

        // Skip plants, then look just below thin transparent layers without walking deep water columns.
        int motion = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        int bottom = Math.max(chunk.getMinBuildHeight(), motion - 3);
        for (int y = Math.min(motion, top - 1); y >= bottom; y--) {
            kind = material(chunk, x, y, z);
            if (kind != OPEN) return kind | Mth.clamp(y + 1 + HEIGHT_BIAS, 0, 65535);
        }
        return OPEN;
    }

    private int material(LevelChunk chunk, int x, int y, int z) {
        BlockState state = chunk.getBlockState(pos.set(x, y, z));
        if (state.isAir()) return OPEN;
        if (state.getBlock() instanceof LeavesBlock || state.is(BlockTags.LEAVES)) return LEAVES;
        if (state.getLightBlock(chunk, pos) >= 15 || state.canOcclude() && state.useShapeForLightOcclusion()) {
            return SOLID;
        }
        return OPEN;
    }

    private boolean hasRoof(LevelChunk chunk, int x, int z) {
        if (!chunk.getBlockState(pos.set(x, eyeY, z)).isAir()) return false;
        for (int y = eyeY + 1; y <= eyeY + 7; y++) {
            if (material(chunk, x, y, z) == SOLID) return true;
        }
        return false;
    }

    private void upload(int cameraX, int cameraZ) {
        NativeImage image = texture.getPixels();
        uploadedRoofs = false;
        for (int tz = 0; tz < SIDE; tz++) {
            for (int tx = 0; tx < SIDE; tx++) {
                int slot = slot(west + tx, north + tz);
                long roofs = roofBits[slot];
                for (int i = 0; i < TILE_PIXELS; i++) {
                    int x = tx * TILE + i % TILE;
                    int z = tz * TILE + i / TILE;
                    int color = colors[slot * TILE_PIXELS + i];
                    if ((roofs & (1L << i)) != 0 && Math.abs(west * 16 + x * 2 - cameraX) <= ROOF_RADIUS
                            && Math.abs(north * 16 + z * 2 - cameraZ) <= ROOF_RADIUS) {
                        color = ROOF | (color & 0xffff);
                        uploadedRoofs = true;
                    }
                    image.setPixelRGBA(x, z, color);
                }
            }
        }
        texture.upload();
        lastUpload = tick;
        dirty = false;
    }

    private static int slot(int cx, int cz) {
        return (cz & (SIDE - 1)) * SIDE + (cx & (SIDE - 1));
    }
}
