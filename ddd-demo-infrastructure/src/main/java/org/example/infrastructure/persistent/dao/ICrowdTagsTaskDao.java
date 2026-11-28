package org.example.infrastructure.persistent.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.infrastructure.persistent.po.CrowdTagsTaskPO;

/**
 * 人群标签任务 DAO
 */
@Mapper
public interface ICrowdTagsTaskDao extends BaseMapper<CrowdTagsTaskPO> {

}
