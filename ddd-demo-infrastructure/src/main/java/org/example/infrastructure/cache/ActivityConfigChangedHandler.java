package org.example.infrastructure.cache;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.service.admin.IConfigChangeNotifier;
import org.example.domain.activity.service.admin.event.ActivityConfigChangedEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 活动配置变更处理器
 * <p>
 * 关键：只在事务提交成功后才执行（AFTER_COMMIT）。
 * </p>
 * <p>
 * 如果在事务内就失效缓存并广播，其他实例收到广播后立刻查库，
 * 此时本事务还没提交，读到的是旧值 → 旧值被重新写进缓存，
 * 且缓存 TTL 内不会自动纠正 → 表现为"改了配置却不生效"，极难排查。
 * </p>
 */
@Slf4j
@Component
public class ActivityConfigChangedHandler {

    @Resource
    private ActivityConfigCache activityConfigCache;

    @Resource
    private IConfigChangeNotifier configChangeNotifier;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onActivityConfigChanged(ActivityConfigChangedEvent event) {
        Long activityId = event.activityId();
        try {
            // 本实例：清 L1 + 删 L2
            activityConfigCache.evict(activityId);
            // 其他实例：广播通知它们清各自的 L1
            configChangeNotifier.notifyActivityConfigChanged(activityId);
            log.info("活动配置缓存已失效并广播 activityId:{}", activityId);
        } catch (Exception e) {
            // 缓存失效失败不影响配置本身已落库，TTL 到期后自然会重新加载
            log.warn("活动配置缓存失效失败 activityId:{}", activityId, e);
        }
    }

}
