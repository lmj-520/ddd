package org.example.domain.trade.model.aggregate;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.example.domain.trade.model.entity.GroupBuyTeamEntity;
import org.example.domain.trade.model.entity.TradePaySuccessEntity;
import org.example.domain.trade.model.entity.UserEntity;

/**
 * 拼团组队结算聚合（成团侧）
 * <p>
 * 一次结算由三部分确定：「谁付的款（UserEntity）+ 付的是哪个团（GroupBuyTeamEntity）
 * + 哪笔外部交易单支付成功了（TradePaySuccessEntity）」。
 * </p>
 * <p>
 * 结算的核心判断（幂等、渠道黑名单、支付时间是否在团有效期内、是否满员成团）
 * 全部作用在这一个聚合上，避免跨聚合读写造成的不一致。
 * </p>
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class GroupBuyTeamSettlementAggregate {

    /** 用户实体对象 */
    private UserEntity userEntity;

    /** 拼团组队实体对象 */
    private GroupBuyTeamEntity groupBuyTeamEntity;

    /** 交易支付成功订单实体对象 */
    private TradePaySuccessEntity tradePaySuccessEntity;

}
