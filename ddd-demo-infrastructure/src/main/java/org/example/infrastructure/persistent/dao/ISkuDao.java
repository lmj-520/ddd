package org.example.infrastructure.persistent.dao;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.infrastructure.persistent.po.SkuPO;

/**
 * 商品信息 DAO：MyBatis-Plus BaseMapper，单表 CRUD 开箱即用
 *
 */
@Mapper
public interface ISkuDao extends BaseMapper<SkuPO> {

}
