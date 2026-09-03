package local.plaincraft.erdtreesanctuary.client.mixin;

import local.plaincraft.erdtreesanctuary.client.VoxySnapshotImportGate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "dev.micr.vss.networking.client.LodRequestManager", remap = false)
public abstract class VssLodRequestPauseMixin {
    @Inject(method = "tick()V", at = @At("HEAD"), cancellable = true, remap = false)
    private void plaincraft$pauseRequestsDuringSnapshotImport(CallbackInfo callback) {
        if (VoxySnapshotImportGate.active()) {
            callback.cancel();
        }
    }
}
