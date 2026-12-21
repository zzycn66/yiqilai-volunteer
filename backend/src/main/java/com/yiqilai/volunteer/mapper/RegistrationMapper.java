package com.yiqilai.volunteer.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yiqilai.volunteer.entity.Registration;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;

@Mapper
public interface RegistrationMapper extends BaseMapper<Registration> {
    @Select("SELECT * FROM registration WHERE activity_id = #{activityId} AND volunteer_id = #{volunteerId} LIMIT 1")
    Registration selectByActivityAndVolunteer(@Param("activityId") Long activityId, @Param("volunteerId") Long volunteerId);

    @Select("SELECT * FROM registration WHERE activity_id = #{activityId} AND volunteer_id = #{volunteerId} LIMIT 1 FOR UPDATE")
    Registration lockByActivityAndVolunteer(@Param("activityId") Long activityId, @Param("volunteerId") Long volunteerId);

    @Select("SELECT COUNT(*) FROM registration WHERE activity_id = #{activityId} AND status = #{status}")
    long countByActivityAndStatus(@Param("activityId") Long activityId, @Param("status") String status);

    @Update("""
            UPDATE registration SET status = 'CANCELLED_BY_ACTIVITY', cancelled_at = #{now}, cancel_reason = #{reason}
            WHERE activity_id = #{activityId} AND status = 'CONFIRMED'
            """)
    int cancelAllConfirmedByActivity(@Param("activityId") Long activityId, @Param("reason") String reason, @Param("now") Instant now);

    @Update("""
            UPDATE registration SET status = 'CANCELLED', cancelled_at = #{now}, cancel_reason = #{reason}
            WHERE id = #{id} AND status = 'CONFIRMED'
            """)
    int cancelOwn(@Param("id") Long id, @Param("reason") String reason, @Param("now") Instant now);
}
