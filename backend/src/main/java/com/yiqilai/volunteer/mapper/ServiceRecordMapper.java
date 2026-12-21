package com.yiqilai.volunteer.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yiqilai.volunteer.entity.ServiceRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;

@Mapper
public interface ServiceRecordMapper extends BaseMapper<ServiceRecord> {
    @Select("SELECT * FROM service_record WHERE attendance_id = #{attendanceId} LIMIT 1")
    ServiceRecord selectByAttendanceId(@Param("attendanceId") Long attendanceId);

    @Update("UPDATE service_record SET effective_minutes = #{minutes}, status = #{status}, last_adjusted_at = #{now} WHERE id = #{id}")
    int updateProjection(@Param("id") Long id, @Param("minutes") int minutes, @Param("status") String status, @Param("now") Instant now);
}
