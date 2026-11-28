package org.example.domain.trade.service.lock.filter;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.activity.model.valobj.GroupBuyActivityDiscountVO;
import org.example.domain.trade.model.entity.TradeLockRuleCommandEntity;
import org.example.domain.trade.model.entity.TradeLockRuleFilterBackEntity;
import org.example.domain.trade.repository.ITradeRepository;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.design.framework.link.model2.ILogicHandler;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/**
 * 交易规则过滤链【节点2】用户参与次数过滤
 * <p>
 * 从上下文取节点1写入的活动配置，按 (activityId, userId) 统计参与次数；
 * 已参与次数写入上下文，供链外生成业务防重ID（bizId）使用。
 * </p>
 */
@Slf4j
@Component
public class UserTakeLimitRuleFilter implements
        ILogicHandler<TradeLockRuleCommandEntity, DynamicContext, TradeLockRuleFilterBackEntity> {

    /** 链上共享键：用户已参与次数（Integer） */
    public static final String USER_TAKE_ORDER_COUNT = "userTakeOrderCount";

    @Resource
    private ITradeRepository repository;

    @Override
    public TradeLockRuleFilterBackEntity apply(TradeLockRuleCommandEntity cmd, DynamicContext dynamicContext) throws Exception {
        GroupBuyActivityDiscountVO vo = dynamicContext.getData(ActivityUsabilityRuleFilter.ACTIVITY_VO);

        // 用户参与次数必须未达上限
        int userTakeOrderCount = repository.queryOrderCountByActivityId(vo.getActivityId(), cmd.getUserId());
        if (null != vo.getTakeLimitCount() && userTakeOrderCount >= vo.getTakeLimitCount()) {
            log.error("规则过滤-参与次数达上限 activityId:{} userId:{} count:{} limit:{}",
                    vo.getActivityId(), cmd.getUserId(), userTakeOrderCount, vo.getTakeLimitCount());
            throw new AppException(ResponseCode.E0103.getCode(), ResponseCode.E0103.getInfo());
        }

        // 已参与次数入上下文（链外 bizId 生成用），交给下一个节点
        dynamicContext.setData(USER_TAKE_ORDER_COUNT, userTakeOrderCount);
        return next(cmd, dynamicContext);
    }
}
