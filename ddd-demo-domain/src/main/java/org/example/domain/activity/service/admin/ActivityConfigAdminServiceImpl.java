package org.example.domain.activity.service.admin;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.api.dto.admin.ActivityConfigResponseDTO;
import org.example.api.dto.admin.ActivityConfigUpdateDTO;
import org.example.domain.activity.repository.IActivityRepository;
import org.example.domain.activity.service.admin.event.ActivityConfigChangedEvent;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 活动配置管理领域服务实现
 * <p>
 * 配置变更闭环：数据库（真值） → 本实例缓存失效 → 广播到其他实例。
 * </p>
 * <p>
 * 缓存失效与广播放在事务提交之后执行（见 {@link ActivityConfigChangedEvent}），
 * 保证其他实例刷新时读到的一定是已提交的新配置。
 * </p>
 */
@Slf4j
@Service
public class ActivityConfigAdminServiceImpl implements IActivityConfigAdminService {

    @Resource
    private IActivityRepository activityRepository;

    @Resource
    private ApplicationEventPublisher applicationEventPublisher;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public ActivityConfigResponseDTO updateActivityConfig(ActivityConfigUpdateDTO requestDTO) {
        validate(requestDTO);

        // 乐观锁更新：update_time 作为版本令牌，影响 0 行说明配置已被他人修改
        int rows = activityRepository.updateActivityConfig(requestDTO);
        if (rows == 0) {
            log.warn("活动配置更新冲突 activityId:{} updateTime:{}",
                    requestDTO.getActivityId(), requestDTO.getUpdateTime());
            throw new AppException(ResponseCode.E0111);
        }

        // 只发布事件；缓存失效与广播在事务提交后执行
        applicationEventPublisher.publishEvent(new ActivityConfigChangedEvent(requestDTO.getActivityId()));

        ActivityConfigResponseDTO latest = activityRepository.queryActivityConfig(requestDTO.getActivityId());
        log.info("活动配置已更新 activityId:{} target:{} validTime:{}",
                requestDTO.getActivityId(), requestDTO.getTarget(), requestDTO.getValidTime());
        return latest;
    }

    @Override
    public ActivityConfigResponseDTO queryActivityConfig(Long activityId) {
        if (null == activityId) {
            throw new AppException(ResponseCode.E0112.getCode(), "活动ID不能为空");
        }
        ActivityConfigResponseDTO config = activityRepository.queryActivityConfig(activityId);
        if (null == config) {
            throw new AppException(ResponseCode.E0110);
        }
        return config;
    }

    /**
     * 参数校验
     * <p>
     * 这里手工校验而不是用 JSR303：本工程未引入 validation 依赖，
     * 而管理接口参数少、规则明确，手写更直白。
     * </p>
     */
    private void validate(ActivityConfigUpdateDTO dto) {
        if (null == dto) {
            throw new AppException(ResponseCode.E0112.getCode(), "请求参数不能为空");
        }
        if (null == dto.getActivityId()) {
            throw new AppException(ResponseCode.E0112.getCode(), "活动ID不能为空");
        }
        if (null == dto.getUpdateTime()) {
            // 乐观锁版本令牌必带：没有它就无法识别并发覆盖
            throw new AppException(ResponseCode.E0112.getCode(), "缺少乐观锁版本令牌updateTime");
        }
        if (null == dto.getTarget() || dto.getTarget() <= 0) {
            throw new AppException(ResponseCode.E0112.getCode(), "成团人数必须大于0");
        }
        if (null == dto.getValidTime() || dto.getValidTime() <= 0) {
            throw new AppException(ResponseCode.E0112.getCode(), "团有效期必须大于0");
        }
        if (null != dto.getTakeLimitCount() && dto.getTakeLimitCount() < 0) {
            throw new AppException(ResponseCode.E0112.getCode(), "个人参与次数上限不能为负数");
        }
        if (null == dto.getStatus() || dto.getStatus() < 0 || dto.getStatus() > 3) {
            throw new AppException(ResponseCode.E0112.getCode(), "活动状态取值非法");
        }
        if (null == dto.getStartTime() || null == dto.getEndTime()) {
            throw new AppException(ResponseCode.E0112.getCode(), "活动起止时间不能为空");
        }
        if (!dto.getEndTime().after(dto.getStartTime())) {
            throw new AppException(ResponseCode.E0112.getCode(), "活动结束时间必须晚于开始时间");
        }
    }

}
