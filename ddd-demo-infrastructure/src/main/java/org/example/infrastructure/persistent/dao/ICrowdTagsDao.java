package org.example.infrastructure.persistent.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.infrastructure.persistent.po.CrowdTagsPO;

/**
 * 人群标签 DAO
 */
@Mapper
public interface ICrowdTagsDao extends BaseMapper<CrowdTagsPO> {

}
