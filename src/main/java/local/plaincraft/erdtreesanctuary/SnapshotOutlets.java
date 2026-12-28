package local.plaincraft.erdtreesanctuary;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** 快照河口相对模板中心定位，水面和床面使用实际方块 Y。 */
record SnapshotOutlets(String format, List<Mouth> outlets) {
    static SnapshotOutlets read(Path path) throws IOException {
        try (var reader = Files.newBufferedReader(path)) {
            SnapshotOutlets data = new Gson().fromJson(reader, SnapshotOutlets.class);
            if (data == null || !"erdtree_outlets_v1".equals(data.format) || data.outlets == null) {
                throw new IOException("Invalid Erdtree snapshot river outlets: " + path);
            }
            return new SnapshotOutlets(data.format, List.copyOf(data.outlets));
        }
    }

    record Mouth(int x, int z, int waterY, int bedY, int halfWidth, double dx, double dz) {
        Mouth {
            double radius = Math.hypot(x, z);
            if (radius < 2500 || radius > 2640 || halfWidth < 1 || halfWidth > 256
                || bedY >= waterY || !Double.isFinite(dx) || !Double.isFinite(dz)
                || dx * x + dz * z <= 0) {
                throw new IllegalArgumentException("Invalid Erdtree mouth at " + x + ", " + z);
            }
        }
    }
}
