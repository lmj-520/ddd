package org.example.domain.trade.service.settlement.filter;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.model.GroupBuyTeamVO;
import org.example.domain.trade.model.entity.TradeSettlementRuleCommandEntity;
import org.example.domain.trade.model.entity.TradeSettlementRuleFilterBackEntity;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.design.framework.link.model2.ILogicHandler;
import org.springframework.stereotype.Component;

/**
 * 交易结算规则过滤链【节点4·链尾】结束节点
 * <p>
 * 从上下文取团维度对象，封装结算所需的团信息返回，终止链。
 * </p>
 */
@Slf4j
@Component
public class EndRuleFilter implements
        ILogicHandler<TradeSettlementRuleCommandEntity, DynamicContext, TradeSettlementRuleFilterBackEntity> {

    @Override
    public TradeSettlementRuleFilterBackEntity apply(TradeSettlementRuleCommandEntity cmd, DynamicContext dynamicContext) throws Exception {
        log.info("结算规则过滤-结束节点 userId:{} outTradeNo:{}", cmd.getUserId(), cmd.getOutTradeNo());

        // 获取上下文对象
        GroupBuyTeamVO team = dynamicContext.getData(SettableRuleFilter.TEAM);

        // 返回封装数据
        return TradeSettlementRuleFilterBackEntity.builder()
                .teamId(team.getTeamId())
                .activityId(team.getActivityId())
                .targetCount(team.getTargetCount())
                .completeCount(team.getCompleteCount())
                .lockCount(team.getLockCount())
                .status(team.getStatus())
                .startTime(team.getStartTime())
                .endTime(team.getValidTime())
                .notifyUrl(team.getNotifyUrl())
                .notifyType(team.getNotifyType())
                .notifyMQ(team.getNotifyMQ())
                .build();
    }

}
