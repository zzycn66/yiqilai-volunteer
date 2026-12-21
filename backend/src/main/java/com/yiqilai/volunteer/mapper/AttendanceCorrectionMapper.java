package com.yiqilai.volunteer.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yiqilai.volunteer.entity.AttendanceCorrection;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AttendanceCorrectionMapper extends BaseMapper<AttendanceCorrection> {
    @Select("SELECT * FROM attendance_correction WHERE request_id = #{requestId} LIMIT 1")
    AttendanceCorrection selectByRequestId(@Param("requestId") String requestId);
}
