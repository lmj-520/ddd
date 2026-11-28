package org.example.domain.activity.service.admin;

import org.example.api.dto.admin.ActivityConfigResponseDTO;
import org.example.api.dto.admin.ActivityConfigUpdateDTO;

/**
 * 活动配置管理领域服务
 */
public interface IActivityConfigAdminService {

    /**
     * 更新活动配置
     * <p>
     * 流程：参数校验 → 乐观锁更新数据库（真值）→ 事务提交后失效缓存并广播。
     * </p>
     *
     * @param requestDTO 配置更新请求
     * @return 更新后的配置快照
     */
    ActivityConfigResponseDTO updateActivityConfig(ActivityConfigUpdateDTO requestDTO);

    /**
     * 查询活动配置当前值（读数据库真值，不走缓存）
     *
     * @param activityId 活动ID
     * @return 配置快照
     */
    ActivityConfigResponseDTO queryActivityConfig(Long activityId);

}
