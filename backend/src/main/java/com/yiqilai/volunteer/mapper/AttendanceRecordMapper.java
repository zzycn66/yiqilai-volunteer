package com.yiqilai.volunteer.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yiqilai.volunteer.entity.AttendanceRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;

@Mapper
public interface AttendanceRecordMapper extends BaseMapper<AttendanceRecord> {
    @Select("SELECT * FROM attendance_record WHERE id = #{id} FOR UPDATE")
    AttendanceRecord lockById(@Param("id") Long id);

    @Select("SELECT * FROM attendance_record WHERE registration_id = #{registrationId} LIMIT 1")
    AttendanceRecord selectByRegistrationId(@Param("registrationId") Long registrationId);

    @Select("SELECT * FROM attendance_record WHERE activity_id = #{activityId} AND volunteer_id = #{volunteerId} ORDER BY id DESC LIMIT 1")
    AttendanceRecord selectByActivityAndVolunteer(@Param("activityId") Long activityId, @Param("volunteerId") Long volunteerId);

    @Update("""
            UPDATE attendance_record
            SET status = 'COMPLETED', check_out_at = #{checkOutAt}, checkout_source = #{source}, effective_minutes = #{minutes},
                exception_code = NULL, exception_note = NULL
            WHERE id = #{id} AND status = 'CHECKED_IN'
            """)
    int completeCheckout(@Param("id") Long id, @Param("checkOutAt") Instant checkOutAt, @Param("source") String source, @Param("minutes") int minutes);

    @Update("""
            UPDATE attendance_record
            SET status = 'EXCEPTION', check_out_at = #{checkOutAt}, checkout_source = #{source}, effective_minutes = 0,
                exception_code = #{code}, exception_note = #{note}
            WHERE id = #{id} AND status = 'CHECKED_IN'
            """)
    int markInvalidCheckout(@Param("id") Long id, @Param("checkOutAt") Instant checkOutAt, @Param("source") String source,
                            @Param("code") String code, @Param("note") String note);

    @Update("""
            UPDATE attendance_record
            SET status = 'EXCEPTION', effective_minutes = 0, exception_code = #{code}, exception_note = #{note}
            WHERE activity_id = #{activityId} AND status = 'CHECKED_IN'
            """)
    int markMissingCheckout(@Param("activityId") Long activityId, @Param("code") String code, @Param("note") String note);

    @Update("""
            UPDATE attendance_record
            SET status = #{afterStatus}, check_in_at = #{checkInAt}, check_out_at = #{checkOutAt}, checkout_source = #{source},
                effective_minutes = #{afterMinutes}, exception_code = NULL, exception_note = NULL,
                verified_by = #{operatorId}, verified_at = #{now}
            WHERE id = #{id} AND status = #{expectedStatus}
            """)
    int applyCorrection(@Param("id") Long id, @Param("expectedStatus") String expectedStatus, @Param("afterStatus") String afterStatus,
                        @Param("checkInAt") Instant checkInAt, @Param("checkOutAt") Instant checkOutAt, @Param("source") String source,
                        @Param("afterMinutes") int afterMinutes, @Param("operatorId") Long operatorId, @Param("now") Instant now);

    @Select("SELECT COUNT(*) FROM attendance_record WHERE activity_id = #{activityId} AND status = #{status}")
    long countByActivityAndStatus(@Param("activityId") Long activityId, @Param("status") String status);
}
