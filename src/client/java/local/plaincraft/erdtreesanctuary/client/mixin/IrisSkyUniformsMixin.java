package local.plaincraft.erdtreesanctuary.client.mixin;

import local.plaincraft.erdtreesanctuary.client.CanopyLighting;
import local.plaincraft.erdtreesanctuary.client.LocalSkyField;
import net.irisshaders.iris.gl.uniform.UniformHolder;
import net.irisshaders.iris.gl.uniform.UniformUpdateFrequency;
import net.irisshaders.iris.uniforms.FrameUpdateNotifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "net.irisshaders.iris.uniforms.CameraUniforms", remap = false)
abstract class IrisSkyUniformsMixin {
    @Inject(method = "addCameraUniforms", at = @At("TAIL"), remap = false)
    private static void plaincraft$bindLighting(UniformHolder uniforms, FrameUpdateNotifier notifier,
                                                CallbackInfo ci) {
        uniforms.uniform4f(UniformUpdateFrequency.PER_FRAME, "plaincraftCanopyEye", CanopyLighting::camera);
        uniforms.uniform4f(UniformUpdateFrequency.PER_FRAME, "plaincraftFieldEye", LocalSkyField::camera);
        uniforms.uniform4f(UniformUpdateFrequency.PER_FRAME, "plaincraftHorizonEye", LocalSkyField::horizonCamera);
    }
}
