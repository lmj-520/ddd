package org.example.domain.activity.model.thread;

import lombok.RequiredArgsConstructor;
import org.example.domain.activity.model.valobj.SkuVO;
import org.example.domain.activity.repository.IActivityRepository;

import java.util.concurrent.Callable;

/**
 * 查询商品信息任务
 * 注意：本类是 new 出来的工单，不是 Spring Bean，
 * 所以仓储不能用 @Resource 注入，必须通过构造器传进来
 */

public class QuerySkuVOFromDBThreadTask implements Callable<SkuVO> {

    private final String goodsId;

    private final IActivityRepository repository;

    public QuerySkuVOFromDBThreadTask(String goodsId,IActivityRepository repository){
        this.goodsId=goodsId;
        this.repository=repository;
    }


    @Override
    public SkuVO call() throws Exception {
        return repository.querySkuByGoodsId(goodsId);
    }

}
