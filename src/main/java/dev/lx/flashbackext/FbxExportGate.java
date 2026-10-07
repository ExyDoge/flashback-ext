package dev.lx.flashbackext;

import dev.lx.flashbackext.mixin.MinecraftAccessor;

/**
 * 导出抓帧闸门（事件驱动）：资源包推送后武装；MixinResourceLoadStateTracker 把
 * vanilla 的 startReload/finishReload 事件转进来。状态机：
 * 武装 → 等重载开始 → 等重载结束 → 烘焙宽限帧 → 解除。
 * hold 期间时间轴冻结（server tick 不推进）、无帧被录，切点首尾帧连续。
 */
public final class FbxExportGate {
    /** 重载完成后再空转的调用次数（覆盖区块重烘焙；实测闪烁约 3 帧，每次循环调用两次）。 */
    private static final int BAKE_GRACE_CALLS = 16;
    /** 迟迟等不到重载开始时的超时保险（毫秒）。 */
    private static final long NO_RELOAD_TIMEOUT_MILLIS = 60000;

    private static volatile boolean armed;
    private static volatile boolean reloadStarted;
    private static volatile boolean reloadFinished;
    private static long armedAtMillis;
    private static int bakeGraceCalls;

    private FbxExportGate() {}

    /** 每次广播资源包推送时调用（sync 与 applyKeyedPack 两处）。 */
    public static void arm() {
        armed = true;
        reloadStarted = false;
        reloadFinished = false;
        armedAtMillis = System.currentTimeMillis();
        bakeGraceCalls = BAKE_GRACE_CALLS;
    }

    /** MixinResourceLoadStateTracker：vanilla 重载开始。 */
    public static void onReloadStarted() {
        if (armed) {
            reloadStarted = true;
        }
    }

    /** MixinResourceLoadStateTracker：vanilla 重载结束。 */
    public static void onReloadFinished() {
        if (armed && reloadStarted) {
            reloadFinished = true;
        }
    }

    /** MixinExportJob 在 doExport 的 gui.overlay() 调用点回调；true = 走 dummy 帧分支。 */
    public static boolean shouldShowDummyOverlay() {
        if (!armed) {
            return false;
        }
        if (!reloadStarted) {
            // 重载尚未开始（推送 → 下载 → 应用之间）
            if (System.currentTimeMillis() - armedAtMillis > NO_RELOAD_TIMEOUT_MILLIS) {
                armed = false;
                FbxPackService.LOGGER.warn("[flashback-ext] export gate timed out without observing a reload");
                return false;
            }
            return true;
        }
        if (!reloadFinished) {
            return true;
        }
        if (bakeGraceCalls > 0) {
            bakeGraceCalls--;
            return true;
        }
        armed = false;
        FbxPackService.LOGGER.info("[flashback-ext] export gate released: pack reload fully applied");
        return false;
    }
}
