package dev.fealtous.enlarge_reduce.mixin;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.util.Mth;
import org.objectweb.asm.Opcodes;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.concurrent.Executor;

@Mixin(SpriteLoader.class)
public class SpriteLoaderMixin {
    @Shadow int maxSupportedTextureSize;

    private static final Logger LOGGER = LogUtils.getLogger();

    // Can I do this more efficiently? Yes. But idc this helps me be sane.
    final static int A_MASK = 0x000000ff;
    final static int B_MASK = 0x0000ff00;
    final static int C_MASK = 0x00ff0000;
    final static int D_MASK = 0xff000000;

    // todo downscaled resource caching
    // todo maybe port to 1.21.1 neo if there's enough need?
    @Inject(at = @At(opcode= Opcodes.GETFIELD, value="FIELD", ordinal = 0), method = "stitch")
    private void enlarge_reduce$inspect_stitch(List<SpriteContents> ls, int mipMaps, Executor ex, CallbackInfoReturnable cir) {
        int atlasDifference = checkAgainstMaxSize(maxSupportedTextureSize, ls);
        if (atlasDifference >= 0) return; // Skip OK atlases.
        LOGGER.warn("EnlargeReduce: Found an atlas that will crash. Correcting, this will take some time.");
        long time = System.nanoTime();
        int iterator = 0;
        // Basically our strategy is this:
        // The textures are sorted by size, so we should downgrade them in a manner that preserves that order
        // I am too lazy to check if the order is important so that's why.
        while (atlasDifference < 0) {
            var oldSprite = ls.get(iterator);
            SpriteContents nextSprite = ls.get(iterator + 1);
            if (sameSize(oldSprite, nextSprite)) {
                iterator++;
                continue;
            }
            for (int i = iterator; i > 0; i--) {
                var target = ls.get(i);
                // Skipping animated sprites because im pretty sure there's some metadata bullshit involved
                if (target.getUniqueFrames().count() != 1) continue;
                ls.set(i, createDownscaledSprite(target));
                LOGGER.debug("EnlargeReduce: Reduced {} to {} x {}", target.name(), target.height() >> 1, target.width() >> 1);
                atlasDifference += (target.width() * target.height()) - ((target.height() >> 1) * (target.width() >> 1));
                target.close();
                if (atlasDifference < 0) break; // Need to do as little work as possible because this process is slow.
            }
            iterator = 0;
        }
        LOGGER.info("EnlargeReduce: Took {} ns to fix atlas.", System.nanoTime() - time);
    }

    // Afaik minecraft packs textures efficiently so a naive check SHOULD be sufficient.
    private static int checkAgainstMaxSize(int lim, List<SpriteContents> sprites) {
        int pxLimit = lim * lim;
        int curr = 0;
        for (SpriteContents sprite : sprites) {
            curr += sprite.height() * sprite.width();
        }
        return pxLimit - curr;
    }

    private static SpriteContents createDownscaledSprite(SpriteContents original) {
        NativeImage newImage = new NativeImage(original.height() >> 1, original.width() >> 1, false);
        SpriteContents ret = new SpriteContents(original.name(), new FrameSize(newImage.getWidth(), newImage.getHeight()), newImage, AnimationMetadataSection.EMPTY, null);
        downscaleSprite(original.getOriginalImage(), newImage);
        return ret;
    }

    private static void downscaleSprite(NativeImage old, NativeImage nw) {
        // todo does format matter? it might if a mod is weird.
        for (int w = 0; w < nw.getWidth(); w++) {
            for (int h = 0; h < nw.getHeight(); h++) {
                int op1 = getPixOrDefault(old, w * 2, h * 2);
                int op2 = getPixOrDefault(old, w * 2, h * 2 + 1);
                int op3 = getPixOrDefault(old, w * 2 + 1, h * 2);
                int op4 = getPixOrDefault(old, w * 2 + 1, h * 2 + 1);
                int out = colorVal(op1,op2,op3,op4, A_MASK) |
                        colorVal(op1,op2,op3,op4, B_MASK) |
                        colorVal(op1,op2,op3,op4, C_MASK) |
                        colorVal(op1,op2,op3,op4, D_MASK);
                // width, height, value
                nw.setPixelRGBA(w, h, out);
            }
        }
    }

    private static int getPixOrDefault(NativeImage img, int w, int h) {
        try {
            return img.getPixelRGBA(w, h);
        } catch (Exception e) {
            return img.getPixelRGBA(w - 1, h - 1); // Will be in bounds because of how we do this.
        }
    }

    private static boolean sameSize(SpriteContents a, SpriteContents b) {
        return a.height() == b.height() && a.width() == b.width();
    }

    private static int colorVal(int a, int b, int c, int d, int MASK) {
        int shift = (Mth.log2(MASK) - 8);
        a = (a & MASK) >> shift;
        b = (b & MASK) >> shift;
        c = (c & MASK) >> shift; // todo validation
        d = (d & MASK) >> shift;
        a = (a + b + c + d) >> 2;
        return (a << shift) & MASK;
    }
}
