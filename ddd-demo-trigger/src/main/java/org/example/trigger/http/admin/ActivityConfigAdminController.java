package org.example.trigger.http.admin;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.api.IAdminActivityConfigService;
import org.example.api.dto.admin.ActivityConfigResponseDTO;
import org.example.api.dto.admin.ActivityConfigUpdateDTO;
import org.example.api.response.Response;
import org.example.domain.activity.service.admin.IActivityConfigAdminService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 活动配置管理接口
 * <p>
 * 提供运营修改活动配置的入口：真值写数据库 → 本实例缓存失效 → 广播到其他实例。
 * </p>
 * <p>
 * 鉴权由 {@link AdminAuthInterceptor} 统一处理（对 /admin/** 生效），
 * 本类不重复做token 校验。
 * </p>
 */
@Slf4j
@RestController
@RequestMapping("/admin/activity/config")
public class ActivityConfigAdminController implements IAdminActivityConfigService {

    @Resource
    private IActivityConfigAdminService activityConfigAdminService;

    @Override
    @PostMapping
    public Response<ActivityConfigResponseDTO> updateActivityConfig(@RequestBody ActivityConfigUpdateDTO requestDTO) {
        log.info("收到活动配置更新请求 activityId:{}", null != requestDTO ? requestDTO.getActivityId() : null);
        return Response.success(activityConfigAdminService.updateActivityConfig(requestDTO));
    }

    @Override
    @GetMapping("/{activityId}")
    public Response<ActivityConfigResponseDTO> queryActivityConfig(@PathVariable("activityId") Long activityId) {
        return Response.success(activityConfigAdminService.queryActivityConfig(activityId));
    }

}
