package dev.lx.flashbackext.keyframe;

import com.moulberry.flashback.keyframe.change.KeyframeChange;
import com.moulberry.flashback.keyframe.handler.KeyframeHandler;
import com.moulberry.flashback.keyframe.handler.ReplayServerKeyframeHandler;
import dev.lx.flashbackext.FbxEntityManager;

/**
 * 变化：把关键帧实体摆到（插值后的）位姿；nbt 非空时把 SNBT 活体注入实体
 * （剥掉位置/身份类字段，不打断插值；NBT 取本段起始关键帧 = 在关键帧 tick 硬切换）；
 * remove = true 时移除。
 */
public record FbxKeyframeChangeEntityPose(String entityId, String entityType, String dimension,
                                          double x, double y, double z,
                                          float yaw, float pitch, boolean remove,
                                          String nbt) implements KeyframeChange {

    @Override
    public void apply(KeyframeHandler keyframeHandler) {
        if (keyframeHandler instanceof ReplayServerKeyframeHandler serverHandler) {
            FbxEntityManager.applyKeyedPose(serverHandler.replayServer(),
                this.entityId, this.entityType, this.dimension,
                this.x, this.y, this.z, this.yaw, this.pitch, this.remove, this.nbt);
        }
    }

    @Override
    public KeyframeChange interpolate(KeyframeChange to, double amount) {
        if (to instanceof FbxKeyframeChangeEntityPose other && !other.remove && !this.remove
            && other.entityId.equals(this.entityId)) {
            // 位姿线性插值；NBT 保持本段起始值（= 在关键帧 tick 硬切换）
            return new FbxKeyframeChangeEntityPose(this.entityId, this.entityType, this.dimension,
                this.x + (other.x - this.x) * amount,
                this.y + (other.y - this.y) * amount,
                this.z + (other.z - this.z) * amount,
                (float) (this.yaw + shortestArc(other.yaw - this.yaw) * amount),
                (float) (this.pitch + (other.pitch - this.pitch) * amount),
                false, this.nbt);
        }
        return amount < 0.5 ? this : to;
    }

    private static double shortestArc(double delta) {
        return ((delta % 360.0) + 540.0) % 360.0 - 180.0;
    }
}
