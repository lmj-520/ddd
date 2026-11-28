package org.example.infrastructure.persistent.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.infrastructure.persistent.po.SCSkuActivityPO;

/**
 * 渠道商品活动配置关联表 DAO
 */
@Mapper
public interface ISCSkuActivityDao extends BaseMapper<SCSkuActivityPO> {

}
