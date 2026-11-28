package org.example.domain.trade.model.valobj;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 回调配置值对象
 * <p>
 * 成团后通知对接方的配置：走 HTTP 回调还是走 MQ 消息通知，以及对应的地址/目的地。
 * </p>
 * <p>
 * 领域层的回调配置不落库（团表只存回调方式与地址），由应用服务在组装聚合时注入。
 * </p>
 * <p>
 * 与 api 层 LockMarketPayOrderRequestDTO 内部的同名 NotifyConfigVO 是两回事：
 * 那个是「对外入参的形状」（字段全是 String），这个是「领域内部的表达」
 * （回调方式用枚举承载）。应用服务负责把前者翻译成后者，api 层不感知领域枚举。
 * </p>
 */
@Getter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class NotifyConfigVO {

    /** 回调方式；HTTP、MQ */
    private NotifyTypeEnumVO notifyType;

    /** 回调消息（MQ 目的地，格式 topic:tag） */
    private String notifyMQ;

    /** 回调地址（HTTP 回调） */
    private String notifyUrl;

}
