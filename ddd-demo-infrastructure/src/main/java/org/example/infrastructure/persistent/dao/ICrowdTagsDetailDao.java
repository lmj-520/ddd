package org.example.infrastructure.persistent.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.infrastructure.persistent.po.CrowdTagsDetailPO;

/**
 * 人群标签明细 DAO
 */
@Mapper
public interface ICrowdTagsDetailDao extends BaseMapper<CrowdTagsDetailPO> {

}
