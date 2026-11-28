package org.example.api;

import org.example.api.dto.admin.ActivityConfigResponseDTO;
import org.example.api.dto.admin.ActivityConfigUpdateDTO;
import org.example.api.response.Response;

/**
 * 活动配置管理服务（对外契约）
 * <p>
 * 管理端接口：修改活动配置并让全集群缓存立即失效。
 * 接口调用方只依赖本模块，不需要感知 domain / infrastructure。
 * </p>
 */
public interface IAdminActivityConfigService {

    /**
     * 更新活动配置
     * <p>
     * 真值写数据库后，本次实例缓存立即失效，并通过消息队列广播到其他实例，
     * 实现多实例下配置秒级生效。
     * </p>
     *
     * @param requestDTO 配置更新请求（含乐观锁版本令牌 updateTime）
     * @return 更新后的配置快照
     */
    Response<ActivityConfigResponseDTO> updateActivityConfig(ActivityConfigUpdateDTO requestDTO);

    /**
     * 查询活动配置当前值
     *
     * @param activityId 活动ID
     * @return 配置快照（含乐观锁版本令牌 updateTime）
     */
    Response<ActivityConfigResponseDTO> queryActivityConfig(Long activityId);

}
