package local.plaincraft.erdtreesanctuary.client;

public final class VoxySnapshotImportGate {
    private static volatile boolean active;

    private VoxySnapshotImportGate() {
    }

    public static boolean active() {
        return active;
    }

    static void setActive(boolean value) {
        active = value;
    }
}
