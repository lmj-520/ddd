package org.example.domain.trade.adapter.port;

import org.example.domain.trade.model.entity.NotifyTaskEntity;

/**
 * 交易端口（领域层定义，基础设施层实现）
 * <p>
 * 依赖倒置：领域层不依赖 HTTP/Redis 等基础设施，只面向该接口编程。
 * </p>
 */
public interface ITradePort {

    /**
     * 执行成团回调
     *
     * @param notifyTask 回调任务
     * @return 回调执行结果码
     */
    String groupBuyNotify(NotifyTaskEntity notifyTask) throws Exception;

}
