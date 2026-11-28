package org.example.types.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@AllArgsConstructor
@NoArgsConstructor
@Getter
public enum ResponseCode {

    SUCCESS("0000", "成功"),
    UN_ERROR("0001", "未知失败"),
    ILLEGAL_PARAMETER("0002", "非法参数"),
    INDEX_EXCEPTION("0003", "唯一索引冲突"),
    UPDATE_ZERO("0004", "更新记录为0"),
    HTTP_EXCEPTION("0005", "HTTP接口调用异常"),
    RATE_LIMITER("0006", "接口限流"),

    E0001("E0001", "不存在对应的折扣计算服务"),
    E0002("E0002", "无拼团营销配置"),
    E0003("E0003", "拼团活动降级拦截"),
    E0004("E0004", "拼团活动切量拦截"),
    E0005("E0005", "拼团组队失败，记录更新为0"),
    E0006("E0006", "拼团组队完结，锁单量已达成"),
    E0007("E0007", "拼团人群限定，不可参与"),
    E0008("E0008", "拼团组队失败，缓存库存不足"),

    E0101("E0101", "拼团活动未生效"),
    E0102("E0102", "不在拼团活动有效时间内"),
    E0103("E0103", "当前用户参与此拼团次数已达上限"),
    E0104("E0104", "不存在的外部交易单号或用户已退单"),
    E0105("E0105", "SC渠道黑名单拦截"),
    E0106("E0106", "订单交易时间不在拼团有效时间范围内"),
    E0107("E0107", "拼团记录不存在"),
    E0108("E0108", "结算规则链未返回结算结果"),
    E0109("E0109", "拼团已过期，请重新组团"),

    E0110("E0110", "活动配置不存在"),
    E0111("E0111", "活动配置已被他人修改，请刷新后重试"),
    E0112("E0112", "活动配置参数校验失败"),
    E0113("E0113", "管理接口鉴权失败"),
    /** 请求过于频繁，被限流 */
    RATE_LIMITED("E0114", "请求太频繁，请稍后再试"),

    /** 依赖熔断，已降级处理 */
    DEPENDENCY_DEGRADED("E0115", "服务繁忙，已降级处理"),
    ;

    private String code;
    private String info;

}
