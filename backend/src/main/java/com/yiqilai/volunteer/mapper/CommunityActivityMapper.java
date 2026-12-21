package com.yiqilai.volunteer.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yiqilai.volunteer.entity.CommunityActivity;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;
import java.util.List;

@Mapper
public interface CommunityActivityMapper extends BaseMapper<CommunityActivity> {
    @Select("SELECT * FROM community_activity WHERE id = #{id} FOR UPDATE")
    CommunityActivity lockById(@Param("id") Long id);

    @Update("""
            UPDATE community_activity SET booked_count = booked_count + 1
            WHERE id = #{id} AND status = 'PUBLISHED' AND booked_count < capacity
              AND #{now} >= registration_start_at AND #{now} <= registration_end_at
            """)
    int reserveOneSeat(@Param("id") Long id, @Param("now") Instant now);

    @Update("UPDATE community_activity SET booked_count = booked_count - 1 WHERE id = #{id} AND booked_count > 0")
    int releaseOneSeat(@Param("id") Long id);

    @Update("UPDATE community_activity SET status = 'PUBLISHED', published_at = #{now} WHERE id = #{id} AND status = 'DRAFT'")
    int publish(@Param("id") Long id, @Param("now") Instant now);

    @Update("""
            UPDATE community_activity
            SET status = 'CANCELLED', cancel_reason = #{reason}, cancelled_at = #{now}, booked_count = 0
            WHERE id = #{id} AND status = 'PUBLISHED' AND #{now} < checkin_open_at
            """)
    int cancelIfBeforeCheckin(@Param("id") Long id, @Param("reason") String reason, @Param("now") Instant now);

    @Update("""
            UPDATE community_activity SET status = 'FINISHED', finished_at = #{now}
            WHERE id = #{id} AND status = 'PUBLISHED' AND checkout_close_at < #{now}
            """)
    int finishIfExpired(@Param("id") Long id, @Param("now") Instant now);

    @Select("SELECT id FROM community_activity WHERE status = 'PUBLISHED' AND checkout_close_at < #{now} ORDER BY checkout_close_at LIMIT 200")
    List<Long> findExpiredIds(@Param("now") Instant now);

    @Select("SELECT COUNT(*) FROM registration WHERE activity_id = #{id} AND status = 'CONFIRMED'")
    long countConfirmed(@Param("id") Long id);

    @Select("SELECT COUNT(*) FROM attendance_record WHERE activity_id = #{id}")
    long countAnyAttendance(@Param("id") Long id);

    @Select("SELECT id FROM community_activity WHERE status = 'PUBLISHED' AND #{now} < checkin_open_at ORDER BY checkin_open_at LIMIT 200")
    List<Long> findExpiredDraftIds(@Param("now") Instant now);
}
