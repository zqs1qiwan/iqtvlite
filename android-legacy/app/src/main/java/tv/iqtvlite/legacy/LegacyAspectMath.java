package tv.iqtvlite.legacy;

/**
 * 纯 Java 画面比例计算（规避老系统 MediaPlayer 错误上报 1:1 / 异常 SAR 导致的方块屏）。
 */
public final class LegacyAspectMath {
    private LegacyAspectMath() {}

    /** 返回长度为 2 的 `[width, height]`（仅在确需黑边缩放时缩小；`MATCH_PARENT` 场景直接返回容器尺寸）。 */
    public static int[] computeDimensions(int aspectMode, int containerW, int containerH, int videoW, int videoH) {
        if (containerW <= 0 || containerH <= 0) {
            return new int[]{containerW, containerH};
        }
        if (aspectMode == LegacyPrefs.ASPECT_FILL) {
            return new int[]{containerW, containerH};
        }

        float screenRatio = (float) containerW / containerH;
        float targetRatio;
        if (aspectMode == LegacyPrefs.ASPECT_16_9) {
            targetRatio = 16f / 9f;
        } else if (aspectMode == LegacyPrefs.ASPECT_4_3) {
            targetRatio = 4f / 3f;
        } else {
            // 自适应模式下：过滤异常小尺寸与老系统 MediaPlayer 错误上报的 1:1 方块尺寸（真实广播流 DAR 为 >= 1.25 的 4:3/16:9/电影宽屏）
            if (videoW < 160 || videoH < 120) {
                return new int[]{containerW, containerH};
            }
            float rawRatio = (float) videoW / videoH;
            if (rawRatio < 1.18f) {
                return new int[]{containerW, containerH};
            }
            targetRatio = rawRatio;
        }

        if (Math.abs(targetRatio - screenRatio) < 0.08f) {
            return new int[]{containerW, containerH};
        }
        int outW = containerW;
        int outH = containerH;
        if (screenRatio > targetRatio) {
            outW = Math.round(containerH * targetRatio);
        } else {
            outH = Math.round(containerW / targetRatio);
        }
        return new int[]{Math.max(1, outW), Math.max(1, outH)};
    }
}
