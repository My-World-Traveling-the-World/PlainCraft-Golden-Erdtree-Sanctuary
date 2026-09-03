package local.plaincraft.erdtreesanctuary.client.mixin;

import local.plaincraft.erdtreesanctuary.client.VoxySnapshotImportGate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "dev.micr.vss.networking.client.ClientColumnProcessor", remap = false)
public abstract class VssColumnProcessorPauseMixin {
    @ModifyVariable(method = "scheduleProcessing(Z)V", at = @At("HEAD"), argsOnly = true, remap = false)
    private boolean plaincraft$clearQueuedColumnsDuringSnapshotImport(boolean serverEnabled) {
        return VoxySnapshotImportGate.active() ? false : serverEnabled;
    }
}
