package dev.lx.flashbackext;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.ConcurrentHashMap;

public class FlashbackExt implements ClientModInitializer {
    public static final String MOD_ID = "flashbackext";
    public static final Logger LOGGER = LoggerFactory.getLogger("FlashbackExt");

    @Override
    public void onInitializeClient() {
        boolean flashbackLoaded = FabricLoader.getInstance().isModLoaded("flashback");
        LOGGER.info("[flashback-ext] initialized, flashback present: {}", flashbackLoaded);
        // 注册原生时间轴关键帧类型（时间轴"添加轨道"菜单自动出现）
        dev.lx.flashbackext.keyframe.types.FbxPackSwitchKeyframeType.register();
        dev.lx.flashbackext.keyframe.types.FbxEntityKeyframeType.register();
        dev.lx.flashbackext.keyframe.types.FbxCommandKeyframeType.register();
        // 安装过滤型 ImGui 断言回调：断言本身非致命（moulberry 默认回调即 dumpStack
        // 后返回），但 dumpStack 会刷屏且部分断言（beginChild/nBeginChild）之后原生侧
        // 可能连锁崩溃——全部静默化，每条只 warn 一次。
        imgui.moulberry90.ImGui.setAssertCallback(new imgui.moulberry90.assertion.ImAssertCallback() {
            private final java.util.Set<String> reported = ConcurrentHashMap.newKeySet();

            @Override
            public void imAssertCallback(String message, int line, String file) {
                String key = (message == null ? "null" : message) + "@" + file + ":" + line;
                if (reported.add(key)) {
                    LOGGER.warn("[flashback-ext] swallowed ImGui assert: {} ({}:{})",
                        message, file, line);
                }
            }
        });
    }
}
