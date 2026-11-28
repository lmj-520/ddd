package org.example.domain.trade.model.aggregate;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.example.domain.trade.model.entity.PayActivityEntity;
import org.example.domain.trade.model.entity.PayDiscountEntity;
import org.example.domain.trade.model.entity.UserEntity;

/**
 * 拼团订单聚合对象（支付侧）
 * <p>
 * 聚合可以理解为用四肢、身体、头等组装出一个人：一次支付行为由
 * 「谁在买（UserEntity）+ 买的是什么活动（PayActivityEntity）+ 以什么价格成交（PayDiscountEntity）」
 * 三部分共同确定，外加一个用户维度的已参团量用于限次判断。
 * </p>
 * <p>
 * 一次聚合就是一个一致性边界：聚合内部的数据要一起变更、一起保证约束，
 * 聚合之间只能通过标识引用，不共享可变状态。
 * </p>
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class GroupBuyOrderAggregate {

    /** 用户实体对象 */
    private UserEntity userEntity;

    /** 支付活动实体对象 */
    private PayActivityEntity payActivityEntity;

    /** 支付优惠实体对象 */
    private PayDiscountEntity payDiscountEntity;

    /** 已参与拼团量（用于限次判断） */
    private Integer userTakeOrderCount;

}
