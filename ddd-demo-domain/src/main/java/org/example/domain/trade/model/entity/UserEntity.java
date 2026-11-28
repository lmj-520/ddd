package org.example.domain.trade.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 用户实体对象
 * <p>
 * 支付聚合与成团结算聚合的公共组成部分：一次交易行为的主体是谁。
 * </p>
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class UserEntity {

    /** 用户ID */
    private String userId;

}
