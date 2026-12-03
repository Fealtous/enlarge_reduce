package dev.fealtous.enlarge_reduce.mixin;

import dev.fealtous.enlarge_reduce.EnlargeReduce;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

@Mixin(SpriteLoader.class)
public class SpriteLoaderMixin {
    @Shadow int maxSupportedTextureSize;

    // todo downscaled resource caching
    // todo maybe port to 1.21.1 neo if there's enough need?
    @ModifyVariable(argsOnly = true, method = "stitch", ordinal = 0, at = @At(value="HEAD"))
    private List<SpriteContents> enlarge_reduce$inspect_stitch(List<SpriteContents> ls) {
        return EnlargeReduce.enlarge_reduce$inspect_stitch(ls, maxSupportedTextureSize);
    }
}
