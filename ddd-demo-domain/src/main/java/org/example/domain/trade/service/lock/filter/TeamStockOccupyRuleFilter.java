package org.example.domain.trade.service.lock.filter;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.RandomStringUtils;
import org.apache.commons.lang3.StringUtils;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.trade.model.GroupBuyProgressVO;
import org.example.domain.trade.model.GroupBuyTeamVO;
import org.example.domain.trade.model.TeamStockOccupyVO;
import org.example.domain.trade.model.entity.TradeLockRuleCommandEntity;
import org.example.domain.trade.model.entity.TradeLockRuleFilterBackEntity;
import org.example.domain.trade.model.valobj.TeamStockOccupyStatusEnumVO;
import org.example.domain.trade.repository.ITradeRepository;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.design.framework.link.model2.ILogicHandler;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.util.Calendar;
import java.util.Date;

/**
 * 交易规则过滤链【节点3·链尾】组队库存占位
 * <p>
 * 新团：生成 8 位团号并落一条团记录（锁定人数=1），同时初始化 Redis 团库存
 * （占用计数初值 1 = 团主已占、人数上限）；
 * 老团：先用 Redis 预筛（Lua 原子完成读上限 → 加计数 → 判满），再用数据库条件更新原子占位。
 * 组装好的团维度对象写入上下文供链外落库，返回非 null 结果终止链。
 * </p>
 * <p>
 * Redis 只是优化层，数据库条件更新才是最终裁决；Redis 不可用时降级直走数据库。
 * </p>
 */
@Slf4j
@Component
public class TeamStockOccupyRuleFilter implements
        ILogicHandler<TradeLockRuleCommandEntity, DynamicContext, TradeLockRuleFilterBackEntity> {

    /** 链上共享键：团维度对象（GroupBuyTeamVO） */
    public static final String TEAM = "team";

    /** 链上共享键：Redis 库存占位凭证（TeamStockOccupyVO），供链外失败时退号 */
    public static final String TEAM_STOCK_OCCUPY = "teamStockOccupy";

    @Resource
    private ITradeRepository repository;

    @Override
    public TradeLockRuleFilterBackEntity apply(TradeLockRuleCommandEntity cmd, DynamicContext dynamicContext) throws Exception {
        GroupBuyActivityDiscountVO vo = dynamicContext.getData(ActivityUsabilityRuleFilter.ACTIVITY_VO);
        Date currentDate = new Date();

        GroupBuyTeamVO team;
        String teamId = cmd.getTeamId();
        if (StringUtils.isBlank(teamId)) {
            // 新团：随机 8 位团号，落一条团记录，锁定人数 +1
            teamId = RandomStringUtils.randomNumeric(8);
            team = GroupBuyTeamVO.builder()
                    .teamId(teamId)
                    .activityId(vo.getActivityId())
                    .source(cmd.getSource())
                    .channel(cmd.getChannel())
                    .originalPrice(cmd.getOriginalPrice())
                    .deductionPrice(cmd.getDeductionPrice())
                    .payPrice(cmd.getPayPrice())
                    // 成团目标人数取活动配置
                    .targetCount(null != vo.getTarget() ? vo.getTarget() : 0)
                    .completeCount(0)
                    .lockCount(1)
                    .status(0)
                    .startTime(vo.getStartTime())
                    .endTime(vo.getEndTime())
                    .validTime(deadline(currentDate, vo.getValidTime()))
                    // 回调配置：仅开新团时落库，老团沿用建团时记录的回调方式与地址
                    .notifyType(cmd.getNotifyType())
                    .notifyUrl(cmd.getNotifyUrl())
                    .build();
            repository.insertGroupBuyTeam(team);
            // 初始化 Redis 团库存：占用计数初值 1（团主已占），与数据库 lock_count 对齐
            repository.initTeamStock(vo.getActivityId(), teamId, team.getTargetCount(), vo.getValidTime());
            // 初始化凭证入上下文：事务回滚时团记录也不存在，Redis 上的团库存要一并清掉
            dynamicContext.setData(TEAM_STOCK_OCCUPY, TeamStockOccupyVO.builder()
                    .activityId(vo.getActivityId())
                    .teamId(teamId)
                    .status(TeamStockOccupyStatusEnumVO.INIT)
                    .build());
        } else {
            // 老团：先预判是否过期/已满（给出明确业务错误码），再做原子占位（并发兜底）
            GroupBuyProgressVO progress = repository.queryGroupBuyProgress(teamId);
            // 团已过期：不能再往里加人头，提示用户重新组团
            // 放在「已满」判断之前，因为过期的团通常也满了，但「过期」才是更根本的原因
            if (null != progress && null != progress.getValidTime()
                    && !progress.getValidTime().after(currentDate)) {
                log.error("规则过滤-拼团已过期 activityId:{} teamId:{} validTime:{}",
                        vo.getActivityId(), teamId, progress.getValidTime());
                throw new AppException(ResponseCode.E0109.getCode(), ResponseCode.E0109.getInfo());
            }
            if (null != progress && null != progress.getTargetCount()
                    && progress.getTargetCount().equals(progress.getLockCount())) {
                log.error("规则过滤-拼团已满 activityId:{} teamId:{} target:{} lock:{}",
                        vo.getActivityId(), teamId, progress.getTargetCount(), progress.getLockCount());
                throw new AppException(ResponseCode.E0006.getCode(), ResponseCode.E0006.getInfo());
            }
            // Redis 预筛（Lua 原子完成读上限 → 加计数 → 判满）：满团请求在这里被拦在数据库之外
            // Redis 不可用时降级返回 DEGRADED，直接由下面的数据库条件更新裁决
            TeamStockOccupyVO occupy = repository.occupyTeamStock(vo.getActivityId(), teamId);
            if (TeamStockOccupyStatusEnumVO.FULL == occupy.getStatus()) {
                log.error("规则过滤-Redis判定拼团已满 activityId:{} teamId:{}", vo.getActivityId(), teamId);
                throw new AppException(ResponseCode.E0006.getCode(), ResponseCode.E0006.getInfo());
            }
            // 占位凭证入上下文：后续任何失败都要靠它退号，避免 Redis 计数器与数据库 lock_count 漂移
            if (TeamStockOccupyStatusEnumVO.OCCUPIED == occupy.getStatus()) {
                dynamicContext.setData(TEAM_STOCK_OCCUPY, occupy);
            }
            if (1 != repository.updateAddLockCount(teamId)) {
                log.error("规则过滤-拼团占位更新为0 activityId:{} teamId:{}", vo.getActivityId(), teamId);
                throw new AppException(ResponseCode.E0005.getCode(), ResponseCode.E0005.getInfo());
            }
            team = GroupBuyTeamVO.builder()
                    .teamId(teamId)
                    .activityId(vo.getActivityId())
                    .originalPrice(cmd.getOriginalPrice())
                    .deductionPrice(cmd.getDeductionPrice())
                    .payPrice(cmd.getPayPrice())
                    .build();
        }

        // 团维度对象入上下文（链外明细价格回落用），返回结果终止链
        dynamicContext.setData(TEAM, team);
        return TradeLockRuleFilterBackEntity.builder()
                .teamId(teamId)
                .activityId(vo.getActivityId())
                .build();
    }

    /**
     * 拼单截止时间：当前时间 + 有效时长（分钟）
     */
    private Date deadline(Date currentDate, Integer validTime) {
        Calendar calendar = Calendar.getInstance();
        calendar.setTime(currentDate);
        if (null != validTime) {
            calendar.add(Calendar.MINUTE, validTime);
        }
        return calendar.getTime();
    }
}
