package org.example.domain.trade.model.valobj;

/**
 * 团队库存占位状态
 * <p>
 * 老团参团时先走 Redis 预筛（Lua 原子完成读上限 → 加计数 → 判满），占位结果有三种：
 * </p>
 */
public enum TeamStockOccupyStatusEnumVO {

    /**
     * 占位成功：Redis 上已占住一个名额
     */
    OCCUPIED,

    /**
     * 团已满：Redis 计数器达到团人数上限，本次请求被拦在数据库之外
     */
    FULL,

    /**
     * 降级：Redis 不可用，跳过 Redis 校验，直接由数据库条件更新裁决
     */
    DEGRADED,

    /**
     * 新团已初始化 Redis 团库存：计数器初值 1（团主已占），未占用任何额外名额
     */
    INIT

}
