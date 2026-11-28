package org.example.test;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.example.domain.tag.model.entity.CrowdTagsTaskEntity;
import org.example.domain.tag.repository.ICrowdBitmapRepository;
import org.example.domain.tag.repository.ITagRepository;
import org.example.domain.tag.service.ITagService;
import org.example.infrastructure.persistent.dao.ICrowdTagsDetailDao;
import org.example.infrastructure.persistent.dao.ICrowdTagsTaskDao;
import org.example.infrastructure.persistent.dao.IGroupBuyOrderListDao;
import org.example.infrastructure.persistent.po.CrowdTagsDetailPO;
import org.example.infrastructure.persistent.po.CrowdTagsTaskPO;
import org.example.infrastructure.persistent.po.GroupBuyOrderListPO;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

/**
 * 人群标签跑批任务测试
 * 规则：最近 7 天内成功成团 3 次及以上
 *
 * <p>
 * 【重要】跑批规则是「最近 7 天」这种相对时间窗口，测试数据若写死日期，
 * 过一段时间必然全部滑出窗口导致用例失败。所以本用例自己造数据，
 * 时间一律相对当前时刻计算，用例自造自清，不依赖库里任何历史数据。
 * </p>
 *
 * <p>
 * 自造数据：
 * user001 status=1 3次 1天前 → 命中
 * user002 status=1 2次 1天前 → 次数不够
 * user003 status=1 3次 30天前 → 超出统计周期
 * user004 status=2 3次 1天前 → 没有成功成团
 * </p>
 */
@Slf4j
@SpringBootTest
public class TagBatchJobTest {

    private static final String TAG_ID = "tag001";
    private static final String BATCH_ID = "batch001";

    /** 自造订单的 order_id 前缀，便于精确清理 */
    private static final String ORDER_PREFIX = "tt";

    /** 参与本次用例的测试用户 */
    private static final String USER_HIT = "taguser001";
    private static final String USER_NOT_ENOUGH = "taguser002";
    private static final String USER_OUT_OF_WINDOW = "taguser003";
    private static final String USER_NOT_COMPLETED = "taguser004";

    @Resource
    private ITagService tagService;

    @Resource
    private ITagRepository tagRepository;

    @Resource
    private ICrowdTagsDetailDao crowdTagsDetailDao;

    @Resource
    private ICrowdTagsTaskDao crowdTagsTaskDao;

    @Resource
    private ICrowdBitmapRepository crowdBitmapRepository;

    @Resource
    private IGroupBuyOrderListDao groupBuyOrderListDao;

    @Test
    public void test_execTagBatchJob() {
        try {
            // 1. 造数据：相对当前时刻，保证永远落在 7 天窗口内
            cleanTestOrders();
            insertOrder(USER_HIT, 3, 1, 1);
            insertOrder(USER_NOT_ENOUGH, 2, 1, 1);
            insertOrder(USER_OUT_OF_WINDOW, 3, 1, 30);
            insertOrder(USER_NOT_COMPLETED, 3, 2, 1);

            // 2. 执行跑批
            tagService.execTagBatchJob(TAG_ID, BATCH_ID);

            // 3. 断言人群明细：只有 user001 命中
            List<CrowdTagsDetailPO> details = crowdTagsDetailDao.selectList(
                    new LambdaQueryWrapper<CrowdTagsDetailPO>().eq(CrowdTagsDetailPO::getTagId, TAG_ID));
            Assertions.assertEquals(1, details.size());
            Assertions.assertEquals(USER_HIT, details.get(0).getUserId());

            // 4. 断言统计量 = 命中人数
            Assertions.assertEquals(1, tagRepository.queryCrowdTagsEntity(TAG_ID).getStatistics().intValue());

            // 5. 断言任务状态 = 1（完成）
            CrowdTagsTaskEntity task = tagRepository.queryCrowdTagsTaskEntity(TAG_ID, BATCH_ID);
            Assertions.assertNotNull(task);
            Assertions.assertEquals(1, task.getTaskStatus().intValue());

            // 6. 幂等：同批次再跑一次，统计量和明细都不变
            tagService.execTagBatchJob(TAG_ID, BATCH_ID);
            Assertions.assertEquals(1, tagRepository.queryCrowdTagsEntity(TAG_ID).getStatistics().intValue());
            Assertions.assertEquals(1, crowdTagsDetailDao.selectCount(
                    new LambdaQueryWrapper<CrowdTagsDetailPO>().eq(CrowdTagsDetailPO::getTagId, TAG_ID)).longValue());

            // 7. 断言位图与明细一致：命中人数相同，命中用户可被位图判定
            Assertions.assertEquals(1L, crowdBitmapRepository.countCrowd(TAG_ID), "位图命中人数应与明细一致");
            Assertions.assertTrue(crowdBitmapRepository.isInCrowd(TAG_ID, USER_HIT), "命中用户应能通过位图判定");
            Assertions.assertFalse(crowdBitmapRepository.isInCrowd(TAG_ID, USER_NOT_ENOUGH), "未命中用户不应被位图判定");

            log.info("跑批验证通过：仅 {} 命中人群，任务状态已完成，重复执行幂等", USER_HIT);
        } finally {
            // 还原现场：明细恢复原始 3 条，统计量恢复 3，跑批任务记录清空
            cleanTestOrders();
            crowdTagsDetailDao.delete(new LambdaQueryWrapper<CrowdTagsDetailPO>()
                    .eq(CrowdTagsDetailPO::getTagId, TAG_ID));
            for (String userId : List.of("user001", "user002", "user003")) {
                CrowdTagsDetailPO detailPO = new CrowdTagsDetailPO();
                detailPO.setTagId(TAG_ID);
                detailPO.setUserId(userId);
                crowdTagsDetailDao.insert(detailPO);
            }
            tagRepository.updateCrowdTagsStatistics(TAG_ID, 3);
            crowdTagsTaskDao.delete(new LambdaQueryWrapper<CrowdTagsTaskPO>()
                    .eq(CrowdTagsTaskPO::getTagId, TAG_ID)
                    .eq(CrowdTagsTaskPO::getBatchId, BATCH_ID));
            // 位图同步还原：明细恢复 3 人，位图也必须恢复 3 人，否则位图优先判定会与明细表不一致
            crowdBitmapRepository.clearCrowd(TAG_ID);
            crowdBitmapRepository.markUsers(TAG_ID, List.of("user001", "user002", "user003"));
        }
    }

    /**
     * 造一笔（或多笔）拼团明细
     *
     * @param userId       用户
     * @param times        成团次数
     * @param status       订单状态（1完成、2失败）
     * @param daysAgo      距今多少天
     */
    private void insertOrder(String userId, int times, int status, int daysAgo) {
        long startMillis = System.currentTimeMillis() - daysAgo * 24L * 60L * 60L * 1000L;
        for (int i = 1; i <= times; i++) {
            GroupBuyOrderListPO po = new GroupBuyOrderListPO();
            po.setUserId(userId);
            // team_id 只有 8 位，用序号保证长度不超
            po.setTeamId(ORDER_PREFIX + "team" + i);
            po.setOrderId(ORDER_PREFIX + userId + i);
            po.setActivityId(100123L);
            po.setStartTime(new Date(startMillis));
            po.setEndTime(new Date(startMillis + 15 * 60L * 1000L));
            po.setGoodsId("9890001");
            po.setSource("s01");
            po.setChannel("c01");
            po.setOriginalPrice(new BigDecimal("100.00"));
            po.setDeductionPrice(new BigDecimal("10.00"));
            po.setPayPrice(new BigDecimal("90.00"));
            po.setStatus(status);
            groupBuyOrderListDao.insert(po);
        }
    }

    /**
     * 清理自造订单数据
     */
    private void cleanTestOrders() {
        groupBuyOrderListDao.delete(new LambdaQueryWrapper<GroupBuyOrderListPO>()
                .likeRight(GroupBuyOrderListPO::getOrderId, ORDER_PREFIX));
    }

}
