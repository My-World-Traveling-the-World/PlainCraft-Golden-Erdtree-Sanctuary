package local.plaincraft.erdtreesanctuary.client;

import com.mojang.blaze3d.platform.NativeImage;
import java.lang.reflect.Method;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector4f;
import org.slf4j.LoggerFactory;

/** Lower part of the sky texture. Optional Voxy bridge, scoped to the live client level. */
final class HorizonField {
    static final int SIZE = 256;
    private static final int HALF_WIDTH = SIZE * 8 / 2;
    private final int[] pixels = new int[SIZE * SIZE];
    private Method copy = findProvider();
    private long revision;
    private long nextPoll;
    private int west;
    private int north;

    private static Method findProvider() {
        try {
            Class<?> provider = Class.forName("me.cortex.voxy.client.TerrainHorizon", false,
                HorizonField.class.getClassLoader());
            return provider.getMethod("copy", Object.class, int.class, int.class, long.class, int[].class);
        } catch (ClassNotFoundException | NoSuchMethodException unavailable) {
            return null;
        }
    }

    Vector4f camera(Vec3 view) {
        double x = view.x - west;
        double z = view.z - north;
        if (revision == 0 || x < 0 || z < 0 || x >= 2 * HALF_WIDTH || z >= 2 * HALF_WIDTH) {
            return new Vector4f(0f);
        }
        return new Vector4f((float) x, (float) view.y, (float) z, 1f);
    }

    boolean update(ClientLevel level, NativeImage image, int offset, int x, int z, long tick, int pressure) {
        if (copy == null) return false;
        int nextWest = ((x + 64) & -128) - HALF_WIDTH;
        int nextNorth = ((z + 64) & -128) - HALF_WIDTH;
        boolean moved = nextWest != west || nextNorth != north;
        if (!moved && tick < nextPoll) return false;
        nextPoll = tick + 6 + pressure * 4;
        west = nextWest;
        north = nextNorth;
        long known = moved ? 0 : revision;
        try {
            revision = (long) copy.invoke(null, level, west, north, known, pixels);
        } catch (ReflectiveOperationException | LinkageError failure) {
            LoggerFactory.getLogger(HorizonField.class).warn("Voxy terrain horizon unavailable", failure);
            copy = null;
            revision = 0;
        }
        if (revision == 0 || revision == known) return false;
        for (int row = 0; row < SIZE; row++) {
            for (int col = 0; col < SIZE; col++) {
                image.setPixelRGBA(col, row + offset, pixels[row * SIZE + col]);
            }
        }
        return true;
    }
}
