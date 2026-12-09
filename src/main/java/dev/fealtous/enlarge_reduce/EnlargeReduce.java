package dev.fealtous.enlarge_reduce;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.resources.metadata.animation.AnimationMetadataSection;
import net.minecraft.client.resources.metadata.animation.FrameSize;
import net.minecraft.util.Mth;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Mod(EnlargeReduce.MODID)
public class EnlargeReduce
{
    public static final String MODID = "enlarge_reduce";
    private static final Logger LOGGER = LogUtils.getLogger();

    private final static int A_MASK = 0x000000ff;
    private final static int B_MASK = 0x0000ff00;
    private final static int C_MASK = 0x00ff0000;
    private final static int D_MASK = 0xff000000;

    private static boolean errorFlag = false;

    public EnlargeReduce(FMLJavaModLoadingContext context)
    {
        LOGGER.warn("EnlargeReduce has been cast upon your texture resources. Oversized textures will be reduced to fit into your GPU if needed.");
        LOGGER.warn("EnlargeReduce does not guarantee the reduced textures will still look sane, but they hopefully will.");
        LOGGER.warn("EnlargeReduce is not a performance mod. If it is not required for boot, remove it.");
        LOGGER.warn("And to all the developers out there putting in 4k textures, my brother in christ this is minecraft.");
    }

    // todo possibly implement more downsamples algorithms. i dont care atm.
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
            if (!errorFlag) {
                errorFlag = true;
                LOGGER.debug("Errored on default, asked for ({}, {}) for image ({}, {})", w, h, img.getWidth(), img.getHeight());
            }
            // This should always work, but doesn't? Waiting on log to see original stitcher error.
            //return img.getPixelRGBA(w - 1, h - 1); // Will be in bounds because of how we do this.
            // For now, grab nearest valid instead. Bigger of 0, P. Smaller of P, K-1
            return img.getPixelRGBA(
                    Math.min(Math.max(w - 1, 0), img.getWidth() - 1),
                    Math.min(Math.max(h - 1, 0), img.getHeight() - 1));
        }
    }

    private static boolean shouldInclude(SpriteContents a, SpriteContents b) {
        return a.height() * a.width() <= b.height() * b.width();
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

    public static List<SpriteContents> enlarge_reduce$inspect_stitch(List<SpriteContents> ls, int maxSupportedTextureSize) {
        int atlasDifference = checkAgainstMaxSize(maxSupportedTextureSize, ls);
        if (atlasDifference >= 0) return ls; // Skip OK atlases.
        List<SpriteContents> mutable = new ArrayList<>(ls);
        mutable.sort(Comparator.<SpriteContents>comparingInt(a -> a.height() * a.width()).reversed());
        Set<Integer> ignored = new HashSet<>();
        LOGGER.warn("EnlargeReduce: Found an atlas that will crash. Correcting, this will take some time.");
        long time = System.nanoTime();
        int iterator = 0;
        // Basically our strategy is this:
        // Sort the textures by size because otherwise this strategy doesn't work.
        // Then downgrade in a way that preserves order until it fits in the atlas.
        while (atlasDifference < 0) {
            var oldSprite = mutable.get(iterator);
            SpriteContents nextSprite = mutable.get(iterator + 1);
            if (shouldInclude(oldSprite, nextSprite) || ignored.contains(iterator)) {
                iterator++;
                continue;
            }
            for (int i = iterator; i >= 0; i--) {
                var target = mutable.get(i);
                // Skipping animated sprites because im pretty sure there's some metadata bullshit involved
                if (ignored.contains(i) || target.getUniqueFrames().count() != 1) {
                    ignored.add(i);
                    continue;
                }
                mutable.set(i, createDownscaledSprite(target));
                LOGGER.debug("EnlargeReduce: Reduced {} to {} x {}", target.name(), target.height() >> 1, target.width() >> 1);
                atlasDifference += (target.width() * target.height()) - ((target.height() >> 1) * (target.width() >> 1));
                target.close();
                if (atlasDifference < 0) break; // Need to do as little work as possible because this process is slow.
            }
            iterator = 0;
        }
        LOGGER.info("EnlargeReduce: Took {} s to fix atlas.", (System.nanoTime() - time) / 1_000_000_000);
        return mutable;
    }
}
