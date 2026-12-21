package com.yiqilai.volunteer.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.yiqilai.volunteer.entity.CertificateApplication;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.Instant;

@Mapper
public interface CertificateApplicationMapper extends BaseMapper<CertificateApplication> {
    @Select("SELECT * FROM certificate_application WHERE id = #{id} FOR UPDATE")
    CertificateApplication lockById(@Param("id") Long id);

    @Select("SELECT * FROM certificate_application WHERE volunteer_id = #{volunteerId} AND idempotency_key = #{key} LIMIT 1")
    CertificateApplication selectByIdempotency(@Param("volunteerId") Long volunteerId, @Param("key") String key);

    @Select("SELECT * FROM certificate_application WHERE volunteer_id = #{volunteerId} AND status = 'PENDING_REVIEW' LIMIT 1")
    CertificateApplication selectPending(@Param("volunteerId") Long volunteerId);

    @Select("SELECT * FROM certificate_application WHERE verification_code = #{code} AND status = 'ISSUED' LIMIT 1")
    CertificateApplication selectIssuedByCode(@Param("code") String code);

    @Update("UPDATE certificate_application SET status = 'STALE' WHERE id = #{id} AND status = 'PENDING_REVIEW'")
    int markStale(@Param("id") Long id);

    @Update("UPDATE certificate_application SET status = 'WITHDRAWN' WHERE id = #{id} AND status = 'PENDING_REVIEW'")
    int markWithdrawn(@Param("id") Long id);
}
