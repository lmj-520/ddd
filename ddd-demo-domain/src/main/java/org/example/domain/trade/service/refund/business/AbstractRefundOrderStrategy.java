package org.example.domain.trade.service.refund.business;

import lombok.extern.slf4j.Slf4j;
import org.example.domain.trade.model.entity.NotifyTaskEntity;
import org.example.domain.trade.model.entity.TradeRefundOrderEntity;
import org.example.domain.trade.model.valobj.TeamRefundSuccess;
import org.example.domain.trade.repository.ITradeRepository;
import org.example.domain.trade.service.ITradeTaskService;
import jakarta.annotation.Resource;

import java.util.Map;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 退单策略抽象基类
 * <p>
 * 收敛三个策略共用的依赖与「发消息 + 恢复锁单量」两段公共动作。
 * </p>
 */
@Slf4j
public abstract class AbstractRefundOrderStrategy implements IRefundOrderStrategy {

    @Resource
    protected ITradeRepository repository;

    @Resource
    protected ITradeTaskService tradeTaskService;

    @Resource
    protected ThreadPoolExecutor threadPoolExecutor;

    /**
     * 异步发送退单消息
     * <p>
     * 退单落库与消息发送解耦：消息只用于通知下游「这单退了」，
     * 发失败不影响退单主流程（退单已落库，消息丢了由下游拉取兜底）。
     * </p>
     */
    protected void sendRefundNotifyMessage(NotifyTaskEntity notifyTaskEntity, String refundType) {
        if (null == notifyTaskEntity) {
            return;
        }
        threadPoolExecutor.execute(() -> {
            try {
                Map<String, Integer> notifyResultMap = tradeTaskService.execSettlementNotifyTask(notifyTaskEntity);
                log.info("退单-发送退单消息({}) result:{}", refundType, notifyResultMap);
            } catch (Exception e) {
                // 消息发送失败只记日志，不向上抛：退单已落库，不应因通知失败回滚
                log.error("退单-发送退单消息失败({})", refundType, e);
            }
        });
    }

    /**
     * 通用锁单量恢复逻辑（MQ 补偿路径）
     * <p>
     * 本项目 Redis 库存模型是「占用计数」，退号即计数-1，
     * 所以恢复锁单量 = 对该团的库存计数减一，让下一个用户能进来。
     * </p>
     * <p>
     * 恢复动作可能由两条路径触发（同步退单时一次、MQ 消费补偿时一次），
     * 因此这里走仓储层的幂等退号方法（带订单级 setNx 锁），避免同一笔退单重复退号。
     * </p>
     */
    protected void doReverseStock(TeamRefundSuccess teamRefundSuccess, String refundType) throws Exception {
        log.info("退单-恢复锁单量 {} userId:{} activityId:{} teamId:{} orderId:{}",
                refundType, teamRefundSuccess.getUserId(), teamRefundSuccess.getActivityId(),
                teamRefundSuccess.getTeamId(), teamRefundSuccess.getOrderId());
        repository.refund2ReleaseTeamStock(teamRefundSuccess.getActivityId(),
                teamRefundSuccess.getTeamId(), teamRefundSuccess.getOrderId());
    }

    /**
     * 同步恢复锁单量（退单落库成功后立即执行）
     * <p>
     * 为什么必须同步做、而不是全靠 MQ 补偿：
     * DB 的 lock_count 与 Redis 的占用计数必须同步下降，
     * 否则名额外流了但 Redis 仍占着，下一个人参团会被 Redis 判满挡住，团就废了。
     * MQ 消费只是兜底补偿（消息延迟或丢失时把漏掉的一次补上）。
     * </p>
     * <p>
     * 幂等由仓储层的订单级 setNx 锁保证，同步与异步两条路径只会真正退号一次。
     * </p>
     * <p>
     * 失败不向上抛：退单是资金与权益动作，已落库就应生效，
     * 不能被 Redis 可用性绑架（Redis 抖动就整笔退单回滚是错的）。
     * 退号失败时由 MQ 异步补偿路径兜底重试。
     * </p>
     */
    protected void doRestoreLockStock(TradeRefundOrderEntity tradeRefundOrderEntity, String refundType) {
        log.info("退单-同步恢复锁单量 {} userId:{} activityId:{} teamId:{} orderId:{}",
                refundType, tradeRefundOrderEntity.getUserId(), tradeRefundOrderEntity.getActivityId(),
                tradeRefundOrderEntity.getTeamId(), tradeRefundOrderEntity.getOrderId());
        try {
            repository.refund2ReleaseTeamStock(tradeRefundOrderEntity.getActivityId(),
                    tradeRefundOrderEntity.getTeamId(), tradeRefundOrderEntity.getOrderId());
        } catch (Exception e) {
            // 只记日志：退单已落库，退号由 MQ 消费路径兜底重试
            log.error("退单-同步恢复锁单量失败，退由 MQ 补偿 type:{} userId:{} activityId:{} teamId:{} orderId:{}",
                    refundType, tradeRefundOrderEntity.getUserId(), tradeRefundOrderEntity.getActivityId(),
                    tradeRefundOrderEntity.getTeamId(), tradeRefundOrderEntity.getOrderId(), e);
        }
    }

}
