package local.plaincraft.erdtreesanctuary.client;

import local.plaincraft.erdtreesanctuary.SanctuaryRuntime;
import local.plaincraft.erdtreesanctuary.SanctuarySnapshotPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.world.level.Level;
import org.joml.Vector4f;

/** A layout belongs to one play connection and is valid only in its overworld. */
public final class CanopyLighting {
    private static ClientPacketListener owner;
    private static int centerX;
    private static int centerZ;

    private CanopyLighting() {}

    static void clear() {
        owner = null;
    }

    static void worldChanged(Minecraft client) {
        if (client.getConnection() != owner) clear();
        var server = client.getSingleplayerServer();
        if (server == null || server.overworld() == null) return;
        // The server already published the selected layout. This also handles worlds
        // whose local LOD import is disabled independently of the terrain snapshot.
        var sampler = server.overworld().getChunkSource().randomState().sampler();
        var context = SanctuaryRuntime.get(sampler);
        if (context != null && context.snapshotInjected()) {
            var layout = context.layout();
            bind(client, layout.centerX(), layout.centerZ());
        } else {
            clear();
        }
    }

    static void accept(Minecraft client, SanctuarySnapshotPayload payload) {
        if (client.getSingleplayerServer() != null) {
            worldChanged(client);
            return;
        }
        if (payload.protocol() == SanctuarySnapshotPayload.PROTOCOL && payload.snapshotInjected()
                && Level.OVERWORLD.location().toString().equals(payload.dimension())) {
            bind(client, payload.centerX(), payload.centerZ());
        } else {
            clear();
        }
    }

    private static void bind(Minecraft client, int x, int z) {
        owner = client.getConnection();
        centerX = x;
        centerZ = z;
    }

    public static Vector4f camera() {
        Minecraft client = Minecraft.getInstance();
        if (owner == null || owner != client.getConnection() || client.level == null
                || client.level.dimension() != Level.OVERWORLD) {
            return new Vector4f(0f);
        }
        var eye = client.gameRenderer.getMainCamera().getPosition();
        // Subtract in double precision, independently of Iris' periodic origin shifts.
        return new Vector4f((float) (eye.x - centerX), (float) eye.y, (float) (eye.z - centerZ), 1f);
    }
}
