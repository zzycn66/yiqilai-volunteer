package com.yiqilai.volunteer.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yiqilai.volunteer.entity.VolunteerProfile;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface VolunteerProfileMapper extends BaseMapper<VolunteerProfile> {
    @Select("SELECT * FROM volunteer_profile WHERE user_id = #{userId} FOR UPDATE")
    VolunteerProfile lockByUserId(@Param("userId") Long userId);

    @Select("SELECT * FROM volunteer_profile WHERE id = #{id} FOR UPDATE")
    VolunteerProfile lockById(@Param("id") Long id);

    @Select("SELECT * FROM volunteer_profile WHERE mobile_hash = #{hash} LIMIT 1")
    VolunteerProfile selectByMobileHash(@Param("hash") String hash);

    @Update("UPDATE volunteer_profile SET total_minutes = total_minutes + #{delta} WHERE id = #{id} AND total_minutes + #{delta} >= 0")
    int addMinutes(@Param("id") Long id, @Param("delta") long delta);

    @Update("UPDATE volunteer_profile SET status = 'ACTIVE', verified_at = #{now} WHERE id = #{id} AND status = 'PENDING'")
    int verifyPending(@Param("id") Long id, @Param("now") java.time.Instant now);

    @Update("UPDATE volunteer_profile SET status = #{after} WHERE id = #{id} AND status = #{before}")
    int changeStatus(@Param("id") Long id, @Param("before") String before, @Param("after") String after);
}
