package org.example.domain.trade.model.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 交易规则过滤链：出参结果
 * <p>
 * 由链尾节点（库存占位）返回：返回非 null 即链在此终止，
 * 链外调用方拿到 teamId 后继续写拼单明细。
 * </p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TradeLockRuleFilterBackEntity {

    /** 团ID（新团为过滤器生成的 8 位团号） */
    private String teamId;
    /** 活动ID */
    private Long activityId;

}
