package org.example.domain.trade.service.refund.filter;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.model.GroupBuyOrderDetailVO;
import org.example.domain.trade.model.GroupBuyTeamVO;
import org.example.domain.trade.model.entity.TradeRefundBehaviorEntity;
import org.example.domain.trade.model.entity.TradeRefundCommandEntity;
import org.example.domain.trade.repository.ITradeRepository;
import org.example.types.design.framework.link.model2.DynamicContext;
import org.example.types.design.framework.link.model2.ILogicHandler;
import org.example.types.enums.ResponseCode;
import org.example.types.exception.AppException;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/**
 * 退单规则过滤链【节点1】数据加载节点
 * <p>
 * 按外部交易单号反查拼单明细，再据此查出团维度信息，
 * 两者一并写入链上下文，供后续节点做幂等判断与场景匹配。
 * </p>
 */
@Slf4j
@Component
public class DataNodeFilter implements
        ILogicHandler<TradeRefundCommandEntity, DynamicContext, TradeRefundBehaviorEntity> {

    /** 链上共享键：拼单明细（人维度） */
    public static final String ORDER_DETAIL = "orderDetail";
    /** 链上共享键：团维度对象 */
    public static final String TEAM = "team";

    @Resource
    private ITradeRepository repository;

    @Override
    public TradeRefundBehaviorEntity apply(TradeRefundCommandEntity cmd, DynamicContext dynamicContext) throws Exception {
        log.info("退单规则过滤-数据加载 userId:{} outTradeNo:{}", cmd.getUserId(), cmd.getOutTradeNo());

        GroupBuyOrderDetailVO orderDetail = repository.queryOrderDetailByOutTradeNo(cmd.getUserId(), cmd.getOutTradeNo());
        if (null == orderDetail) {
            log.error("退单规则过滤-外部交易单号不存在 userId:{} outTradeNo:{}", cmd.getUserId(), cmd.getOutTradeNo());
            throw new AppException(ResponseCode.E0104.getCode(), ResponseCode.E0104.getInfo());
        }

        GroupBuyTeamVO team = repository.queryGroupBuyTeamByTeamId(orderDetail.getTeamId());
        if (null == team) {
            log.error("退单规则过滤-拼团记录不存在 teamId:{}", orderDetail.getTeamId());
            throw new AppException(ResponseCode.E0107.getCode(), ResponseCode.E0107.getInfo());
        }

        dynamicContext.setData(ORDER_DETAIL, orderDetail);
        dynamicContext.setData(TEAM, team);
        return next(cmd, dynamicContext);
    }

}
