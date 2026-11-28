package org.example.domain.trade.service.lock.filter;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.entity.TrialBalanceEntity;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.activity.repository.IActivityRepository;
import org.example.domain.trade.model.entity.TradeLockRuleCommandEntity;
import org.example.domain.trade.model.entity.TradeLockRuleFilterBackEntity;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.design.framework.link.model2.ILogicHandler;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

import java.util.Date;

/**
 * 交易规则过滤链【节点1】活动可用性过滤
 * <p>
 * 活动配置存在 → 状态生效 → 有效期内 → 人群命中，全过才放行；
 * 活动配置写入链上下文，供后续节点（限次/占位）与链外落库使用。
 * </p>
 */
@Slf4j
@Component
public class ActivityUsabilityRuleFilter implements
        ILogicHandler<TradeLockRuleCommandEntity, DynamicContext, TradeLockRuleFilterBackEntity> {

    /** 链上共享键：活动配置（GroupBuyActivityDiscountVO） */
    public static final String ACTIVITY_VO = "activityVO";

    @Resource
    private IActivityRepository activityRepository;

    @Override
    public TradeLockRuleFilterBackEntity apply(TradeLockRuleCommandEntity cmd, DynamicContext dynamicContext) throws Exception {
        // 活动配置必须存在
        GroupBuyActivityDiscountVO vo = activityRepository.queryGroupBuyActivityDiscountVO(cmd.getActivityId());
        if (null == vo) {
            log.error("规则过滤-活动配置不存在 activityId:{}", cmd.getActivityId());
            throw new AppException(ResponseCode.E0002.getCode(), ResponseCode.E0002.getInfo());
        }
        // 活动状态必须为生效（status=1）
        if (!vo.isStatusEnable()) {
            log.error("规则过滤-活动未生效 activityId:{} status:{}", vo.getActivityId(), vo.getStatus());
            throw new AppException(ResponseCode.E0101.getCode(), ResponseCode.E0101.getInfo());
        }
        // 当前时间必须落在活动有效期内
        Date now = new Date();
        if (now.before(vo.getStartTime()) || now.after(vo.getEndTime())) {
            log.error("规则过滤-不在活动有效时间内 activityId:{} startTime:{} endTime:{} now:{}",
                    vo.getActivityId(), vo.getStartTime(), vo.getEndTime(), now);
            throw new AppException(ResponseCode.E0102.getCode(), ResponseCode.E0102.getInfo());
        }
        // 人群参与限制：复用试算阶段算好的标志位，不再重复查询人群位图
        TrialBalanceEntity trialBalance = cmd.getTrialBalance();
        if (null == trialBalance || !Boolean.TRUE.equals(trialBalance.getIsEnable())) {
            log.error("规则过滤-未命中活动人群 activityId:{} userId:{}", vo.getActivityId(), cmd.getUserId());
            throw new AppException(ResponseCode.E0007.getCode(), ResponseCode.E0007.getInfo());
        }
        // 活动配置入上下文，交给下一个节点
        dynamicContext.setData(ACTIVITY_VO, vo);
        return next(cmd, dynamicContext);
    }
}
