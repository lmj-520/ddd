package org.example.domain.trade.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.example.domain.trade.model.valobj.TeamStockOccupyStatusEnumVO;

/**
 * 团队库存占位凭证
 * <p>
 * Redis 预筛（Lua 原子完成）后的占位结果。占位失败需要退号时，凭此凭证还原：
 * 计数器减一，使 Redis 计数器与数据库真实占用量重新对齐。
 * </p>
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class TeamStockOccupyVO {

    /** 活动ID */
    private Long activityId;

    /** 团ID */
    private String teamId;

    /** 占位状态 */
    private TeamStockOccupyStatusEnumVO status;

}
