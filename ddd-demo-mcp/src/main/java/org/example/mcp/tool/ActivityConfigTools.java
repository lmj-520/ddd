package org.example.mcp.tool;

import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import org.example.api.dto.GroupBuyProgressResponseDTO;
import org.example.api.dto.admin.ActivityConfigResponseDTO;
import org.example.domain.activity.service.admin.IActivityConfigAdminService;
import org.example.domain.trade.service.ITradeLockOrderService;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springaicommunity.mcp.annotation.McpTool;
import org.springaicommunity.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 拼团活动查询 —— MCP 工具集（二）
 * <p>
 * 两个只读工具：查可参团小组、查活动配置。
 * 写操作（锁单、改配置）不暴露给大模型。
 * </p>
 */
@Component
public class ActivityConfigTools {

    private static final Logger log = LoggerFactory.getLogger(ActivityConfigTools.class);

    /** 复用已有 Sentinel 规则名 */
    private static final String RESOURCE_PROGRESS = "queryGroupBuyMarketConfig";
    private static final String RESOURCE_CONFIG = "queryGroupBuyMarketConfig";

    private final ITradeLockOrderService tradeLockOrderService;
    private final IActivityConfigAdminService activityConfigAdminService;

    public ActivityConfigTools(ITradeLockOrderService tradeLockOrderService,
                               IActivityConfigAdminService activityConfigAdminService) {
        this.tradeLockOrderService = tradeLockOrderService;
        this.activityConfigAdminService = activityConfigAdminService;
    }

    /**
     * 查询指定拼团活动下当前仍可加入的小组
     * <p>
     * 返回每个小组的团ID、已成团人数、目标人数、剩余名额、团有效期与当前成员。
     * </p>
     */
    @McpTool(name = "query_group_buy_progress",
            description = "查询指定拼团活动下当前仍可加入的小组列表。"
                    + "返回每个小组的团ID teamId、已成团人数 lockCount、目标人数 targetCount、"
                    + "剩余名额 remainCount、团有效期 validTime 以及已参团用户列表。"
                    + "活动下没有可加入的小组时返回空列表。")
    public Map<String, Object> queryGroupBuyProgress(
            @McpToolParam(description = "拼团活动ID，数字形式，例如 100123",
                    required = true) Long activityId) {

        try (Entry entry = SphU.entry(RESOURCE_PROGRESS)) {
            List<GroupBuyProgressResponseDTO> list = tradeLockOrderService.queryGroupBuyProgressList(activityId);
            List<Map<String, Object>> teams = new ArrayList<>();
            if (list != null) {
                for (GroupBuyProgressResponseDTO dto : list) {
                    Map<String, Object> team = new LinkedHashMap<>();
                    team.put("teamId", dto.getTeamId());
                    team.put("targetCount", dto.getTargetCount());
                    team.put("lockCount", dto.getLockCount());
                    team.put("completeCount", dto.getCompleteCount());
                    team.put("remainCount", dto.getRemainCount());
                    team.put("validTime", formatDate(dto.getValidTime()));
                    team.put("memberUserIdList", dto.getMemberUserIdList());
                    teams.add(team);
                }
            }
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("activityId", activityId);
            result.put("teamCount", teams.size());
            result.put("teams", teams);
            return result;
        } catch (BlockException e) {
            log.warn("MCP 查团被限流, activityId={}", activityId);
            return failure(ResponseCode.RATE_LIMITED);
        } catch (AppException e) {
            log.warn("MCP 查团业务异常, code={}, info={}, activityId={}", e.getCode(), e.getInfo(), activityId);
            return failure(e.getCode(), e.getInfo());
        } catch (Exception e) {
            log.error("MCP 查团异常, activityId={}", activityId, e);
            return failure(ResponseCode.UN_ERROR);
        }
    }

    /**
     * 查询拼团活动的当前配置快照
     * <p>
     * 直读数据库真值（不走缓存），含活动状态、折扣策略、限定人群标签、每人限购次数与团有效期。
     * </p>
     */
    @McpTool(name = "query_activity_config",
            description = "查询拼团活动的当前配置快照。"
                    + "返回活动名称、折扣策略 discountId、起止时间、成团目标人数 target、团有效期 validTime、"
                    + "每人限购次数 takeLimitCount、活动状态 status（0创建 1生效 2过期 3废弃）、"
                    + "限定人群标签 tagId 与人群范围 tagScope，以及乐观锁版本时间 updateTime。"
                    + "活动ID不存在时 success=false。")
    public Map<String, Object> queryActivityConfig(
            @McpToolParam(description = "拼团活动ID，数字形式，例如 100123",
                    required = true) Long activityId) {

        try (Entry entry = SphU.entry(RESOURCE_CONFIG)) {
            ActivityConfigResponseDTO dto = activityConfigAdminService.queryActivityConfig(activityId);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("success", true);
            result.put("activityId", dto.getActivityId());
            result.put("activityName", dto.getActivityName());
            result.put("discountId", dto.getDiscountId());
            result.put("startTime", formatDate(dto.getStartTime()));
            result.put("endTime", formatDate(dto.getEndTime()));
            result.put("target", dto.getTarget());
            result.put("validTime", dto.getValidTime());
            result.put("takeLimitCount", dto.getTakeLimitCount());
            result.put("status", dto.getStatus());
            result.put("tagId", dto.getTagId());
            result.put("tagScope", dto.getTagScope());
            result.put("updateTime", formatDate(dto.getUpdateTime()));
            return result;
        } catch (BlockException e) {
            log.warn("MCP 查活动配置被限流, activityId={}", activityId);
            return failure(ResponseCode.RATE_LIMITED);
        } catch (AppException e) {
            log.warn("MCP 查活动配置业务异常, code={}, info={}, activityId={}", e.getCode(), e.getInfo(), activityId);
            return failure(e.getCode(), e.getInfo());
        } catch (Exception e) {
            log.error("MCP 查活动配置异常, activityId={}", activityId, e);
            return failure(ResponseCode.UN_ERROR);
        }
    }

    private Map<String, Object> failure(ResponseCode responseCode) {
        return failure(responseCode.getCode(), responseCode.getInfo());
    }

    private Map<String, Object> failure(String code, String info) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", false);
        result.put("code", code);
        result.put("info", info);
        return result;
    }

    private String formatDate(Date date) {
        return date == null ? null : new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(date);
    }

}
