package com.campus.backend.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.backend.entity.PointsRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PointsRecordMapper extends BaseMapper<PointsRecord> {

    @Select("SELECT * FROM points_record WHERE business_no = #{businessNo} LIMIT 1")
    PointsRecord selectByBusinessNo(@Param("businessNo") String businessNo);

    /**
     * 当前读，避免 REPEATABLE READ 快照看不到并发事务刚提交的业务流水
     */
    @Select("SELECT * FROM points_record WHERE business_no = #{businessNo} LIMIT 1 FOR UPDATE")
    PointsRecord selectByBusinessNoForUpdate(@Param("businessNo") String businessNo);

    @Select("SELECT COUNT(*) FROM points_record WHERE business_no = #{businessNo}")
    int countByBusinessNo(@Param("businessNo") String businessNo);
}
